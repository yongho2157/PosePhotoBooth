package com.yongho.posephotobooth

import com.yongho.posephotobooth.cloud.SupabaseUploader
import com.yongho.posephotobooth.cloud.UploadFile
import com.yongho.posephotobooth.model.AppSettings
import com.yongho.posephotobooth.model.CloudSettings
import com.yongho.posephotobooth.platform.SettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CloudUploaderTest {

    private val configured = CloudSettings(
        supabaseUrl = "https://abcd.supabase.co/",
        anonKey = "anon-key",
        bucket = "booth",
        pageUrl = "https://me.github.io/PosePhotoBooth/download/",
    )

    private fun uploader(settings: CloudSettings, status: HttpStatusCode, seen: MutableList<HttpRequestData>) =
        SupabaseUploader(
            settings = { settings },
            client = HttpClient(MockEngine { request -> seen += request; respond("", status) }),
        )

    @Test
    fun uploadsEachFileToSessionFolder() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val files = listOf(
            UploadFile("photo.jpg", byteArrayOf(1, 2, 3), "image/jpeg"),
            UploadFile("timelapse.mp4", byteArrayOf(4, 5), "video/mp4"),
        )

        assertTrue(uploader(configured, HttpStatusCode.OK, seen).upload("abc123", files))

        assertEquals(
            listOf(
                "https://abcd.supabase.co/storage/v1/object/booth/sessions/abc123/photo.jpg",
                "https://abcd.supabase.co/storage/v1/object/booth/sessions/abc123/timelapse.mp4",
            ),
            seen.map { it.url.toString() },
        )
        val first = seen.first()
        assertEquals("Bearer anon-key", first.headers["Authorization"])
        assertEquals("anon-key", first.headers["apikey"])
        assertEquals("image/jpeg", first.body.contentType.toString())
        assertContentEquals(byteArrayOf(1, 2, 3), (first.body as OutgoingContent.ByteArrayContent).bytes())
    }

    @Test
    fun failsOnServerError() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val ok = uploader(configured, HttpStatusCode.Forbidden, seen)
            .upload("abc", listOf(UploadFile("photo.jpg", byteArrayOf(1), "image/jpeg"), UploadFile("x.mp4", byteArrayOf(2), "video/mp4")))
        assertFalse(ok)
        assertEquals(1, seen.size, "stops after the first failure")
    }

    @Test
    fun doesNothingWhenNotConfigured() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        // 기본값에는 9조 키가 들어 있으니, 키를 비워 설정이 덜 된 경우를 만든다.
        val ok = uploader(CloudSettings(anonKey = ""), HttpStatusCode.OK, seen)
            .upload("abc", listOf(UploadFile("photo.jpg", byteArrayOf(1), "image/jpeg")))
        assertFalse(ok)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun downloadUrlAddsId() {
        assertEquals("https://me.github.io/PosePhotoBooth/download/?id=ff00", configured.downloadUrl("ff00"))
        assertEquals("https://x.dev/d?lang=ko&id=ff00", configured.copy(pageUrl = "https://x.dev/d?lang=ko").downloadUrl("ff00"))
    }

    @Test
    fun qrNeverOpensSupabaseItself() {
        // 다운로드 페이지 칸에 Supabase 주소를 넣으면 QR이 {"error":"requested path is invalid"}를 연다. 기본 페이지로 바꾼다.
        val wrong = CloudSettings(pageUrl = "https://wcbhznmwzpmyhvnqozxc.supabase.co")
        assertTrue(wrong.pageUrlInvalid)
        assertEquals("https://yongho2157.github.io/posebooth-download/?id=ab12", wrong.downloadUrl("ab12"))
        val dashboard = CloudSettings(pageUrl = "https://supabase.com/dashboard/project/wcbhznmwzpmyhvnqozxc")
        assertEquals(CloudSettings.DEFAULT_PAGE_URL, dashboard.effectivePageUrl)
        assertEquals(CloudSettings.DEFAULT_PAGE_URL, CloudSettings(pageUrl = "").effectivePageUrl)
        // 제대로 넣은 페이지는 그대로 쓴다.
        assertEquals("https://me.github.io/p/?id=x", CloudSettings(pageUrl = "https://me.github.io/p/").downloadUrl("x"))
    }

    @Test
    fun dashboardAddressBecomesApiAddress() = runTest {
        val s = CloudSettings(supabaseUrl = "https://supabase.com/dashboard/project/wcbhznmwzpmyhvnqozxc")
        assertEquals("https://wcbhznmwzpmyhvnqozxc.supabase.co", s.effectiveSupabaseUrl)
        val seen = mutableListOf<HttpRequestData>()
        uploader(s, HttpStatusCode.OK, seen).upload("id1", listOf(UploadFile("cut1.jpg", byteArrayOf(1), "image/jpeg")))
        assertEquals("https://wcbhznmwzpmyhvnqozxc.supabase.co/storage/v1/object/booth/sessions/id1/cut1.jpg", seen.single().url.toString())
    }

    @Test
    fun defaultsPointToTeamProject() {
        val d = CloudSettings()
        assertTrue(d.isConfigured, "a fresh install uploads without any setup")
        assertTrue(d.anonKey.startsWith("sb_publishable_"), "only a publishable key may be built in")
        // 예전에 빈칸으로 저장된 설정을 읽어도 기본값을 쓴다.
        val loaded = SettingsStore.fromProperties(SettingsStore.parse("cloud.anonKey=\ncloud.supabaseUrl=\ncloud.pageUrl="))
        assertEquals(d, loaded.cloud)
    }

    @Test
    fun cloudSettingsSurviveSaveAndLoad() {
        val s = AppSettings(cloud = configured)
        val text = SettingsStore.toProperties(s).joinToString("\n") { (k, v) -> "$k=$v" }
        assertEquals(configured, SettingsStore.fromProperties(SettingsStore.parse(text)).cloud)
    }
}
