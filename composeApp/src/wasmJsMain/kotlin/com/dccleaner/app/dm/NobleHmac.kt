@file:JsModule("@noble/hashes/hmac.js")
package com.dccleaner.app.dm

import org.khronos.webgl.Uint8Array

@JsName("hmac") internal external fun nobleHmac(hash: JsAny, key: Uint8Array, data: Uint8Array): Uint8Array
