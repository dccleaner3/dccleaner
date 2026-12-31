package com.dccleaner.app.dm

import java.security.KeyFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.KeyAgreement

/** 자바에 든 X25519. 32바이트 키 앞에 정해진 머리말을 붙여 넘긴다. */
@OptIn(ExperimentalStdlibApi::class)
object DesktopDmCurve : DmCurve {
    private val PRIVATE_HEAD = "302e020100300506032b656e04220420".hexToByteArray()
    private val PUBLIC_HEAD = "302a300506032b656e032100".hexToByteArray()
    private val BASE = ByteArray(32).also { it[0] = 9 }

    override fun newPrivate() = randomBytes(32)
    override fun publicOf(privateKey: ByteArray) = shared(privateKey, BASE)
    override fun shared(privateKey: ByteArray, peerPublic: ByteArray): ByteArray = KeyFactory.getInstance("X25519").let { keys ->
        KeyAgreement.getInstance("X25519").run {
            init(keys.generatePrivate(PKCS8EncodedKeySpec(PRIVATE_HEAD + privateKey)))
            doPhase(keys.generatePublic(X509EncodedKeySpec(PUBLIC_HEAD + peerPublic)), true)
            generateSecret()
        }
    }
}
