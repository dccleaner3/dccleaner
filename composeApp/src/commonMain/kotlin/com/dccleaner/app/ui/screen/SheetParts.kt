package com.dccleaner.app.ui.screen

import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.theme.PrimaryButton
import com.dccleaner.app.ui.theme.dccleanerSwitchColors

/**
 * 바텀시트 본문 높이. 시트 끌기를 끄고 손잡이 대신 [SheetTopSpacer]를 쓰므로 그만큼을 뺀 창 높이의 약 90%다.
 * 시트 끌기를 켜 두면 시트가 화면 꼭대기에 닿지 않은 상태에서 위로 쓸어 올릴 때
 * 안쪽 스크롤과 시트 끌기가 서로 넘겨받으며 위아래로 끝없이 흔들린다(Material3 ModalBottomSheet).
 * 그래서 모든 시트는 sheetGesturesEnabled = false로 열고, X·완료 버튼으로 닫는다.
 */
@Composable
internal fun Modifier.sheetHeight(): Modifier {
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    return height(windowHeight * 0.9f - 20.dp)
}

/** 끌 수 없는 시트이므로 손잡이 대신 같은 높이의 여백만 둔다. */
internal val SheetTopSpacer: @Composable () -> Unit = {
    Spacer(Modifier.height(20.dp))
    DisposableEffect(Unit) { onDispose { sheetClosedAt = TimeSource.Monotonic.markNow() } }
}

/** 마지막 시트가 닫힌 때. 모든 시트가 [SheetTopSpacer]를 쓴다. */
private var sheetClosedAt: TimeMark? = null

/**
 * 시트의 "완료"·X를 두 번 누르면 둘째 누름이 뒤 화면의 탭·체크에 들어갔다(2026-12-25 아이폰·안드로이드).
 * 뒤 화면에 달아, 시트가 닫힌 직후 시작한 누름은 뗄 때까지 받지 않는다.
 */
internal fun Modifier.ignoringPressAfterSheet(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        var skipping = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && !skipping)
                skipping = sheetClosedAt?.let { it.elapsedNow() < SHEET_CLOSED_PAUSE } == true
            if (skipping) event.changes.forEach { it.consume() }
            if (event.changes.none { it.pressed }) skipping = false
        }
    }
}

private val SHEET_CLOSED_PAUSE = 500.milliseconds

/** 시트들이 같이 쓰는 틀: 위 고정 영역, 스크롤 본문, 아래 고정 완료 바. */
@Composable
internal fun SheetLayout(
    bottomBar: @Composable () -> Unit,
    fixedTop: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxWidth().sheetHeight().navigationBarsPadding().imePadding()) {
        if (fixedTop != null) Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), content = fixedTop)
        val scroll = rememberScrollState()
        Column(
            // 아래에 더 있으면 끝을 흐려 알린다.
            Modifier.fillMaxWidth().weight(1f).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                drawContent()
                if (scroll.canScrollForward) {
                    val top = size.height - 24.dp.toPx()
                    drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), top, size.height), Offset(0f, top), blendMode = BlendMode.DstIn)
                }
            }.verticalScroll(scroll).padding(horizontal = 20.dp)
        ) {
            content()
            Spacer(Modifier.height(24.dp))
        }
        bottomBar()
    }
}

@Composable
internal fun SheetHeader(title: String, subtitle: String?, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "닫기") }
    }
}

@Composable
internal fun SheetSectionTitle(
    title: String,
    trailing: String? = null,
    onTrailingClick: () -> Unit = {},
    uiColors: UiColors? = null,
    trailingEnabled: Boolean = true
) {
    Row(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (trailing != null) {
            // 버튼이 생기거나 사라져도 아래 내용이 들썩이지 않게 줄 높이에 넣지 않고(누르는 영역은 그대로),
            // 글자 오른쪽 끝을 본문 오른쪽 끝에 맞춘다.
            TextButton(
                onClick = onTrailingClick,
                enabled = trailingEnabled,
                modifier = Modifier.offset(x = 12.dp).layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minHeight = 0))
                    layout(placeable.width, 0) { placeable.place(0, -placeable.height / 2) }
                }
            ) {
                Text(trailing, color = if (trailingEnabled) uiColors?.primary ?: Color.Unspecified else Color.Unspecified)
            }
        }
    }
}

/** 시트 맨 위의 켜기/끄기 줄. 줄 전체를 눌러도 바뀐다. */
@Composable
internal fun SheetSwitchRow(
    uiColors: UiColors,
    checked: Boolean,
    title: String,
    subtitle: String?,
    onCheckedChange: (Boolean) -> Unit,
    subtitleColor: Color = Color.Unspecified,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                color = if (enabled) Color.Unspecified else uiColors.textSecondary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = subtitleColor.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant })
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, colors = dccleanerSwitchColors(uiColors))
    }
}

/** 시트 아래에 고정된 요약과 완료 버튼. 요약이 없으면 버튼이 가로를 다 쓴다. */
@Composable
internal fun SheetDoneBar(uiColors: UiColors, summary: (@Composable RowScope.() -> Unit)? = null, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (summary != null) Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { summary() }
        PrimaryButton("완료", onDone, if (summary == null) Modifier.weight(1f) else Modifier)
    }
}
