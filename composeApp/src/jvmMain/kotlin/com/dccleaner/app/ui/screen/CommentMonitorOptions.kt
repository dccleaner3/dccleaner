package com.dccleaner.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import com.dccleaner.app.ui.shared.DescriptionWithHelp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import com.dccleaner.app.network.DcconPackage
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.ui.ranking.rememberRankingPlatform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Close
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.network.COMMENT_CLEANER_DCCON_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_REGEX_PREFIX
import com.dccleaner.app.network.blockedIdRule
import com.dccleaner.app.network.blockedIpRule
import com.dccleaner.app.network.blockedNickRule
import com.dccleaner.app.network.keywordRule
import com.dccleaner.app.network.commentCleanerRuleProblem
import com.dccleaner.app.network.COMMENT_REGEX_WIDENS
import com.dccleaner.app.runtime.REGEX_MATCHES_EMPTY
import com.dccleaner.app.runtime.REGEX_TOO_LARGE
import com.dccleaner.app.ui.cleaner.AiRegexHelpDialog
import com.dccleaner.app.ui.cleaner.DeleteFilterType
import com.dccleaner.app.ui.cleaner.aiRegexPrompt
import androidx.compose.foundation.layout.PaddingValues
import com.dccleaner.app.ui.theme.dccleanerOutlinedTextFieldColors
import com.dccleaner.app.runtime.CommentCleanerActivity
import com.dccleaner.app.runtime.CommentCleanerLog
import com.dccleaner.app.ui.card.UndoRow
import com.dccleaner.app.ui.dialog.keepWords
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val COMMENT_CLEANER_KEYWORDS = "keywords"
private const val COMMENT_CLEANER_INTERVAL = "interval_seconds"
private const val COMMENT_CLEANER_DURATION = "monitor_minutes"
private const val COMMENT_CLEANER_ENABLED = "enabled"
private const val COMMENT_CLEANER_NO_SWITCH = "no_switch"

/** 사람 탭의 칸 하나: 디시 차단 설정처럼 식별코드·IP·닉네임을 따로 받는다(사용자 2026-11-12). */
internal class PersonField(val key: String, val label: String, val example: String, val hint: String,
                           val rule: (String) -> String?)

internal val PERSON_FIELDS = listOf(
    PersonField("blocked_ids", "식별코드", "예) abc1234\ngallog.dcinside.com/abc1234", "", ::blockedIdRule),
    PersonField("blocked_ips", "IP", "예) 118.235\nㅇㅇ(118.235)", "유동 IP 앞 두 자리를 써요\n‘닉(IP)’로 쓰면 둘 다 맞아야 지워요", ::blockedIpRule),
    PersonField("blocked_nicks", "닉네임", "예) 광고봇", "", ::blockedNickRule)
)
private const val COMMENT_CLEANER_DCCONS = "blocked_dccons"
private const val COMMENT_CLEANER_PACKS = "blocked_packs"

/** 하나만 차단한 디시콘. [alt]는 콘 이름(만든 사람이 붙인 글자라 겹칠 수 있어 보여 주기만 한다). */
data class BlockedDccon(val path: String, val alt: String)

/** 통째로 차단한 디시콘 팩. 등록할 때 받은 팩 안 콘 주소를 두고 댓글과 기기에서 비교한다. 콘이 늘 수 있어 하루 한 번 새로 받는다. */
data class BlockedPack(val idx: String, val title: String, val fetchedAt: Long, val paths: List<String>)

/** 팩을 새로 받을 때가 됐는지. */
internal fun BlockedPack.stale(now: Long) = now - fetchedAt >= 24 * 60 * 60_000L

// 줄마다 탭으로 나눈다. 콘 이름·팩 이름의 탭·줄바꿈은 빈칸으로 바꾼다.
private fun String.flat() = replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

internal fun encodeDccons(dccons: List<BlockedDccon>) = dccons.joinToString("\n") { "${it.path}\t${it.alt.flat()}" }
internal fun decodeDccons(text: String) = text.lineSequence().mapNotNull { line ->
    line.split('\t').takeIf { it.size == 2 && it[0].isNotEmpty() }?.let { BlockedDccon(it[0], it[1]) }
}.toList()

internal fun encodePacks(packs: List<BlockedPack>) =
    packs.joinToString("\n") { "${it.idx}\t${it.title.flat()}\t${it.fetchedAt}\t${it.paths.joinToString(",")}" }
internal fun decodePacks(text: String) = text.lineSequence().mapNotNull { line ->
    val parts = line.split('\t').takeIf { it.size == 4 } ?: return@mapNotNull null
    val paths = parts[3].split(',').filter(String::isNotEmpty)
    BlockedPack(parts[0], parts[1], parts[2].toLongOrNull() ?: return@mapNotNull null, paths).takeIf { paths.isNotEmpty() }
}.toList()

/**
 * 감시에 넘길 규칙 한 벌. 낱말 줄 그대로 + 사람 칸마다 줄 머리 붙인 규칙 + "디시콘:" 콘(팩은 팩 안 콘마다).
 * 서비스·PC 감시는 키워드 목록 하나만 받아서 이렇게 줄 머리로 섞어 넘긴다([CommentRules]가 나눈다).
 */
internal fun commentCleanerRules(keywords: String, people: List<String>, dccons: List<BlockedDccon>, packs: List<BlockedPack>): List<String> =
    (parseKeywords(keywords).filter(::validKeyword).map(::keywordRule) +
        PERSON_FIELDS.zip(people).flatMap { (field, text) -> parseKeywords(text).mapNotNull(field.rule) } +
        (dccons.map { it.path } + packs.flatMap { it.paths }).map { COMMENT_CLEANER_DCCON_PREFIX + it }).distinct()

/** 틀린 패턴 줄은 빼고 나머지로 지킨다(켜기 버튼이 없어 막을 때가 없으므로 칸 아래에 빨갛게만 알린다). */
private fun validKeyword(line: String) = commentCleanerRuleProblem(line) == null

/** 건너뛰는 `정규식:` 줄 안내. 이유는 삭제 조건 정규식과 같은 RE2 규칙에서 온다. */
internal fun badKeywordMessage(line: String): String = when (commentCleanerRuleProblem(line)) {
    REGEX_TOO_LARGE -> "‘$line’ 줄은 반복이 너무 많아 건너뛰어요"
    // ".+"로 바꾸라고 하면 글자 있는 댓글 전부에 맞아 모두 지워지므로 고칠 식은 권하지 않는다.
    REGEX_MATCHES_EMPTY -> "‘$line’ 줄은 아무 글자 없이도 맞아 모든 댓글에 걸려서 건너뛰어요"
    COMMENT_REGEX_WIDENS -> "‘$line’ 줄은 \\W·\\B·[^\\w]·&&를 쓸\u00A0수\u00A0없어 건너뛰어요"
    // 이유와 못 쓰는 문법을 줄을 나눠 보이고, "쓸 수 없어요"는 줄 끝에서 끊기지 않게 붙인다. 앞 줄은 삭제 조건 칸과 같은 말("정규식"은 따온 줄에 이미 보인다).
    else -> "‘$line’ 줄은 문법이 맞지 않아 건너뛰어요\n전후방 탐색 (?=…)·(?<=…)과 역참조 \\1은 쓸\u00A0수\u00A0없어요"
}

/** 저장된 댓글 자동 정리 설정. 차단할 것이 하나도 없으면 비어 있고 감시를 안 한다. */
data class SavedCommentCleanerSettings(
    val keywords: List<String>,
    val intervalSeconds: Int,
    val monitorMinutes: Int
)

private fun parseKeywords(text: String) =
    text.lineSequence().map(String::trim).filter(String::isNotEmpty).distinct().toList()

/**
 * 켜기 스위치를 없앴다(사용자 2026-11-12: 차단할 것이 있으면 켜짐, 없으면 꺼짐). 예전에 꺼 두었거나 켠 적 없이 써 둔 단어는
 * 그대로 두면 업데이트하자마자 지우기 시작하므로 한 번만 비운다.
 */
private fun migrateCommentCleanerSwitch(prefs: KeyValueStore) {
    if (prefs.getBoolean(COMMENT_CLEANER_NO_SWITCH, false)) return
    if (!prefs.getBoolean(COMMENT_CLEANER_ENABLED, false)) {
        prefs.putString(COMMENT_CLEANER_KEYWORDS, "")
        PERSON_FIELDS.forEach { prefs.putString(it.key, "") }
        prefs.putString(COMMENT_CLEANER_DCCONS, "")
        prefs.putString(COMMENT_CLEANER_PACKS, "")
    }
    prefs.putBoolean(COMMENT_CLEANER_NO_SWITCH, true)
    prefs.flush()
}

/** 로그인 직후 감시를 다시 켤 때와 화면에서 고칠 때마다 쓴다. [SavedCommentCleanerSettings.keywords]는 사람·디시콘까지 섞인 규칙이다. */
fun loadSavedCommentMonitor(prefs: KeyValueStore): SavedCommentCleanerSettings {
    migrateCommentCleanerSwitch(prefs)
    return SavedCommentCleanerSettings(
        keywords = commentCleanerRules(prefs.getString(COMMENT_CLEANER_KEYWORDS, ""), PERSON_FIELDS.map { prefs.getString(it.key, "") },
            decodeDccons(prefs.getString(COMMENT_CLEANER_DCCONS, "")), decodePacks(prefs.getString(COMMENT_CLEANER_PACKS, ""))),
        intervalSeconds = prefs.getInt(COMMENT_CLEANER_INTERVAL, 60).coerceAtLeast(MIN_INTERVAL_SECONDS),
        monitorMinutes = prefs.getInt(COMMENT_CLEANER_DURATION, 10).coerceAtLeast(1)
    )
}

private const val MIN_INTERVAL_SECONDS = 5

/** 화면이 감시에 넘긴 설정과 그때 개수(상태 줄은 넘긴 뒤에야 바뀌어 "적용됐다"를 보여 준다). */
data class AppliedCommentCleaner(val settings: SavedCommentCleanerSettings, val words: Int, val people: Int, val dccons: Int)

@Stable
class CommentMonitorState(private val prefs: KeyValueStore) {
    init { migrateCommentCleanerSwitch(prefs) }
    var keywords by mutableStateOf(prefs.getString(COMMENT_CLEANER_KEYWORDS, ""))
    /** 사람 칸들([PERSON_FIELDS] 순서). */
    var people by mutableStateOf(PERSON_FIELDS.map { prefs.getString(it.key, "") })
        private set
    var dccons by mutableStateOf(decodeDccons(prefs.getString(COMMENT_CLEANER_DCCONS, "")))
        private set
    var packs by mutableStateOf(decodePacks(prefs.getString(COMMENT_CLEANER_PACKS, "")))
        private set
    var intervalSeconds by mutableStateOf(prefs.getInt(COMMENT_CLEANER_INTERVAL, 60).toString())
    var monitorMinutes by mutableStateOf(prefs.getInt(COMMENT_CLEANER_DURATION, 10).toString())
    /** 마지막으로 감시에 넘긴 것. 아직 안 넘겼으면 null. */
    var applied by mutableStateOf<AppliedCommentCleaner?>(null)
        private set

    // 고친 값은 바로 저장한다. 감시에는 화면이 손을 멈춘 뒤 [apply]로 넘긴다.
    fun editKeywords(value: String) {
        keywords = value
        prefs.putString(COMMENT_CLEANER_KEYWORDS, value)
    }

    fun editPerson(field: Int, value: String) {
        people = people.toMutableList().also { it[field] = value }
        prefs.putString(PERSON_FIELDS[field].key, value)
    }

    fun blockDccon(dccon: BlockedDccon) {
        if (dccons.any { it.path == dccon.path }) return
        dccons = dccons + dccon
        prefs.putString(COMMENT_CLEANER_DCCONS, encodeDccons(dccons))
        prefs.flush()
    }

    fun unblockDccon(path: String) {
        dccons = dccons.filterNot { it.path == path }
        prefs.putString(COMMENT_CLEANER_DCCONS, encodeDccons(dccons))
        prefs.flush()
    }

    /** 같은 팩이면 새로 받은 것으로 바꾼다(하루 한 번 새로 받기도 이걸 쓴다). */
    fun blockPack(pack: BlockedPack) {
        packs = packs.filterNot { it.idx == pack.idx } + pack
        prefs.putString(COMMENT_CLEANER_PACKS, encodePacks(packs))
        prefs.flush()
    }

    /**
     * 하루 한 번 새로 받은 팩으로 바꾼다. 받는 사이 사용자가 지운 팩은 되살리지 않고, 못 받았으면 콘 목록은 두고 받은 시각만 넘겨 하루 뒤 다시 본다.
     */
    fun refreshPack(old: BlockedPack, fetched: DcconPackage?, now: Long) {
        if (packs.none { it.idx == old.idx }) return
        val next = fetched?.takeIf { it.idx == old.idx }?.let { BlockedPack(it.idx, it.title, now, it.paths) } ?: old.copy(fetchedAt = now)
        packs = packs.map { if (it.idx == old.idx) next else it }
        prefs.putString(COMMENT_CLEANER_PACKS, encodePacks(packs))
        prefs.flush()
    }

    fun unblockPack(idx: String) {
        packs = packs.filterNot { it.idx == idx }
        prefs.putString(COMMENT_CLEANER_PACKS, encodePacks(packs))
        prefs.flush()
    }

    /** 디시 앱 백업에서 가져온 것을 지금 목록 뒤에 더한다(이미 있는 줄·콘은 건너뜀). 새로 더한 개수를 돌려준다. */
    fun importBackup(backup: DcAppBackup): Int {
        fun merge(current: String, add: List<String>): Pair<String, Int> {
            val have = parseKeywords(current).toSet()
            val fresh = add.filter { it !in have }.distinct()
            if (fresh.isEmpty()) return current to 0
            return (current.trimEnd().let { if (it.isEmpty()) "" else it + "\n" } + fresh.joinToString("\n")) to fresh.size
        }
        var added = 0
        val (words, w) = merge(keywords, backup.words)
        if (w > 0) { editKeywords(words); added += w }
        listOf(backup.ids, backup.ips, backup.nicks).forEachIndexed { field, add ->
            val (text, n) = merge(people[field], add)
            if (n > 0) { editPerson(field, text); added += n }
        }
        val freshDccons = backup.dccons.filter { new -> dccons.none { it.path == new.path } }
        if (freshDccons.isNotEmpty()) {
            dccons = dccons + freshDccons
            prefs.putString(COMMENT_CLEANER_DCCONS, encodeDccons(dccons))
            added += freshDccons.size
        }
        prefs.flush()
        return added
    }

    /** 차단 풀기를 되돌린다: 풀기 전 목록 그대로(순서까지). */
    fun restoreBlocked(previousDccons: List<BlockedDccon>, previousPacks: List<BlockedPack>) {
        dccons = previousDccons
        packs = previousPacks
        prefs.putString(COMMENT_CLEANER_DCCONS, encodeDccons(dccons))
        prefs.putString(COMMENT_CLEANER_PACKS, encodePacks(packs))
        prefs.flush()
    }

    /** 칸마다 알아볼 수 없는 첫 줄(없으면 null). */
    val badPeople: List<String?> get() = PERSON_FIELDS.zip(people).map { (field, text) -> parseKeywords(text).firstOrNull { field.rule(it) == null } }

    val badUser: Boolean get() = badPeople.any { it != null }

    /** 칸마다 알아본 줄 수. */
    val personCounts: List<Int> get() = PERSON_FIELDS.zip(people).map { (field, text) -> parseKeywords(text).count { field.rule(it) != null } }

    val userCount: Int get() = personCounts.sum()

    // 숫자는 고치는 도중 값(60을 지우다 만 6)이 그대로 적용되면 디시 요청이 늘어나므로, 칸을 벗어나거나 화면을 떠날 때
    // [commitTimes]로만 저장한다. 비었거나 너무 작으면 저장하지 않아 마지막으로 맞았던 값으로 계속 돈다.
    fun editInterval(value: String) {
        intervalSeconds = value.filter(Char::isDigit)
    }

    fun editDuration(value: String) {
        monitorMinutes = value.filter(Char::isDigit)
    }

    /** 맞는 숫자만 저장한다. 바뀐 게 있으면 true. */
    fun commitTimes(): Boolean {
        val interval = intervalSeconds.toIntOrNull()?.takeIf { it >= MIN_INTERVAL_SECONDS }
        val duration = monitorMinutes.toIntOrNull()?.takeIf { it >= 1 }
        var changed = false
        if (interval != null && interval != prefs.getInt(COMMENT_CLEANER_INTERVAL, 60)) { prefs.putInt(COMMENT_CLEANER_INTERVAL, interval); changed = true }
        if (duration != null && duration != prefs.getInt(COMMENT_CLEANER_DURATION, 10)) { prefs.putInt(COMMENT_CLEANER_DURATION, duration); changed = true }
        return changed
    }

    /** 단어 칸에서 패턴이 틀린 첫 줄(없으면 null). 그 줄만 빼고 지킨다. */
    val badKeyword: String? get() = parseKeywords(keywords).firstOrNull { !validKeyword(it) }

    val keywordCount: Int get() = parseKeywords(keywords).count(::validKeyword)

    /** 틀려서 건너뛰는 줄 수(단어 패턴·사람). */
    val skippedCount: Int get() = parseKeywords(keywords).count { !validKeyword(it) } +
        PERSON_FIELDS.zip(people).sumOf { (field, text) -> parseKeywords(text).count { field.rule(it) == null } }

    val dcconCount: Int get() = dccons.size + packs.size

    val badInterval: Boolean get() = (intervalSeconds.toIntOrNull() ?: 0) < MIN_INTERVAL_SECONDS

    val badDuration: Boolean get() = (monitorMinutes.toIntOrNull() ?: 0) < 1

    /** 지금 칸에 든 것으로 감시할 설정. 틀린 줄·빈 칸은 빼거나 마지막으로 맞았던 값을 쓴다. */
    fun settings() = loadSavedCommentMonitor(prefs)

    /** 감시에 넘긴다. 차단할 것이 없으면 끈다. */
    fun apply(onStart: (List<String>, Int, Int) -> Unit, onStop: () -> Unit) {
        prefs.flush()
        val next = settings()
        if (next.keywords.isEmpty()) onStop() else onStart(next.keywords, next.intervalSeconds, next.monitorMinutes)
        CommentCleanerLog.state.update { it.copy(hasRules = next.keywords.isNotEmpty()) }
        applied = AppliedCommentCleaner(next, keywordCount, userCount, dcconCount)
    }
}

@Composable
fun rememberCommentMonitorState(prefs: KeyValueStore) = remember(prefs) { CommentMonitorState(prefs) }

@Composable
actual fun commentCleanerBadge(running: Boolean): String? {
    val activity by CommentCleanerLog.state.collectAsState()
    return when {
        running -> "사용 중"
        activity.hasRules -> COMMENT_CLEANER_STOPPED_BADGE
        else -> null
    }
}

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
private fun clock(millis: Long) = CLOCK.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/** 한 일 줄: "오늘 지운 댓글 N개 · 마지막 14:02". */
internal fun deletedTodayLine(activity: CommentCleanerActivity, now: Long): String {
    val count = activity.deletedToday(now)
    val last = activity.lastDeletedAt?.takeIf { count > 0 }?.let { " · 마지막 ${clock(it)}" }.orEmpty()
    return "오늘 지운 댓글 ${count}개$last"
}

/** 차단을 풀고 되돌릴 수 있는 동안 보이는 것. [after]는 푼 직후 목록(그 뒤 목록이 또 바뀌면 되돌리기를 버린다). */
private class UndoUnblock(
    val title: String,
    val dccons: List<BlockedDccon>,
    val packs: List<BlockedPack>,
    var after: Pair<List<BlockedDccon>, List<BlockedPack>>? = null
)

/** 댓글 자동 정리 화면. 설정을 시트 없이 바로 보여 준다. 안드로이드와 PC가 같이 쓴다. */
@Composable
fun CommentCleanerScreen(
    state: CommentMonitorState,
    running: Boolean,
    platformNote: String,
    uiColors: UiColors,
    onStartCommentCleaner: (List<String>, Int, Int) -> Unit,
    onStopCommentCleaner: () -> Unit,
    modifier: Modifier = Modifier,
    /** 화면 점검에서 콘 그림을 바꿔 끼울 때만 넘긴다. */
    dcconSource: DcconSource? = null,
    /** 디시 앱 백업 파일을 골라 글자로 넘긴다(취소면 null). 플랫폼마다 파일 고르기 창이 다르다. */
    pickBackupFile: ((onPicked: (String?) -> Unit) -> Unit)? = null,
    /** PC면 가져오기 안내에 "폰에서 PC로 옮기기" 단계를 더한다. */
    backupOnPc: Boolean = false
) {
    val keywordCount = state.keywordCount
    val dcconCount = state.dcconCount
    // 틀린 줄은 막지 않고 건너뛰므로 오류(빨강)가 아니라 주의(주황)로 보인다.
    val fieldColors = dccleanerOutlinedTextFieldColors(uiColors).copy(
        errorIndicatorColor = uiColors.warningText, errorCursorColor = uiColors.warningText)
    val platform = rememberRankingPlatform()
    val source = remember(platform, dcconSource) { dcconSource ?: DcconSource(platform::decodeImage) }
    var picking by remember { mutableStateOf(false) }
    var backupDialog by remember { mutableStateOf<BackupPick?>(null) }
    // 처음 쓰는 사람이 무슨 파일을 고를지 알게 파일 창보다 만드는 법을 먼저 보인다.
    var backupGuide by remember { mutableStateOf(false) }
    val backupScope = rememberCoroutineScope()
    var undo by remember { mutableStateOf<UndoUnblock?>(null) }
    // 차단할 것은 단어·사람·디시콘 탭 하나만 펼친다(대부분 단어만 써서 단어가 먼저).
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // 사람 탭도 식별코드·IP·닉네임 중 칸 하나만 펼친다(한 칸이 길어져도 다른 칸이 밀려나지 않게, 사용자 2026-11-12).
    var personTab by rememberSaveable { mutableIntStateOf(0) }
    var aiHelpOpen by rememberSaveable { mutableStateOf(false) }
    // 켜기 스위치 없이 고친 것을 바로 저장하고 감시에 넘긴다(사용자 2026-11-12). 반쯤 쓴 단어("광")로 지우지 않게
    // 손을 멈추고 1초 뒤에 넘기고, 화면을 처음 열 때와 떠날 때는 바로 넘긴다(멈춰 있던 감시도 이때 다시 켜진다).
    val start by rememberUpdatedState(onStartCommentCleaner)
    val stop by rememberUpdatedState(onStopCommentCleaner)
    LaunchedEffect(state.keywords, state.people, state.dccons, state.packs) {
        if (state.applied != null) delay(1_000L)
        state.apply(start, stop)
    }
    DisposableEffect(state) {
        onDispose {
            state.commitTimes()
            if (state.applied?.settings != state.settings()) state.apply(start, stop)
        }
    }
    // 확인 간격·감시 시간은 칸을 벗어날 때 넘긴다(고치는 도중 값으로 돌지 않게).
    val commitTimes = Modifier.onFocusChanged { if (!it.isFocused && state.commitTimes()) state.apply(start, stop) }
    // 완료 키는 칸을 벗어나게 해 위 저장·적용을 바로 돌린다.
    val focusManager = LocalFocusManager.current
    val timeKeyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done)
    val timeActions = KeyboardActions(onDone = { focusManager.clearFocus() })
    // 차단한 팩은 판매자가 콘을 더할 수 있어 하루 한 번 새로 받는다(받으면 위에서 감시에 넘긴다).
    LaunchedEffect(Unit) {
        state.packs.filter { it.stale(System.currentTimeMillis()) }.forEach { pack ->
            GallogWork.awaitIdle()
            state.refreshPack(pack, source.pack(pack.paths.first()), System.currentTimeMillis())
            delay(Cleaner.PAGE_REQUEST_DELAY)
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DescriptionWithHelp("새로 쓴 내 글에 달린 차단할 댓글을 자동으로 지워요. 고친 내용은 바로 저장돼요",
            "comment-auto-delete", uiColors)
        CommentCleanerCard(uiColors) {
            val applied = state.applied
            val hasRules = applied?.settings?.keywords?.isNotEmpty() == true
            val activity by CommentCleanerLog.state.collectAsState()
            Text("자동으로 지우기", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            // 스위치 대신 상태 점과 줄로 꺼짐·지켜보는 중·멈춤을 같은 자리에 보인다. 상태 줄은 넘긴 뒤에 바뀌어,
            // 고친 개수가 여기 뜨면 저장·적용된 것이다.
            val (status, statusColor) = when {
                !hasRules -> "꺼져 있어요" to uiColors.textSecondary
                // 확인이 연달아 실패하면(로그인 풀림이 가장 흔하다) 조용히 다시 하지 않고 알린다.
                running && activity.failing -> "지우지 못하고 있어요" to uiColors.warningText
                running -> "지켜보는 중 · " + listOfNotNull(
                    "단어 ${applied!!.words}개".takeIf { applied.words > 0 }, "사람 ${applied.people}명".takeIf { applied.people > 0 },
                    "디시콘 ${applied.dccons}개".takeIf { applied.dccons > 0 }).joinToString(" · ") to uiColors.success
                else -> "멈춰 있어요" to uiColors.warningText
            }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(statusColor, CircleShape))
                Spacer(Modifier.width(8.dp))
                // 지키는 중이어도 건너뛰는 줄이 있으면 상태 줄만 보는 사람도 알게 붙인다.
                val skipped = state.skippedCount.takeIf { running && hasRules && it > 0 }
                Text(buildAnnotatedString {
                    append(status)
                    if (skipped != null) withStyle(SpanStyle(color = uiColors.warningText)) { append(" · ${skipped}줄 건너뜀") }
                }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = statusColor)
            }
            // 스위치가 없어 켜고 끄는 법을 상태 바로 밑에 알려 준다. 멈췄으면 까닭을 알 때 그 줄을 둔다.
            when {
                !hasRules -> "차단할 것을 넣으면 바로 시작해요"
                // 실패 중에는 끄는 법보다 고치는 법이 먼저다.
                running && activity.failing -> "로그인이 풀렸을 수 있어요 · 다시 로그인해 주세요".keepWords()
                running -> "끄려면 차단할 것을 모두 지워 주세요"
                else -> activity.stopReason
            }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, modifier = Modifier.padding(top = 4.dp)) }
            // 한 일: 오늘 지운 수와 최근 지운 댓글(메모리에만 두고 앱을 끄면 사라진다).
            if (hasRules && (running || activity.recent.isNotEmpty())) {
                Text(deletedTodayLine(activity, System.currentTimeMillis()), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp))
                activity.recent.forEach { note ->
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(note.text.ifBlank { "(글자 없는 댓글)" }, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text("${note.match.label} · ${clock(note.atMillis)}", style = MaterialTheme.typography.bodySmall,
                            color = uiColors.textSecondary, maxLines = 1)
                    }
                }
            }
            // 앱·서비스가 다시 켜지며 멈췄으면 바로 다시 시작한다. 이때 할 일은 이것뿐이라 꽉 찬 버튼으로.
            if (hasRules && !running) Button(
                onClick = { state.apply(start, stop) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary)
            ) { Text("다시 시작", fontWeight = FontWeight.SemiBold) }
        }
        // 기능이 도는 조건이라 화면 맨 아래가 아니라 스위치 바로 밑에 둔다.
        // 라이트에서는 상자 배경이 화면 배경과 같아 보이지 않으므로 아이콘 줄로 둔다.
        Row(Modifier.padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = uiColors.textSecondary,
                modifier = Modifier.padding(top = 1.dp).size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(platformNote, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }

        Spacer(Modifier.height(4.dp))
        SectionLabel("차단할 것", uiColors)
        CommentCleanerCard(uiColors) {
            BlockTabs(tab, listOf(keywordCount, state.userCount, dcconCount), listOf(state.badKeyword != null, state.badUser, false), uiColors) { tab = it }
            Spacer(Modifier.height(12.dp))
            when (tab) {
                0 -> {
                    OutlinedTextField(
                        value = state.keywords,
                        onValueChange = state::editKeywords,
                        // 칸 위 제목이 따로 있어 화면 읽기 프로그램에는 칸 이름을 따로 알려 준다.
                        modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp).semantics { contentDescription = "차단할 단어" },
                        // 예시가 입력한 단어처럼 보이지 않게 흐리게, '예)'를 붙여 보여 준다.
                        placeholder = {
                            Text("예) 광고\n홍보\n${COMMENT_CLEANER_REGEX_PREFIX}(광고|홍보)\\d+",
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
                        },
                        isError = state.badKeyword != null,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors
                    )
                    // 틀린 줄이 있으면 이미 '정규식:'을 쓴 것이라 사용법 안내 대신 그 줄의 문제만 보인다.
                    state.badKeyword?.let { BadLine(badKeywordMessage(it).keepWords(), uiColors) }
                        ?: FieldHint("고급: ‘${COMMENT_CLEANER_REGEX_PREFIX}’으로 시작하면 패턴으로 찾아요", uiColors)
                    // 안내 글자(왼쪽 0dp)와 줄을 맞춘다.
                    TextButton(onClick = { aiHelpOpen = true }, contentPadding = PaddingValues(0.dp)) { Text("정규식이 어렵다면 AI에게 물어보기") }
                }
                1 -> {
                    val badPeople = state.badPeople
                    PersonTabs(personTab, state.personCounts, badPeople.map { it != null }, uiColors) { personTab = it }
                    // 칩은 누르는 영역(48dp) 때문에 위아래가 이미 떠 있어, 아래 칸에 붙여 칸의 머리로 읽히게 한다.
                    Spacer(Modifier.height(4.dp))
                    val field = PERSON_FIELDS[personTab]
                    val bad = badPeople[personTab]
                    OutlinedTextField(
                        value = state.people[personTab],
                        onValueChange = { state.editPerson(personTab, it) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp)
                            .semantics { contentDescription = "차단할 ${field.label}" },
                        placeholder = { Text(field.example, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)) },
                        isError = bad != null,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors
                    )
                    bad?.let { BadLine("‘$it’ 줄은 알아볼 수 없어서 건너뛰어요", uiColors) }
                    if (field.hint.isNotEmpty()) FieldHint(field.hint, uiColors)
                }
                else -> Column(Modifier.fillMaxWidth()) {
                    // 차단한 콘이 많으면 목록 끝이 화면 밖으로 밀리므로 고르기 버튼을 목록 위에 둔다.
                    OutlinedButton(onClick = { picking = true },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)) { Text("디시콘 고르기") }
                    if (dcconCount == 0 && undo == null) Text("아직 없어요", style = MaterialTheme.typography.bodyMedium,
                        color = uiColors.textSecondary, modifier = Modifier.padding(top = 4.dp))
                    // 눌러서 바로 풀리니 몇 초 동안 되돌릴 수 있게 한다.
                    fun unblock(title: String, action: () -> Unit) {
                        val next = UndoUnblock(title, state.dccons, state.packs)
                        action()
                        next.after = state.dccons to state.packs
                        undo = next
                    }
                    // 푼 뒤 차단 목록을 또 바꾸면(새로 차단 등) 되돌리기가 그 변경을 지우지 않게 버린다.
                    LaunchedEffect(state.dccons, state.packs) {
                        if (undo?.after?.let { it != (state.dccons to state.packs) } == true) undo = null
                    }
                    state.packs.forEach { pack ->
                        val title = pack.title.ifBlank { "디시콘 팩" }
                        BlockedDcconRow(source, pack.paths.first(), title, "팩 전체 · 디시콘 ${pack.paths.size}개",
                            uiColors) { unblock(title) { state.unblockPack(pack.idx) } }
                    }
                    state.dccons.forEach { dccon ->
                        val title = dccon.alt.ifBlank { "디시콘" }
                        BlockedDcconRow(source, dccon.path, title, "이 디시콘만", uiColors) { unblock(title) { state.unblockDccon(dccon.path) } }
                    }
                    undo?.let { last ->
                        UndoRow("‘${last.title}’ 차단을 풀었어요", uiColors, key = last, onTimeout = { undo = null }) {
                            state.restoreBlocked(last.dccons, last.packs)
                            undo = null
                        }
                    }
                }
            }
            // 디시 앱에 이미 만들어 둔 차단 목록을 한 번에 옮긴다(사용자 2026-11-22). 세 탭을 다 채우므로 탭과 상관없이 보인다.
            if (pickBackupFile != null) TextButton(
                onClick = { backupGuide = true },
                modifier = Modifier.padding(top = 4.dp).offset(x = (-12).dp).heightIn(min = 48.dp)
            ) { Text("디시 앱에서 차단 목록 가져오기") }
        }

        Spacer(Modifier.height(4.dp))
        SectionLabel("지켜보기 설정", uiColors)
        CommentCleanerCard(uiColors) {
            Row {
                // 떠 있는 칸 이름은 회색 칸 위에 카드색 조각을 남겨, 이름은 칸 위에 두고 단위는 숫자 옆에 둔다.
                Column(Modifier.weight(1f)) {
                    Text("확인 간격", style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary,
                        modifier = Modifier.padding(bottom = 4.dp))
                    OutlinedTextField(
                        value = state.intervalSeconds,
                        onValueChange = state::editInterval,
                        suffix = { Text("초") },
                        isError = state.badInterval,
                        keyboardOptions = timeKeyboard,
                        keyboardActions = timeActions,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().then(commitTimes).semantics { contentDescription = "확인 간격(초)" },
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors
                    )
                }
                Spacer(Modifier.width(8.dp))
                // 떠 있는 칸 이름은 회색 칸 위에 카드색 조각을 남겨, 이름은 칸 위에 두고 단위는 숫자 옆에 둔다.
                Column(Modifier.weight(1f)) {
                    Text("지켜볼 시간", style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary,
                        modifier = Modifier.padding(bottom = 4.dp))
                    OutlinedTextField(
                        value = state.monitorMinutes,
                        onValueChange = state::editDuration,
                        suffix = { Text("분") },
                        isError = state.badDuration,
                        keyboardOptions = timeKeyboard,
                        keyboardActions = timeActions,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().then(commitTimes).semantics { contentDescription = "지켜볼 시간(분)" },
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors
                    )
                }
            }
            // 비었거나 너무 작은 값은 저장하지 않아 마지막으로 맞았던 값으로 계속 돈다.
            state.applied?.settings?.let { now ->
                if (state.badInterval) BadLine("5초보다 짧아서 ${now.intervalSeconds}초마다 확인하고 있어요", uiColors)
                if (state.badDuration) BadLine("1분보다 짧아서 ${now.monitorMinutes}분 동안 지켜보고 있어요", uiColors)
            }
            FieldHint("확인 간격마다 새 글을 찾고, 글마다 지켜볼 시간 동안 댓글을 봐요".keepWords(), uiColors)
        }
    }
    if (picking) DcconPickerSheet(source, state, uiColors) { picking = false }
    if (backupGuide && pickBackupFile != null) DcAppBackupGuideDialog(backupOnPc, uiColors, onPick = {
        backupGuide = false
        // 20MB까지 받으니 풀기·읽기는 화면 스레드 밖에서.
        pickBackupFile { text -> if (text != null) backupScope.launch {
            backupDialog = BackupPick(withContext(Dispatchers.Default) { parseDcAppBackup(text) })
        } }
    }, onDismiss = { backupGuide = false })
    backupDialog?.let { pick ->
        DcAppBackupDialog(pick.backup, uiColors, onImport = {
            pick.backup?.let { state.importBackup(it) }
            backupDialog = null
        }, onDismiss = { backupDialog = null })
    }
    if (aiHelpOpen) AiRegexHelpDialog(uiColors, aiRegexPrompt(DeleteFilterType.COMMENT_CONTENT_REGEX, autoClean = true)) { aiHelpOpen = false }
}

/** 고른 백업 파일(읽지 못했으면 [backup]이 null). 같은 파일을 다시 골라도 창이 다시 뜨게 감싼다. */
private class BackupPick(val backup: DcAppBackup?)

private val BLOCK_TABS = listOf("단어", "사람", "디시콘")

/**
 * 차단할 것 탭. 앱의 다른 고르기(갤러리·갤창랭킹·반고닉)와 같은 모양으로(시안 3개 채점 1등, 2026-11-12).
 * 고르지 않은 탭에 뭐가 있는지 보이게 개수를 붙이고, 건너뛰는 틀린 줄이 있는 탭은 주황 바탕·아이콘으로(가운데 칸 테두리는 칸 사이 선과 겹쳐 깨져 보인다).
 */
@Composable
private fun BlockTabs(selected: Int, counts: List<Int>, badTabs: List<Boolean>, uiColors: UiColors, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        BLOCK_TABS.forEachIndexed { i, name ->
            val bad = badTabs[i]
            SegmentedButton(
                selected = selected == i,
                onClick = { onSelect(i) },
                shape = SegmentedButtonDefaults.itemShape(i, BLOCK_TABS.size),
                icon = { if (bad) Icon(Icons.Outlined.ErrorOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = uiColors.warningText) },
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = if (bad) uiColors.warningText.copy(alpha = 0.12f) else uiColors.primary.copy(alpha = 0.16f),
                    activeContentColor = if (bad) uiColors.warningText else uiColors.primary,
                    inactiveContentColor = if (bad) uiColors.warningText else uiColors.textSecondary,
                ),
                modifier = Modifier.semantics {
                    contentDescription = "$name ${counts[i]}" + (if (i == 1) "명" else "개") + if (bad) ", 확인 필요" else ""
                }
            ) {
                // 360dp에서 개수·주의 아이콘까지 붙으면 칸이 모자라 글자만 조금 줄인다(잘리지 않게).
                Text(name + if (counts[i] > 0) " ${counts[i]}" else "", maxLines = 1, softWrap = false,
                    autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize),
                    fontWeight = if (selected == i) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

/**
 * 사람 탭 안에서 식별코드·IP·닉네임 중 칸 하나를 고른다. 위 탭과 같은 막대를 두 줄 쌓으면 같은 급으로 읽혀서
 * 작은 칩으로 딸린 선택임을 보인다(시안 2개 채점: 칩 8.2 > 막대 두 줄 7.1, 2026-11-12).
 */
@Composable
private fun PersonTabs(selected: Int, counts: List<Int>, bad: List<Boolean>, uiColors: UiColors, onSelect: (Int) -> Unit) {
    // 개수·주의 아이콘이 붙어 360dp에서 한 줄을 넘으면 칩째 다음 줄로 넘긴다.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PERSON_FIELDS.map { it.label }.forEachIndexed { i, name ->
            FilterChip(
                selected = selected == i,
                onClick = { onSelect(i) },
                label = { Text(name + if (counts[i] > 0) " ${counts[i]}" else "", maxLines = 1,
                    fontWeight = if (selected == i) FontWeight.SemiBold else FontWeight.Medium) },
                leadingIcon = if (bad[i]) { { Icon(Icons.Outlined.ErrorOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = uiColors.warningText) } } else null,
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = if (bad[i]) uiColors.warningText.copy(alpha = 0.12f) else uiColors.primary.copy(alpha = 0.16f),
                    selectedLabelColor = if (bad[i]) uiColors.warningText else uiColors.primary,
                    labelColor = if (bad[i]) uiColors.warningText else uiColors.textSecondary,
                ),
                modifier = Modifier.semantics { contentDescription = "$name ${counts[i]}개" + if (bad[i]) ", 확인 필요" else "" }
            )
        }
    }
}

@Composable
private fun BadLine(text: String, uiColors: UiColors) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = uiColors.warningText, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun FieldHint(text: String, uiColors: UiColors) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, modifier = Modifier.padding(top = 6.dp))
}

/** 차단한 콘·팩 한 줄: 그림 · 이름 · 설명 · 빼기. */
@Composable
private fun BlockedDcconRow(source: DcconSource, path: String, title: String, detail: String, uiColors: UiColors,
                            onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        DcconThumb(source, path, title, uiColors, Modifier.size(44.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }
        IconButton(onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "$title 차단 풀기", tint = uiColors.textSecondary) }
    }
}

@Composable
private fun CommentCleanerCard(uiColors: UiColors, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = uiColors.card), shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}
