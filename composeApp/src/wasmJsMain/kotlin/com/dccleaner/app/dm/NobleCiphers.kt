@file:JsModule("@noble/ciphers/aes.js")
package com.dccleaner.app.dm

import org.khronos.webgl.Uint8Array

internal external interface NobleCipher : JsAny {
    fun encrypt(plain: Uint8Array): Uint8Array
    fun decrypt(sealed: Uint8Array): Uint8Array
}
@JsName("gcm") internal external fun nobleGcm(key: Uint8Array, nonce: Uint8Array, header: Uint8Array): NobleCipher
