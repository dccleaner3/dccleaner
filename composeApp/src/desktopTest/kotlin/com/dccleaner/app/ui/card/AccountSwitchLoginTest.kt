package com.dccleaner.app.ui.card

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.dccleaner.app.model.SavedAccount
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.theme.DccleanerTheme
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 계정 목록에서 고르고 로그아웃한 뒤 뜬 로그인 화면이 그 계정으로 한 번만 로그인한다. */
@OptIn(ExperimentalComposeUiApi::class)
class AccountSwitchLoginTest {
    private var accounts by mutableStateOf(emptyList<SavedAccount>())
    private var expired by mutableStateOf(false)
    private val asked = mutableListOf<String>()

    @AfterTest fun clear() = AccountSwitch.set(null)

    private fun shown(block: (render: () -> Unit) -> Unit) = ImageComposeScene(width = 360, height = 700, density = Density(1f)) {
        DccleanerTheme(darkTheme = false) {
            LoginCard(dccleanerUiColors(false), accounts, "", {}, "", {}, saveLogin = true, onSaveLoginChange = {}, isLoggingIn = false, sessionExpired = expired,
                onSavedAccountClick = { asked += "칸 ${it.id}" }, onDeleteSavedAccountClick = {}, onLoginClick = { asked += "로그인" })
        }
    }.use { scene ->
        var frame = 0L
        block { repeat(5) { scene.render(frame++ * 16_000_000L) } }
    }

    /** 안드로이드는 화면을 새로 열어 저장된 계정이 늦게 읽힌다. */
    @Test fun waitsForTheSavedAccountsThenLogsInOnce() {
        AccountSwitch.set(AccountSwitch.Next("b"))
        shown { render ->
            render(); assertEquals(emptyList(), asked)
            accounts = listOf(SavedAccount("a", "pw"), SavedAccount("b", "pw")); render()
            assertEquals(listOf("칸 b", "로그인"), asked)
            accounts = accounts.take(1); render(); accounts = accounts + SavedAccount("b", "pw"); render()
            assertEquals(2, asked.size, "또 로그인함")
        }
    }

    @Test fun accountWithoutPasswordOnlyFillsTheId() {
        accounts = listOf(SavedAccount("b", ""))
        AccountSwitch.set(AccountSwitch.Next("b"))
        shown { render -> render(); assertEquals(listOf("칸 b"), asked) }
    }

    /** 로그인이 풀려 로그인 화면이 이미 떠 있는데 "계정을 바꿀까요?"에서 바꾸기를 눌렀다. */
    @Test fun choosingAfterTheSessionExpiredStillLogsIn() {
        accounts = listOf(SavedAccount("b", "pw")); expired = true
        shown { render ->
            render()
            AccountSwitch.set(AccountSwitch.Next("b")); expired = false; render()
            assertEquals(listOf("칸 b", "로그인"), asked)
        }
    }

    @Test fun expiredSessionForgetsAnOldChoice() {
        accounts = listOf(SavedAccount("b", "pw")); expired = true
        AccountSwitch.set(AccountSwitch.Next("b"))
        shown { render -> render(); assertEquals(emptyList(), asked); assertNull(AccountSwitch.peek()) }
    }
}
