plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// 안드로이드·PC 앱과 아이폰 유저스크립트(웹용 코틀린)가 같이 쓰는 순수 로직. 화면·통신·파일은 넣지 않는다.
kotlin {
    jvmToolchain(21)
    jvm()
    js {
        // 테스트는 Node로만 돌린다(브라우저 테스트는 Chrome이 필요).
        browser { testTask { enabled = false } }
        // 무작위 계정 분포 시험이 Node에서 2초(기본)를 넘는다.
        nodejs { testTask { useMocha { timeout = "60s" } } }
    }
    // 아이폰 사파리에서 앱 화면(웹용 Compose)이 같은 로직을 쓴다.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser { testTask { enabled = false } }
        nodejs { testTask { useMocha { timeout = "60s" } } }
    }
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.datetime)
            implementation(libs.kotlin.serialization.json)
        }
        // 웹 두 갈래(자바스크립트·Wasm)가 같이 쓰는 구현.
        val webMain by creating { dependsOn(commonMain.get()) }
        jsMain.get().dependsOn(webMain)
        wasmJsMain.get().dependsOn(webMain)
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
