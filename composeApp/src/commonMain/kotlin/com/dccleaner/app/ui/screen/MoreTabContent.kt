package com.dccleaner.app.ui.screen

import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.runtime.collectAsState
import com.dccleaner.app.dm.LocalDm
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.Forum
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.AppRow
import com.dccleaner.app.ui.theme.IconChip
import com.dccleaner.app.ui.theme.SectionTitle
import com.dccleaner.app.ui.theme.StatusPill
import com.dccleaner.app.ui.theme.dccleanerSwitchColors

/** 더보기에서 여는 기능 하나. */
private class Tool(
    val title: String,
    val description: String,
    val badge: String?,
    val badgeColor: Color,
    val icon: ImageVector,
    val onClick: () -> Unit
)

/** 자주 쓰지 않는 기능과 앱 설정을 모은 탭. 위는 할 수 있는 일을 그림 있는 줄로, 아래는 설정을 회색 그림 줄로 두어 무게를 나눈다. */
@Composable
internal fun MoreTabContent(
    uiColors: UiColors,
    commentCleanerStatus: String?,
    guestbookStatus: String?,
    isDarkTheme: Boolean,
    currentVersion: String,
    onOpenCommentCleaner: () -> Unit,
    onOpenGuestbook: () -> Unit,
    rankingStatus: String?,
    onOpenRanking: () -> Unit,
    userPostsStatus: String?,
    onOpenUserPosts: () -> Unit,
    onDarkThemeChange: (Boolean) -> Unit,
    recordGuestbookLog: Boolean,
    onRecordGuestbookLogChange: (Boolean) -> Unit,
    /** 일반 삭제가 도는 중. 가동 기록은 시작할 때 값으로 정해져 그동안 바꾸지 못하게 한다. */
    deleting: Boolean,
    onOpenManual: () -> Unit,
    /** 운영자에게 문의하는 곳(충전 탭과 같은 카카오톡 오픈채팅)을 연다. */
    onContact: () -> Unit,
    onAppInfo: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onLogout: () -> Unit,
    onOpenDm: () -> Unit = {}
) {
    val features = LocalScreenFeatures.current
    val all = features.moreTools
    val dm = LocalDm.current
    val dmUnread = dm?.state?.collectAsState()?.value?.let { it.unread + it.requests.size } ?: 0
    // 아이폰 사파리판은 댓글 자동 정리가 없고 갤창랭킹은 Userscripts 권한이 있을 때만(features).
    val tools = listOfNotNull(
        if (features.commentCleaner) Tool("댓글 자동 정리", "새로 쓴 내 글에 달린 차단할 댓글을 지워요", commentCleanerStatus,
            if (commentCleanerStatus == COMMENT_CLEANER_STOPPED_BADGE) uiColors.warningText else uiColors.primary,
            Icons.Outlined.AutoDelete, onOpenCommentCleaner) else null,
        if (features.galleryRanking) Tool("갤창랭킹", "갤러리 활동 순위를 만들어요", rankingStatus, uiColors.primary,
            Icons.Outlined.Leaderboard, onOpenRanking) else null,
        if (dm != null) Tool("디엠", "디시 이용자와 1:1로 대화해요", if (dmUnread > 0) "새 글 $dmUnread" else null, uiColors.primary,
            Icons.AutoMirrored.Outlined.Send, onOpenDm) else null,
        if (all) Tool("방명록", "여러 사람의 방명록에 한 번에 글을 남겨요", guestbookStatus, uiColors.primary,
            Icons.Outlined.Forum, onOpenGuestbook) else null,
        if (all) Tool("반고닉 글 찾기", "한 사람이 갤러리에 쓴 글을 모아요", userPostsStatus, uiColors.primary,
            Icons.Outlined.PersonSearch, onOpenUserPosts) else null
    )
    Column {
        if (tools.isNotEmpty()) {
            SectionTitle("기능")
            Spacer(Modifier.height(8.dp))
            // 상태(만드는 중·멈춤)가 제목 옆에 붙고 앱 설정까지 첫 화면에 들어오게 한 카드 안 줄로 둔다.
            AppCard(uiColors, padding = 0.dp) {
                Spacer(Modifier.height(4.dp))
                tools.forEach { tool ->
                    AppRow(uiColors, tool.title, icon = tool.icon, iconTint = uiColors.primary, description = tool.description,
                        badge = tool.badge?.let { { StatusPill(it, tool.badgeColor) } }, onClick = tool.onClick)
                }
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.height(28.dp))
        }

        SectionTitle(if (all || features.guestbookLog) "앱 설정" else "안내")
        Spacer(Modifier.height(8.dp))
        AppCard(uiColors, padding = 0.dp) {
            Spacer(Modifier.height(4.dp))
            if (all) AppRow(uiColors, "다크 모드",
                Modifier.toggleable(value = isDarkTheme, role = Role.Switch, onValueChange = onDarkThemeChange), icon = Icons.Outlined.DarkMode) {
                Switch(checked = isDarkTheme, onCheckedChange = null, colors = dccleanerSwitchColors(uiColors))
            }
            if (features.guestbookLog) AppRow(uiColors, "내 방명록에 기록 남기기",
                Modifier.toggleable(value = recordGuestbookLog, enabled = !deleting, role = Role.Switch, onValueChange = onRecordGuestbookLogChange),
                icon = Icons.Outlined.EditNote,
                description = if (deleting) "지금 삭제가 끝나면 바꿀 수 있어요" else "일반 삭제 뒤 지운 개수를 적어요. 남도\u00A0볼\u00A0수\u00A0있어요") {
                Switch(checked = recordGuestbookLog, onCheckedChange = null, enabled = !deleting, colors = dccleanerSwitchColors(uiColors))
            }
            AppRow(uiColors, "도움말", icon = Icons.AutoMirrored.Outlined.HelpOutline, onClick = onOpenManual)
            if (all) {
                AppRow(uiColors, "문의하기", icon = Icons.Outlined.SupportAgent, onClick = onContact)
                AppRow(uiColors, "앱 정보", icon = Icons.Outlined.Info, onClick = onAppInfo) {
                    Text(currentVersion, style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
                    RowArrow(uiColors)
                }
            }
            AppRow(uiColors, "개인정보처리방침", icon = Icons.Outlined.Shield, onClick = onOpenPrivacy)
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(10.dp))
        AppCard(uiColors, padding = 0.dp) {
            AppRow(uiColors, "로그아웃", icon = Icons.AutoMirrored.Outlined.Logout, iconTint = uiColors.danger, titleColor = uiColors.danger, onClick = onLogout) {}
        }
    }
}

@Composable
private fun RowArrow(uiColors: UiColors) =
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = uiColors.textSecondary.copy(alpha = 0.7f))

/**
 * 로그인 화면 아래 "로그인 없이 쓰기" 묶음. 로그인·쿠키를 쓰지 않는 더보기 화면([NO_LOGIN_SUBPAGES])을 연다.
 * 로그인 폼이 주인공이라 설명 없는 짧은 타일로 둔다(시안 6개 채점 1등을 다듬음, 2026-12-13).
 */
@Composable
internal fun NoLoginToolsSection(
    uiColors: UiColors,
    rankingStatus: String?,
    onOpenRanking: () -> Unit,
    userPostsStatus: String?,
    onOpenUserPosts: () -> Unit
) {
    val features = LocalScreenFeatures.current
    val showRanking = features.galleryRanking
    val showUserPosts = features.moreTools
    if (!showRanking && !showUserPosts) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("로그인 없이 쓰기")
        val ranking: @Composable RowScope.() -> Unit =
            { NoLoginTile(uiColors, Icons.Outlined.Leaderboard, "갤창랭킹", rankingStatus, onOpenRanking) }
        val userPosts: @Composable RowScope.() -> Unit =
            { NoLoginTile(uiColors, Icons.Outlined.PersonSearch, "반고닉 글 찾기", userPostsStatus, onOpenUserPosts) }
        val tiles = listOfNotNull(ranking.takeIf { showRanking }, userPosts.takeIf { showUserPosts })
        if (tiles.size == 1 || LocalDensity.current.fontScale > 1.15f) {
            // 큰 글씨에선 반 칸에 "반고닉 글 / 찾기"가 두 줄로 꺾여 한 줄씩 쌓는다(타일이 하나뿐이어도 한 줄 전체).
            tiles.forEach { tile -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) { tile() } }
        } else if (tiles.isNotEmpty()) {
            // 두 타일 높이를 맞춘다(한쪽에만 "만드는 중"이 붙어도 가지런하게).
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                tiles.forEach { tile -> tile() }
            }
        }
    }
}

@Composable
private fun RowScope.NoLoginTile(uiColors: UiColors, icon: ImageVector, title: String, badge: String?, onClick: () -> Unit) {
    Row(
        Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.large).background(uiColors.card)
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 로그인 버튼이 주인공이라 회색으로 둔다.
        IconChip(icon, Color.Unspecified)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            // 단어 중간에서 끊기지 않게(큰 글씨면 "반고닉 글 / 찾기"처럼 띄어쓰기에서 꺾인다).
            Text(title.keepWords(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (badge != null) Text(badge, style = MaterialTheme.typography.labelSmall, color = uiColors.primary, fontWeight = FontWeight.SemiBold)
        }
    }
}
