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
}
