package com.dccleaner.app.ui.card

import com.dccleaner.app.model.*
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.BusyIndicator
import com.dccleaner.app.ui.theme.IconChip
import com.dccleaner.app.ui.theme.PrimaryButton

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal fun isVersionNewer(latestVersion: String, currentVersion: String): Boolean {
    fun parse(version: String): List<Int>? = version
        .trim()
        .removePrefix("v")
        .substringBefore('-')
        .split('.')
        .map { it.toIntOrNull() ?: return null }

    val latestParts = parse(latestVersion) ?: return false
    val currentParts = parse(currentVersion) ?: return false
    val partCount = maxOf(latestParts.size, currentParts.size)

    for (index in 0 until partCount) {
        val latestPart = latestParts.getOrElse(index) { 0 }
        val currentPart = currentParts.getOrElse(index) { 0 }
        if (latestPart != currentPart) return latestPart > currentPart
    }

    return false
}

@Composable
fun UpdateNotice(
    currentVersion: String,
    latestVersion: String?,
    isCheckingVersion: Boolean,
    modifier: Modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    onUpdateClick: () -> Unit
) {
    if (isCheckingVersion || latestVersion == null || !isVersionNewer(latestVersion, currentVersion)) return

    NoticeRow(modifier, onUpdateClick, action = "업데이트") {
        Text("새 버전 $latestVersion".keepWords(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}

/** 화면 맨 위 업데이트 띠: 흰 카드 한 줄, 왼쪽 그림과 오른쪽 할 일. 줄 전체를 누른다. */
@Composable
private fun NoticeRow(modifier: Modifier, onClick: () -> Unit, action: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconChip(Icons.Outlined.Download, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), content = content)
            Spacer(Modifier.width(12.dp))
            Text(action, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * 아이폰판: 업데이트를 누른 뒤 남겨 두는 띠. 새 스크립트를 설치해도 페이지를 새로 읽어야 새 판이 돈다.
 * [onReopen]은 새 탭이 막혔거나 닫았을 때 설치 파일을 다시 여는 길(누른 그 순간에 열어야 사파리가 막지 않는다).
 */
@Composable
fun ReloadAfterUpdateNotice(modifier: Modifier, onReload: () -> Unit, onReopen: () -> Unit) {
    NoticeRow(modifier, onReload, action = "새로고침") {
        Text("설치했으면 새로고침해 주세요".keepWords(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text("설치 파일 다시 열기", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.clickable(role = Role.Button, onClick = onReopen).padding(vertical = 6.dp))
    }
}

@Composable
fun VersionInfoCard(
    uiColors: UiColors,
    currentVersion: String,
    latestVersion: String?,
    isCheckingVersion: Boolean,
    onUpdateClick: () -> Unit,
    onDeveloperModeToggle: () -> Unit
) {
    val updateAvailable = latestVersion?.let {
        isVersionNewer(it, currentVersion)
    } == true
    var versionClickCount by remember { mutableIntStateOf(0) }
    val inBrowser = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.inBrowser

    // 앱 정보 창(AlertDialog) 본문에 바로 놓인다. 창 안에 카드를 한 겹 더 두면 들여쓰기·아래 빈 칸만 늘어서 카드 없이 둔다.
    // 열 번 누르면 개발자 모드(전처럼 본문 어디를 눌러도 센다). 사파리판은 개발자 모드가 없어 세지 않는다.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (inBrowser) Modifier else Modifier.clickable {
                versionClickCount++
                if (versionClickCount == 10) {
                    versionClickCount = 0
                    onDeveloperModeToggle()
                }
            })
    ) {
        // 두 버전을 나란히 크게 두어 한눈에 견준다.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            VersionColumn(uiColors, "현재 버전") { VersionText(currentVersion, MaterialTheme.colorScheme.onSurface) }
            VersionColumn(uiColors, "최신 버전") {
                if (isCheckingVersion) BusyIndicator(Modifier.padding(top = 4.dp).size(20.dp), color = uiColors.primary, strokeWidth = 2.dp)
                else if (latestVersion != null) VersionText(latestVersion, if (updateAvailable) uiColors.primary else MaterialTheme.colorScheme.onSurface)
                else Text("확인하지 못함".keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary, modifier = Modifier.padding(top = 3.dp))
            }
        }

        // 같은 버전이면 두 숫자를 견주지 않아도 최신인 걸 알게 한다. 앱 안 업데이트가 쓰는 말과 같다.
        if (!isCheckingVersion && latestVersion != null && !updateAvailable) Row(Modifier.padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = uiColors.success, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Text("이미 최신 버전이에요".keepWords(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface)
        }

        // 서버의 최신 버전이 현재 버전보다 높을 경우에만 표시
        if (!isCheckingVersion && updateAvailable) {
            PrimaryButton("업데이트", onUpdateClick, Modifier.fillMaxWidth().padding(top = 20.dp))
            // 사파리판은 버튼이 새 스크립트 파일을 연다: Userscripts가 같은 이름이면 덮어쓴다.
            if (inBrowser) Text(
                "새 탭에서 Userscripts로 다시 설치하면 바뀌어요".keepWords(),
                style = MaterialTheme.typography.bodySmall,
                color = uiColors.textSecondary,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun RowScope.VersionColumn(uiColors: UiColors, label: String, value: @Composable () -> Unit) {
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        value()
    }
}

@Composable
private fun VersionText(version: String, color: Color) =
    Text(version, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color)
