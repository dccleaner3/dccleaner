package com.dccleaner.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.dccleanerSwitchColors

/** 자주 쓰지 않는 기능과 앱 설정을 모은 탭. 댓글 자동 정리·방명록은 여기서 들어간다. */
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
    recapStatus: String?,
    /** null이면 리캡 줄을 숨긴다(정해진 기간 밖). */
    onOpenRecap: (() -> Unit)?,
    onDarkThemeChange: (Boolean) -> Unit,
    onOpenManual: () -> Unit,
    /** 운영자에게 문의하는 곳(충전 탭과 같은 카카오톡 오픈채팅)을 연다. */
    onContact: () -> Unit,
    onAppInfo: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onLogout: () -> Unit
) {
    val features = LocalScreenFeatures.current
    val all = features.moreTools
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 아이폰 사파리판은 댓글 자동 정리가 없고 갤창랭킹은 Userscripts 권한이 있을 때만(features). 줄 사이 선은 보이는 줄 사이에만.
        val rows = buildList<@Composable () -> Unit> {
            if (features.commentCleaner) add {
                MoreRow(uiColors, Icons.Outlined.AutoDelete, uiColors.primary, "댓글 자동 정리",
                    "새로 쓴 내 글에 달린 차단할 댓글을 지워요", badge = commentCleanerStatus, onClick = onOpenCommentCleaner,
                    badgeColor = if (commentCleanerStatus == COMMENT_CLEANER_STOPPED_BADGE) uiColors.warningText else uiColors.primary)
            }
            // 아이콘 색끼리 모이게(파랑 셋, 초록 둘) 갤창랭킹·리캡을 방명록 앞에 둔다.
            if (features.galleryRanking) add {
                MoreRow(uiColors, Icons.Outlined.Leaderboard, uiColors.primary, "갤창랭킹",
                    "갤러리 활동 순위를 만들어요", badge = rankingStatus, onClick = onOpenRanking)
            }
            if (onOpenRecap != null) add {
                MoreRow(uiColors, Icons.Outlined.AutoAwesome, uiColors.primary, "내 디시 리캡",
                    "한 해 동안 쓴 글·댓글을 카드로 돌아봐요", badge = recapStatus, onClick = onOpenRecap)
            }
            if (all) add {
                MoreRow(uiColors, Icons.Outlined.Forum, uiColors.success, "방명록",
                    "여러 사람의 방명록에 한 번에 글을 남겨요", badge = guestbookStatus, onClick = onOpenGuestbook)
            }
            if (all) add {
                MoreRow(uiColors, Icons.Outlined.PersonSearch, uiColors.success, "반고닉 글 찾기",
                    "한 사람이 갤러리에 쓴 글을 모아요", badge = userPostsStatus, onClick = onOpenUserPosts)
            }
        }
        if (rows.isNotEmpty()) {
            SectionLabel("기능", uiColors)
            MoreCard(uiColors) {
                rows.forEachIndexed { index, row ->
                    if (index > 0) RowDivider(uiColors)
                    row()
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel(if (all) "앱 설정" else "안내", uiColors)
        MoreCard(uiColors) {
            if (all) {
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(value = isDarkTheme, role = Role.Switch, onValueChange = onDarkThemeChange)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconBadge(Icons.Outlined.DarkMode, uiColors.textSecondary)
                    Spacer(Modifier.width(14.dp))
                    Text("다크 모드", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = isDarkTheme, onCheckedChange = null, colors = dccleanerSwitchColors(uiColors))
                }
                RowDivider(uiColors)
            }
            MoreRow(uiColors, Icons.AutoMirrored.Outlined.HelpOutline, uiColors.textSecondary, "도움말", onClick = onOpenManual)
            if (all) {
                RowDivider(uiColors)
                MoreRow(uiColors, Icons.Outlined.SupportAgent, uiColors.textSecondary, "문의하기", onClick = onContact)
                RowDivider(uiColors)
                MoreRow(uiColors, Icons.Outlined.Info, uiColors.textSecondary, "앱 정보", trailing = currentVersion, onClick = onAppInfo)
            }
            RowDivider(uiColors)
            MoreRow(uiColors, Icons.Outlined.Shield, uiColors.textSecondary, "개인정보처리방침", onClick = onOpenPrivacy)
        }

        Spacer(Modifier.height(12.dp))
        MoreCard(uiColors) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onLogout).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconBadge(Icons.AutoMirrored.Outlined.Logout, uiColors.danger)
                Spacer(Modifier.width(14.dp))
                Text("로그아웃", color = uiColors.danger, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
internal fun SectionLabel(text: String, uiColors: UiColors) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
        color = uiColors.textSecondary, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
}

@Composable
private fun MoreCard(uiColors: UiColors, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = uiColors.card), shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()) {
        Column { content() }
    }
}

@Composable
private fun RowDivider(uiColors: UiColors) {
    // 아이콘 오른쪽부터 그어 같은 묶음 안의 줄임을 보여 준다.
    HorizontalDivider(Modifier.padding(start = 66.dp, end = 16.dp), color = uiColors.outline)
}

@Composable
private fun IconBadge(icon: ImageVector, tint: Color) {
    Box(Modifier.size(36.dp).background(tint.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun MoreRow(
    uiColors: UiColors,
    icon: ImageVector,
    tint: Color,
    title: String,
    description: String? = null,
    badge: String? = null,
    trailing: String? = null,
    onClick: (() -> Unit)?,
    badgeColor: Color = uiColors.primary
) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBadge(icon, tint)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            // 큰 글씨에서 자리가 모자라면 배지가 아랫줄로 내려간다(배지가 '찾…'으로 잘리거나 제목이 단어 중간에서 끊기지 않게).
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (description != null) FontWeight.SemiBold else null)
                if (badge != null) {
                    Text(
                        badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.background(badgeColor.copy(alpha = 0.1f), RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            if (description != null) Text(description.keepWords(), style = MaterialTheme.typography.bodySmall,
                color = uiColors.textSecondary)
        }
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
            Spacer(Modifier.width(4.dp))
        }
        if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = uiColors.textSecondary)
    }
}

/**
 * 로그인 화면 아래 "로그인 없이 쓰기" 묶음. 로그인·쿠키를 쓰지 않는 더보기 화면([NO_LOGIN_SUBPAGES])을 연다.
 * 로그인 폼이 주인공이라 설명 없는 짧은 타일로 두고, 리캡 기간엔 리캡만 한 줄 전체로 파랗게 세운다(시안 6개 채점 1등을 다듬음, 2026-12-13).
 */
@Composable
internal fun NoLoginToolsSection(
    uiColors: UiColors,
    rankingStatus: String?,
    onOpenRanking: () -> Unit,
    userPostsStatus: String?,
    onOpenUserPosts: () -> Unit,
    recapStatus: String? = null,
    /** 리캡 기간(12월 1일~1월 10일)이나 만드는 중일 때만. null이면 타일을 숨긴다. */
    onOpenRecap: (() -> Unit)? = null
) {
    val features = LocalScreenFeatures.current
    val showRanking = features.galleryRanking
    val showUserPosts = features.moreTools
    if (!showRanking && !showUserPosts && onOpenRecap == null) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("로그인 없이 쓰기", uiColors)
        if (onOpenRecap != null) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) { NoLoginTile(uiColors, Icons.Outlined.AutoAwesome, "내 디시 리캡", recapStatus, strong = true, onOpenRecap) }
        val ranking: @Composable RowScope.() -> Unit =
            { NoLoginTile(uiColors, Icons.Outlined.Leaderboard, "갤창랭킹", rankingStatus, strong = false, onOpenRanking) }
        val userPosts: @Composable RowScope.() -> Unit =
            { NoLoginTile(uiColors, Icons.Outlined.PersonSearch, "반고닉 글 찾기", userPostsStatus, strong = false, onOpenUserPosts) }
        val tiles = listOfNotNull(ranking.takeIf { showRanking }, userPosts.takeIf { showUserPosts })
        if (tiles.size == 1 || LocalDensity.current.fontScale > 1.15f) {
            // 큰 글씨에선 반 칸에 "반고닉 글 / 찾기"가 두 줄로 꺾여 한 줄씩 쌓는다(타일이 하나뿐이어도 한 줄 전체).
            tiles.forEach { tile -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) { tile() } }
        } else if (tiles.isNotEmpty()) {
            // 두 타일 높이를 맞춘다(한쪽에만 "만드는 중"이 붙어도 가지런하게).
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tiles.forEach { tile -> tile() }
            }
        }
    }
}

@Composable
private fun RowScope.NoLoginTile(uiColors: UiColors, icon: ImageVector, title: String, badge: String?, strong: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = if (strong) uiColors.primary.copy(alpha = 0.1f) else uiColors.card),
        shape = RoundedCornerShape(16.dp),
        // 어두운 테마에서 연한 파랑 바탕이 다른 타일과 잘 구분되지 않아 테두리를 더한다.
        border = if (strong) androidx.compose.foundation.BorderStroke(1.dp, uiColors.primary.copy(alpha = 0.35f)) else null,
        modifier = Modifier.weight(1f).fillMaxHeight()
    ) {
        Row(Modifier.fillMaxSize().heightIn(min = 56.dp).padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            // 로그인 버튼이 주인공이라 리캡(기간 한정) 말고는 회색 작은 아이콘으로 낮춘다(반 칸에서 이름이 한 줄에 들게).
            if (strong) IconBadge(icon, uiColors.primary)
            else Icon(icon, contentDescription = null, tint = uiColors.textSecondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(if (strong) 10.dp else 8.dp))
            Column(Modifier.weight(1f)) {
                // 단어 중간에서 끊기지 않게(큰 글씨면 "반고닉 글 / 찾기"처럼 띄어쓰기에서 꺾인다).
                Text(title.keepWords(), style = if (strong) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (strong) uiColors.primary else Color.Unspecified)
                if (badge != null) Text(badge, style = MaterialTheme.typography.labelSmall, color = uiColors.primary,
                    fontWeight = FontWeight.SemiBold)
            }
            if (strong) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = uiColors.primary)
        }
    }
}
