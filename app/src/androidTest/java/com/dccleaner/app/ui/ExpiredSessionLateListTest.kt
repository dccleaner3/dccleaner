package com.dccleaner.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.storage.getSavedGallerySelection
import com.dccleaner.app.storage.saveGallerySelection
import com.dccleaner.app.ui.screen.DccleanerSession
import com.dccleaner.app.ui.screen.DcinsideScreen
import com.dccleaner.app.ui.theme.DccleanerTheme
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 진짜 화면에서 a의 새로고침이 늦는 사이 로그인이 풀려 b로 로그인하면, 늦게 온 a 목록이 b의 저장 선택을 바꾸지 않는다. 인터넷에는 아무것도 보내지 않는다. */
class ExpiredSessionLateListTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val oldProxy = ProxySelector.getDefault()

    @Volatile private var loggedIn = true
    private val asked = CountDownLatch(1)
    private val answer = CountDownLatch(1)
    private val loginSent = CountDownLatch(1)

    /** 가짜 디시: 로그인·내 정보·갤러리 목록만 답하고, a의 댓글 목록은 [answer]까지 붙잡는다. */
    private val dc = Interceptor { chain ->
        val request = chain.request()
        val path = request.url.pathSegments.filter(String::isNotEmpty)
        val form = request.body as? FormBody
        val body = when {
            request.url.host == "gallog.dcinside.com" && path.size == 1 -> home(path[0])
            request.url.host == "gallog.dcinside.com" -> {
                if (path[0] == "a" && path[1] == "comment") { asked.countDown(); answer.await(30, TimeUnit.SECONDS) }
                LIST
            }
            form != null && (0 until form.size).any { form.name(it) == "user_id" } -> { loggedIn = true; loginSent.countDown(); "" }
            loggedIn -> "<div id='login_box'><a class='logout'>로그아웃</a></div>"
            else -> "<form id='login_process'></form>"
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("fake").body(body.toResponseBody()).build()
    }

    @Before fun offline() {
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI?) = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 9)))
            override fun connectFailed(uri: URI?, sa: SocketAddress?, e: IOException?) = Unit
        })
    }

    @After fun online() { answer.countDown(); ProxySelector.setDefault(oldProxy) }

    @Test fun lateListOfTheExpiredAccountDoesNotReachTheNextAccount() {
        saveGallerySelection(context, "b", "posting", listOf("2"))
        saveGallerySelection(context, "b", "comment", listOf("3"))
        compose.activityRule.scenario.onActivity { activity ->
            val session = ViewModelProvider(activity)[DccleanerSession::class.java]
            for ((name, value) in listOf("client" to OkHttpClient.Builder().addInterceptor(dc).build(), "userId" to "a"))
                Cleaner::class.java.getDeclaredField(name).apply { isAccessible = true }.set(session.cleaner, value)
            session.loginInfo.value = UserInfo("닉네임a", "3", "3", "a")
        }
        compose.setContent { DccleanerTheme(darkTheme = false) { DcinsideScreen() } }
        compose.waitUntil("a의 새로고침", 20_000) { asked.count == 0L }

        loggedIn = false
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(20_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("b")
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("pw")
        compose.onAllNodes(hasText("재로그인") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil("b의 로그인", 20_000) { loginSent.count == 0L }
        answer.countDown()
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("닉네임b")).fetchSemanticsNodes().isNotEmpty() }
        val end = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < end) { compose.waitForIdle(); Thread.sleep(50) }

        assertEquals(listOf("2"), getSavedGallerySelection(context, "b", "posting"))
        assertEquals(listOf("3"), getSavedGallerySelection(context, "b", "comment"))
    }

    private fun home(uid: String) = "<div id='top_bg'><div class='galler_info'><strong>닉네임$uid</strong></div></div>" +
        "<div id='container'><article><div><div class='wrap_right'><section><section></section>" +
        listOf("게시물", "댓글").joinToString("") { "<section><div><header><div><h2>$it<span class='num'>(3)</span></h2></div></header></div></section>" } +
        "</section></div></div></article></div>"

    private companion object {
        val LIST = """<html><body><a class="btn_top_loginout" href="https://sign.dcinside.com/logout">로그아웃</a>
<div class="cont_box"><div class="option_sort gallog"><div class="select_box select_arraybox"><div class="select_area">전체 보기</div>
<ul class="option_box"><li data-value="">전체 보기</li><li data-value="1">갤1</li><li data-value="2">갤2</li><li data-value="3">갤3</li></ul></div></div>
<script>select_ul($('.option_sort .select_box'), 'filter', '');</script>
<div class="gallog_empty ">게시물이 없습니다.</div></div></body></html>"""
    }
}
