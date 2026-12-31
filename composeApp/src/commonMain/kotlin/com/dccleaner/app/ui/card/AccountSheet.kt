package com.dccleaner.app.ui.card

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.SavedAccount
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.model.hasSameId
import com.dccleaner.app.ui.screen.SheetHeader
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.IconChip
import com.dccleaner.app.ui.theme.PickMark
import com.dccleaner.app.ui.screen.SheetTopSpacer
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/**
 * 계정 목록에서 고른 다음 계정. 로그아웃하면 로그인 화면이 이것을 보고 그 계정 줄을 대신 누른다.
 * 안드로이드는 로그아웃하면 화면을 새로 열어서 화면 상태가 아니라 여기(메모리)에 둔다. 비밀번호는 담지 않는다.
 */
object AccountSwitch {
    /** [id]가 null이면 다른 계정으로 로그인(칸을 편다). */
    class Next(val id: String?) { internal val at = TimeSource.Monotonic.markNow() }

    private var next: Next? = null

    /** null이면 그냥 로그아웃이라 앞서 고른 것을 잊는다. */
    fun set(next: Next?) { this.next = next }

    /** 로그아웃에 실패해 남은 것이 한참 뒤 로그인 화면에서 저절로 로그인하지 않게 1분만 쓴다. */
    fun peek(): Next? = next?.takeIf { it.at.elapsedNow() < 1.minutes }

    fun take(): Next? = peek().also { next = null }
}

/** 제목 줄의 계정을 누르면 뜨는 목록. [onSwitch]에 null을 주면 다른 계정으로 로그인. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(uiColors: UiColors, current: UserInfo, currentImage: ImageBitmap?, savedAccounts: List<SavedAccount>, accountImage: @Composable (String) -> ImageBitmap?,
                 onSwitch: (String?) -> Unit, onLogout: () -> Unit, onDismiss: () -> Unit) =
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false, dragHandle = SheetTopSpacer, containerColor = uiColors.background) {
        AccountSheetContent(uiColors, current, currentImage, savedAccounts, accountImage, onSwitch, onLogout, onDismiss)
    }

@Composable
internal fun AccountSheetContent(uiColors: UiColors, current: UserInfo, currentImage: ImageBitmap?, savedAccounts: List<SavedAccount>, accountImage: @Composable (String) -> ImageBitmap?,
                                 onSwitch: (String?) -> Unit, onLogout: () -> Unit, onDismiss: () -> Unit) =
    Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        SheetHeader("계정", null, onDismiss)
        Spacer(Modifier.height(8.dp))
        AppCard(uiColors, padding = 0.dp) {
            Spacer(Modifier.height(8.dp))
            AccountRow(uiColors, current.userId, current.nickname, currentImage, picked = true, onClick = onDismiss, onClickLabel = "닫기") {
                PickMark(uiColors, selected = true, modifier = Modifier.padding(end = 12.dp))
            }
            savedAccounts.filterNot { it.hasSameId(current.userId) }.forEach { account ->
                AccountRow(uiColors, account.id, account.nickname, accountImage(account.id), picked = false, onClick = { onSwitch(account.id) }, onClickLabel = "이 계정으로 바꾸기")
            }
            AccountActionRow(Icons.Default.Add, "다른 계정으로 로그인", uiColors.primary) { onSwitch(null) }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(10.dp))
        AppCard(uiColors, padding = 0.dp) {
            Spacer(Modifier.height(4.dp))
            AccountActionRow(Icons.AutoMirrored.Outlined.Logout, "로그아웃", uiColors.danger, onLogout)
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(24.dp))
    }

/** 계정 한 줄(로그인 화면의 저장된 계정과 계정 목록이 같이 쓴다). [status]가 있으면 닉네임 대신 파랗게 보인다. */
@Composable
internal fun AccountRow(uiColors: UiColors, id: String, nickname: String, image: ImageBitmap?, picked: Boolean, onClick: () -> Unit, onClickLabel: String,
                        enabled: Boolean = true, status: String? = null, trailing: @Composable () -> Unit = {}) =
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, onClickLabel = onClickLabel, onClick = onClick)
            .semantics { selected = picked }
            .background(if (picked) uiColors.primary.copy(alpha = 0.08f) else Color.Transparent)
            .heightIn(min = 60.dp)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (image != null) ProfileImage(uiColors, image, 36.dp)
        else IconChip(Icons.Default.Person, if (picked || status != null) uiColors.primary else Color.Unspecified, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(id, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            (status ?: nickname).takeIf { it.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = if (status != null) uiColors.primary else uiColors.textSecondary)
            }
        }
        trailing()
    }

@Composable
internal fun AccountActionRow(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) =
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconChip(icon, color, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = color)
    }
