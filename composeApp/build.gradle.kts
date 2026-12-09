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
        compileSdk = 37
        minSdk = 26
        withHostTest {}
    }

    jvm("desktop")

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.ui)
                implementation(libs.compose.material.icons.extended)
                implementation(libs.kotlinx.coroutines.core)
            }
        }
        val jvmMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation(libs.okhttp)
                implementation(libs.okhttp.logging)
                implementation(libs.okhttp.urlconnection)
                implementation(libs.jsoup)
                implementation(project(":re2j"))
                implementation(libs.kotlin.serialization.json)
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
        val desktopMain by getting {
            dependsOn(jvmMain)
            kotlin.srcDir(generatedDesktopBuildConfigDir)
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.jna)
                // Compose UI가 이미 쓰는 뒤로 가기 처리기(Esc). 열린 창·시트보다 늦게 받게 같은 처리기로 둔다. 버전은 Compose UI 1.12.1이 끌어오는 것.
                implementation("org.jetbrains.androidx.navigationevent:navigationevent-compose:1.1.0")
                // PC 충전 창의 오픈채팅 주소 QR. 의존성 없는 순수 자바 인코더.
                implementation("com.google.zxing:core:3.5.3")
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
