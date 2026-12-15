// re2j 모듈(google/re2j 1.8 + dccleaner 고침)을 코틀린 공용 코드로 옮긴 판. 아이폰 유저스크립트(Wasm)가 앱과 같은 정규식 판정을 하려고 쓴다.
// 앱(안드로이드·PC)은 그대로 자바 re2j를 쓴다. jvmTest가 두 엔진의 결과를 대조한다.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser { testTask { enabled = false } }
        nodejs { testTask { useMocha { timeout = "120s" } } }
    }
    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            implementation(project(":re2j"))
        }
    }
}
