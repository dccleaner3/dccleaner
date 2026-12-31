package com.dccleaner.app.dm

import com.dccleaner.app.remote.PROXY_PRICING_MAX_LENGTH
import com.dccleaner.app.remote.PROXY_PRICING_URL
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 디엠 사진. 로그인한 연결과 따로 만든 연결로만 올리고 받아, 사진이 계정에 묶이지 않는다. */
internal class PhotoHost(private val dir: File, builder: OkHttpClient.Builder = OkHttpClient.Builder()) : DmPhotoHost {
    private val plain = builder.connectTimeout(10, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).followRedirects(false).build()

    override suspend fun settings() = plain.read(Request.Builder().url(PROXY_PRICING_URL).header("Cache-Control", "no-cache").build(), PROXY_PRICING_MAX_LENGTH)?.decodeToString()

    override suspend fun upload(gallery: String, png: ByteArray): String? {
        // 글쓰기 페이지가 준 방문 쿠키만 이번 올리기에 쓰고 버린다.
        val client = plain.newBuilder().cookieJar(OneVisit()).build()
        val page = client.read(Request.Builder().url(photoWritePage(gallery)).header("User-Agent", PHOTO_AGENT).build(), MAX_PHOTO_FILE)?.decodeToString() ?: return null
        val form = photoForm(page, gallery) ?: return null
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply { form.forEach { (name, value) -> addFormDataPart(name, value) } }
            .addFormDataPart("files[]", "image.png", png.toRequestBody("image/png".toMediaType())).build()
        return client.read(Request.Builder().url("https://upimg.dcinside.com/upimg_file.php?id=$gallery&r_key=${form["r_key"]}").post(body)
            .header("User-Agent", PHOTO_AGENT).header("Referer", "https://gall.dcinside.com/upload/image").header("Origin", "https://gall.dcinside.com").build(), MAX_PHOTO_FILE)?.decodeToString()
    }

    override suspend fun download(url: String) = plain.read(Request.Builder().url(url).header("User-Agent", PHOTO_AGENT).build(), MAX_PHOTO_FILE)

    private fun folder(account: String) = File(dir, "photos_" + sha256(account.encodeToByteArray()).copyOf(12).toHexString())
    override fun load(account: String, file: String) = File(folder(account), file).takeIf(File::exists)?.readBytes()
    override fun save(account: String, file: String, sealed: ByteArray) {
        // 쓰다 끊겨도 반쪽 파일이 남지 않게 다 쓴 뒤 이름을 바꾼다.
        val target = File(folder(account).apply { mkdirs() }, file)
        val temp = File(target.path + ".tmp").apply { writeBytes(sealed) }
        if (!temp.renameTo(target)) temp.delete()
    }
    override fun keep(account: String, files: Set<String>) { folder(account).listFiles()?.forEach { if (it.name !in files) it.delete() } }

    private class OneVisit : CookieJar {
        private var kept = emptyList<Cookie>()
        @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) { kept = kept.filterNot { old -> cookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path } } + cookies }
        @Synchronized override fun loadForRequest(url: HttpUrl) = kept.filter { it.matches(url) }
    }

    /** 성공한 답을 [max]바이트까지만 읽는다. 넘거나 실패하면 null. 그만두면 요청도 끊는다. */
    private suspend fun OkHttpClient.read(request: Request, max: Int): ByteArray? = coroutineScope {
        val call = newCall(request)
        val canceller = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { call.cancel() } }
        try {
            runInterruptible(Dispatchers.IO) { runCatching { call.execute().use { response ->
                val source = response.body.source()
                if (!response.isSuccessful || source.request(max + 1L)) null else source.readByteArray()
            } }.getOrNull() }.also { ensureActive() }
        } finally { canceller.cancel() }
    }
}
