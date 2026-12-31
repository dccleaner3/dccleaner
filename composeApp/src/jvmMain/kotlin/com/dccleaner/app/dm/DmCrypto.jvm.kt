package com.dccleaner.app.dm

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

actual fun randomBytes(size: Int) = ByteArray(size).also { SecureRandom().nextBytes(it) }
internal actual fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
internal actual fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }
internal actual fun gcmSeal(key: ByteArray, nonce: ByteArray, header: ByteArray, plain: ByteArray) = gcm(Cipher.ENCRYPT_MODE, key, nonce, header, plain)
internal actual fun gcmOpen(key: ByteArray, nonce: ByteArray, header: ByteArray, sealed: ByteArray) = gcm(Cipher.DECRYPT_MODE, key, nonce, header, sealed)

private fun gcm(mode: Int, key: ByteArray, nonce: ByteArray, header: ByteArray, data: ByteArray): ByteArray =
    Cipher.getInstance("AES/GCM/NoPadding").run {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        updateAAD(header)
        doFinal(data)
    }
