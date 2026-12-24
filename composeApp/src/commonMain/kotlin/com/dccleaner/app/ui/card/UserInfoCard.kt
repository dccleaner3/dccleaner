package com.dccleaner.app.ui.card

import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.model.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 막힌 동안 글·댓글 수는 마지막으로 읽은 값(처음 로그인이면 "알 수 없음")이다. 막히지 않았으면 아무것도 그리지 않는다. */
@Composable
fun GallogBlockedLine(uiColors: UiColors, modifier: Modifier = Modifier) {
    gallogBlockedMinutes()?.let { minutes ->
        Text("갤로그가 잠시 막혔어요(약 ${minutes}분)".keepWords(), modifier, style = MaterialTheme.typography.bodySmall, color = uiColors.warningText)
    }
}

/** 제목 줄 오른쪽의 계정. 글·댓글 수는 클리너 탭 "무엇을 지울까요" 줄에 있어 이름만 둔다. */
@Composable
fun AccountChip(uiColors: UiColors, nickname: String, profileImage: ImageBitmap?, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        Text(nickname, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        ProfileImage(uiColors, profileImage, 36.dp)
    }
}

@Composable
internal fun ProfileImage(uiColors: UiColors, image: ImageBitmap?, size: Dp) {
    if (image != null) Image(image, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(MaterialTheme.shapes.small))
    else Box(Modifier.size(size).background(uiColors.primary.copy(alpha = 0.12f), MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.Person, contentDescription = null, tint = uiColors.primary, modifier = Modifier.size(size * 0.6f))
    }
}

/** 디시가 주는 개수 글자("15204")에 쉼표를 넣는다. 빈 글자(갤로그가 막혀 못 읽음)는 "알 수 없음", 그 밖에 숫자가 아니면 그대로. */
internal fun withCommas(count: String): String =
    if (count.isBlank()) "알 수 없음" else count.trim().toLongOrNull()?.let { formatNumber(it) } ?: count

/** 디시가 갤로그를 막아 쉬는 중이면 남은 분(올림), 아니면 null. 시간이 지나면 저절로 바뀐다. */
@Composable
expect fun gallogBlockedMinutes(): Int?
