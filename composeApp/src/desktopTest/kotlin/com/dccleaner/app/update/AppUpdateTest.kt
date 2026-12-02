package com.dccleaner.app.update

import com.dccleaner.app.model.AppUpdateState
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdateTest {
    private fun asset(name: String) = ReleaseAsset(name, "https://github.com/x/$name", "a".repeat(64), 1)

    // 2026-11-22 실제 v2.8.0 릴리스 파일 이름.
    private val release = listOf(
        asset("app-release.apk"), asset("DCCleaner-Mobile-macos-arm64.zip"), asset("DCCleaner.Mobile-2.8.0.msi")
    )

    @Test
    fun picksTheOneFileForEachPlatform() {
        assertEquals("app-release.apk", pickUpdateAsset(release, UpdatePlatform.ANDROID)?.name)
        assertEquals("DCCleaner.Mobile-2.8.0.msi", pickUpdateAsset(release, UpdatePlatform.WINDOWS)?.name)
        assertEquals("DCCleaner-Mobile-macos-arm64.zip", pickUpdateAsset(release, UpdatePlatform.MACOS)?.name)
    }

    @Test
    fun picksNothingWhenMissingOrAmbiguous() {
        assertNull(pickUpdateAsset(release.take(1), UpdatePlatform.WINDOWS))
        assertNull(pickUpdateAsset(release + asset("debug.apk"), UpdatePlatform.ANDROID))
        assertNull(pickUpdateAsset(listOf(asset("DCCleaner-Mobile-macos-x64.zip")), UpdatePlatform.MACOS))
    }

    @Test
    fun readsGithubDigestOnlyWhenWellFormed() {
        val hex = "0adf1b68521ab6ba7981ab28b7a952ec15f95e75570a7a6a286e0884e7d9a5bb"
        assertEquals(hex, parseSha256Digest("sha256:$hex"))
        assertEquals(hex, parseSha256Digest("SHA256:${hex.uppercase()}"))
        assertNull(parseSha256Digest(null))
        assertNull(parseSha256Digest("sha1:$hex"))
        assertNull(parseSha256Digest("sha256:${hex.dropLast(1)}"))
    }

    @Test
    fun parsesLatestReleaseResponse() {
        val hex = "59b40ca530b2a753bbc78939af756e041faef74958be053baf25752c7760a6b0"
        val json = """{"tag_name":"v2.8.0","assets":[
            {"name":"app-release.apk","browser_download_url":"https://github.com/a/app-release.apk","digest":"sha256:$hex","size":3297276},
            {"name":"no-url.msi"},
            {"name":"old.zip","browser_download_url":"https://github.com/a/old.zip","size":5}
        ]}"""
        val parsed = parseLatestRelease(json)!!
        assertEquals("2.8.0", parsed.version)
        assertEquals(listOf("app-release.apk", "old.zip"), parsed.assets.map { it.name })
        assertEquals(hex, parsed.assets[0].sha256)
        assertNull(parsed.assets[1].sha256)
        assertNull(parseLatestRelease("""{"assets":[]}"""))
        assertNull(parseLatestRelease("not json"))
    }

    @Test
    fun onlyGithubHostsAreTrusted() {
        assertTrue(isTrustedReleaseHost("github.com"))
        assertTrue(isTrustedReleaseHost("release-assets.githubusercontent.com"))
        assertTrue(isTrustedReleaseHost("objects.githubusercontent.com"))
        assertFalse(isTrustedReleaseHost("github.com.evil.example"))
        assertFalse(isTrustedReleaseHost("evilgithubusercontent.com"))
        assertFalse(isTrustedReleaseHost("example.com"))
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun <T> withServer(routes: Map<String, Pair<Int, ByteArray>>, block: (String) -> T): T {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        routes.forEach { (path, response) ->
            server.createContext(path) { exchange ->
                val (code, body) = response
                if (code in 300..399) exchange.responseHeaders.add("Location", String(body))
                exchange.sendResponseHeaders(code, if (code in 300..399) -1 else body.size.toLong())
                if (code !in 300..399) exchange.responseBody.use { it.write(body) }
                exchange.close()
            }
        }
        server.start()
        return try { block("http://127.0.0.1:${server.address.port}") } finally { server.stop(0) }
    }

    private fun tempDir(): File = Files.createTempDirectory("update-test").toFile()

    @Test
    fun downloadKeepsFileOnlyWhenFingerprintMatches(): Unit = runBlocking {
        val body = ByteArray(200_000) { (it % 251).toByte() }
        withServer(mapOf("/ok" to (200 to body), "/hop" to (302 to "/ok".toByteArray()))) { base ->
            val dir = tempDir()
            val trust = { host: String -> host == "127.0.0.1" }
            val progress = mutableListOf<Float>()
            val file = runBlocking {
                downloadVerified(ReleaseAsset("a.msi", "$base/hop", sha(body), body.size.toLong()), File(dir, "a.msi"),
                    trustedHost = trust, requireHttps = false, onProgress = { progress += it })
            }
            assertTrue(file.readBytes().contentEquals(body))
            assertEquals(1f, progress.last())

            val bad = File(dir, "b.msi")
            val error = assertFailsWith<UpdateException> {
                runBlocking {
                    downloadVerified(ReleaseAsset("b.msi", "$base/ok", "0".repeat(64), 0), bad, trustedHost = trust, requireHttps = false)
                }
            }
            assertTrue(error.message!!.contains("원본과 달라"))
            assertFalse(bad.exists())
            assertFalse(File(dir, "b.msi.part").exists())
        }
    }

    @Test
    fun downloadRefusesUntrustedHostsHttpAndMissingFingerprint(): Unit = runBlocking {
        val body = "x".toByteArray()
        withServer(mapOf("/ok" to (200 to body), "/away" to (302 to "http://localhost:1/evil".toByteArray()))) { base ->
            val dir = tempDir()
            val onlyIp = { host: String -> host == "127.0.0.1" }
            // 믿는 주소에서 다른 주소로 넘기면 받지 않는다.
            assertFailsWith<UpdateException> {
                runBlocking { downloadVerified(ReleaseAsset("a", "$base/away", sha(body), 1), File(dir, "a"), onlyIp, requireHttps = false) }
            }
            // 기본값은 HTTPS만.
            assertFailsWith<UpdateException> {
                runBlocking { downloadVerified(ReleaseAsset("b", "$base/ok", sha(body), 1), File(dir, "b"), onlyIp) }
            }
            // 지문이 없으면 받지도 않는다.
            assertFailsWith<UpdateException> {
                runBlocking { downloadVerified(ReleaseAsset("c", "$base/ok", null, 1), File(dir, "c"), onlyIp, requireHttps = false) }
            }
            assertTrue(dir.listFiles()!!.isEmpty())
        }
    }

    private fun controller(
        current: String = "2.8.0",
        blocked: () -> String? = { null },
        release: LatestRelease? = LatestRelease("9.9.9", this.release),
        install: (File) -> InstallOutcome = { InstallOutcome.Started("곧 다시 켜져요.") },
        download: (ReleaseAsset, File) -> File = { _, target -> target },
        opened: MutableList<Unit> = mutableListOf()
    ) = AppUpdateController(
        platform = UpdatePlatform.WINDOWS,
        currentVersion = current,
        workDir = File("unused"),
        blockedReason = blocked,
        install = { install(it) },
        openReleasePage = { opened += Unit },
        fetch = { release },
        download = { asset, target, progress -> progress(0.5f); download(asset, target) }
    )

    @Test
    fun blockedWhileDeletingBeforeDownloadAndBeforeInstall(): Unit = runBlocking {
        var downloads = 0
        val first = controller(blocked = { "삭제 중" }, download = { _, t -> downloads++; t })
        first.update()
        assertEquals(AppUpdateState.Notice("지금은 업데이트 못 해요", "삭제 중"), first.state)
        assertEquals(0, downloads)

        // 받는 사이 삭제가 시작되면 설치하지 않는다.
        var deleting = false
        var installs = 0
        val second = controller(blocked = { if (deleting) "삭제 중" else null },
            download = { _, t -> deleting = true; t }, install = { installs++; InstallOutcome.Started("") })
        second.update()
        assertEquals(0, installs)
        assertIs<AppUpdateState.Notice>(second.state)
    }

    @Test
    fun opensReleasePageWhenNoFileForThisPlatform(): Unit = runBlocking {
        val opened = mutableListOf<Unit>()
        val c = controller(release = LatestRelease("9.9.9", listOf(asset("app-release.apk"))), opened = opened)
        c.update()
        assertEquals(1, opened.size)
        assertEquals(AppUpdateState.Idle, c.state)
    }

    @Test
    fun reportsInstallOutcomes(): Unit = runBlocking {
        val started = controller()
        started.update()
        assertEquals(AppUpdateState.Installing("곧 다시 켜져요."), started.state)
        assertTrue(started.isBusy)
        started.dismiss()
        assertIs<AppUpdateState.Installing>(started.state) // 설치 중엔 닫히지 않는다.

        val waiting = controller(install = { InstallOutcome.NeedsUser("허용", "허용해 주세요", canRetry = true) })
        waiting.update()
        assertEquals(AppUpdateState.Waiting("허용", "허용해 주세요", canRetry = true), waiting.state)
        waiting.dismiss()
        assertEquals(AppUpdateState.Idle, waiting.state)

        val failedDownload = controller(download = { _, _ -> throw UpdateException("원본과 달라") })
        failedDownload.update()
        assertEquals(AppUpdateState.Failed("원본과 달라"), failedDownload.state)

        val noRelease = controller(release = null)
        noRelease.update()
        assertIs<AppUpdateState.Failed>(noRelease.state)

        // 안드로이드처럼 결과가 안 올 수도 있는 설치 중 창은 닫을 수 있다.
        val hideable = controller(install = { InstallOutcome.Started("닫혀요", canHide = true) })
        hideable.update()
        hideable.dismiss()
        assertEquals(AppUpdateState.Idle, hideable.state)
    }

    @Test
    fun neverInstallsTheSameOrAnOlderVersion(): Unit = runBlocking {
        for (latest in listOf("2.8.0", "2.7.9")) {
            var downloads = 0
            val c = controller(release = LatestRelease(latest, release), download = { _, t -> downloads++; t })
            c.update()
            assertEquals(0, downloads)
            assertIs<AppUpdateState.Notice>(c.state)
        }
    }

    @Test
    fun androidHandsTheApkToTheBrowserInsteadOfInstalling(): Unit = runBlocking {
        val handed = mutableListOf<String>()
        var downloads = 0
        var installs = 0
        fun android(blocked: () -> String? = { null }) = AppUpdateController(
            platform = UpdatePlatform.ANDROID, currentVersion = "2.8.0", workDir = File("unused"), blockedReason = blocked,
            install = { installs++; InstallOutcome.Started("") }, openReleasePage = {},
            openDownload = { handed += it.name }, fetch = { LatestRelease("9.9.9", release) },
            download = { _, t, _ -> downloads++; t })
        val c = android()
        c.update()
        assertEquals(listOf("app-release.apk"), handed)
        assertEquals(0, downloads)
        assertEquals(0, installs)
        assertIs<AppUpdateState.Notice>(c.state)
        // 작업 중이면 브라우저도 열지 않는다(설치하면 앱이 꺼진다).
        android(blocked = { "삭제 중" }).update()
        assertEquals(1, handed.size)
    }

    @Test
    fun savesUnderAFixedNameNotTheReleaseFileName(): Unit = runBlocking {
        var saved: File? = null
        controller(download = { _, t -> saved = t; t }).update()
        assertEquals("update.msi", saved?.name)
    }
}
