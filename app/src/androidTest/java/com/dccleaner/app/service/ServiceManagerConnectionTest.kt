package com.dccleaner.app.service

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.RestrictedSnapshot
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.runtime.encodeRestrictedSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServiceManagerConnectionTest {
    @Test fun failedBindingDoesNotReportDeletionStarted() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun bindService(service: Intent, conn: ServiceConnection, flags: Int) = false
        }
        val manager = ServiceManager(context)
        try {
            assertFalse(manager.startDeletion(Cleaner(), listOf("123"), "posting", mapOf("123" to "test")))
            assertNotNull(manager.errorMessage.value)
            assertFalse(manager.isDeleting.value)
            runBlocking { manager.stopForLogout() }
        } finally {
            manager.unbindService()
        }
    }

    @Test fun logoutWaitsForInitialServiceConnection() = runBlocking {
        val manager = ServiceManager(InstrumentationRegistry.getInstrumentation().targetContext)
        withContext(Dispatchers.Main) {
            try {
                manager.stopForLogout()
                assertTrue(manager.isServiceConnected.value)
            } finally {
                manager.unbindService()
            }
        }
    }

    // ----- 앞 계정의 삭제 제한 말머리 질문(서비스가 저장해 두었다가 되살린다). 엔진이 요청 전에 거절하므로 디시에는 아무것도 보내지 않는다. -----

    private fun cleanerOf(id: String) = Cleaner().also {
        Cleaner::class.java.getDeclaredField("userId").apply { isAccessible = true }.set(it, id)
    }

    /** 계정 accountA의 질문이 남은 채 서비스가 새로 뜬 상태에서 [block]을 돌린다. */
    private fun withQuestionOfAccountA(block: suspend (ServiceManager) -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // 앞 시험의 서비스가 완전히 내려간 뒤 저장분을 넣어야 새 서비스가 읽는다.
        delay(1_000)
        context.getSharedPreferences("dc_cleaner_service_state", Context.MODE_PRIVATE).edit().putString("restricted_pending",
            encodeRestrictedSnapshot(RestrictedSnapshot("task", listOf(RestrictedGallery("g", "갤", listOf("1", "2"))), emptyMap(), "accountA"))).commit()
        withContext(Dispatchers.Main) {
            val manager = ServiceManager(context)
            try {
                manager.setUiObservationEnabled(true)
                manager.bindService()
                withTimeout(5_000) { manager.restrictedPending.first { it.isNotEmpty() } }
                // 연결 직후 서비스의 첫 값들이 다 전해진 뒤에 누른다(늦게 온 첫 "삭제 중 아님"을 거절로 잘못 보지 않게).
                delay(500)
                block(manager)
            } finally {
                manager.unbindService()
                context.getSharedPreferences("dc_cleaner_service_state", Context.MODE_PRIVATE).edit().remove("restricted_pending").commit()
            }
        }
    }

    private fun ServiceManager.deleteSaved(cleaner: Cleaner) = startDeletion(cleaner, listOf("g"), "posting", mapOf("g" to "갤"),
        recordGuestbookLog = false, deleteQuestionPosts = true, restrictedPostNumbers = listOf("1", "2"))

    @Test fun loginWithAnotherAccountDropsTheOldQuestion() = withQuestionOfAccountA { manager ->
        manager.setCleaner(cleanerOf("accountB"))
        withTimeout(5_000) { manager.restrictedPending.first { it.isEmpty() } }
        assertFalse(manager.answerRestricted("g", true))
        assertFalse(manager.isDeleting.value)
    }

    @Test fun loginWithTheSameAccountKeepsTheQuestion() = withQuestionOfAccountA { manager ->
        manager.setCleaner(cleanerOf("ACCOUNTA"))
        delay(1_000)
        assertEquals(1, manager.restrictedPending.value.size)
        assertTrue(manager.answerRestricted("g", false))
    }

    @Test fun refusedDeletionDoesNotStayDeleting() = withQuestionOfAccountA { manager ->
        assertTrue(manager.deleteSaved(cleanerOf("accountB")))
        withTimeout(5_000) { manager.isDeleting.first { !it } }
        withTimeout(5_000) { manager.errorMessage.first { it != null } }
    }
}
