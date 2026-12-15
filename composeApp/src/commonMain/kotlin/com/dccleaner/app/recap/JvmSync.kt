package com.dccleaner.app.recap

/** 앱(JVM)에서만 [kotlin.jvm.Synchronized]. 사파리(Wasm)는 한 줄로 돌아 잠글 것이 없다. */
@OptIn(ExperimentalMultiplatform::class)
@OptionalExpectation
@Target(AnnotationTarget.FUNCTION)
internal expect annotation class JvmSync()
