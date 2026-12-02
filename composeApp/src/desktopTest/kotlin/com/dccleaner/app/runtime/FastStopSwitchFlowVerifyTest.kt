package com.dccleaner.app.runtime

import com.dccleaner.app.model.CreditLedgerEntry
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.platform.ProxyCleanerBackend
import com.dccleaner.app.platform.ProxyCleanerStorage
import com.dccleaner.app.ui.cleaner.DeleteMethod
import com.dccleaner.app.ui.cleaner.MethodAction
import com.dccleaner.app.ui.cleaner.methodAction
import com.dccleaner.app.ui.cleaner.methodAfterFastStop
import com.dccleaner.app.ui.cleaner.startsOnServer
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 4단계 실행 검증: 초고속 진행 화면에서 다른 방식을 골라 "멈추고 바꾸기"(STOP_FAST_FIRST) 한 뒤
 * 다음 시작이 초고속(서버·유료)이 아니고, 남은 개수는 바꾸기로 줄지 않는지. 서버만 가짜로 두고 실제 컨트롤러를 돌린다.
 * 화면(DccleanerScreenContent "멈추고 바꾸기" 버튼)이 하는 순서를 그대로 따라 한다: cancel() → serverOptOut = true → methodAfterFastStop → pickMethod.
 */
class FastStopSwitchFlowVerifyTest {
    private class Server : ProxyCleanerBackend {
        val calls = mutableListOf<String>()
        var balance = 0L
        var ledger = emptyList<CreditLedgerEntry>()
        var job: ProxyJob? = null
        override suspend fun ensureUserCode() = "CODE"
        override suspend fun createUserCode() = "CODE"
        override suspend fun balance() = balance
        override suspend fun createPurchase(requestedCount: Int, requestId: String): CreditPurchase { calls += "createPurchase"; error("충전하면 안 됨") }
        override suspend fun ledger() = ledger
        override suspend fun latestJob(accountId: String?) = job
        override suspend fun startJob(deleteType: String, config: ProxyJobConfig, userId: String, password: String): String {
            calls += "startJob"; return "j2"
        }
        override suspend fun cancelJob(jobId: String) {
            calls += "cancelJob:$jobId"
            // 러너가 받기 전까지는 아직 도는 중이다.
            job = job?.copy(cancelRequested = true)
        }
        override suspend fun answerRestricted(jobId: String, gallery: String, delete: Boolean) = Unit
        override fun logEvent(name: String, props: Map<String, String>) = Unit
    }

    private object NoStorage : ProxyCleanerStorage {
        override fun readRefreshToken(): String? = null
        override fun writeRefreshToken(token: String) = Unit
        override fun hasConsent() = true
        override fun saveConsent() = Unit
    }

    private fun running() = ProxyJob("j1", "running", "posting", 10_000L, null, 2_000, 0, 0.2f, 0, 1, "갤", 0, 0, 0L, "", emptyList(), false, null)

    /** 화면의 "멈추고 바꾸기" 버튼과 같은 순서. 반환: methodAfterFastStop이 고른 일. */
    private suspend fun stopAndSwitch(controller: ProxyCleanerController, picked: DeleteMethod, hasKey: Boolean): MethodAction {
        assertNull(controller.cancel(), "중단 실패")
        controller.serverOptOut = true
        val next = methodAfterFastStop(picked, hasKey)
        // pickMethod(action = next): 일반·2Captcha는 초고속을 끈다. 설정 창은 모드를 바꾸지 않는다.
        when (next) {
            MethodAction.USE_GENERAL, MethodAction.USE_TWO_CAPTCHA -> controller.serverOptOut = true
            else -> Unit
        }
        return next
    }

    @Test fun stoppingFastToSwitchNeverStartsAPaidJobAndKeepsTheUnusedCount() = runBlocking {
        for ((picked, hasKey) in listOf(DeleteMethod.GENERAL to false, DeleteMethod.TWO_CAPTCHA to true, DeleteMethod.TWO_CAPTCHA to false)) {
            val case = "$picked key=$hasKey"
            val server = Server().apply { job = running() } // 잔고는 작업이 다 떼어 가서 0으로 읽힌다
            val controller = ProxyCleanerController(server, NoStorage).apply { accountId = "user" }
            controller.refresh()
            assertTrue(controller.hasActiveJob && controller.runOnServer, case)
            // 초고속 진행 화면에서 다른 줄을 누르면 먼저 멈출지 묻는다.
            assertEquals(MethodAction.STOP_FAST_FIRST, methodAction(picked, DeleteMethod.FAST, deleting = false, hasTwoCaptchaKey = hasKey,
                balance = controller.balance, remaining = null, canHandOff = false, fastDeleting = true), case)

            val next = stopAndSwitch(controller, picked, hasKey)
            assertEquals(when {
                picked == DeleteMethod.GENERAL -> MethodAction.USE_GENERAL
                hasKey -> MethodAction.USE_TWO_CAPTCHA
                else -> MethodAction.OPEN_TWO_CAPTCHA_SETUP
            }, next, case)
            assertEquals(listOf("cancelJob:j1"), server.calls, case)
            // 러너가 아직 멈추는 중(작업이 살아 있음)이어도 다음 시작은 서버가 아니다.
            assertTrue(controller.hasActiveJob, case)
            assertFalse(controller.runOnServer, case)
            assertFalse(startsOnServer(controller.runOnServer, newestFirstAny = false), case)

            // 러너가 멈추고 정산: 10,000개 중 2,000개 썼고 8,000개가 돌아온다(서버 장부 맨 앞은 반환).
            server.job = running().copy(status = "cancelled", consumedCount = 2_000L, cancelRequested = true)
            server.balance = 8_000L
            server.ledger = listOf(CreditLedgerEntry(8_000L, "refund", "", ""))
            controller.refresh()
            assertEquals(0L, controller.refreshBalance(), "반환을 충전으로 봄: $case")
            assertEquals(8_000L, controller.balance, case)
            // 반환을 충전으로 보면 "충전 완료 · 삭제 시작"이 떠 초고속으로 되돌린다(startDeleteAfterCharge). 뜨지 않아야 한다.
            assertNull(controller.justCharged, case)
            assertFalse(controller.hasActiveJob, case)
            assertFalse(controller.runOnServer, "정산 뒤 잔고가 돌아와도 초고속으로 돌아감: $case")
            // 바꾸기로 서버에 시작·충전 요청이 나가지 않았고, 남은 개수는 서버 값 그대로다.
            assertEquals(listOf("cancelJob:j1"), server.calls, case)
        }
    }
}
