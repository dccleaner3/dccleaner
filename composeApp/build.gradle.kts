plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

// 설치 이름(설치 폴더·실행 파일·.app 폴더·업데이트가 찾는 이름). 바꾸면 업데이트 때 앱이 두 개 생길 수 있어 그대로 둔다.
val desktopPackageName = "DCCleaner Mobile"
// 사람에게 보이는 이름(맥 실행 중 Dock·메뉴 막대). 윈도우 바로가기·앱 목록 이름은 CI가 MSI를 고쳐 넣는다(.github/scripts/msi-launch-checkbox.ps1).
val desktopDisplayName = "디시클리너"
val desktopPackageVersion = providers.gradleProperty("dccleaner.version").get()
val generatedDesktopBuildConfigDir = layout.buildDirectory.dir("generated/source/desktopBuildConfig/kotlin")
val desktopIconsDir = project.layout.projectDirectory.dir("src/desktopMain/resources/icons")
val windowsIconFile = desktopIconsDir.file("app.ico").asFile
val macIconFile = desktopIconsDir.file("app.icns").asFile

kotlin {
    jvmToolchain(21)

    android {
        namespace = "com.dccleaner.composeapp"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26
        withHostTest {}
    }

    jvm("desktop")

    // 아이폰 사파리(유저스크립트)에서 같은 화면을 그린다(Wasm). 사파리 27.2 흰 화면 우회는 맨 아래 unpackSkikoRuntimeForWasmJs.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            commonWebpackConfig { outputFileName = "dccleaner-web.js" }
            // 브라우저 DOM으로 갤로그를 푸는 시험은 진짜 브라우저(크롬 헤드리스)에서 돈다. CHROME_BIN이 없으면 건너뛴다.
            testTask {
                enabled = System.getenv("CHROME_BIN") != null
                useKarma { useChromeHeadless() }
            }
        }
        binaries.executable()
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.ui)
                implementation(libs.compose.material.icons.extended)
                implementation(libs.kotlinx.coroutines.core)
                api(project(":shared"))
                implementation(libs.kotlin.serialization.json)
            }
        }
        val jvmMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation(libs.okhttp)
                implementation(libs.okhttp.urlconnection)
                implementation(libs.jsoup)
                implementation(project(":re2j"))
                implementation(libs.twocaptcha)
                implementation(libs.gson)
            }
        }
        val androidMain by getting {
            dependsOn(jvmMain)
            dependencies {
                implementation(libs.androidx.activity.compose)
            }
        }
        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        // 정규식 삭제 조건: 앱 re2j를 코틀린으로 옮긴 판(앱과 같은 판정).
        val wasmJsMain by getting {
            dependencies {
                implementation(project(":re2kt"))
                // 아이폰 디엠의 암호(X25519·AES-GCM·SHA-256). 판을 올릴 때는 DmCryptoVectorsTest가 앱과 같은 바이트인지 본다.
                implementation(npm("@noble/curves", "2.5.2"))
                implementation(npm("@noble/ciphers", "2.5.0"))
                implementation(npm("@noble/hashes", "2.5.1"))
            }
        }
        // 웹 삭제 요청·엔진 시험이 기다림(10초 재시도·2Captcha 확인)을 가상 시간으로 돈다.
        val wasmJsTest by getting {
            dependencies {
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        // 앱 정규식 규칙과 웹 판(re2kt)이 같은 답을 내는지 대조한다(앱 실행 파일에는 안 들어간다).
        val desktopTest by getting {
            dependencies {
                implementation(project(":re2kt"))
            }
        }
        val desktopMain by getting {
            dependsOn(jvmMain)
            kotlin.srcDir(generatedDesktopBuildConfigDir)
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.jna)
                // Compose UI가 이미 쓰는 뒤로 가기 처리기(Esc). 열린 창·시트보다 늦게 받게 같은 처리기로 둔다. 버전은 Compose UI 1.13.0이 끌어오는 것.
                implementation("org.jetbrains.androidx.navigationevent:navigationevent-compose:1.1.0")
                // PC 충전 창의 오픈채팅 주소 QR. 의존성 없는 순수 자바 인코더.
                implementation("com.google.zxing:core:3.5.4")
            }
        }
    }
}

val generateDesktopBuildConfig by tasks.registering {
    inputs.property("versionName", desktopPackageVersion)
    outputs.dir(generatedDesktopBuildConfigDir)

    doLast {
        val outputFile = generatedDesktopBuildConfigDir.get()
            .file("com/dccleaner/app/desktop/DesktopBuildConfig.kt")
            .asFile
        outputFile.parentFile.mkdirs()
        outputFile.writeText(
            """
            package com.dccleaner.app.desktop

            internal object DesktopBuildConfig {
                const val VERSION_NAME = "$desktopPackageVersion"
            }
            """.trimIndent()
        )
    }
}

// 시험이 개발자 컴퓨터의 진짜 앱 설정(Preferences)·데이터 폴더를 읽거나 고치지 않게 한다.
tasks.named<Test>("desktopTest") {
    val home = layout.buildDirectory.dir("desktop-test-home").get().asFile
    doFirst { home.mkdirs() }
    systemProperty("user.home", home.path)
    environment("APPDATA", home.path)
    systemProperty("java.util.prefs.PreferencesFactory", "com.dccleaner.app.desktop.MemoryPreferencesFactory")
}

tasks.named("compileKotlinDesktop") {
    dependsOn(generateDesktopBuildConfig)
}

compose.desktop {
    application {
        mainClass = "com.dccleaner.app.desktop.DesktopMainKt"

        buildTypes.release.proguard {
            configurationFiles.from(project.file("desktop-proguard.pro"))
            optimize.set(false)
        }

        nativeDistributions {
            modules("jdk.unsupported")
            targetFormats(
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Dmg,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Pkg,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi
            )
            packageName = desktopPackageName
            packageVersion = desktopPackageVersion
            description = "DCCleaner Mobile desktop application"
            copyright = "AGPL-3.0"

            windows {
                menuGroup = desktopPackageName
                shortcut = true
                dirChooser = true
                perUserInstall = true
                if (windowsIconFile.exists()) {
                    iconFile.set(windowsIconFile)
                }
            }

            macOS {
                bundleID = "com.dccleaner.app"
                // 실행 중 Dock·메뉴 막대 이름. Finder의 .app 이름은 업데이트가 덮어쓰는 이름이라 그대로 둔다.
                dockName = desktopDisplayName
                // 디엠 초대 링크(dccleaner://dm/식별코드)를 누르면 앱이 열린다.
                infoPlist {
                    extraKeysRawXml = """
                        <key>CFBundleURLTypes</key>
                        <array><dict>
                            <key>CFBundleURLName</key><string>com.dccleaner.app.dm</string>
                            <key>CFBundleURLSchemes</key><array><string>dccleaner</string></array>
                        </dict></array>
                    """
                }
                if (macIconFile.exists()) {
                    iconFile.set(macIconFile)
                }
            }
        }
    }
}

tasks.register("verifyDesktopRuntimeRestore", Exec::class) {
    dependsOn("createReleaseDistributable")
    doFirst {
        val appDirectory = layout.buildDirectory.dir("compose/binaries/main-release/app").get().asFile
        val osName = System.getProperty("os.name").lowercase()
        val launcher = when {
            osName.contains("mac") ->
                appDirectory.resolve("$desktopPackageName.app/Contents/MacOS/$desktopPackageName")

            osName.contains("win") ->
                appDirectory.resolve("$desktopPackageName/$desktopPackageName.exe")

            else ->
                appDirectory.resolve("$desktopPackageName/bin/$desktopPackageName")
        }
        check(launcher.isFile) { "Packaged desktop launcher was not found: $launcher" }
        commandLine(launcher.absolutePath, "--verify-storage-runtime")
    }
}

// shortcut: iOS·macOS 사파리 27.2의 WebKit 버그(329421, JS에서 Wasm으로 꼬리 호출하면 소수 인자가 0이 됨) 때문에
// 웹 Compose가 흰 화면이 된다(CMP-10986). skiko.mjs의 전달 함수를 try 안에서 부르게 바꿔 꼬리 호출을 피한다.
// 사파리 27.3 이상이 충분히 퍼지거나 skiko가 직접 고치면 지운다.
// named: Compose가 작업 이름을 바꾸면(1.13에서 unpackSkikoWasmRuntime → 이 이름) 여기서 빌드가 멈춰 우회가 조용히 빠지지 않는다.
tasks.named("unpackSkikoRuntimeForWasmJs") {
    val skikoFile = layout.buildDirectory.file("compose/skiko-wasmJs-runtime/skiko.mjs")
    doLast {
        val file = skikoFile.get().asFile
        check(file.exists()) { "skiko.mjs가 없어요: 사파리 꼬리 호출 우회를 확인하세요" }
        val pattern = Regex("""export let (\w+) = \(\.\.\.a\) => \(\1 = loadedWasm._\["\1"\]\)\(\.\.\.a\)""")
        val original = file.readText()
        val patched = pattern.replace(original) { m ->
            val name = m.groupValues[1]
            // catch에서 다시 던지는 모양이라야 압축기(terser)가 꼬리 호출로 되돌리지 않는다.
            """export let $name = (...a) => { try { return ($name = loadedWasm._["$name"])(...a) } catch (e) { throw e } }"""
        }
        val all = original.split("loadedWasm._[").size - 1
        val done = pattern.findAll(original).count()
        check(done > 0 && done == all) { "skiko.mjs 모양이 바뀌었어요: 전달 함수 ${all}개 중 ${done}개만 사파리 꼬리 호출 우회가 적용됐어요" }
        file.writeText(patched)
    }
}

// 같은 사파리 버그 때문에: Kotlin 2.5부터 binaryen이 꼬리 호출(return_call)을 만든다(2.4.20까지는 없었음).
// 소수 인자를 받는 함수에도 생겨서 2.4.20과 같게 끈다. 위 skiko 우회를 지울 때 같이 지운다.
tasks.withType<org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenExec>().configureEach {
    val args = binaryenArguments.get()
    check("--enable-tail-call" in args) { "binaryen 기본 인자가 바뀌었어요: 꼬리 호출 끄기를 다시 확인하세요" }
    binaryenArguments.set(args - "--enable-tail-call")
}
