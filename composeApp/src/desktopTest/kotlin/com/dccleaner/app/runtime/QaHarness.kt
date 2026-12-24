package com.dccleaner.app.runtime

import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import com.dccleaner.app.runtime.DccleanerExecutionTiming
import com.dccleaner.app.runtime.DccleanerTaskController
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import kotlin.test.fail

/**
 * QA 임시 틀: 진짜 Cleaner + 진짜 엔진, 디시만 가짜(FakeGallog). 진짜 디시에는 요청하지 않는다(FakeDc가 proceed를 부르지 않음).
 * [before]가 null이 아닌 답을 주면 그 답을 쓴다(삭제 확인·캡챠·빈 응답 끼우기, 요청 붙잡기).
 */
internal class QaRun(maxRequests: Int = 3_000, setup: FakeGallog.() -> Unit) : AutoCloseable {
    val gallog = FakeGallog("tester").apply(setup)
    @Volatile var before: (Request) -> FakeDc.Reply? = { null }
    val dc = FakeDc(maxRequests) { req -> before(req) ?: gallog.route(req) ?: FakeDc.Reply(404, "") }
    val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }
    var controller = newController()

    fun newController() = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(cleaner) }

    val log get() = controller.deleteLog.value.joinToString(" | ")

    /** 성공한(또는 이미 없던) 삭제 요청 번호. FakeGallog.deleteCalls는 붙잡힌·실패 요청도 넣는다. */
    fun deleteCalls() = gallog.deleteCalls.toList()

    suspend fun awaitStopped(label: String, timeoutMillis: Long = 30_000) {
        val ok = withTimeoutOrNull(timeoutMillis) {
            delay(30)
            while (controller.isDeleting.value) delay(5)
            true
        }
        if (ok == null) fail("$label: ${timeoutMillis}ms 안에 안 멈춤 (요청 ${dc.requests.size}, 삭제 ${gallog.deleteCalls.size}, 상한 ${dc.capHit}) log=$log")
    }

    suspend fun awaitUntil(label: String, timeoutMillis: Long = 10_000, cond: () -> Boolean) {
        withTimeoutOrNull(timeoutMillis) { while (!cond()) delay(2); true } ?: fail("$label: 기다린 상태가 안 옴. log=$log")
    }

    override fun close() { controller.close(); FakeDc.close(dc) }

    companion object {
        fun isDelete(req: Request) = req.method == "POST" && req.url.encodedPath.endsWith("/ajax/log_list_ajax/delete")
        fun no(req: Request) = FakeDc.form(req, "no").orEmpty()
    }
}
