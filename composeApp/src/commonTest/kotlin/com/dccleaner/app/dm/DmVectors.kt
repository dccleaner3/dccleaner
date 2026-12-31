package com.dccleaner.app.dm

import kotlin.test.*

/** 앱과 아이폰이 서로 읽으려면 바이트까지 같아야 한다. 기준값은 셋째 구현(파이썬 cryptography)으로 만들었다. */
@OptIn(ExperimentalStdlibApi::class)
internal object DmVectors {
    private const val PUBLIC_A = "07a37cbc142093c8b755dc1b10e86cb426374ad16aa853ed0bdfc0b2b86d1c7c"
    private const val PUBLIC_B = "5714769d116bf76436ae74bc793d2c30ad1903c59ac5273805c7e2698b410c36"
    /** alice가 bob에게 보낸 "안녕 bob 👍". */
    private const val SEALED = "乆梩仢砉熡伂庀樘匄什渀勈脴孍煳滤蠻崏極抐斊烻薀蓲愾糙舔沥揖壻瑕岯桩滤上璹埊厫摞匦懃"

    fun check(curve: DmCurve) {
        val a = ByteArray(32) { (it + 1).toByte() }; val b = ByteArray(32) { (it + 101).toByte() }
        assertEquals(PUBLIC_A, curve.publicOf(a).toHexString()); assertEquals(PUBLIC_B, curve.publicOf(b).toHexString())
        val shared = "c9ea6a3f79a000b60b076d4afc990b272f3f0b5aaa3f0b8713c209273e363863"
        assertEquals(shared, curve.shared(a, curve.publicOf(b)).toHexString()); assertEquals(shared, curve.shared(b, curve.publicOf(a)).toHexString())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256("abc".encodeToByteArray()).toHexString())
        assertEquals("5031fe3d989c6d1537a013fa6e739da23463fdaec3b70137d828e36ace221bd0", hmac("key".encodeToByteArray(), "data".encodeToByteArray()).toHexString())
        val nonce = ByteArray(12) { (it + 50).toByte() }; val head = "head".encodeToByteArray()
        val sealed = gcmSeal(a, nonce, head, "plain text".encodeToByteArray())
        assertEquals("09afcfbb2926af1fc575ae04949cefabc9d09a3a663b4342a481", sealed.toHexString())
        assertEquals("plain text", gcmOpen(a, nonce, head, sealed).decodeToString())
        assertFails { gcmOpen(a, nonce, "hEad".encodeToByteArray(), sealed) }
        assertFails { gcmOpen(b, nonce, head, sealed) }

        val alice = DmSession(curve, "alice", "bob", DmKeys(a.b64(), curve.publicOf(a).b64(), curve.publicOf(b).b64()))
        val bob = DmSession(curve, "bob", "alice", DmKeys(b.b64(), curve.publicOf(b).b64(), curve.publicOf(a).b64()))
        fun read(memo: String) = DmBody.of(bob.open((parseDmMemo(memo).single() as DmWire.Message).sealed)!!)!!
        assertEquals("안녕 bob 👍", read(messageMemo(listOf(SEALED))).content.decodeToString())
        val own = alice.seal(randomBytes(MESSAGE_ID_BYTES), DmBody(DmBody.TEXT, null, "답".encodeToByteArray())).single()
        assertEquals("답", read(messageMemo(listOf(own))).content.decodeToString())
        // 상대가 이상한 키(모두 0)를 올려도 이어지지 않는다.
        assertFails { DmSession(curve, "alice", "bob", DmKeys(a.b64(), curve.publicOf(a).b64(), ByteArray(32).b64())) }
    }
}
