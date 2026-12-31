@file:JsModule("@noble/curves/ed25519.js")
package com.dccleaner.app.dm

import org.khronos.webgl.Uint8Array

internal external interface MontgomeryCurve : JsAny {
    fun getPublicKey(privateKey: Uint8Array): Uint8Array
    fun getSharedSecret(privateKey: Uint8Array, publicKey: Uint8Array): Uint8Array
}
internal external val x25519: MontgomeryCurve
