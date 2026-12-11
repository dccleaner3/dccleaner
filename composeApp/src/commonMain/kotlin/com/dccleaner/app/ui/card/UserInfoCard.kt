package com.dccleaner.app.ui.card

import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.model.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun UserInfoCard(
    uiColors: UiColors,
    loginInfo: UserInfo,
    profileImage: ImageBitmap? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (profileImage != null) {
            Image(profileImage, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)))
        } else {
            Icon(Icons.Default.AccountCircle, contentDescription = null, tint = uiColors.textSecondary,
                modifier = Modifier.size(48.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(loginInfo.nickname, style = MaterialTheme.typography.titleMedium)
            Text("게시글 ${withCommas(loginInfo.article_num)} · 댓글 ${withCommas(loginInfo.comment_num)}".keepWords(),
                style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
            // 막힌 동안 위 숫자는 마지막으로 읽은 값(처음 로그인이면 "알 수 없음")이다.
            gallogBlockedMinutes()?.let { minutes ->
                Text("갤로그가 잠시 막혔어요(약 ${minutes}분)".keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.warningText)
            }
        }
    }
}

/** 디시가 주는 개수 글자("15204")에 쉼표를 넣는다. 빈 글자(갤로그가 막혀 못 읽음)는 "알 수 없음", 그 밖에 숫자가 아니면 그대로. */
internal fun withCommas(count: String): String =
    if (count.isBlank()) "알 수 없음" else count.trim().toLongOrNull()?.let { formatNumber(it) } ?: count

/** 디시가 갤로그를 막아 쉬는 중이면 남은 분(올림), 아니면 null. 시간이 지나면 저절로 바뀐다. */
@Composable
expect fun gallogBlockedMinutes(): Int?
