package com.dccleaner.app.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import com.dccleaner.app.network.GalleryKinds
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.runtime.KeptPosts
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.proxy.ProxyFlowTest
import com.dccleaner.app.ui.screen.CommentDccons
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * PC 앱 화면 전체([DesktopDccleanerApp])를 띄워 로그인 → 로그아웃 → 다른 계정 로그인을 눌러 본다.
 * 디시는 [FakeDc]가 대신하고, 그 밖의 인터넷 요청은 모두 거절하는 로컬 프록시로 보낸다. 키체인은 메모리, 설정·데이터 폴더는 desktopTest가 따로 둔다.
 */
@OptIn(ExperimentalComposeUiApi::class)
class DesktopAccountSwitchTest {
    private val oldProxy = ProxySelector.getDefault()
    private val deadProxy = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { it.sendResponseHeaders(503, -1); it.close() }
    }
    private val oldResults = ResultFiles.dir
    private val selections = DesktopGallerySelectionStore()

    @BeforeTest fun setUp() {
        assertTrue("desktop-test-home" in DesktopPaths.appDataDir.path, "진짜 앱 폴더를 쓰면 안 된다: ${DesktopPaths.appDataDir}")
        deadProxy.start()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI) = listOf(Proxy(Proxy.Type.HTTP, deadProxy.address))
            override fun connectFailed(uri: URI, sa: SocketAddress, e: java.io.IOException) = Unit
        })
        for (account in listOf("a", "b")) for (type in listOf("posting", "comment")) selections.save(account, type, null)
    }

    @AfterTest fun tearDown() {
        ProxySelector.setDefault(oldProxy)
        deadProxy.stop(0)
        CommentDccons.cleaner = null
        GalleryKinds.storeFile = null
        KeptPosts.storeFile = null
        GallogWork.storeFile = null
        ResultFiles.dir = oldResults
    }

    /** 로그인·내 정보·갤러리 목록만 답하는 가짜 디시. 계정 a와 b는 갤러리가 같다(번호 1·2·3). */
    private class Dc {
        private val gallogs = listOf("a", "b").associateWith { uid ->
            FakeGallog(uid).apply { for (type in listOf("posting", "comment")) for (g in 1..3) add(type, "$g", "갤$g", "g$g", 1) }
        }
        @Volatile private var loggedIn = false
        /** 목록 요청("계정/종류")을 답하기 직전에 부른다. null이 아니면 그 답을 준다. */
        @Volatile var onList: (String) -> FakeDc.Reply? = { null }
        /** 첫 화면에 닉네임만 있고 글·댓글 칸이 없다(2026-12-23). */
        @Volatile var homeWithoutCounts = false
        val fake = FakeDc(route = ::route)

        private fun route(request: Request): FakeDc.Reply {
            val path = request.url.encodedPath
            if (request.url.host == "gallog.dcinside.com") {
                val (uid, type) = request.url.pathSegments.let { it[0] to it.getOrNull(1) }
                if (type == "posting" || type == "comment") onList("$uid/$type")?.let { return it }
                if (type.isNullOrEmpty()) return FakeDc.ok(home(uid))
                return gallogs[uid]?.route(request) ?: FakeDc.Reply(404)
            }
            if (request.method == "POST" && FakeDc.form(request, "user_id") != null) { loggedIn = true; return FakeDc.ok("") }
            if ("login" in path) return FakeDc.ok(if (loggedIn) """<div id="login_box"><a class="logout">로그아웃</a></div>""" else "<form id='login_process'></form>")
            return FakeDc.Reply(404)
        }

        private fun home(uid: String) = "<div id='top_bg'><div class='galler_info'><strong>닉네임$uid</strong></div></div>" +
            "<div id='container'><article><div><div class='wrap_right'><section><section></section>" +
            (if (homeWithoutCounts) emptyList() else listOf("게시물", "댓글")).joinToString("") { "<section><div><header><div><h2>$it<span class='num'>(3)</span></h2></div></header></div></section>" } +
            "</section></div></div></article></div>"
    }

    private class Screen(private val scene: ImageComposeScene) {
        private var frame = 0L
        fun render() { scene.render(frame++ * 16_000_000L) }

        private fun nodes(): List<SemanticsNode> {
            fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
            return scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
        }
        fun texts() = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text.plain() }
        fun fields() = nodes().filter { it.config.getOrNull(SemanticsActions.SetText) != null }

        suspend fun until(what: String, condition: () -> Boolean) {
            withTimeoutOrNull(15_000) { while (!condition()) { render(); delay(5) } } ?: error("$what — 화면: ${texts()}")
        }
        suspend fun rest(millis: Long) { val end = System.nanoTime() + millis * 1_000_000; while (System.nanoTime() < end) { render(); delay(5) } }

        fun click(text: String) {
            val node = nodes().last { n -> n.config.getOrNull(SemanticsActions.OnClick) != null &&
                (n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.plain() == text }) }
            node.config[SemanticsActions.OnClick].action!!()
        }
        fun type(field: Int, text: String) { fields()[field].config[SemanticsActions.SetText].action!!(AnnotatedString(text)) }
        fun typed(field: Int) = fields()[field].config[SemanticsProperties.EditableText].text

        suspend fun login(id: String) {
            openLoginFields()
            type(0, id); render(); type(1, "pw"); render()
            until("$id 로그인 단추 없음") { runCatching { click("로그인") }.isSuccess }
            until("$id 로그인 안 됨") { "닉네임$id" in texts() }
        }
        suspend fun logout() {
            click("더보기"); until("로그아웃 단추 없음") { "로그아웃" in texts() }
            click("로그아웃"); until("로그아웃 안 됨") { "닉네임a" !in texts() || "저장된 계정" in texts() }
        }
        /** 저장된 계정이 있으면 "다른 계정으로 로그인"을 눌러 칸을 편다. */
        suspend fun openLoginFields() = until("로그인 칸이 안 열림") {
            if (fields().size != 2 && "다른 계정으로 로그인" in texts()) click("다른 계정으로 로그인")
            fields().size == 2
        }
    }

    private class Memory : CredentialBackend {
        private val values = mutableMapOf<String, String>()
        override fun read(name: String) = values[name]
        override fun write(name: String, value: String) { values[name] = value }
        override fun delete(name: String) { values.remove(name) }
    }

    private var focused by mutableStateOf(true)

    private fun withApp(server: ProxyFlowTest.FakeServer = ProxyFlowTest.FakeServer(), block: suspend CoroutineScope.(Screen, Dc) -> Unit) = runBlocking {
        val dc = Dc()
        val scene = ImageComposeScene(width = 420, height = 900, density = Density(1f), coroutineContext = coroutineContext) {
            val window = object : WindowInfo { override val isWindowFocused get() = focused }
            CompositionLocalProvider(LocalWindowInfo provides window) {
                DesktopDccleanerApp(credentialStore = DesktopCredentialStore(Memory()), testProxyBackend = server)
            }
        }
        try {
            FakeDc.attach(CommentDccons.cleaner!!, dc.fake, "")
            block(Screen(scene), dc)
        } finally { scene.close(); FakeDc.close(dc.fake) }
    }

    /** 제목 줄 닉네임 → 계정 목록. */
    private suspend fun Screen.openAccounts(nickname: String) {
        until("닉네임을 못 누름") { runCatching { click(nickname) }.isSuccess }
        until("계정 목록이 안 뜸") { "계정" in texts() && "다른 계정으로 로그인" in texts() }
    }

    @Test fun pickingASavedAccountFromTheHeaderSwitchesToIt() = withApp { screen, _ ->
        screen.login("a"); screen.logout(); screen.login("b")
        screen.openAccounts("닉네임b")
        screen.click("a")
        screen.until("a로 안 바뀜") { "닉네임a" in screen.texts() && "저장된 계정" !in screen.texts() && "계정" !in screen.texts() }
        assertFalse("닉네임b" in screen.texts(), "앞 계정이 남음")
        // 바꾼 뒤 그냥 로그아웃하면 저절로 로그인하지 않는다.
        screen.logout(); screen.rest(500)
        assertTrue("저장된 계정" in screen.texts(), "로그인 화면이 아님: ${screen.texts()}")
    }

    @Test fun otherAccountFromTheHeaderOpensEmptyLoginFields() = withApp { screen, _ ->
        screen.login("a")
        screen.openAccounts("닉네임a")
        screen.click("다른 계정으로 로그인")
        screen.until("로그인 칸이 안 열림") { screen.fields().size == 2 }
        assertEquals(listOf("", ""), listOf(screen.typed(0), screen.typed(1)))
        assertFalse("닉네임a" in screen.texts() && "저장된 계정" !in screen.texts(), "로그아웃되지 않음")
    }

    @Test fun switchingAsksFirstWhenADraftWouldBeLost() = withApp { screen, _ ->
        screen.login("a"); screen.logout(); screen.login("b")
        screen.click("더보기"); screen.until("방명록 줄 없음") { screen.texts().any { it == "방명록" } }
        screen.click("방명록"); screen.until("방명록 칸 없음") { screen.fields().isNotEmpty() }
        screen.type(0, "someone"); screen.rest(100)
        screen.openAccounts("닉네임b")
        screen.click("a")
        screen.until("확인 창이 안 뜸") { "계정을 바꿀까요?" in screen.texts() }
        screen.rest(800)
        screen.click("취소"); screen.rest(300)
        assertTrue("닉네임b" in screen.texts() && "계정을 바꿀까요?" !in screen.texts(), "취소했는데 바뀜")
        screen.openAccounts("닉네임b")
        screen.click("a")
        screen.until("확인 창이 안 뜸") { "계정을 바꿀까요?" in screen.texts() }
        screen.rest(800)
        screen.click("바꾸기")
        screen.until("a로 안 바뀜") { "닉네임a" in screen.texts() && "닉네임b" !in screen.texts() }
    }

    /** a의 마지막 목록이 오기 전에 로그아웃해도, 그 목록이 로그아웃된 화면과 b의 저장 선택에 들어가지 않는다. */
    @Test fun listOfTheAccountLoggedOutDuringLoginDoesNotReachTheNextAccount() = withApp { screen, dc ->
        selections.save("b", "posting", listOf("2"))
        selections.save("b", "comment", listOf("3"))
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        dc.onList = { if (it == "a/comment") { asked.countDown(); answer.await(20, TimeUnit.SECONDS) }; null }
        screen.login("a")
        screen.until("a 댓글 목록을 안 물음") { asked.count == 0L }
        screen.logout()
        answer.countDown()
        screen.rest(300)
        // b의 목록은 저장 효과(0.3초)보다 늦게 온다.
        dc.onList = { if (it.startsWith("b/")) Thread.sleep(500); null }
        screen.login("b")
        screen.rest(2_000)
        assertEquals(listOf("2"), selections.get("b", "posting"))
        assertEquals(listOf("3"), selections.get("b", "comment"))
    }

    /** 첫 화면에서 글·댓글 수를 못 읽으면 갤러리 목록 페이지의 수를 쓰고, 새로고침 때 목록이 막혀도 그 수를 지킨다. */
    @Test fun countsMissingOnTheFirstPageComeFromTheLists() = withApp { screen, dc ->
        dc.homeWithoutCounts = true
        focused = false
        screen.login("a")
        screen.until("목록 수로 안 채워짐") { screen.texts().count { it == "3개" } == 2 }
        dc.onList = { FakeDc.Reply(500) }
        val homes = dc.fake.count { it.endsWith("/a") }
        focused = true
        screen.until("새로고침이 안 돎") { dc.fake.count { it.endsWith("/a") } > homes }
        screen.rest(1_000)
        assertEquals(2, screen.texts().count { it == "3개" }, "${screen.texts()}")
    }

    /** 새로고침 답이 오기 전에 로그아웃해도 마찬가지다. */
    @Test fun lateRefreshOfTheAccountLoggedOutDoesNotReachTheNextAccount() = withApp { screen, dc ->
        selections.save("b", "posting", listOf("2"))
        selections.save("b", "comment", listOf("3"))
        focused = false
        screen.login("a")
        screen.rest(1_000)
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        dc.onList = { if (it == "a/comment") { asked.countDown(); answer.await(20, TimeUnit.SECONDS) }; null }
        focused = true
        screen.until("새로고침이 안 돎") { asked.count == 0L }
        screen.logout()
        answer.countDown()
        screen.rest(300)
        dc.onList = { if (it.startsWith("b/")) Thread.sleep(500); null }
        screen.login("b")
        screen.rest(2_000)
        assertEquals(listOf("2"), selections.get("b", "posting"))
        assertEquals(listOf("3"), selections.get("b", "comment"))
    }

    /**
     * 로그인하는 동안 창으로 돌아와도 새로고침은 로그인이 끝난 뒤에 한다. 먼저 끝나면 갤러리 고르기가 열려 그때 고른 것이
     * 로그인 끝의 되살리기로 사라지고, 설정 중이 아닌 댓글의 저장 선택은 "전체"로 바뀐다.
     */
    @Test fun refreshDuringLoginWaitsForTheLogin() = withApp { screen, dc ->
        selections.save("a", "posting", listOf("2"))
        selections.save("a", "comment", listOf("3"))
        focused = false
        val first = AtomicBoolean(true)
        dc.onList = { if (it == "a/posting" && first.getAndSet(false)) FakeDc.Reply(500) else null }
        screen.login("a")
        screen.until("글 목록을 안 물음") { !first.get() }
        focused = true
        // 로그인은 500 뒤 2초를 쉰다. 그동안은 목록이 아직 없어 고를 수 없다.
        screen.rest(1_200)
        assertEquals(0, dc.fake.count { it.endsWith("/a/comment") }, "로그인이 끝나기 전에 새로고침했다")
        screen.rest(3_000)
        assertEquals(2, dc.fake.count { it.endsWith("/a/comment") }, "미룬 새로고침이 로그인 뒤에 안 돌았다")
        assertEquals(listOf("2"), selections.get("a", "posting"))
        assertEquals(listOf("3"), selections.get("a", "comment"))
    }

    /** 초고속 작업이 로그아웃한 뒤 끝나도 로그인 화면에 입력하던 아이디는 그대로다. */
    @Test fun fastJobEndingAfterLogoutKeepsTheTypedId() {
        fun job(status: String) = ProxyJob("j", status, "posting", 100L, if (status == "running") null else 10L, 0, 0, 0f, 0, 0, "", 0, 0, 0L, "",
            emptyList(), false, null)
        val server = ProxyFlowTest.FakeServer().apply { job = job("running") }
        withApp(server) { screen, _ ->
            screen.login("a")
            screen.rest(1_000)
            screen.logout()
            screen.openLoginFields()
            screen.type(0, "typing")
            screen.rest(100)
            server.job = job("completed")
            screen.rest(6_000)
            assertEquals("typing", screen.typed(0))
        }
    }
}

/** 낱말이 끊기지 않게 넣은 안 보이는 글자를 뺀다. */
private fun String.plain() = replace("\u2060", "").replace('\u00A0', ' ')
