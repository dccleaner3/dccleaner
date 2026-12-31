@file:JsModule("@noble/hashes/sha2.js")
package com.dccleaner.app.dm

import org.khronos.webgl.Uint8Array

@JsName("sha256") internal external fun nobleSha256(data: Uint8Array): Uint8Array
@JsName("sha256") internal external val nobleSha256Hash: JsAny
