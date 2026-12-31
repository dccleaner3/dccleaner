package com.dccleaner.app.dm

import com.dccleaner.app.ranking.GalleryRankingCrawler
import kotlin.math.sqrt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 디시에 올린 잠긴 사진. 사진마다 새 열쇠([key], Base64)로 잠가 디시는 못 보고, 열쇠는 잠긴 메시지로만 간다.
 * [no]는 그림 주소의 값이다. 주소를 통째로 받지 않아, 상대가 다른 사이트로 보내 접속 기록을 얻지 못한다.
 */
data class DmPhoto(val key: String, val no: String, val width: Int, val height: Int) {
    override fun toString() = "DmPhoto(***)"
    val url get() = "https://dcimg2.dcinside.co.kr/viewimage.php?id=&no=$no"
    /** 기기에 두는 파일 이름. 같은 그림을 다른 열쇠로 또 보내면 다른 사진이라, 누르기 전에 보이지 않게 열쇠까지 넣는다. */
    val file get() = sha256((key + no).encodeToByteArray()).copyOf(12).toHexString()

    internal fun bytes() = key.unb64()!! + byteArrayOf((width shr 8).toByte(), width.toByte(), (height shr 8).toByte(), height.toByte()) + no.encodeToByteArray()

    companion object {
        internal val NO = Regex("[0-9a-f]{40,600}")
        internal fun of(bytes: ByteArray): DmPhoto? {
            if (bytes.size <= KEY_BYTES + 4) return null
            fun two(at: Int) = (bytes[at].toInt() and 0xff shl 8) or (bytes[at + 1].toInt() and 0xff)
            val no = bytes.copyOfRange(KEY_BYTES + 4, bytes.size).decodeToString()
            return DmPhoto(bytes.copyOf(KEY_BYTES).b64(), no, two(KEY_BYTES), two(KEY_BYTES + 2)).takeIf { NO.matches(no) && fits(it.width, it.height) }
        }
    }
}

/** 받을 파일의 한도. 보내는 쪽은 [PHOTO_BYTES] 안으로 줄인다. */
internal const val MAX_PHOTO_FILE = 2 * 1024 * 1024
private const val PHOTO_BYTES = 300 * 1024
private const val KEY_BYTES = 32
private const val MAX_EDGE = 4096
private const val MAX_AREA = 4_200_000
private val PHOTO_LABEL = "DCDM1 photo".encodeToByteArray()

/** 작은 파일이 큰 그림으로 풀려 앱이 멈추지 않게 한다. */
private fun fits(width: Int, height: Int) = width in 1..MAX_EDGE && height in 1..MAX_EDGE && width * height <= MAX_AREA

/** 새 열쇠로 잠근다: 열쇠(Base64)와 잠긴 것. */
internal fun sealPhoto(jpeg: ByteArray): Pair<String, ByteArray> {
    val key = randomBytes(KEY_BYTES); val nonce = randomBytes(12)
    return key.b64() to nonce + gcmSeal(key, nonce, PHOTO_LABEL, jpeg)
}

/** 잠긴 것을 푼다. 바뀌었거나 우리가 보내는 모양(JPEG, 알맞은 크기)이 아니면 null. */
internal fun openPhoto(photo: DmPhoto, sealed: ByteArray): ByteArray? = runCatching {
    gcmOpen(photo.key.unb64()!!, sealed.copyOf(12), PHOTO_LABEL, sealed.copyOfRange(12, sealed.size)).takeIf { jpeg -> jpegSize(jpeg)?.let { (w, h) -> fits(w, h) } == true }
}.getOrNull()

private val ICC = "ICC_PROFILE\u0000".encodeToByteArray()

/** JPEG의 가로·세로. 그림을 풀지 않고 앞부분만 읽는다. 푸는 쪽이 다르게 읽을 수 있는 모양과, 우리 앱이 만들지 않는 여러 번 나눠 그리는 JPEG는 null. */
internal fun jpegSize(jpeg: ByteArray): Pair<Int, Int>? = runCatching {
    fun one(at: Int) = jpeg[at].toInt() and 0xff
    fun two(at: Int) = (one(at) shl 8) or one(at + 1)
    if (two(0) != 0xffd8) return null
    var at = 2; var frame = 0
    while (one(at) == 0xff) {
        val kind = one(at + 1)
        // 크기 뒤에도 조각이 올 수 있어 그림이 시작되는 곳까지 본다. 색을 나눠 여러 번 그리는 것은 그 뒤에 또 올 수 있어 받지 않는다.
        if (kind == 0xda) return if (frame > 0 && one(at + 4) == one(frame + 9)) two(frame + 7) to two(frame + 5) else null
        if (kind == 0xc0) { if (frame > 0) return null; frame = at }
        // 표·주석·정보 조각만 건너뛴다. 길이가 없는 표시를 섞으면 여기서 본 크기와 실제 크기를 다르게 만들 수 있다.
        // 정보 조각은 색 정보(ICC)만 받는다. 안드로이드는 다른 조각이 가리키는 두 번째 그림(HDR)까지 크기를 안 보고 푼다.
        val color = kind == 0xe2 && jpeg.copyOfRange(at + 4, at + 4 + ICC.size).contentEquals(ICC)
        if (kind != 0xc0 && kind != 0xc4 && kind !in 0xdb..0xdd && kind != 0xe0 && !color && kind != 0xfe) return null
        at += 2 + two(at + 2)
    }
    null
}.getOrNull()

/** 300KB 안으로 줄인다. 긴 캡처도 읽히게 긴 변이 아니라 넓이로 맞춘다. [encode]는 그 크기로 새로 그린 JPEG(원본의 위치·기기 정보는 따라오지 않는다). */
internal fun shrinkPhoto(width: Int, height: Int, encode: (width: Int, height: Int, quality: Int) -> ByteArray): ByteArray? {
    for ((area, quality) in listOf(1_920_000 to 85, 1_920_000 to 70, 1_200_000 to 70, 1_200_000 to 55, 600_000 to 55, 300_000 to 50)) {
        val scale = minOf(1.0, sqrt(area.toDouble() / width / height), MAX_EDGE.toDouble() / maxOf(width, height))
        encode((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), quality).takeIf { it.size <= PHOTO_BYTES }?.let { return it }
    }
    return null
}

// 디시는 그림만 받으므로 잠긴 것을 PNG의 점으로 담는다. 압축하지 않은 PNG라 디시가 손대지 않고 그대로 돌려준다(2026-12-27 확인).
private const val PNG_WIDTH = 256
private const val PNG_ROW = 1 + PNG_WIDTH * 3
private const val MIN_ROWS = 96
private const val BLOCK = 65_535
private val PNG_START = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
/** 앞 표시 8 + 크기 조각 25 + 그림 조각 머리 8 + 압축 머리 2. */
private const val PNG_DATA_AT = 43

internal fun photoPng(sealed: ByteArray): ByteArray {
    val body = sealed.size.bytes() + sealed
    val rows = ((body.size + PNG_ROW - 2) / (PNG_ROW - 1)).coerceAtLeast(MIN_ROWS)
    val raw = ByteArray(rows * PNG_ROW)
    for (row in 0 until rows) { val from = row * (PNG_ROW - 1); if (from < body.size) body.copyInto(raw, row * PNG_ROW + 1, from, minOf(from + PNG_ROW - 1, body.size)) }
    val blocks = (raw.size + BLOCK - 1) / BLOCK
    val packed = ByteArray(2 + raw.size + blocks * 5 + 4)
    packed[0] = 0x78; packed[1] = 0x01
    var at = 2
    for (i in 0 until blocks) {
        val from = i * BLOCK; val size = minOf(BLOCK, raw.size - from)
        packed[at] = if (i == blocks - 1) 1 else 0
        packed[at + 1] = size.toByte(); packed[at + 2] = (size shr 8).toByte(); packed[at + 3] = size.inv().toByte(); packed[at + 4] = (size.inv() shr 8).toByte()
        raw.copyInto(packed, at + 5, from, from + size); at += 5 + size
    }
    var a = 1; var b = 0
    for (byte in raw) { a = (a + (byte.toInt() and 0xff)) % 65_521; b = (b + a) % 65_521 }
    ((b shl 16) or a).bytes().copyInto(packed, at)
    return PNG_START + pngPart("IHDR", PNG_WIDTH.bytes() + rows.bytes() + byteArrayOf(8, 2, 0, 0, 0)) + pngPart("IDAT", packed) + pngPart("IEND", ByteArray(0))
}

private fun pngPart(name: String, data: ByteArray): ByteArray {
    val named = name.encodeToByteArray() + data
    var crc = -1
    for (byte in named) { crc = crc xor (byte.toInt() and 0xff); repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xEDB88320.toInt() else crc ushr 1 } }
    return data.size.bytes() + named + crc.inv().bytes()
}

/** [photoPng]가 만든 것만 읽는다. */
internal fun photoFromPng(png: ByteArray): ByteArray? = runCatching {
    val rows = png.copyOfRange(20, 24).int()
    if (png.size > MAX_PHOTO_FILE || !png.copyOf(8).contentEquals(PNG_START) || png.copyOfRange(16, 20).int() != PNG_WIDTH || rows !in 1..MAX_PHOTO_FILE / PNG_ROW) return null
    val raw = ByteArray(rows * PNG_ROW)
    var at = PNG_DATA_AT; var filled = 0
    do {
        val last = png[at].toInt() == 1
        val size = (png[at + 1].toInt() and 0xff) or (png[at + 2].toInt() and 0xff shl 8)
        png.copyInto(raw, filled, at + 5, at + 5 + size); filled += size; at += 5 + size
    } while (!last)
    val body = ByteArray(rows * (PNG_ROW - 1))
    for (row in 0 until rows) raw.copyInto(body, row * (PNG_ROW - 1), row * PNG_ROW + 1, (row + 1) * PNG_ROW)
    body.copyOfRange(4, 4 + body.int())
}.getOrNull()

/** 사진을 올리고 받고 기기에 두는 플랫폼 일. 로그인 쿠키 없이 요청한다(아이폰은 뺄 수 없어 붙는다). */
interface DmPhotoHost {
    /** 앱이 받는 원격 설정 파일(pricing.json)의 글. 못 받으면 null. */
    suspend fun settings(): String? = null
    /** 디시 글쓰기의 사진 올리기에 올리고 답을 그대로 준다. 글은 쓰지 않는다. */
    suspend fun upload(gallery: String, png: ByteArray): String? = null
    suspend fun download(url: String): ByteArray?
    // 잠긴 채로 둔다. 열쇠는 대화 기록에만 있다.
    fun load(account: String, file: String): ByteArray?
    fun save(account: String, file: String, sealed: ByteArray)
    /** [files]에 없는 것을 지운다. */
    fun keep(account: String, files: Set<String>)
}

/** 사진을 올릴 미니 갤러리. */
private const val PHOTO_GALLERY = "byung1234"
/** 원격 설정의 `dmPhotoGallery`: 없으면 기본 갤러리, 다른 미니 갤러리로 바꿀 수 있고, 비우면 보내기를 끈 것(null). 읽을 수 없는 설정이면 껐는지 모르니 null. */
internal fun photoGallery(settings: String): String? {
    val all = runCatching { Json.parseToJsonElement(settings).jsonObject }.getOrNull() ?: return null
    val set = all["dmPhotoGallery"] ?: return PHOTO_GALLERY
    return runCatching { set.jsonPrimitive.contentOrNull }.getOrNull()?.takeIf { it.matches(Regex("[a-z0-9_]{2,40}")) }
}

internal fun photoWritePage(gallery: String) = "https://gall.dcinside.com/mini/board/write/?id=$gallery"
internal const val PHOTO_AGENT = GalleryRankingCrawler.USER_AGENT
/** 글쓰기 페이지에서 사진 올리기에 필요한 값. 페이지가 막혔거나 모양이 바뀌었으면 null. */
internal fun photoForm(page: String, gallery: String): Map<String, String>? {
    fun value(name: String) = Regex("<input[^>]*name=\"$name\"[^>]*value=\"([^\"]+)\"").find(page)?.groupValues?.get(1)
    return mapOf("r_key" to (value("r_key") ?: return null), "gall_id" to gallery, "gall_no" to (value("gallery_no") ?: return null), "post_no" to "", "upload_ing" to "N", "_GALLTYPE_" to (value("_GALLTYPE_") ?: return null))
}

private val PHOTO_URL = Regex("https?://dcimg\\d*\\.dcinside\\.(?:co\\.kr|com)/viewimage\\.php\\?(?:id=[0-9a-z]*&)?no=([0-9a-f]+)")
/** 올리기 답에서 원본 그림의 번호. */
internal fun photoNo(answer: String): String? = runCatching {
    Json.parseToJsonElement(answer).jsonObject["files"]!!.jsonArray.first().jsonObject["url"]!!.jsonPrimitive.contentOrNull?.let(PHOTO_URL::matchEntire)?.groupValues?.get(1)?.takeIf(DmPhoto.NO::matches)
}.getOrNull()
