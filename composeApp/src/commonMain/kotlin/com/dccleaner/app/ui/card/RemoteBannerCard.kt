package com.dccleaner.app.ui.card

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.RemoteBannerConfig
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.theme.IconChip

@Composable
fun RemoteBannerCard(
    banner: RemoteBannerConfig,
    uiColors: UiColors,
    onAction: (String) -> Unit,
    onDismiss: () -> Unit
) {
    // 띠는 흰 카드로 두고 종류는 그림 색으로만 나눈다. 원격에서 바탕·글자색을 정하면 그 색을 그대로 쓴다.
    val customText = parseHexColor(banner.textColor)
    val customBackground = parseHexColor(banner.backgroundColor)
    val contentColor = customText ?: MaterialTheme.colorScheme.onSurface
    val iconTint = when {
        customText != null || customBackground != null -> contentColor
        banner.type == "warning" -> uiColors.warningText
        banner.type == "ad" -> uiColors.primary
        else -> Color.Unspecified
    }
    val actionColor = if (customText == null && customBackground == null) uiColors.primary else contentColor
    var expanded by remember(banner.id) { mutableStateOf(false) }
    var textOverflows by remember(banner.id) { mutableStateOf(false) }

    val hasActions = textOverflows || expanded || banner.actionUrl != null
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(customBackground ?: uiColors.card)) {
    Column(Modifier.padding(start = 14.dp, end = if (banner.dismissible) 52.dp else 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 14.dp)) { IconChip(Icons.Default.Campaign, iconTint) }
            Spacer(Modifier.width(12.dp))
            Text(
                // 낱말 가운데("다/시")에서 줄이 바뀌지 않게(그림 글자 묶음은 그대로 둔다).
                text = banner.text.keepBannerWords(),
                modifier = Modifier.weight(1f).padding(top = 17.dp, bottom = if (hasActions) 2.dp else 17.dp),
                color = contentColor,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = if (expanded || banner.type == "warning") Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    if (!expanded) textOverflows = result.hasVisualOverflow
                }
            )
        }
        if (hasActions) {
            // 단추 글자를 위 글의 왼쪽 끝에 맞춘다(그림 28 + 간격 12).
            FlowRow(Modifier.padding(start = 40.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                banner.actionUrl?.let { actionUrl ->
                    TextButton(onClick = { onAction(actionUrl) }, contentPadding = PaddingValues(0.dp)) {
                        Text(banner.actionText ?: "자세히", color = actionColor, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (textOverflows || expanded) TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (expanded) "접기" else "펼치기", color = contentColor.copy(alpha = 0.75f), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    // 닫기 누르는 자리(48dp)가 글 아래 여백을 늘리지 않게 카드 위에 얹는다.
    if (banner.dismissible) IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp)) {
        Icon(Icons.Default.Close, contentDescription = "배너 닫기", tint = contentColor.copy(alpha = 0.6f), modifier = Modifier.size(20.dp))
    }
    }
}

/** [com.dccleaner.app.ui.dialog.keepWords]와 같되, 그림 글자(대리 쌍·이음 글자·모양 고르기) 사이엔 넣지 않는다(원격 글은 그림 글자가 들어올 수 있다). */
internal fun String.keepBannerWords(): String = split(' ').joinToString(" ") { w ->
    buildString { w.forEachIndexed { i, c -> if (i > 0 && c.joins() && w[i - 1].joins()) append('\u2060'); append(c) } }
}

private fun Char.joins() = !isSurrogate() && this != '\u200D' && this != '\n' && this !in '\uFE00'..'\uFE0F' && this != '\u20E3'

private fun parseHexColor(value: String?): Color? {
    val hex = value?.trim()?.removePrefix("#") ?: return null
    if (hex.length != 6 && hex.length != 8) return null
    val parsed = hex.toULongOrNull(16) ?: return null
    val argb = if (hex.length == 6) 0xFF000000uL or parsed else parsed
    return Color(argb.toUInt().toInt())
}
