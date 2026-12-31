package com.dccleaner.app.ui.screen

import com.dccleaner.app.network.COMMENT_CLEANER_DCCON_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_IP_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_NICK_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_REGEX_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_USER_PREFIX
import com.dccleaner.app.network.blockedIdRule
import com.dccleaner.app.network.blockedIpRule
import com.dccleaner.app.network.dcconPath
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.util.Base64
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.keepWords
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import com.dccleaner.app.ui.theme.IconChip
import com.dccleaner.app.ui.theme.DialogButtons
import com.dccleaner.app.ui.theme.tabularNums

/**
 * 디시 앱 "전체 설정 백업" 파일(`dcbackup_all_*.txt`, base64로 감싼 JSON)에서 댓글 자동 정리로 옮길 차단 목록.
 * 디시 앱 차단은 내 화면에서 가리기, 자동 정리는 내 글 댓글을 지우기(되돌릴 수 없음)라서 좁게 가져온다(사용자 2026-11-22):
 * - 갤러리별 칸은 안 가져오고 "전체 갤러리" 칸(`galleryId` 빈 값)만, 그 칸의 차단이 켜져 있을 때만.
 * - 한 글자 단어도 다른 단어와 똑같이 넣는다(사용자 2026-11-22, 따로 묻지 않음).
 * - 디시콘은 그룹에 콘이 들어 있는 것만(콘 목록이 빈 그룹은 차단이 아님, 사용자 폰에서 확인).
 */
data class DcAppBackup(
    val words: List<String>,
    val ids: List<String>,
    val ips: List<String>,
    val nicks: List<String>,
    val dccons: List<BlockedDccon>,
    /** 알아볼 수 없거나 자동 정리 규칙과 헷갈리는 줄(예: "IP:"로 시작하는 단어)이라 뺀 수. */
    val skipped: Int
) {
    val isEmpty get() = words.isEmpty() && ids.isEmpty() && ips.isEmpty() && nicks.isEmpty() && dccons.isEmpty()
}

/** 디시 앱 백업 파일이 아니거나 읽을 수 없으면 null. */
fun parseDcAppBackup(text: String): DcAppBackup? {
    val json = runCatching {
        val raw = text.removePrefix("\uFEFF").trim()
        val jsonText = if (raw.startsWith("{")) raw
        else String(Base64.getDecoder().decode(raw.filterNot(Char::isWhitespace)), Charsets.UTF_8)
        Json.parseToJsonElement(jsonText) as? JsonObject
    }.getOrNull() ?: return null
    val blockList = json["userBlockList"] as? JsonArray ?: return null
    val global = blockList.filterIsInstance<JsonObject>()
        .firstOrNull { it.string("galleryId") == "" && it.bool("isBlockEnable") }
    var skipped = 0

    // 줄바꿈(\r 포함)이 든 값은 자동 정리 칸에서 두 줄로 쪼개져 줄 머리 검사를 피해 가므로 뺀다.
    fun list(key: String): List<String> = (global?.get(key) as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter(String::isNotEmpty).distinct()
        .filter { value -> ('\n' !in value && '\r' !in value).also { if (!it) skipped++ } }

    // 자동 정리 단어 칸은 줄 머리로 정규식·사람·디시콘을 가른다. 그 머리로 시작하는 단어는 뜻이 바뀌므로 뺀다.
    val prefixes = listOf(COMMENT_CLEANER_REGEX_PREFIX, COMMENT_CLEANER_USER_PREFIX, COMMENT_CLEANER_IP_PREFIX,
        COMMENT_CLEANER_NICK_PREFIX, COMMENT_CLEANER_DCCON_PREFIX)
    val words = list("words").filter { word -> prefixes.none { word.startsWith(it) }.also { if (!it) skipped++ } }
    val ids = list("ids").filter { (blockedIdRule(it) != null).also { ok -> if (!ok) skipped++ } }
    val ips = list("ips").filter { (blockedIpRule(it) != null).also { ok -> if (!ok) skipped++ } }

    val dccons = (json["userBlockDcConList"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().flatMap { group ->
        val name = group.string("groupName").orEmpty()
        (group["dcConList"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { con ->
            con.string("imageUrl")?.let(::dcconPath)?.takeIf { DCCON_PATH.matches(it) }?.let { BlockedDccon(it, name) }
                ?: run { skipped++; null }
        }
    }.distinctBy { it.path }

    return DcAppBackup(
        words = words,
        ids = ids, ips = ips, nicks = list("nicks"), dccons = dccons, skipped = skipped
    )
}

/** 디시콘 주소 값은 16진수 글자뿐이다(그 밖은 저장할 때 탭·줄로 쪼개질 수 있다). */
private val DCCON_PATH = Regex("[0-9a-fA-F]+")

private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true

internal const val NOT_BACKUP_TITLE = "백업 파일이 아니에요"
internal const val NOT_BACKUP_TEXT = "디시 앱 설정 > 전체 설정 백업 및 복원 > 수동 백업에서 만든 ‘dcbackup_all’로 시작하는 파일을 골라 주세요."
internal const val EMPTY_BACKUP_TITLE = "가져올 차단 목록이 없어요"
internal const val EMPTY_BACKUP_TEXT = "디시 앱의 전체 갤러리 차단 목록이 비어 있거나 꺼져 있어요. 전체 갤러리 차단만 가져와요."

/** 백업 파일을 고른 뒤의 창. 읽지 못했으면 [backup]이 null. */
@Composable
internal fun DcAppBackupDialog(backup: DcAppBackup?, switchedOn: Boolean, uiColors: UiColors, onImport: () -> Unit, onDismiss: () -> Unit) {
    if (backup == null || backup.isEmpty) {
        BackupAlert(if (backup == null) NOT_BACKUP_TITLE else EMPTY_BACKUP_TITLE, uiColors, "확인", onDismiss, null, onDismiss) {
            Text((if (backup == null) NOT_BACKUP_TEXT else EMPTY_BACKUP_TEXT).keepWords(), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    BackupAlert("디시 앱 차단 목록 넣기", uiColors, "넣기", onImport, "취소", onDismiss) { DcAppBackupBody(backup, uiColors, switchedOn) }
}

/** 이 파일의 창들이 같이 쓰는 틀. 본문은 큰 글씨에서 버튼을 밀어내지 않게 스크롤한다. */
@Composable
private fun BackupAlert(title: String, uiColors: UiColors, confirm: String, onConfirm: () -> Unit, dismiss: String?, onDismiss: () -> Unit,
                        content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = uiColors.card,
        title = { Text(title.keepWords(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = { DialogButtons(confirm, onConfirm, dismiss, onDismiss) }
    )
}

/** 넣기 창의 본문(화면 점검 캡처에서도 쓴다). 개수가 이 창의 핵심이라 크게 보인다. */
@Composable
internal fun DcAppBackupBody(backup: DcAppBackup, uiColors: UiColors, switchedOn: Boolean = true) {
    val small = MaterialTheme.typography.bodySmall
    val people = backup.ids.size + backup.ips.size + backup.nicks.size
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(backup.words.size to "개", people to "명", backup.dccons.size to "개").forEachIndexed { i, (count, unit) ->
            if (count == 0) return@forEachIndexed
            val (name, icon) = BLOCK_KINDS[i]
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconChip(icon, size = 36.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    if (i == 1) Text(listOfNotNull(
                        "식별코드 ${backup.ids.size}".takeIf { backup.ids.isNotEmpty() },
                        "IP ${backup.ips.size}".takeIf { backup.ips.isNotEmpty() },
                        "닉네임 ${backup.nicks.size}".takeIf { backup.nicks.isNotEmpty() }).joinToString(" · ").keepWords(),
                        style = small, color = uiColors.textSecondary)
                }
                Text("$count$unit", style = MaterialTheme.typography.titleLarge.tabularNums, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface)
            }
        }
        if (backup.skipped > 0) Text("알아볼 수 없는 항목 ${backup.skipped}개는 뺐어요".keepWords(), style = small, color = uiColors.textSecondary)
        Text("전체 갤러리 차단만 가져와 지금 목록에 더해요. ${if (switchedOn) "넣는 즉시 맞는 댓글을 지우기 시작하고" else "자동으로 지우기를 켜면 맞는 댓글을 지우고"}, 지운 댓글은 되돌릴 수 없어요.".keepWords(),
            style = MaterialTheme.typography.bodyMedium, color = uiColors.warningText)
    }
}

/** 백업 파일 크기 한도. 실제 파일은 수백 KB라 넉넉히 두고, 엉뚱한 큰 파일을 골랐을 때 메모리를 지킨다. */
private const val MAX_BACKUP_BYTES = 20L * 1024 * 1024

/** 고른 파일을 글자로 읽는다. 너무 크거나 못 읽으면 빈 글자(→ "백업 파일이 아니에요"). [size]를 모르면 -1. */
internal fun readBackupText(size: Long, open: () -> java.io.InputStream): String = runCatching {
    if (size > MAX_BACKUP_BYTES) return ""
    open().use { input ->
        // readNBytes는 안드로이드 13부터라 직접 한도까지 읽는다.
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BACKUP_BYTES) return ""
        }
        out.toString(Charsets.UTF_8.name())
    }
}.getOrDefault("")

/** 가져오기 버튼을 누르면 먼저 뜨는 안내: 백업 파일 만드는 법·찾는 법(사용자 2026-11-22). PC는 폰에서 옮기는 단계가 더 있다. */
@Composable
internal fun DcAppBackupGuideDialog(onPc: Boolean, uiColors: UiColors, onPick: () -> Unit, onDismiss: () -> Unit) {
    BackupAlert("디시 앱 차단 목록 가져오기", uiColors, "파일 고르기", onPick, "취소", onDismiss) { DcAppBackupGuideBody(onPc, uiColors) }
}

/** 안내 창 본문(화면 점검 캡처에서도 쓴다). */
@Composable
internal fun DcAppBackupGuideBody(onPc: Boolean, uiColors: UiColors) {
    val body = MaterialTheme.typography.bodyMedium
    val strong = MaterialTheme.colorScheme.onSurface
    val steps = listOfNotNull(
        "디시 앱 설정 → 전체 설정 백업 및 복원",
        "수동 백업 → 내부 저장소에 백업",
        "그 파일을 PC로 옮기기(카톡 ‘나에게\u00A0보내기’ 등)".takeIf { onPc },
        "‘dcbackup_all’로 시작하는 파일 고르기"
    )
    Column(verticalArrangement = Arrangement.spacedBy(if (LocalDensity.current.fontScale >= BIG_FONT_SCALE) 8.dp else 12.dp)) {
        Text("먼저 디시 앱에서 백업 파일을 만들어 주세요.".keepWords(), style = body)
        steps.forEachIndexed { i, step ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).background(uiColors.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelLarge.tabularNums, fontWeight = FontWeight.Bold, color = strong)
                }
                Text(step.keepWords(), style = body, color = strong, modifier = Modifier.padding(start = 12.dp))
            }
        }
        if (!onPc) Text("파일 고르기 창에서 ‘dcbackup’으로 검색하면 바로 찾을 수 있어요.".keepWords(),
            style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
    }
}
