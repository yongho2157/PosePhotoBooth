package com.yongho.posephotobooth.ble

import com.juul.kable.Peripheral
import com.juul.kable.PeripheralBuilder
import com.juul.kable.Scanner
import com.juul.kable.State
import com.juul.kable.WriteType
import com.juul.kable.characteristicOf
import com.yongho.posephotobooth.model.BoothConfig
import com.yongho.posephotobooth.photo.PrintImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

/** 플랫폼별 연결 설정(Android는 MTU 요청). */
internal expect fun PeripheralBuilder.configurePlatform()

/** 최대 쓰기 길이를 알 수 없을 때 쓰는 DATA 조각 크기. iOS 160, Android 240. */
internal expect val fallbackPhotoPayload: Int

/**
 * Kable로 ESP32(GATT 서버)에 붙는다.
 * 서비스 UUID로 스캔하고, 끊기면 2초 뒤 다시 스캔부터 시작한다.
 */
class KableBoothLink(private val scope: CoroutineScope) : BoothLink {

    private val serviceUuid = Uuid.parse(Protocol.SERVICE_UUID)
    private val resultChar = characteristicOf(serviceUuid, Uuid.parse(Protocol.RESULT_UUID))
    private val commandChar = characteristicOf(serviceUuid, Uuid.parse(Protocol.COMMAND_UUID))
    private val photoChar = characteristicOf(serviceUuid, Uuid.parse(Protocol.PHOTO_UUID))
    private val configChar = characteristicOf(serviceUuid, Uuid.parse(Protocol.CONFIG_UUID))

    private val _linkState = MutableStateFlow(LinkState.DISCONNECTED)
    override val linkState: StateFlow<LinkState> = _linkState.asStateFlow()

    private val _commands = MutableSharedFlow<BoothCommand>(extraBufferCapacity = 64)
    override val commands: Flow<BoothCommand> = _commands.asSharedFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _deviceName = MutableStateFlow<String?>(null)
    val deviceName: StateFlow<String?> = _deviceName.asStateFlow()

    private var loop: Job? = null
    private var peripheral: Peripheral? = null

    override suspend fun connect() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            while (isActive) {
                try {
                    connectOnce()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _lastError.value = e.message ?: e::class.simpleName
                }
                _linkState.value = LinkState.DISCONNECTED
                delay(RECONNECT_DELAY)
            }
        }
    }

    private suspend fun connectOnce() {
        _linkState.value = LinkState.SCANNING
        val advertisement = Scanner {
            filters { match { services = listOf(serviceUuid) } }
        }.advertisements.first()

        _linkState.value = LinkState.CONNECTING
        val p = Peripheral(advertisement) { configurePlatform() }
        try {
            val connection = p.connect()
            connection.launch {
                p.observe(commandChar).collect { _commands.emit(Protocol.decodeCommand(it)) }
            }
            peripheral = p
            _deviceName.value = advertisement.name ?: advertisement.peripheralName
            _lastError.value = null
            _linkState.value = LinkState.CONNECTED
            p.state.first { it is State.Disconnected }
        } finally {
            peripheral = null
            withContext(NonCancellable) { runCatching { p.disconnect() } }
            p.close()
        }
    }

    override suspend fun disconnect() {
        loop?.cancelAndJoin()
        loop = null
        _linkState.value = LinkState.DISCONNECTED
    }

    override suspend fun sendResult(packet: ResultPacket) {
        val p = peripheral ?: return
        runCatching { p.write(resultChar, Protocol.encodeResult(packet), WriteType.WithoutResponse) }
            .onFailure { if (it is CancellationException) throw it }
    }

    override suspend fun sendConfig(config: BoothConfig) {
        val p = peripheral ?: return
        runCatching { p.write(configChar, Protocol.encodeConfig(config), WriteType.WithResponse) }
            .onFailure {
                if (it is CancellationException) throw it
                _lastError.value = "CONFIG 쓰기 실패: ${it.message}"
            }
    }

    override suspend fun sendPhoto(image: PrintImage, jobId: Int, onProgress: (Float) -> Unit): Boolean {
        val p = peripheral ?: return false
        val payload = payloadSize(p)
        repeat(2) {
            val code = try {
                sendPhotoOnce(p, image, jobId, payload, onProgress)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _lastError.value = "사진 전송 실패: ${e.message}"
                null
            }
            if (code == PhotoResultCode.OK) return true
        }
        return false
    }

    /**
     * 처음에는 모든 프레임을 With Response로 보내 안정성을 확인한다.
     * TODO: 5초보다 느리면 DATA만 Without Response로 바꾸고 ESP32가 20조각마다 진행을 알리게 한다(6.3절).
     */
    private suspend fun sendPhotoOnce(
        p: Peripheral,
        image: PrintImage,
        jobId: Int,
        payload: Int,
        onProgress: (Float) -> Unit,
    ): PhotoResultCode? = coroutineScope {
        val frames = Protocol.photoFrames(jobId, image.width, image.height, image.data, payload)
        // END를 보내기 전에 결과 구독을 먼저 걸어 둔다.
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            _commands.filterIsInstance<BoothCommand.PhotoResult>().first { it.jobId == jobId }
        }
        frames.forEachIndexed { i, frame ->
            p.write(photoChar, frame, WriteType.WithResponse)
            onProgress((i + 1).toFloat() / frames.size)
        }
        val r = withTimeoutOrNull(PHOTO_RESULT_TIMEOUT) { result.await() }
        if (r == null) result.cancel()
        r?.code ?: PhotoResultCode.TIMEOUT
    }

    /**
     * DATA 조각 크기. 플랫폼이 알려 주는 최대 쓰기 길이에서 헤더 4바이트를 뺀다(최대 240).
     * iOS는 With Response 최대 길이를 512로 알려 주는데 이는 긴 쓰기(Prepare Write)를 쓰는 값이라,
     * MTU를 그대로 반영하는 Without Response 길이와 비교해 작은 쪽을 쓴다.
     */
    private suspend fun payloadSize(p: Peripheral): Int {
        val max = runCatching {
            minOf(
                p.maximumWriteValueLengthForType(WriteType.WithoutResponse),
                p.maximumWriteValueLengthForType(WriteType.WithResponse),
            )
        }.getOrNull()
        if (max == null || max <= Protocol.PHOTO_DATA_HEADER) return fallbackPhotoPayload
        return (max - Protocol.PHOTO_DATA_HEADER).coerceAtMost(Protocol.PHOTO_MAX_PAYLOAD)
    }

    private companion object {
        val RECONNECT_DELAY = 2.seconds
        val PHOTO_RESULT_TIMEOUT = 12_000.milliseconds
    }
}
