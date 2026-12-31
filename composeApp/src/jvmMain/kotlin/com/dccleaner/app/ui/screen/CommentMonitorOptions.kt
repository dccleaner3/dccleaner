package com.dccleaner.app.ui.screen

import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import com.dccleaner.app.ui.shared.DescriptionWithHelp
import com.dccleaner.app.ui.shared.HelpLinkLine
import com.dccleaner.app.ui.shared.helpPage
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
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Button
import kotlinx.coroutines.delay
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.dccleaner.app.ui.theme.dccleanerSwitchColors
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Close
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.network.COMMENT_CLEANER_DCCON_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_REGEX_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_WORD_PREFIX
import com.dccleaner.app.remote.TubeomListFetcher
import com.dccleaner.app.network.blockedIdRule
import com.dccleaner.app.network.blockedIpRule
import com.dccleaner.app.network.blockedNickRule
import com.dccleaner.app.network.keywordRule
import com.dccleaner.app.network.commentCleanerRuleProblem
import com.dccleaner.app.network.COMMENT_REGEX_WIDENS
import com.dccleaner.app.runtime.REGEX_MATCHES_EMPTY
import com.dccleaner.app.runtime.REGEX_TOO_LARGE
import com.dccleaner.app.ui.theme.dccleanerOutlinedTextFieldColors
import com.dccleaner.app.runtime.CommentCleanerLog
import com.dccleaner.app.ui.card.UndoRow
import com.dccleaner.app.ui.dialog.keepWords
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.TextFieldColors
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.style.TextAlign
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.AppRow
import com.dccleaner.app.ui.theme.IconChip
import com.dccleaner.app.ui.theme.PrimaryButton
import com.dccleaner.app.ui.theme.SectionTitle
import com.dccleaner.app.ui.theme.SoftButton
import com.dccleaner.app.ui.theme.pickedBackground
import com.dccleaner.app.ui.theme.tabularNums

private const val COMMENT_CLEANER_KEYWORDS = "keywords"
private const val COMMENT_CLEANER_INTERVAL = "interval_seconds"
private const val COMMENT_CLEANER_DURATION = "monitor_minutes"
private const val COMMENT_CLEANER_ENABLED = "enabled"
private const val COMMENT_CLEANER_NO_SWITCH = "no_switch"
/** 상태 카드의 켜기/끄기(사용자 2026-12-26 되살림). 옛 [COMMENT_CLEANER_ENABLED]는 한 번 비우기에만 쓰여 따로 둔다. */
private const val COMMENT_CLEANER_SWITCH = "switch_on"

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
/** 투범 문장 목록으로도 지울지와 받아 둔 목록(한 줄에 한 문장)·받은 시각. 목록은 사이트 파일을 하루 한 번 새로 받는다. */
private const val COMMENT_CLEANER_TUBEOM = "tubeom_on"
private const val COMMENT_CLEANER_TUBEOM_LIST = "tubeom_list"
private const val COMMENT_CLEANER_TUBEOM_FETCHED = "tubeom_fetched_at"
private const val TUBEOM_REFRESH_MILLIS = 24 * 60 * 60_000L

private fun savedTubeom(prefs: KeyValueStore): List<String> =
    if (prefs.getBoolean(COMMENT_CLEANER_TUBEOM, false)) parseKeywords(prefs.getString(COMMENT_CLEANER_TUBEOM_LIST, "")) else emptyList()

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
internal fun commentCleanerRules(keywords: String, people: List<String>, dccons: List<BlockedDccon>, packs: List<BlockedPack>,
                                  tubeom: List<String> = emptyList()): List<String> =
    (parseKeywords(keywords).filter(::validKeyword).map(::keywordRule) +
        // 투범 문장은 글자 그대로 찾는다("정규식:" 등으로 시작해도 낱말로).
        tubeom.map { if (it.startsWith(COMMENT_CLEANER_REGEX_PREFIX)) COMMENT_CLEANER_WORD_PREFIX + it else keywordRule(it) } +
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

/**
 * 켜져 있고 하루가 지났으면 투범 목록을 새로 받아 둔다. 로그인한 동안 한 시간마다 부른다(화면을 안 여는 사람도 고친 목록을 받게).
 * 못 받으면 가진 목록을 그대로 쓴다. 목록이 바뀌었으면 true(감시에 다시 넘길 때).
 */
suspend fun refreshSavedTubeom(prefs: KeyValueStore): Boolean {
    if (!prefs.getBoolean(COMMENT_CLEANER_TUBEOM, false)) return false
    val last = prefs.getString(COMMENT_CLEANER_TUBEOM_FETCHED, "").toLongOrNull() ?: 0L
    val now = System.currentTimeMillis()
    val had = prefs.getString(COMMENT_CLEANER_TUBEOM_LIST, "")
    if (now - last < TUBEOM_REFRESH_MILLIS && had.isNotEmpty()) return false
    val fetched = TubeomListFetcher.fetch()?.joinToString("\n")
    if (fetched != null) prefs.putString(COMMENT_CLEANER_TUBEOM_LIST, fetched)
    if (fetched != null || had.isNotEmpty()) prefs.putString(COMMENT_CLEANER_TUBEOM_FETCHED, now.toString())
    prefs.flush()
    return fetched != null && fetched != had
}

/** 아직 치고 있는 줄. [key]는 그 칸의 저장 이름. */
private data class DraftLine(val key: String, val line: String)

/** 치던 줄은 규칙에서 뺀다("대출"을 치다 만 "대"로 지우지 않게). 앱을 다시 켜면 칸을 벗어난 것이라 저장하지 않는다. */
@Volatile private var draftLine: DraftLine? = null

/** 로그인 직후 감시를 다시 켤 때와 화면에서 고칠 때마다 쓴다. 스위치를 꺼 두었으면 규칙이 비어 감시를 안 한다. [SavedCommentCleanerSettings.keywords]는 사람·디시콘까지 섞인 규칙이다. */
fun loadSavedCommentMonitor(prefs: KeyValueStore): SavedCommentCleanerSettings {
    migrateCommentCleanerSwitch(prefs)
    val draft = draftLine
    fun lines(key: String) = prefs.getString(key, "").let { text ->
        if (draft?.key != key) text else text.lineSequence().filter { it.trim() != draft.line }.joinToString("\n")
    }
    return SavedCommentCleanerSettings(
        keywords = if (!prefs.getBoolean(COMMENT_CLEANER_SWITCH, true)) emptyList()
        else commentCleanerRules(lines(COMMENT_CLEANER_KEYWORDS), PERSON_FIELDS.map { lines(it.key) },
            decodeDccons(prefs.getString(COMMENT_CLEANER_DCCONS, "")), decodePacks(prefs.getString(COMMENT_CLEANER_PACKS, "")),
            savedTubeom(prefs)),
        intervalSeconds = prefs.getInt(COMMENT_CLEANER_INTERVAL, 60).coerceAtLeast(MIN_INTERVAL_SECONDS),
        monitorMinutes = prefs.getInt(COMMENT_CLEANER_DURATION, 10).coerceAtLeast(1)
    )
}

private const val MIN_INTERVAL_SECONDS = 5

/** 화면이 감시에 넘긴 설정과 그때 투범 문구 수. */
data class AppliedCommentCleaner(val settings: SavedCommentCleanerSettings, val tubeom: Int = 0)

@Stable
class CommentMonitorState(private val prefs: KeyValueStore) {
    init {
        migrateCommentCleanerSwitch(prefs)
        draftLine = null
    }
    /** 켜기/끄기 스위치. 꺼도 차단할 것은 남는다. */
    var switchedOn by mutableStateOf(prefs.getBoolean(COMMENT_CLEANER_SWITCH, true))
        private set
    /** 치고 있어 아직 적용하지 않은 줄이 있는 칸의 저장 이름(없으면 null). */
    var draftField by mutableStateOf<String?>(null)
        private set
    var keywords by mutableStateOf(prefs.getString(COMMENT_CLEANER_KEYWORDS, ""))
    /** 사람 칸들([PERSON_FIELDS] 순서). */
    var people by mutableStateOf(PERSON_FIELDS.map { prefs.getString(it.key, "") })
        private set
    var dccons by mutableStateOf(decodeDccons(prefs.getString(COMMENT_CLEANER_DCCONS, "")))
        private set
    var packs by mutableStateOf(decodePacks(prefs.getString(COMMENT_CLEANER_PACKS, "")))
        private set
    var tubeomOn by mutableStateOf(prefs.getBoolean(COMMENT_CLEANER_TUBEOM, false))
        private set
    /** 받아 둔 투범 문장(켜져 있지 않아도 남겨 둔다). */
    var tubeomList by mutableStateOf(parseKeywords(prefs.getString(COMMENT_CLEANER_TUBEOM_LIST, "")))
        private set
    var intervalSeconds by mutableStateOf(prefs.getInt(COMMENT_CLEANER_INTERVAL, 60).toString())
    var monitorMinutes by mutableStateOf(prefs.getInt(COMMENT_CLEANER_DURATION, 10).toString())
    /** 마지막으로 감시에 넘긴 것. 아직 안 넘겼으면 null. */
    var applied by mutableStateOf<AppliedCommentCleaner?>(null)
        private set

    // 고친 값은 바로 저장한다. 감시에는 화면이 손을 멈춘 뒤 [apply]로 넘긴다.
    // [cursor]는 칸에서 칠 때 커서 자리다. 그 줄이 새로 쓰거나 고친 줄이면 다 쓸 때까지([settleDraft]·엔터) 적용을 미룬다.
    fun editKeywords(value: String, cursor: Int? = null) {
        markDraft(COMMENT_CLEANER_KEYWORDS, keywords, value, cursor)
        keywords = value
        prefs.putString(COMMENT_CLEANER_KEYWORDS, value)
    }

    fun editPerson(field: Int, value: String, cursor: Int? = null) {
        markDraft(PERSON_FIELDS[field].key, people[field], value, cursor)
        people = people.toMutableList().also { it[field] = value }
        prefs.putString(PERSON_FIELDS[field].key, value)
    }

    private fun markDraft(key: String, before: String, value: String, cursor: Int?) {
        val settled = parseKeywords(before) - setOfNotNull(draftLine?.takeIf { it.key == key }?.line)
        val line = cursor?.let { value.take(it).substringAfterLast('\n') + value.drop(it).substringBefore('\n') }?.trim().orEmpty()
        draftLine = if (line.isEmpty() || line in settled) null else DraftLine(key, line)
        draftField = draftLine?.key
    }

    /** 감시에 넘긴 규칙이 있는지. */
    val guarding: Boolean get() = applied?.settings?.keywords?.isNotEmpty() == true

    /** 칸이나 앱을 벗어나 치던 줄도 적용할 때가 됐다. 미뤄 둔 줄이 있었으면 true. */
    fun settleDraft(): Boolean {
        if (draftField == null) return false
        draftLine = null
        draftField = null
        return true
    }

    fun switchOn(on: Boolean) {
        settleDraft()
        switchedOn = on
        prefs.putBoolean(COMMENT_CLEANER_SWITCH, on)
        prefs.flush()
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

    fun switchTubeom(on: Boolean) {
        tubeomOn = on
        prefs.putBoolean(COMMENT_CLEANER_TUBEOM, on)
        prefs.flush()
    }

    /** 켜져 있는데 받은 목록이 없거나 하루가 지났으면 새로 받을 때다. */
    fun tubeomDue(now: Long): Boolean = tubeomOn &&
        (tubeomList.isEmpty() || now - (prefs.getString(COMMENT_CLEANER_TUBEOM_FETCHED, "").toLongOrNull() ?: 0L) >= TUBEOM_REFRESH_MILLIS)

    /** 새로 받은 목록으로 바꾼다. 못 받았으면(null) 가진 목록은 두고 받은 시각만 넘겨 하루 뒤 다시 본다. */
    fun storeTubeom(fetched: List<String>?, now: Long) {
        if (fetched != null) {
            tubeomList = fetched
            prefs.putString(COMMENT_CLEANER_TUBEOM_LIST, fetched.joinToString("\n"))
        }
        if (fetched != null || tubeomList.isNotEmpty()) prefs.putString(COMMENT_CLEANER_TUBEOM_FETCHED, now.toString())
        prefs.flush()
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
    val personCounts: List<Int> get() = PERSON_FIELDS.zip(people).map { (field, text) -> settledLines(field.key, text).count { field.rule(it) != null } }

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

    val keywordCount: Int get() = settledLines(COMMENT_CLEANER_KEYWORDS, keywords).count(::validKeyword)

    /** 아직 적용하지 않은 치던 줄을 뺀 줄들(개수도 실제로 지키는 것만 센다). */
    private fun settledLines(key: String, text: String) = parseKeywords(text).let { lines ->
        if (draftField == key) lines - setOfNotNull(draftLine?.line) else lines
    }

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
        applied = AppliedCommentCleaner(next, if (tubeomOn) tubeomList.size else 0)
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
    backupOnPc: Boolean = false,
    /** 안드로이드: 디시 앱을 연다(없으면 false). 투범 목록을 복사한 뒤 바로 붙여 넣으러 가게. */
    openDcApp: (() -> Boolean)? = null
) {
    val keywordCount = state.keywordCount
    val dcconCount = state.dcconCount
    // 틀린 줄은 막지 않고 건너뛰므로 오류(빨강)가 아니라 주의(주황)로 보인다.
    val fieldColors = dccleanerOutlinedTextFieldColors(uiColors).copy(
        errorIndicatorColor = uiColors.warningText, errorCursorColor = uiColors.warningText, errorContainerColor = uiColors.surfaceVariant)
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
    // 저장 버튼 없이 고친 것을 바로 저장하고 감시에 넘긴다(사용자 2026-11-12). 손을 멈추고 1초 뒤에 넘기고,
    // 화면을 처음 열 때와 떠날 때는 바로 넘긴다(멈춰 있던 감시도 이때 다시 켜진다).
    // 치고 있는 줄은 엔터를 누르거나 칸·앱을 벗어날 때 넘긴다(사용자 2026-12-26).
    val start by rememberUpdatedState(onStartCommentCleaner)
    val stop by rememberUpdatedState(onStopCommentCleaner)
    LaunchedEffect(state.keywords, state.people, state.dccons, state.packs, state.tubeomOn, state.tubeomList, state.draftField) {
        // 첫 단어는 엔터를 누르면 바로 시작한다("꺼져 있어요"로 잠깐 되돌아가 보이지 않게).
        if (state.applied != null && (state.guarding || state.draftField != null)) delay(1_000L)
        state.apply(start, stop)
    }
    DisposableEffect(state) {
        onDispose {
            state.settleDraft()
            state.commitTimes()
            if (state.applied?.settings != state.settings()) state.apply(start, stop)
        }
    }
    val leaveField = { if (state.settleDraft()) state.apply(start, stop) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { leaveField() }
    // 안드로이드는 자판만 내려도 칸의 커서가 남아 있어 따로 본다. 알림창·자판 고르기로 잠깐 내려간 것은 벗어난 것이 아니라
    // 화면이 다시 앞에 온 뒤 1초 동안 자판이 안 돌아올 때만 적용한다. PC는 다른 창으로 가면 바로 적용한다.
    // shortcut: 안드로이드 화면 분할에서 옆 앱으로 가면 돌아올 때 적용된다(덜 지우는 쪽), 문의가 오면 isInMultiWindowMode를 넘긴다.
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(typing, windowFocused) {
        if (state.draftField == null || typing) return@LaunchedEffect
        if (backupOnPc) { if (!windowFocused) leaveField() }
        else if (windowFocused) { delay(1_000); leaveField() }
    }
    // 확인 간격·감시 시간은 칸을 벗어날 때 넘긴다(고치는 도중 값으로 돌지 않게).
    val commitTimes = Modifier.onFocusChanged { if (!it.isFocused && state.commitTimes()) state.apply(start, stop) }
    // 완료 키는 칸을 벗어나게 해 위 저장·적용을 바로 돌린다.
    val focusManager = LocalFocusManager.current
    val timeKeyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done)
    val timeActions = KeyboardActions(onDone = { focusManager.clearFocus() })
    // 투범 문장 목록은 켤 때와 화면을 열 때 하루가 지났으면 새로 받는다(받으면 위에서 감시에 넘긴다).
    // 로그인하며 감시를 다시 켤 때도 [refreshSavedTubeom]으로 받는다(목록에서 뺀 문장이 화면을 안 여는 사람에게도 닿게).
    var tubeomFailed by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    // 디시 앱에는 밖에서 차단 목록을 넣는 길(주소·서버)이 없어, 줄마다 한 단어로 들어가는 붙여넣기로 넣는다(사용자 2026-12-20).
    var tubeomCopy by remember { mutableStateOf<String?>(null) }
    var tubeomCopying by remember { mutableStateOf(false) }
    LaunchedEffect(tubeomCopy) { if (tubeomCopy != null) { delay(8_000); tubeomCopy = null } }
    var tubeomRetry by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.tubeomOn, tubeomRetry) {
        if (!state.tubeomDue(System.currentTimeMillis())) return@LaunchedEffect
        tubeomFailed = false
        val fetched = TubeomListFetcher.fetch()
        state.storeTubeom(fetched, System.currentTimeMillis())
        tubeomFailed = fetched == null && state.tubeomList.isEmpty()
    }
    // 차단한 팩은 판매자가 콘을 더할 수 있어 하루 한 번 새로 받는다(받으면 위에서 감시에 넘긴다).
    LaunchedEffect(Unit) {
        state.packs.filter { it.stale(System.currentTimeMillis()) }.forEach { pack ->
            GallogWork.awaitIdle()
            state.refreshPack(pack, source.pack(pack.paths.first()), System.currentTimeMillis())
            delay(Cleaner.PAGE_REQUEST_DELAY)
        }
    }

    val applied = state.applied
    val hasRules = state.guarding
    val activity by CommentCleanerLog.state.collectAsState()
    val watching = running && hasRules && !activity.failing
    Column(modifier) {
        DescriptionWithHelp("내 새 글에 달린 차단 댓글을 지워요",
            "comment-auto-delete", uiColors)
        Spacer(Modifier.height(8.dp))
        AppCard(uiColors) {
            // 그림과 큰 글자로 꺼짐·지켜보는 중·멈춤·오류를 같은 자리에 보인다(색을 못 가려도 알게 그림 모양도 다르다).
            // 투범만 켰는데 아직 못 지키면 "꺼져 있어요"라고 하지 않는다(스위치는 켜져 있다).
            val tubeomOnly = state.switchedOn && state.tubeomOn && state.tubeomList.isEmpty() && !hasRules
            val tubeomMissing = state.switchedOn && state.tubeomOn && tubeomFailed
            val nothingToBlock = keywordCount + state.userCount + dcconCount == 0 && !state.tubeomOn
            // 차단할 것이 없으면 켤 것도 없어 스위치를 두지 않는다. 꺼 둔 채 비웠으면 다시 켤 수 있게 남긴다.
            val showSwitch = !nothingToBlock || !state.switchedOn
            // 켜면 치던 줄도 같이 적용되므로 치는 중에도 누를 수 있다.
            val canSwitch = !nothingToBlock || state.draftField != null
            // 첫 단어를 치는 중이라 아직 지킬 것이 없다.
            val writingFirst = state.switchedOn && !hasRules && state.draftField != null
            val on = MaterialTheme.colorScheme.onSurface
            val (status, statusColor) = when {
                tubeomOnly && tubeomMissing -> "멈춰 있어요" to uiColors.warningText
                tubeomOnly -> "투범 목록 받는 중…" to on
                writingFirst -> "쓰는 중…" to on
                !hasRules -> "꺼져 있어요" to on
                // 확인이 연달아 실패하면(로그인 풀림이 가장 흔하다) 조용히 다시 하지 않고 알린다.
                running && activity.failing -> "못 지우는 중" to uiColors.warningText
                running -> "지켜보는 중" to on
                else -> "멈춰 있어요" to uiColors.warningText
            }
            Row(if (showSwitch) Modifier.toggleable(state.switchedOn, enabled = canSwitch, role = Role.Switch) { state.switchOn(it); state.apply(start, stop) } else Modifier,
                verticalAlignment = Alignment.CenterVertically) {
                IconChip(when {
                    hasRules && !running -> Icons.Filled.Pause
                    hasRules && activity.failing || tubeomOnly && tubeomMissing -> Icons.Outlined.ErrorOutline
                    else -> Icons.Filled.AutoDelete
                }, when {
                    statusColor == uiColors.warningText -> uiColors.warningText
                    running && hasRules -> uiColors.primary
                    else -> Color.Unspecified
                }, size = 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("자동으로 지우기", style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                    Text(status.keepWords(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = statusColor)
                }
                if (showSwitch) {
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = state.switchedOn, onCheckedChange = null, enabled = canSwitch, colors = dccleanerSwitchColors(uiColors))
                }
            }
            val hint = when {
                tubeomOnly -> null
                !state.switchedOn -> if (nothingToBlock) "차단할 것을 넣고 켜 주세요" else "넣어 둔 것은 그대로 있어요"
                writingFirst -> "다 쓰고 엔터를 누르면 시작해요"
                !hasRules -> "차단할 것을 넣으면 바로 시작해요"
                running && activity.failing -> "로그인이 풀렸을 수 있어요 · 다시 로그인해 주세요"
                running -> listOfNotNull(activity.lastCheckedAt?.let { "마지막 확인 ${clock(it)}" },
                    applied?.settings?.let { "새 글마다 ${it.monitorMinutes}분 지켜봐요" }).joinToString(" · ")
                else -> activity.stopReason
            }
            // 지키는 중이어도 건너뛰는 줄이 있으면 이 카드만 보는 사람도 알게 붙인다.
            val skipped = state.skippedCount.takeIf { running && hasRules && it > 0 }
            // 투범 문구 수는 아래 세 타일에 없어(투범 카드는 첫 화면 밖) 여기에 둔다. 감시에 실제로 넘긴 수다.
            val tubeom = applied?.tubeom?.takeIf { watching && it > 0 }
            if (hint != null || skipped != null || tubeom != null) Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                hint?.let { Text(it.keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary) }
                tubeom?.let { Text("투범 문구 ${"%,d".format(it)}개", style = MaterialTheme.typography.bodyMedium.tabularNums, color = uiColors.textSecondary) }
                skipped?.let { Text("${it}줄 건너뜀", style = MaterialTheme.typography.bodyMedium, color = uiColors.warningText) }
            }
            if (tubeomMissing) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("투범 목록을 받지 못했어요".keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.warningText,
                    modifier = Modifier.weight(1f).padding(end = 12.dp))
                SoftButton("다시 받기", { tubeomRetry++ }, compact = true)
            }
            // 앱·서비스가 다시 켜지며 멈췄으면 바로 다시 시작한다. 까닭과 할 일이 붙어 있게 화면 아래가 아니라 이 카드에 둔다.
            if (hasRules && !running) PrimaryButton("다시 시작", { state.apply(start, stop) }, Modifier.fillMaxWidth().padding(top = 16.dp))
            // 한 일: 오늘 지운 수와 최근 지운 댓글(메모리에만 두고 앱을 끄면 사라진다).
            if (hasRules && (running || activity.recent.isNotEmpty())) {
                val count = activity.deletedToday(System.currentTimeMillis())
                StatRow("오늘 지운 댓글", activity.lastDeletedAt?.takeIf { count > 0 }?.let { "마지막 ${clock(it)}" }, count, uiColors)
                // 차단할 것이 화면 아래로 밀리지 않게 몇 개만 보이고, 나머지는 눌러서 이 자리에 펼친다.
                var showAll by rememberSaveable { mutableStateOf(false) }
                (if (showAll) activity.recent else activity.recent.take(RECENT_SHOWN)).forEach { note ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(note.text.ifBlank { "(글자 없는 댓글)" }.keepWords(), style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        Text("${note.match.label} · ${clock(note.atMillis)}", style = MaterialTheme.typography.bodySmall.tabularNums,
                            color = uiColors.textSecondary, maxLines = 1)
                    }
                }
                // 누르는 높이는 48dp로 두고, 아래쪽은 카드 안쪽 여백과 겹쳐 빈칸이 커 보이지 않게 한다.
                if (activity.recent.size > RECENT_SHOWN) TextButton({ showAll = !showAll }, Modifier.layout { measurable, constraints ->
                    val button = measurable.measure(constraints)
                    layout(button.width, button.height - 12.dp.roundToPx()) { button.place(0, 0) }
                }.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(if (showAll) "접기" else "더 보기", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = uiColors.primary)
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        SectionTitle("차단할 것")
        Spacer(Modifier.height(8.dp))
        // 감시에 넘긴 개수는 1초쯤 늦어, 바로 아래 목록과 어긋나지 않게 화면의 값을 센다.
        BlockTiles(tab, listOf(keywordCount, state.userCount, dcconCount),
            listOf(state.badKeyword != null, state.badUser, false), uiColors) { tab = it }
        Spacer(Modifier.height(10.dp))
        AppCard(uiColors) {
            when (tab) {
                0 -> {
                    RuleField(state.keywords, state::editKeywords, leaveField, "차단할 단어", "예) 광고\n홍보\n${COMMENT_CLEANER_REGEX_PREFIX}(광고|홍보)\\d+",
                        state.badKeyword != null, fieldColors)
                    // 틀린 줄이 있으면 이미 '정규식:'을 쓴 것이라 사용법 안내 대신 그 줄의 문제만 보인다.
                    // 정규식 도움말 링크는 늘 아래 따로 한 줄: 치는 동안 틀린 줄이 생겼다 사라져도 링크 자리가 그대로라 아래가 출렁이지 않고,
                    // 오류 끝에 붙어 오류의 일부로 읽히지도 않는다.
                    val bad = state.badKeyword
                    if (bad != null) BadLine(badKeywordMessage(bad).keepWords(), uiColors)
                    else if (state.draftField != null) FieldHint(DRAFT_HINT.keepWords(), uiColors)
                    else FieldHint("고급: ‘${COMMENT_CLEANER_REGEX_PREFIX}’으로 시작하면 패턴으로 찾아요".keepWords(), uiColors)
                    HelpLinkLine("정규식 도움말 ›", helpPage("comment-auto-delete") + "#regex", uiColors)
                }
                1 -> {
                    val badPeople = state.badPeople
                    PersonTabs(personTab, state.personCounts, badPeople.map { it != null }, uiColors) { personTab = it }
                    Spacer(Modifier.height(12.dp))
                    val field = PERSON_FIELDS[personTab]
                    val bad = badPeople[personTab]
                    // 칸을 바꾸면 앞 칸을 벗어난 것으로 치게 칸마다 따로 둔다.
                    key(personTab) {
                        RuleField(state.people[personTab], { text, cursor -> state.editPerson(personTab, text, cursor) }, leaveField,
                            "차단할 ${field.label}", field.example, bad != null, fieldColors)
                    }
                    if (bad != null) BadLine("‘$bad’ 줄은 알아볼 수 없어서 건너뛰어요", uiColors)
                    else if (state.draftField != null) FieldHint(DRAFT_HINT.keepWords(), uiColors)
                    if (field.hint.isNotEmpty()) FieldHint(field.hint, uiColors)
                }
                else -> {
                    // 차단한 콘이 많으면 목록 끝이 화면 밖으로 밀리므로 고르기 버튼을 목록 위에 둔다.
                    // 되돌리기는 몇 초 동안 이 버튼 자리에 둔다: 목록이 길어도 바로 보이고, 연달아 풀 때 목록이 밀려 다른 콘을 누르지 않는다.
                    Box(Modifier.fillMaxWidth().heightIn(min = maxOf(56.dp, 24.dp + 24.dp * LocalDensity.current.fontScale)), contentAlignment = Alignment.Center) {
                        val last = undo
                        if (last == null) SoftButton("디시콘 고르기", { picking = true }, Modifier.fillMaxWidth())
                        else UndoRow("차단을 풀었어요", uiColors, key = last, name = last.title, onTimeout = { undo = null }) {
                            state.restoreBlocked(last.dccons, last.packs)
                            undo = null
                        }
                    }
                    if (dcconCount == 0 && undo == null) Text("아직 없어요", style = MaterialTheme.typography.bodyMedium,
                        color = uiColors.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 20.dp))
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
                    if (state.packs.isNotEmpty()) GroupLabel("팩 전체", uiColors)
                    state.packs.forEach { pack ->
                        val title = pack.title.ifBlank { "디시콘 팩" }
                        BlockedPackRow(source, pack.paths.first(), title, "디시콘 ${pack.paths.size}개",
                            uiColors) { unblock(title) { state.unblockPack(pack.idx) } }
                    }
                    if (state.dccons.isNotEmpty()) {
                        GroupLabel("이 디시콘만", uiColors)
                        // 가져온 목록은 수십 개가 되기도 해서 한 줄에 네 개씩(큰 글씨에서는 이름이 읽히게 세 개씩) 그림으로 보인다.
                        val perRow = if (LocalDensity.current.fontScale >= BIG_FONT_SCALE) 3 else 4
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            state.dccons.chunked(perRow).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEach { dccon ->
                                        val title = dccon.alt.ifBlank { "디시콘" }
                                        BlockedDcconTile(source, dccon.path, title, uiColors, Modifier.weight(1f)) { unblock(title) { state.unblockDccon(dccon.path) } }
                                    }
                                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        // 투범(투표 거부 도배 매크로)만 쓰는 문구 목록. 단어 하나("투표")로 막으면 평범한 댓글도 지워져서
        // 평범한 댓글에 없는 문구만 넣는다(사용자 2026-12-20). 켜면 지워지는 것이 늘어나니 어느 칸을 보든 늘 보이게 따로 둔다.
        // 디시 앱에 이미 만들어 둔 차단 목록 가져오기(사용자 2026-11-22)도 단어·사람·디시콘을 다 채우므로 칸 밖인 여기에 같이 둔다.
        AppCard(uiColors, padding = 0.dp) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp)) {
                SheetSwitchRow(
                    uiColors, state.tubeomOn, "투범 댓글도 지우기",
                    when {
                        !state.tubeomOn -> "투범만 쓰는 문구가 든 댓글을 지워요"
                        tubeomFailed -> "목록을 받지 못했어요"
                        state.tubeomList.isEmpty() -> "목록 받는 중…"
                        else -> "문구 ${"%,d".format(state.tubeomList.size)}개 · 매일 새로 받아요"
                    }.keepWords(),
                    onCheckedChange = state::switchTubeom,
                    subtitleColor = if (state.tubeomOn && tubeomFailed) uiColors.warningText else uiColors.textSecondary
                )
                Spacer(Modifier.height(4.dp))
                if (state.tubeomOn && tubeomFailed) SoftButton("다시 받기", { tubeomRetry++ }, compact = true)
                else SoftButton(
                    if (tubeomCopying) "목록 받는 중…" else if (openDcApp != null) "디시 앱에도 넣기" else "디시 앱에 넣을 목록 복사",
                    enabled = !tubeomCopying,
                    compact = true,
                    onClick = {
                        tubeomCopying = true
                        backupScope.launch {
                            // 디시 앱은 가리기만 하니 "투표" 한 단어 + 투표 없는 투범 문구로 짧게 넣는다(사용자 2026-12-20).
                            val list = TubeomListFetcher.fetchDcApp().orEmpty()
                            tubeomCopying = false
                            if (list.isEmpty()) { tubeomCopy = "목록을 받지 못했어요 · 잠시 뒤 다시 눌러 주세요"; return@launch }
                            clipboard.setText(AnnotatedString(list.joinToString("\n")))
                            val opened = openDcApp?.invoke() == true
                            tubeomCopy = "‘투표’ 포함 ${"%,d".format(list.size)}줄을 복사했어요 · " +
                                (if (opened) "" else "디시 앱 ") + "차단 설정 → 단어에 붙여 넣으세요"
                        }
                    })
                tubeomCopy?.let { FieldHint(it.keepWords(), uiColors) }
            }
            if (pickBackupFile != null) AppRow(uiColors, "디시 앱에서 차단 목록 가져오기", onClick = { backupGuide = true })
            Spacer(Modifier.height(8.dp))
        }
        // 기능이 도는 조건은 차단할 것 바로 아래에 둔다(위에 두면 입력 칸이 첫 화면 밖으로 밀린다).
        if (watching || backupOnPc) Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // 폰 글은 "계속 지켜봐요"라 실제로 지켜볼 때만, PC 글은 도는 조건이라 늘 보인다.
            // 줄바꿈용 숨은 글자는 화면에만 넣고, 화면 읽기·기기 시험에는 원래 글을 준다.
            Text(platformNote.keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary,
                modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(platformNote) })
        }

        Spacer(Modifier.height(24.dp))
        SectionTitle("지켜보기 설정")
        Spacer(Modifier.height(8.dp))
        AppCard(uiColors) {
            TimeRow("확인 간격", "초", state.intervalSeconds, state::editInterval, state.badInterval, timeKeyboard, timeActions, commitTimes, fieldColors)
            Spacer(Modifier.height(8.dp))
            TimeRow("지켜볼 시간", "분", state.monitorMinutes, state::editDuration, state.badDuration, timeKeyboard, timeActions, commitTimes, fieldColors)
            // 비었거나 너무 작은 값은 저장하지 않아 마지막으로 맞았던 값으로 계속 돈다.
            applied?.settings?.let { now ->
                if (state.badInterval) BadLine("5초보다 짧아서 ${now.intervalSeconds}초마다 확인하고 있어요".keepWords(), uiColors)
                if (state.badDuration) BadLine("1분보다 짧아서 ${now.monitorMinutes}분 동안 지켜보고 있어요".keepWords(), uiColors)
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
        DcAppBackupDialog(pick.backup, state.switchedOn, uiColors, onImport = {
            pick.backup?.let { state.importBackup(it) }
            backupDialog = null
        }, onDismiss = { backupDialog = null })
    }
}

/** 고른 백업 파일(읽지 못했으면 [backup]이 null). 같은 파일을 다시 골라도 창이 다시 뜨게 감싼다. */
private class BackupPick(val backup: DcAppBackup?)

/** 차단할 것 종류의 이름과 그림(백업 넣기 창도 같이 쓴다). */
internal val BLOCK_KINDS = listOf("단어" to Icons.Filled.TextFields, "사람" to Icons.Filled.Person, "디시콘" to Icons.Filled.EmojiEmotions)

/** 상태 카드에 처음 보이는 최근 지운 댓글 수. */
private const val RECENT_SHOWN = 3

/** 치고 있는 줄이 아직 적용되지 않았을 때 칸 아래 한 줄. */
private const val DRAFT_HINT = "쓰던 줄은 엔터를 누르면 적용돼요"

/** 이보다 큰 글씨에서는 디시콘을 한 줄에 덜 넣는다. */
internal const val BIG_FONT_SCALE = 1.3f

/**
 * 차단할 것 세 칸. 무엇이 몇 개 걸려 있는지 보이면서, 누르면 아래 칸이 그 종류로 바뀐다.
 * 건너뛰는 틀린 줄이 있는 칸은 주황 느낌표로 알린다.
 */
@Composable
private fun BlockTiles(selected: Int, counts: List<Int>, badTabs: List<Boolean>, uiColors: UiColors, onSelect: (Int) -> Unit) {
    val shape = MaterialTheme.shapes.large
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BLOCK_KINDS.forEachIndexed { i, (name) ->
            val bad = badTabs[i]
            val count = "%,d".format(counts[i]) + if (i == 1) "명" else "개"
            Column(
                Modifier.weight(1f).clip(shape).background(pickedBackground(uiColors, selected == i))
                    .border(1.5.dp, if (selected == i) uiColors.primary else Color.Transparent, shape)
                    .selectable(selected = selected == i, role = Role.Tab) { onSelect(i) }
                    .semantics { contentDescription = "$name $count" + if (bad) ", 확인 필요" else "" }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1,
                        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.bodyMedium.fontSize))
                    if (bad) Icon(Icons.Outlined.ErrorOutline, contentDescription = null, modifier = Modifier.size(18.dp), tint = uiColors.warningText)
                }
                // 큰 글씨·많은 개수에서도 잘리지 않게 줄인다.
                // 한 칸만 줄어도 세 칸 높이가 같게 줄 높이를 잡아 둔다.
                BasicText(count, Modifier.heightIn(min = 28.dp * LocalDensity.current.fontScale), style = MaterialTheme.typography.titleLarge.tabularNums.copy(fontWeight = FontWeight.Bold, color =
                    if (counts[i] == 0) uiColors.textSecondary else MaterialTheme.colorScheme.onSurface), maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 22.sp))
            }
        }
    }
}

/** 사람 칸 안에서 식별코드·IP·닉네임 중 칸 하나를 고른다. 아래 회색 입력 칸과 한 덩어리로 보이지 않게 막대 바탕 없이 고른 것만 옅은 파랑으로 둔다. */
@Composable
private fun PersonTabs(selected: Int, counts: List<Int>, bad: List<Boolean>, uiColors: UiColors, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PERSON_FIELDS.map { it.label }.forEachIndexed { i, name ->
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                    .background(if (selected == i) uiColors.primary.copy(alpha = 0.1f) else Color.Transparent)
                    .selectable(selected = selected == i, role = Role.Tab) { onSelect(i) }
                    .semantics { contentDescription = "$name ${counts[i]}개" + if (bad[i]) ", 확인 필요" else "" }
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                if (bad[i]) {
                    Icon(Icons.Outlined.ErrorOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = uiColors.warningText)
                    Spacer(Modifier.width(4.dp))
                }
                BasicText(name + if (counts[i] > 0) " ${counts[i]}" else "", maxLines = 1, softWrap = false,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected == i) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected == i) uiColors.primary else uiColors.textSecondary),
                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize))
            }
        }
    }
}

/** 한 줄에 하나씩 쓰는 칸. 줄이 많으면 칸 안에서 스크롤하고, 더 있는 게 보이게 마지막 줄이 반쯤 걸치는 높이에서 멈춘다. */
@Composable
private fun RuleField(value: String, onChange: (String, Int) -> Unit, onLeave: () -> Unit, name: String, example: String, bad: Boolean, colors: TextFieldColors) {
    val style = MaterialTheme.typography.bodyLarge
    val maxHeight = with(LocalDensity.current) { (style.lineHeight * 5.5f).toDp() } + 32.dp // 32 = 칸 위아래 안쪽 여백
    // 어느 줄을 치는지 알아야 해서 커서까지 든 값으로 다룬다.
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    val shown = if (field.text == value) field else TextFieldValue(value, TextRange(value.length))
    val leave by rememberUpdatedState(onLeave)
    DisposableEffect(Unit) { onDispose { leave() } }
    OutlinedTextField(
        value = shown,
        onValueChange = { field = it; onChange(it.text, it.selection.end) },
        textStyle = style,
        // 칸 이름이 화면에 따로 없어 화면 읽기 프로그램에만 알려 준다.
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = maxHeight).onFocusChanged { if (!it.isFocused) leave() }
            .semantics { contentDescription = name },
        // 예시가 입력한 글자처럼 보이지 않게 흐리게 보여 준다.
        placeholder = { Text(example, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)) },
        isError = bad,
        shape = MaterialTheme.shapes.medium,
        colors = colors
    )
}

/** 상태 카드의 숫자 한 줄: 이름(+작은 설명)은 왼쪽, 큰 숫자는 오른쪽. */
@Composable
private fun StatRow(label: String, detail: String?, count: Int, uiColors: UiColors) {
    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall.tabularNums, color = uiColors.textSecondary) }
        }
        Text("${"%,d".format(count)}개", style = MaterialTheme.typography.titleLarge.tabularNums, fontWeight = FontWeight.Bold)
    }
}

/** 차단한 디시콘 목록의 묶음 이름. */
@Composable
private fun GroupLabel(text: String, uiColors: UiColors) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
}

/** 지켜보기 설정 한 줄: 이름은 왼쪽, 숫자 칸은 오른쪽. */
@Composable
private fun TimeRow(label: String, unit: String, value: String, onChange: (String) -> Unit, bad: Boolean, keyboard: KeyboardOptions,
                    actions: KeyboardActions, commit: Modifier, colors: TextFieldColors) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            suffix = { Text(unit) },
            isError = bad,
            keyboardOptions = keyboard,
            keyboardActions = actions,
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.tabularNums.copy(fontWeight = FontWeight.Bold, textAlign = TextAlign.End),
            modifier = Modifier.width(128.dp).then(commit).semantics { contentDescription = "$label($unit)" },
            shape = MaterialTheme.shapes.medium,
            colors = colors
        )
    }
}

@Composable
private fun BadLine(text: String, uiColors: UiColors) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = uiColors.warningText, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun FieldHint(text: String, uiColors: UiColors) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, modifier = Modifier.padding(top = 8.dp))
}

/** 통째로 차단한 팩 한 줄: 그림 · 이름 · 설명 · 빼기. */
@Composable
private fun BlockedPackRow(source: DcconSource, path: String, title: String, detail: String, uiColors: UiColors,
                            onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        DcconThumb(source, path, title, uiColors, Modifier.size(56.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }
        IconButton(onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "$title 차단 풀기", tint = uiColors.textSecondary) }
    }
}

/** 하나만 차단한 콘. 누르면 풀린다(오른쪽 위 X). */
@Composable
private fun BlockedDcconTile(source: DcconSource, path: String, title: String, uiColors: UiColors, modifier: Modifier, onRemove: () -> Unit) {
    Column(modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onRemove)
        .clearAndSetSemantics { contentDescription = "$title 차단 풀기"; role = Role.Button; onClick { onRemove(); true } }) {
        Box {
            DcconThumb(source, path, title, uiColors, Modifier.fillMaxWidth().aspectRatio(1f))
            Icon(Icons.Default.Close, contentDescription = null, tint = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(4.dp))
        }
        Text(title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}
