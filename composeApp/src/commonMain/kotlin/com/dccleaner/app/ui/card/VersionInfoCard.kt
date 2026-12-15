package com.dccleaner.app.ui.card

import com.dccleaner.app.model.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.ui.theme.BusyIndicator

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

    Surface(
        onClick = onUpdateClick,
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("새 버전 $latestVersion", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("업데이트", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * 아이폰판: 업데이트를 누른 뒤 남겨 두는 띠. 새 스크립트를 설치해도 페이지를 새로 읽어야 새 판이 돈다.
 * [onReopen]은 새 탭이 막혔거나 닫았을 때 설치 파일을 다시 여는 길(누른 그 순간에 열어야 사파리가 막지 않는다).
 */
@Composable
fun ReloadAfterUpdateNotice(modifier: Modifier, onReload: () -> Unit, onReopen: () -> Unit) {
    Surface(
        onClick = onReload,
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("설치했으면 새로고침해 주세요", style = MaterialTheme.typography.bodyMedium)
                Text("설치 파일 다시 열기", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onReopen).padding(vertical = 6.dp))
            }
            Text("새로고침", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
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
    val primaryColor = uiColors.primary
    val updateAvailable = latestVersion?.let {
        isVersionNewer(it, currentVersion)
    } == true
    var versionClickCount by remember { mutableIntStateOf(0) }
    // 사파리판은 창 제목 "디시클리너"와 같은 머리("버전 정보")를 또 두지 않는다.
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
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!inBrowser) Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Info,
                    contentDescription = null,
                    tint = primaryColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "버전 정보",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (!inBrowser) Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "현재 버전:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    currentVersion,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "최신 버전:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isCheckingVersion) {
                    BusyIndicator(
                        modifier = Modifier.size(16.dp),
                        color = primaryColor,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        latestVersion ?: "확인하지 못함",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (updateAvailable) {
                            primaryColor
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            // 서버의 최신 버전이 현재 버전보다 높을 경우에만 표시
            if (!isCheckingVersion && updateAvailable) {
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onUpdateClick,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "업데이트",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                // 사파리판은 버튼이 새 스크립트 파일을 연다: Userscripts가 같은 이름이면 덮어쓴다.
                if (inBrowser) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "새 탭에서 Userscripts로 다시 설치하면 바뀌어요",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
