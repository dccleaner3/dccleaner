package com.dccleaner.app.ui.theme

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import kotlin.time.TimeSource
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.keepWords

// 화면들이 같이 쓰는 부품. 카드·버튼·줄을 화면마다 따로 만들지 않고 여기 것을 쓴다.

/** 흰 카드. 테두리·그림자 없이 바탕색 차이로만 띄운다. */
@Composable
fun AppCard(uiColors: UiColors, modifier: Modifier = Modifier, padding: Dp = 20.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(uiColors.card).padding(padding), content = content)
}

/** 카드 밖 구역 제목. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground, modifier = modifier.padding(start = 4.dp))
}

/** 옅은 바탕의 작은 그림. [tint]를 안 주면 회색. 진한 바탕([background])은 초고속 하나에만 쓴다. */
@Composable
fun IconChip(icon: ImageVector, tint: Color = Color.Unspecified, background: Brush? = null, size: Dp = 28.dp) {
    val glyph = tint.takeOrElse { MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f) }
    val fill = background ?: SolidColor(if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f) else tint.copy(alpha = 0.12f))
    Box(Modifier.size(size).background(fill, RoundedCornerShape(size * 0.32f)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = glyph, modifier = Modifier.size(size * 0.6f))
    }
}

/** 고른 표시. 여러 개를 고르는 곳([multiple])은 네모, 하나만 고르는 곳은 원. 누르는 일은 줄·타일이 맡는다. */
@Composable
fun PickMark(uiColors: UiColors, selected: Boolean, multiple: Boolean = false, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val icon = when {
        multiple -> if (selected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank
        else -> if (selected) Icons.Filled.CheckCircle else Icons.Outlined.Circle
    }
    Icon(icon, contentDescription = null, tint = if (selected) uiColors.primary else uiColors.textSecondary.copy(alpha = 0.6f), modifier = modifier.size(size))
}

/** 고른 타일·줄의 바탕. 아주 옅은 파랑. */
fun pickedBackground(uiColors: UiColors, selected: Boolean): Color =
    if (selected) uiColors.primary.copy(alpha = 0.05f).compositeOver(uiColors.card) else uiColors.card

/** 화면에 하나뿐인 주 버튼. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false,
                  /** 두 버튼을 나란히 둘 때 옆 여백을 줄인다. */ tight: Boolean = false) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = 56.dp), enabled = enabled, shape = MaterialTheme.shapes.medium, elevation = null,
        colors = if (danger) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
            else ButtonDefaults.buttonColors(),
        contentPadding = PaddingValues(horizontal = if (tight) 12.dp else 16.dp)) {
        // 큰 글씨에서 낱말 중간에 꺾이지 않게 한 줄에 맞춰 줄인다.
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize))
    }
}

/** 보조 버튼. 옅은 회색 바탕, 테두리 없음. [compact]는 카드 안 작은 버튼. */
@Composable
fun SoftButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, compact: Boolean = false,
               color: Color = Color.Unspecified, tight: Boolean = false) {
    val content = color.takeOrElse { MaterialTheme.colorScheme.onSurface }
    Button(onClick = onClick, modifier = modifier.heightIn(min = if (compact) 40.dp else 56.dp), enabled = enabled,
        shape = if (compact) MaterialTheme.shapes.small else MaterialTheme.shapes.medium, elevation = null,
        colors = ButtonDefaults.buttonColors(containerColor = content.copy(alpha = if (color == Color.Unspecified) 0.06f else 0.1f), contentColor = content),
        contentPadding = if (compact) PaddingValues(horizontal = 14.dp, vertical = 8.dp) else if (tight) PaddingValues(horizontal = 8.dp) else ButtonDefaults.ContentPadding) {
        // 작은 버튼은 글이 길 수 있어 두 줄까지 가고, 큰 버튼은 한 줄에 맞춰 줄인다.
        // 낱말 중간에서 꺾이지 않게 넣은 숨은 글자는 화면에만 두고, 화면 읽기·기기 시험에는 원래 글을 준다.
        if (compact) Text(text.keepWords(), Modifier.clearAndSetSemantics { this.text = AnnotatedString(text.replace("\u2060", "")) },
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        else Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize))
    }
}

/** 카드 안 한 줄: 그림, 제목(+알약), 짧은 설명, 오른쪽 값이나 화살표. 줄 사이 선은 긋지 않고 높이로 나눈다. */
@Composable
fun AppRow(
    uiColors: UiColors,
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = Color.Unspecified,
    description: String? = null,
    badge: (@Composable () -> Unit)? = null,
    titleColor: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    /** 값·스위치. 없고 누를 수 있으면 화살표를 둔다. */
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 60.dp).padding(start = if (icon != null) 16.dp else 20.dp, end = if (icon != null) 14.dp else 20.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            IconChip(icon, iconTint, size = 36.dp)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            // 큰 글씨에서 자리가 모자라면 알약이 아랫줄로 내려간다.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(title.keepWords(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = titleColor)
                badge?.invoke()
            }
            description?.let { Text(it.keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary) }
        }
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
        else if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = uiColors.textSecondary.copy(alpha = 0.7f))
    }
}

/** 창이 뜬 직후의 누름을 버리는 시간. 그 전에는 무엇을 묻는지 읽고 누른 것일 수 없다. */
internal const val EARLY_PRESS_MILLIS = 700L

/**
 * 창·시트의 되돌리기 어려운 버튼에 쓴다. 창은 누른 버튼과 같은 자리에 뜰 때가 있어, 두 번 누르면 보지도 않은 창의
 * "삭제 시작"까지 눌렸다(2026-12-25 맥 앱). 뜬 직후의 누름은 버린다.
 */
@Composable
internal fun ignoringEarlyPress(action: () -> Unit): () -> Unit {
    val shownAt = remember { TimeSource.Monotonic.markNow() }
    return { if (shownAt.elapsedNow().inWholeMilliseconds >= EARLY_PRESS_MILLIS) action() }
}

/**
 * 확인 창 아래 버튼 두 개(왼쪽 그만두기, 오른쪽 하기). AlertDialog의 confirmButton 자리에 통째로 넣는다. 좁거나 큰 글씨면 위아래로 쌓는다.
 * 창이 열린 채 버튼 글이 길어질 수 있으면 [longest]에 가장 긴 두 글의 글자 수 합을 준다(배치가 바뀌어 다른 버튼을 누르지 않게).
 */
@Composable
fun DialogButtons(confirm: String, onConfirm: () -> Unit, dismiss: String? = null, onDismiss: () -> Unit = {}, danger: Boolean = false,
                  longest: Int = confirm.length + (dismiss?.length ?: 0)) {
    val confirmed = ignoringEarlyPress(onConfirm)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 버튼이 하나면 닫기뿐이라 바로 받는다.
        if (dismiss == null) PrimaryButton(confirm, onConfirm, Modifier.fillMaxWidth(), danger = danger)
        else if (maxWidth / LocalDensity.current.fontScale >= 228.dp && maxOf(confirm.length, dismiss.length) <= 8 ||
            // 큰 글씨의 짧은 두 낱말처럼 글자 수로 보아 한 줄에 다 들어가면 나란히 둔다.
            longest * 17 * LocalDensity.current.fontScale <= maxWidth.value - 56) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton(dismiss, onDismiss, Modifier.weight(1f), tight = true)
            // 글이 더 긴 주 버튼("4명에게 보내기")은 넓게.
            PrimaryButton(confirm, confirmed, Modifier.weight(if (confirm.length > dismiss.length) 1.5f else 1f), danger = danger, tight = true)
        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(confirm, confirmed, Modifier.fillMaxWidth(), danger = danger)
            SoftButton(dismiss, onDismiss, Modifier.fillMaxWidth())
        }
    }
}

/** 작은 상태 알약("만드는 중"). */
@Composable
fun StatusPill(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1,
        // 좁은 폭·큰 글씨에서 "보내는 중 1,204/3,000"의 숫자가 잘리지 않게 줄인다.
        autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = MaterialTheme.typography.labelSmall.fontSize),
        modifier = Modifier.background(color.copy(alpha = 0.1f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp))
}
