package com.dccleaner.app.dm

import com.google.crypto.tink.subtle.X25519
import org.junit.Assert.assertEquals
import org.junit.Test

/** 안드로이드(Tink)와 PC(자바)가 같은 X25519를 계산해야 서로 대화가 된다. PC 쪽은 DmEngineTest가 같은 RFC 7748 값으로 본다. */
class AndroidDmCurveTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    @Test fun matchesRfc7748() = assertEquals("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552",
        X25519.computeSharedSecret(hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"),
            hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")).joinToString("") { "%02x".format(it) })
}
