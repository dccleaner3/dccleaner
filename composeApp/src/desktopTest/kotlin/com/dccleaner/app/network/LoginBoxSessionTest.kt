package com.dccleaner.app.network

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoginBoxSessionTest {
    @Test
    fun detectsLoggedInLoginBox() {
        assertTrue(loginBoxShowsLoggedIn("<div id='login_box'><a class='logout'>로그아웃</a></div>"))
        assertFalse(loginBoxShowsLoggedIn("<div id='login_box'><form id='login_process'></form></div>"))
    }

    @Test
    fun triesMobileOnlyWhenPcRejectionIsNotPlainWrongPassword() {
        // 2026-12-22 디시 고객센터 갤러리 글(사용자 캡처): VPN으로 PC 로그인이 막힌 계정
        assertTrue(loginMayWorkOnMobile("<script>alert(\"식별 코드 또는 비밀번호를 확인해 주세요.[ERR_300016]\");</script>"))
        assertTrue(loginMayWorkOnMobile("<script>alert('2단계 인증이 필요합니다.');</script>"))
        // 2026-12-22 실제 디시 응답(없는 아이디)
        assertFalse(loginMayWorkOnMobile("<script>alert(\"식별 코드 또는 비밀번호를 확인해 주세요.\");history.back();</script>"))
        assertFalse(loginMayWorkOnMobile("<script>location.replace('https://www.dcinside.com');</script>"))
    }

    @Test
    fun fallsBackToMobileLoginWhenPcLoginIsBlocked() = runBlocking {
        for ((pcAlert, mobileWorks, expected) in listOf(
            Triple("식별 코드 또는 비밀번호를 확인해 주세요.[ERR_300016]", true, true),
            Triple("식별 코드 또는 비밀번호를 확인해 주세요.[ERR_300016]", false, false),
            // 로그인은 됐고 넘어간 모바일 메인만 장애(null)
            Triple("식별 코드 또는 비밀번호를 확인해 주세요.[ERR_300016]", null, true),
            Triple("식별 코드 또는 비밀번호를 확인해 주세요.", true, false),
        )) {
            var mobilePosts = 0
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            fun respond(exchange: HttpExchange, body: String, code: Int = 200) {
                val bytes = body.toByteArray()
                exchange.sendResponseHeaders(code, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.createContext("/box") { ex ->
                val loggedIn = ex.requestHeaders["Cookie"].orEmpty().any { "PHPSESSID=mobile-session" in it }
                respond(ex, if (loggedIn) "<div id='login_box'><a class='logout'>x</a></div>"
                    else "<div id='login_box'><form id='login_process'><input type=hidden name=a value=b></form></div>")
            }
            server.createContext("/submit") { ex -> respond(ex, "<script>alert(\"$pcAlert\");history.back();</script>") }
            server.createContext("/m/login") { ex ->
                when {
                    ex.requestURI.path == "/m/login/access" -> respond(ex, "{\"result\":true}")
                    ex.requestMethod == "GET" -> respond(ex, "<meta name='csrf-token' content='t'><input id='conKey' value='k'>")
                    else -> {
                        mobilePosts++
                        if (mobileWorks != false) {
                            ex.responseHeaders.add("Set-Cookie", "PHPSESSID=mobile-session; Path=/")
                            ex.responseHeaders.add("Location", "/m/done")
                            ex.sendResponseHeaders(302, -1); ex.close()
                        } else respond(ex, "<script>alert('x')</script>")
                    }
                }
            }
            server.createContext("/m/done") { ex -> respond(ex, "ok", if (mobileWorks == null) 503 else 200) }
            server.start()
            try {
                val base = "http://127.0.0.1:${server.address.port}"
                val cleaner = Cleaner(loginBoxUrl = "$base/box", loginSubmitUrl = "$base/submit", mobileLoginUrl = "$base/m/login")
                assertEquals(expected, cleaner.login("TestUser", "test-password"), pcAlert)
                assertEquals(if (pcAlert.contains("ERR_")) 1 else 0, mobilePosts, pcAlert)
                assertFalse(cleaner.lastLoginUnreachable)
            } finally { server.stop(0) }
        }
    }
}
