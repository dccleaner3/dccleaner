package com.dccleaner.app.network

import com.dccleaner.app.recap.parseRecapGuestHome
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 앱(jsoup)이 견본을 기대 결과대로 푸는지. 아이폰 사파리 쪽은 wasmJsTest의 같은 견본 시험이 본다. */
class GallogPageParityTest {
    @Volatile private var reply: String = ""
    private val gallog = FakeGallog("u").apply { beforeList = { _, _, _ -> FakeDc.ok(reply) } }
    private val dc = FakeDc { request -> gallog.route(request) ?: FakeDc.ok("<html></html>") }

    @AfterTest fun close() = FakeDc.close(dc)

    @Test fun appReadsEveryListFixtureAsExpected() = runBlocking {
        for (f in GALLOG_PAGE_FIXTURES) {
            val cleaner = Cleaner().also { FakeDc.attach(it, dc, "u"); if (f.guest) it.asGuestOf("u") }
            reply = f.html
            assertEquals(f.expected, cleaner.readRecapList(f.type, 1).summary(), f.name)
        }
    }

    @Test fun appReadsEveryHomeFixtureAsExpected() {
        for ((html, expected) in GALLOG_HOME_FIXTURES) assertEquals(expected, parseRecapGuestHome(html).toString())
    }
}
