package com.dccleaner.app.dm

import org.khronos.webgl.Uint8Array
import org.khronos.webgl.get
import org.khronos.webgl.set

// 아이폰의 디엠 암호. 브라우저 WebCrypto는 기다려야 하는 함수뿐이라, 바로 답하는 자바스크립트 라이브러리 noble을 쓴다(첫 판들이 외부 감사를 받음, 지금 판은 그 뒤 판).

private fun ByteArray.js() = Uint8Array(size).also { a -> forEachIndexed { i, b -> a[i] = b } }
private fun Uint8Array.bytes() = ByteArray(length) { this[it] }

@JsFun("(n) => crypto.getRandomValues(new Uint8Array(n))") private external fun jsRandom(size: Int): Uint8Array

actual fun randomBytes(size: Int): ByteArray = jsRandom(size).bytes()
internal actual fun sha256(bytes: ByteArray): ByteArray = nobleSha256(bytes.js()).bytes()
internal actual fun hmac(key: ByteArray, data: ByteArray): ByteArray = nobleHmac(nobleSha256Hash, key.js(), data.js()).bytes()
internal actual fun gcmSeal(key: ByteArray, nonce: ByteArray, header: ByteArray, plain: ByteArray): ByteArray = nobleGcm(key.js(), nonce.js(), header.js()).encrypt(plain.js()).bytes()
internal actual fun gcmOpen(key: ByteArray, nonce: ByteArray, header: ByteArray, sealed: ByteArray): ByteArray = nobleGcm(key.js(), nonce.js(), header.js()).decrypt(sealed.js()).bytes()

internal object WebDmCurve : DmCurve {
    override fun newPrivate(): ByteArray = randomBytes(32)
    override fun publicOf(privateKey: ByteArray): ByteArray = x25519.getPublicKey(privateKey.js()).bytes()
    override fun shared(privateKey: ByteArray, peerPublic: ByteArray): ByteArray = x25519.getSharedSecret(privateKey.js(), peerPublic.js()).bytes()
}
