package com.dccleaner.app.proxy

import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.ui.proxy.contactForm
import kotlin.test.Test
import kotlin.test.assertEquals

class ContactFormTest {
    private fun job(status: String, error: String? = null) = ProxyJob(
        id = "j", status = status, deleteType = "posting", reservedCount = 0, consumedCount = null, deletedCount = 1234, skippedCount = 0,
        progress = 0f, galleriesDone = 0, galleriesTotal = 0, currentGallery = "프로그래밍", speedPerHour = 0, recentSpeedPerHour = 0,
        etaSeconds = 0, statusMessage = "", logTail = listOf("로그"), cancelRequested = false, error = error
    )

    @Test
    fun formHasCodeVersionDeviceAndLastJobOnly() {
        assertEquals(
            "디시클리너 문의\n문의용 내 번호 ABCD-EFGH · v2.9.0 · Windows 11\n마지막 초고속 작업: 실패 · 1,234개 지움 · 로그인에 실패했습니다.\n(문의 내용)",
            contactForm("ABCD-EFGH", "2.9.0", "Windows 11", job("failed", "로그인에 실패했습니다."), stalled = false)
        )
        // 갤러리 이름·로그는 넣지 않는다.
        assertEquals(
            "디시클리너 문의\n문의용 내 번호 없음 · v2.9.0 · Android 15\n마지막 초고속 작업: 멈춤 · 1,234개 지움\n(문의 내용)",
            contactForm(null, "2.9.0", "Android 15", job("running"), stalled = true)
        )
        assertEquals("디시클리너 문의\n문의용 내 번호 없음 · v2.9.0 · Android 15\n(문의 내용)", contactForm(null, "2.9.0", "Android 15", null, false))
        fun status(j: ProxyJob) = contactForm("C", "1", "D", j, false).lines()[2].substringAfter(": ").substringBefore(" ·")
        assertEquals("충전한 개수를 다 씀", status(job("completed").copy(statusMessage = com.dccleaner.app.model.PROXY_BALANCE_EXHAUSTED_MESSAGE)))
        assertEquals("대기 중", status(job("queued")))
        assertEquals("중단", status(job("cancelled")))
        assertEquals("알 수 없음", status(job("weird")))
    }
}
