package com.dccleaner.app.dm

import kotlin.io.encoding.Base64

/** X25519 계산(키는 32바이트 그대로). PC는 자바, 안드로이드는 구형 기기에 없어서 Tink, 아이폰은 noble을 쓴다. */
interface DmCurve {
    fun newPrivate(): ByteArray
    fun publicOf(privateKey: ByteArray): ByteArray
    fun shared(privateKey: ByteArray, peerPublic: ByteArray): ByteArray
}

private val URL_BASE64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
fun ByteArray.b64(): String = URL_BASE64.encode(this)
fun String.unb64(): ByteArray? = runCatching { URL_BASE64.decode(this) }.getOrNull()

/** 두 사람의 키로 만든 대화 하나의 암호. 방향마다 키가 다르고, 두 사람의 식별코드·공개 키가 키에 섞인다. */
internal class DmSession(curve: DmCurve, private val me: String, private val peer: String, keys: DmKeys) {
    val id: ByteArray
    private val sendKey: ByteArray
    private val receiveKey: ByteArray

    init {
        val mine = keys.myPublic.unb64()!!
        val theirs = keys.peerPublic!!.unb64()!!
        val secret = curve.shared(keys.myPrivate.unb64()!!, theirs)
        require(secret.any { it != 0.toByte() }) { "bad key" }
        val pair = pairBytes(me, mine, peer, theirs)
        id = sha256("DCDM1 session".encodeToByteArray() + pair).copyOf(SESSION_BYTES)
        sendKey = hkdf(secret, pair, me)
        receiveKey = hkdf(secret, pair, peer)
    }

    /** 메시지를 방명록 글에 들어가는 크기로 나눠 암호화한다. */
    fun seal(messageId: ByteArray, body: DmBody): List<String> {
        val chunks = body.bytes().toList().chunked(CHUNK_BYTES).map { it.toByteArray() }
        return chunks.mapIndexed { index, chunk ->
            val header = id + messageId + byteArrayOf(index.toByte(), chunks.size.toByte())
            val nonce = randomBytes(NONCE_BYTES)
            (header + nonce + gcmSeal(sendKey, nonce, header, chunk)).dense()
        }
    }

    /** 이 대화의 글이 아니거나 바뀐 글이면 null. */
    fun open(sealed: DmSealed): ByteArray? = runCatching {
        if (!sealed.session.contentEquals(id)) null else gcmOpen(receiveKey, sealed.nonce, sealed.header, sealed.body)
    }.getOrNull()
}

/**
 * 잠그기 전 원문: 종류 1바이트 + 내가 읽은 상대의 마지막 글 번호 8바이트(없으면 0) + 내용.
 * [ack] 덕분에 답장이 오면 상대 방명록을 보지 않고도 내 글을 읽은 줄 안다.
 */
internal class DmBody(val kind: Char, val ack: String?, val content: ByteArray) {
    fun bytes() = byteArrayOf(kind.code.toByte()) + (ack?.unb64()?.takeIf { it.size == MESSAGE_ID_BYTES } ?: ByteArray(MESSAGE_ID_BYTES)) + content

    companion object {
        const val TEXT = 'T'
        const val DCCON = 'C'
        /** 내용은 지울 글 번호. */
        const val DELETE = 'D'
        /** 답하는 글 번호 + 종류([TEXT]·[DCCON]·[LINK]·[PHOTO]) + 내용. */
        const val REPLY = 'R'
        /** 고칠 글 번호 + 새 글. */
        const val EDIT = 'E'
        /** 글 번호 + 이모지(비었으면 뺀 것). */
        const val REACT = 'A'
        /** 빈 글 번호 + "초:차례". 대화의 자동 삭제 시간을 바꿨다. */
        const val TIMER = 'S'
        /** 자동 삭제 초(4바이트) + 종류([TEXT]·[DCCON]·[LINK]·[PHOTO]·[REPLY]) + 내용. */
        const val TIMED = 'X'
        /** 제목 길이(1바이트) + 첫 링크의 제목 + 글. */
        const val LINK = 'L'
        /** [DmPhoto.bytes]. 그림은 디시에 잠긴 채 올라가 있다. */
        const val PHOTO = 'P'

        fun of(bytes: ByteArray): DmBody? = if (bytes.size <= MESSAGE_ID_BYTES) null else DmBody(bytes[0].toInt().toChar(),
            bytes.copyOfRange(1, 1 + MESSAGE_ID_BYTES).takeIf { id -> id.any { it != 0.toByte() } }?.b64(), bytes.copyOfRange(1 + MESSAGE_ID_BYTES, bytes.size))
    }
}

/** 방명록 글에서 읽은 암호문 조각. */
internal class DmSealed(val session: ByteArray, val messageId: String, val index: Int, val total: Int, val header: ByteArray, val nonce: ByteArray, val body: ByteArray)

internal const val DM_TITLE = "[디시클리너 디엠]"
private const val KEY_LINE = "대화를 신청했어요. 디시클리너 앱에서 디엠을 켜면 볼 수 있어요."
private const val SESSION_BYTES = 8
internal const val MESSAGE_ID_BYTES = 8
private const val NONCE_BYTES = 12
private const val HEADER_BYTES = SESSION_BYTES + MESSAGE_ID_BYTES + 2
/** 방명록 1,000자(2026-12-24 실제로 잰 한도)에서 표시를 빼고 [dense]로 들어가는 원문. */
internal const val CHUNK_BYTES = 1650
private const val MAX_PARTS = 8
private val WIRE = Regex("DCDM1(?:K\\.([A-Za-z0-9_-]+)|M\\.([\\u4E00-\\u8DFF]+))")

/**
 * 바이트를 한자 한 글자에 14비트씩 담는다. 방명록 한도는 글자 수라 Base64보다 2.3배 들어가, 긴 메시지가 글 5개 대신 2개로 간다
 * (같은 방명록에 짧은 시간에 6개째 쓰면 디시가 도배로 막는다, 2026-12-24 잼). 첫 글자는 길이.
 */
internal fun ByteArray.dense(): String = buildString {
    append(DENSE_FIRST + size)
    var bits = 0; var count = 0
    for (byte in this@dense) {
        bits = (bits shl 8) or (byte.toInt() and 0xff); count += 8
        if (count >= 14) { count -= 14; append(DENSE_FIRST + ((bits ushr count) and 0x3fff)); bits = bits and ((1 shl count) - 1) }
    }
    if (count > 0) append(DENSE_FIRST + ((bits shl (14 - count)) and 0x3fff))
}

internal fun String.undense(): ByteArray? {
    val size = (firstOrNull() ?: return null) - DENSE_FIRST
    if (length != 1 + (size * 8 + 13) / 14) return null
    val out = ByteArray(size)
    var bits = 0; var count = 0; var at = 0
    for (char in drop(1)) {
        bits = (bits shl 14) or (char - DENSE_FIRST); count += 14
        while (count >= 8 && at < size) { count -= 8; out[at++] = (bits ushr count).toByte() }
        bits = bits and ((1 shl count) - 1)
    }
    return out
}
private const val DENSE_FIRST = '\u4E00'

internal sealed interface DmWire {
    /** 보낸 사람의 공개 키. [echo]는 보낸 사람이 아는 내 공개 키의 앞부분(모르면 0). */
    class Key(val publicKey: ByteArray, val echo: ByteArray) : DmWire
    class Message(val sealed: DmSealed) : DmWire
}

internal fun keyMemo(publicKey: ByteArray, knownPeerKey: ByteArray?): String =
    "$DM_TITLE\n$KEY_LINE\nDCDM1K.${(publicKey + keyEcho(knownPeerKey)).b64()}"

/** 암호문 여러 개를 방명록 글 하나에 묶는다. 이미 대화 중인 사람만 받으므로 제목·안내는 붙이지 않는다(사용자 2026-12-26). */
internal fun messageMemo(parts: List<String>): String = parts.joinToString("\n") { "DCDM1M.$it" }
/** 방명록 한도 1,000자 안에 들어가는 앞쪽 몇 개(적어도 하나). */
internal fun fitInOneMemo(parts: List<String>): Int =
    parts.runningFold(0) { size, part -> size + MESSAGE_LINE + part.length }.drop(1).count { it <= MEMO_CHARS }.coerceAtLeast(1)
private const val MESSAGE_LINE = 8
private const val MEMO_CHARS = 1000

internal fun keyEcho(key: ByteArray?): ByteArray = key?.let { sha256(it).copyOf(8) } ?: ByteArray(8)

/** 글 하나에 든 것 모두. 디엠이 아니면 빈 목록. 키는 글마다 하나만 쓰므로 더 있으면(장난) 첫 것만 본다. */
internal fun parseDmMemo(memo: String): List<DmWire> {
    val all = WIRE.findAll(memo).mapNotNull(::parseWire).toList()
    val key = all.firstOrNull { it is DmWire.Key }
    return all.filter { it !is DmWire.Key || it === key }
}
internal fun messageIds(memo: String): List<String> = parseDmMemo(memo).filterIsInstance<DmWire.Message>().map { it.sealed.messageId }

private fun parseWire(match: MatchResult): DmWire? {
    val key = match.groupValues[1]
    if (key.isNotEmpty()) return key.unb64()?.takeIf { it.size == 40 }?.let { DmWire.Key(it.copyOf(32), it.copyOfRange(32, 40)) }
    val bytes = match.groupValues[2].undense() ?: return null
    if (bytes.size <= HEADER_BYTES + NONCE_BYTES + 16) return null
    val header = bytes.copyOf(HEADER_BYTES)
    val index = header[HEADER_BYTES - 2].toInt()
    val total = header[HEADER_BYTES - 1].toInt()
    if (total !in 1..MAX_PARTS || index !in 0 until total) return null
    return DmWire.Message(DmSealed(header.copyOf(SESSION_BYTES), header.copyOfRange(SESSION_BYTES, SESSION_BYTES + MESSAGE_ID_BYTES).b64(), index, total,
        header, bytes.copyOfRange(HEADER_BYTES, HEADER_BYTES + NONCE_BYTES), bytes.copyOfRange(HEADER_BYTES + NONCE_BYTES, bytes.size)))
}

/**
 * 둘이 맞춰 볼 숫자(5자리씩 12묶음). 두 사람 화면에 똑같이 나오고, 누가 키를 바꿔치기하면 달라진다.
 * 사람마다 30자리씩 따로 만든다. 둘을 섞어 하나로 만들면 가운데서 양쪽 키를 같이 고르며 맞추기가 훨씬 쉬워진다.
 */
internal fun safetyNumber(me: String, mine: ByteArray, peer: String, theirs: ByteArray): String =
    listOf(me to mine, peer to theirs).sortedBy { it.first }.joinToString(" ") { (id, key) ->
        val hash = sha256("DCDM1 safety".encodeToByteArray() + key + id.encodeToByteArray())
        (0 until 6).joinToString(" ") { i ->
            (hash.copyOfRange(i * 5, i * 5 + 5).fold(0L) { n, b -> (n shl 8) or (b.toLong() and 0xff) } % 100_000).toString().padStart(5, '0')
        }
    }

/** 두 사람을 식별코드 순서로 세워 양쪽이 같은 바이트를 얻는다. 길이를 앞에 붙여 경계가 섞이지 않게 한다. */
private fun pairBytes(a: String, aKey: ByteArray, b: String, bKey: ByteArray): ByteArray =
    listOf(a to aKey, b to bKey).sortedBy { it.first }.fold(ByteArray(0)) { all, (id, key) ->
        val name = id.encodeToByteArray()
        all + name.size.bytes() + name + key
    }

/** 4바이트(큰 자리 먼저). */
internal fun Int.bytes() = ByteArray(4) { (this ushr (24 - it * 8)).toByte() }
internal fun ByteArray.int() = take(4).fold(0) { n, b -> (n shl 8) or (b.toInt() and 0xff) }

// 암호 계산은 플랫폼 것을 쓴다(앱은 자바, 아이폰은 noble). 같은 입력이면 같은 바이트가 나와야 서로 읽는다(DmCryptoVectorsTest).
expect fun randomBytes(size: Int): ByteArray
internal expect fun sha256(bytes: ByteArray): ByteArray
internal expect fun hmac(key: ByteArray, data: ByteArray): ByteArray
/** AES-256-GCM. 뒤에 16바이트 확인표가 붙는다. */
internal expect fun gcmSeal(key: ByteArray, nonce: ByteArray, header: ByteArray, plain: ByteArray): ByteArray
/** 바뀐 글이거나 키가 다르면 던진다. */
internal expect fun gcmOpen(key: ByteArray, nonce: ByteArray, header: ByteArray, sealed: ByteArray): ByteArray

/** RFC 5869 HKDF-SHA256, 32바이트 한 블록. */
internal fun hkdf32(secret: ByteArray, salt: ByteArray, info: ByteArray): ByteArray = hmac(hmac(salt, secret), info + 1.toByte())
private fun hkdf(secret: ByteArray, pair: ByteArray, from: String) =
    hkdf32(secret, sha256("DCDM1".encodeToByteArray()), "DCDM1 message".encodeToByteArray() + pair + from.encodeToByteArray())
