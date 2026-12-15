plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    js {
        browser {
            commonWebpackConfig { outputFileName = "dccleaner-probe.js" }
        }
        binaries.executable()
    }
    sourceSets {
        jsMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
        }
    }
}

// 아이폰 사파리 Userscripts 앱이 받는 파일: 머리말 + 컴파일된 자바스크립트 한 파일.
val userscriptFile = tasks.register("userscriptFile") {
    val bundle = tasks.named("jsBrowserProductionWebpack")
    dependsOn(bundle)
    val header = layout.projectDirectory.file("src/jsMain/resources/probe-header.txt")
    val js = layout.buildDirectory.file("kotlin-webpack/js/productionExecutable/dccleaner-probe.js")
    val out = layout.buildDirectory.file("userscript/dccleaner-probe.user.js")
    inputs.files(header, js)
    outputs.file(out)
    doLast {
        out.get().asFile.apply {
            parentFile.mkdirs()
            writeText(header.asFile.readText() + "\n" + js.get().asFile.readText())
        }
    }
}
