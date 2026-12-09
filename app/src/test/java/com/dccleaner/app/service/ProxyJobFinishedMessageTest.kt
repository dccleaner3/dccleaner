package com.dccleaner.app.service

import com.dccleaner.app.model.PROXY_BALANCE_EXHAUSTED_MESSAGE
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.runtime.proxyJobFinishedBody
import com.dccleaner.app.runtime.proxyJobFinishedTitle
import org.junit.Assert.assertEquals
import org.junit.Test

class ProxyJobFinishedMessageTest {
    private fun job(status: String, deleted: Int, statusMessage: String = "") = ProxyJob(
        id = "job", status = status, deleteType = "posting", reservedCount = 20_000, consumedCount = deleted.toLong(),
        deletedCount = deleted, skippedCount = 0, progress = 1f, galleriesDone = 1, galleriesTotal = 1,
        currentGallery = "", speedPerHour = 0, recentSpeedPerHour = 0, etaSeconds = 0, statusMessage = statusMessage,
        logTail = emptyList(), cancelRequested = false, error = null
    )

    private fun notice(job: ProxyJob) = proxyJobFinishedTitle(job) to proxyJobFinishedBody(job)

    @Test fun titleSaysHowItEndedAndBodyOnlyCountsAndNextStep() {
        assertEquals("초고속 삭제가 끝났어요" to "12,345개 지웠어요", notice(job("completed", 12_345)))
        assertEquals("초고속 삭제를 중단했어요" to "10개 지웠어요", notice(job("cancelled", 10)))
        assertEquals("초고속 삭제가 멈췄어요" to "0개 지웠어요 · 앱에서 확인해 주세요", notice(job("failed", 0)))
    }

    @Test fun usedUpBalanceIsNotCalledDone() {
        assertEquals("충전한 만큼 다 지웠어요" to "5,000개 지웠어요 · 충전하면 이어서 지워요",
            notice(job("completed", 5_000, PROXY_BALANCE_EXHAUSTED_MESSAGE)))
    }
}
