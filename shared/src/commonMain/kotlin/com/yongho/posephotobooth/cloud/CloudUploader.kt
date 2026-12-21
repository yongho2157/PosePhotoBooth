package com.yongho.posephotobooth.cloud

import com.yongho.posephotobooth.model.CloudSettings
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.CancellationException

/** 올릴 파일 하나. name은 세션 폴더 안의 파일 이름(photo.jpg, timelapse.mp4)이다. */
class UploadFile(val name: String, val bytes: ByteArray, val contentType: String)

/**
 * 한 번의 촬영 결과를 sessions/<shareId>/ 아래에 올린다.
 * 다운로드 페이지(docs/download/index.html)가 같은 경로에서 파일을 읽는다. 개인 정보는 받지 않는다.
 */
interface CloudUploader {
    /** 전부 올렸으면 true. 설정이 비어 있으면 아무것도 하지 않고 false. */
    suspend fun upload(shareId: String, files: List<UploadFile>): Boolean
}

/** 아무것도 올리지 않는다(테스트용). */
object NoopCloudUploader : CloudUploader {
    override suspend fun upload(shareId: String, files: List<UploadFile>): Boolean = false
}

/**
 * Supabase Storage REST API로 올린다. 공개 버킷이라 다운로드 페이지는 키 없이 읽는다.
 * 설정은 운영자가 바꿀 수 있어서 올릴 때마다 settings()로 다시 읽는다.
 */
class SupabaseUploader(
    private val settings: () -> CloudSettings,
    private val client: HttpClient = HttpClient(),
) : CloudUploader {

    override suspend fun upload(shareId: String, files: List<UploadFile>): Boolean {
        val s = settings()
        if (!s.isConfigured) return false
        val base = s.effectiveSupabaseUrl
        return files.all { file ->
            try {
                val response = client.post("$base/storage/v1/object/${s.bucket}/sessions/$shareId/${file.name}") {
                    header("Authorization", "Bearer ${s.anonKey.trim()}")
                    header("apikey", s.anonKey.trim())
                    // 판마다 새 id라 덮어쓸 일이 없다. 덮어쓰기(x-upsert)를 안 쓰면 버킷 정책에 올리기(INSERT)만 열면 된다.
                    contentType(ContentType.parse(file.contentType))
                    setBody(file.bytes)
                }
                response.status.isSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        }
    }
}
