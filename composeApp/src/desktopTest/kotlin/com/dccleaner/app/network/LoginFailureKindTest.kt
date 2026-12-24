package com.dccleaner.app.network

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 로그인 실패가 연결 실패인지(오프라인) 비밀번호 틀림 같은 디시 답인지 가린다. 디시에는 보내지 않는다. */
class LoginFailureKindTest {
    private fun cleanerWith(client: OkHttpClient) = Cleaner().also {
        Cleaner::class.java.getDeclaredField("client").apply { isAccessible = true }.set(it, client)
    }

    @Test fun noConnectionIsNotAWrongPassword() = runBlocking {
        val offline = cleanerWith(OkHttpClient.Builder().addInterceptor { throw IOException("Unable to resolve host") }.build())
        assertFalse(offline.login("someone", "pw"))
        assertTrue(offline.lastLoginUnreachable)

        // 디시가 답했지만 로그인 상자가 로그인 안 된 모양이면 예전처럼 아이디·비밀번호 안내.
        val refused = cleanerWith(OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("<div id=\"login_box\"></div>".toResponseBody()).build()
        }.build())
        assertFalse(refused.login("someone", "pw"))
        assertFalse(refused.lastLoginUnreachable)
    }

    private fun answering(sent: MutableList<String> = mutableListOf(), reply: (Int) -> Pair<Int, String>) =
        cleanerWith(OkHttpClient.Builder().addInterceptor { chain ->
            sent += chain.request().method
            val (code, body) = reply(sent.size)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x").body(body.toResponseBody()).build()
        }.build())

    @Test fun dcOutageIsNotAWrongPassword() = runBlocking {
        val box = "<div id=\"login_box\"></div>"
        // 로그인 상자를 못 받으면 비밀번호를 보내지 않는다.
        for (broken in listOf(503 to "error", 403 to "<html>Just a moment</html>", 429 to "slow down", 200 to "")) {
            val sent = mutableListOf<String>()
            val cleaner = answering(sent) { broken }
            assertFalse(cleaner.login("someone", "pw"))
            assertTrue(cleaner.lastLoginUnreachable)
            assertFalse("POST" in sent)
        }
        for (step in 2..3) {
            val cleaner = answering { if (it == step) 502 to "bad gateway" else 200 to box }
            assertFalse(cleaner.login("someone", "pw"))
            assertTrue(cleaner.lastLoginUnreachable, "$step")
        }
        // 디시가 거절 이유를 보냈으면 비밀번호 안내 그대로.
        val refused = answering { if (it == 2) 200 to "<script>alert('비밀번호가 틀렸습니다.')</script>" else if (it == 3) 200 to "" else 200 to box }
        assertFalse(refused.login("someone", "pw"))
        assertFalse(refused.lastLoginUnreachable)
    }
}
