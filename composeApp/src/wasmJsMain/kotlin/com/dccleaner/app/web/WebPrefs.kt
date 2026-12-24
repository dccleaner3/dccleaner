package com.dccleaner.app.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dccleaner.app.model.DeleteConditions
import com.dccleaner.app.model.DeleteTaskStartValidator
import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.runtime.DccleanerTaskController
import com.dccleaner.app.runtime.StopTrace
import com.dccleaner.app.runtime.StopTraceSink
import com.dccleaner.app.storage.DeleteConditionsCodec
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.await
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.dccleaner.app.platform.currentTimeMillis
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.js.Promise

// 아이폰 사파리: 앱이 기기에 남기는 화면 설정(다크 모드·"내 방명록에 기록 남기기"). 비밀이 아니라 이 사이트 저장소에 둔다.
// 못 읽거나 못 쓰면(개인 정보 보호 모드 등) 기본값으로 이번 실행만 쓴다.

private const val DARK_KEY = "dcc-pref:dark"
private const val GUESTBOOK_LOG_KEY = "dcc-pref:guestbook-log"
private const val TWO_CAPTCHA_OFF_KEY = "dcc-pref:twocaptcha-off"

private fun read(key: String): String? = runCatching { localStorage.getItem(key) }.getOrNull()
private fun write(key: String, value: Boolean) { runCatching { localStorage.setItem(key, value.toString()) } }

/** 고른 적 없으면 기기 설정(앱 PC와 같음). */
internal fun webDarkTheme(): Boolean = read(DARK_KEY)?.toBooleanStrictOrNull()
    ?: runCatching { window.matchMedia("(prefers-color-scheme: dark)").matches }.getOrDefault(false)
internal fun webSaveDarkTheme(dark: Boolean) = write(DARK_KEY, dark)

/** 한 번도 건드리지 않았으면 꺼짐(앱 결정 2026-11-25). */
internal fun webGuestbookLog(): Boolean = read(GUESTBOOK_LOG_KEY)?.toBooleanStrictOrNull() ?: false
internal fun webSaveGuestbookLog(enabled: Boolean) = write(GUESTBOOK_LOG_KEY, enabled)

/**
 * "어떻게 지울까요"에서 일반을 골라 2Captcha 키를 두고 쓰지 않는다. 키와 같은 Userscripts 저장소에 둔다:
 * 사이트 데이터만 지워지면 저장된 키로 유료 풀이가 저절로 켜지기 때문. 예전 판이 이 사이트 저장소에 둔 값은 한 번 옮긴다.
 */
internal suspend fun webTwoCaptchaOff(): Boolean {
    // 못 읽었으면 꺼짐으로 본다: 켜짐으로 보면 저장된 키로 유료 풀이가 저절로 켜진다.
    val stored = catchingFailure { webSecureGet(TWO_CAPTCHA_OFF_KEY) }.getOrElse { return true }
    stored?.let { return it.toBooleanStrictOrNull() ?: false }
    val legacy = read(TWO_CAPTCHA_OFF_KEY)?.toBooleanStrictOrNull() ?: return false
    if (runCatching { webSecureSet(TWO_CAPTCHA_OFF_KEY, legacy.toString()) }.getOrDefault(false)) {
        runCatching { localStorage.removeItem(TWO_CAPTCHA_OFF_KEY) }
    }
    return legacy
}
internal suspend fun webSaveTwoCaptchaOff(off: Boolean) {
    runCatching { webSecureSet(TWO_CAPTCHA_OFF_KEY, off.toString()) }
}

// 2Captcha 키는 비밀이라 디시 페이지가 못 읽는 Userscripts 저장소에만 둔다(이 사이트 저장소에 두지 않는다). 권한 모드가 아니면 이 탭에서만.
private const val TWO_CAPTCHA_KEY = "twocaptcha-key"

/** 저장해 둔 2Captcha 키. 없거나 못 읽으면 빈 글자. */
internal suspend fun webLoadTwoCaptchaKey(): String = runCatching { webSecureGet(TWO_CAPTCHA_KEY) }.getOrNull().orEmpty()
/** 확인한 키를 저장한다. 빈 키면 지운다. */
internal suspend fun webSaveTwoCaptchaKey(key: String) {
    runCatching { if (key.isBlank()) webSecureDelete(TWO_CAPTCHA_KEY) else webSecureSet(TWO_CAPTCHA_KEY, key) }
}

@JsFun("() => { try { const g = window.__dccGM; return String(g && g.info && g.info.script && g.info.script.version || '') } catch (e) { return '' } }")
private external fun jsScriptVersion(): String

/** 유저스크립트 머리의 @version(앱 정보·문의 양식). 모르면 빈 글자. */
internal fun webScriptVersion(): String = jsScriptVersion()

/** 사파리로 설치·다시 설치하는 주소(머리의 @downloadURL). Userscripts가 같은 이름이면 덮어쓴다. */
internal const val SCRIPT_INSTALL_URL = "https://raw.githubusercontent.com/dccleaner3/dccleaner/userscript/dccleaner.user.js"
/** 앱 ReleaseVersionChecker와 같은 공개 저장소 최신 릴리스, 같은 다시 확인 간격(1시간). */
private const val LATEST_RELEASE_URL = "https://api.github.com/repos/dccleaner3/dccleaner/releases/latest"
internal const val VERSION_RECHECK_MILLIS = 60 * 60 * 1000.0

/** GitHub `releases/latest` 응답의 버전(앞 v 뺌). 못 읽으면 null. */
internal fun latestReleaseVersion(json: String): String? = runCatching {
    Json.parseToJsonElement(json).jsonObject["tag_name"]?.jsonPrimitive?.contentOrNull?.removePrefix("v")?.takeIf { it.isNotBlank() }
}.getOrNull()

/** 최신 릴리스 버전(Userscripts 다른 사이트 요청). 못 받으면 null. */
internal suspend fun webFetchLatestVersion(): String? =
    webCrossRequest("GET", LATEST_RELEASE_URL, mapOf("Accept" to "application/vnd.github.v3+json"))
        .takeIf { it.status in 200..299 }?.let { latestReleaseVersion(it.text) }

@JsFun("""() => new Promise(r => { const f = () => { if (document.visibilityState === 'visible') { document.removeEventListener('visibilitychange', f); r(); } }; document.addEventListener('visibilitychange', f) })""")
private external fun jsNextVisible(): Promise<JsAny?>
/** 탭이 가려졌다가 다시 보일 때까지 기다린다(앱이 창으로 돌아올 때 다시 확인하는 것과 같은 때). */
internal suspend fun webAwaitVisibleAgain() { jsNextVisible().await<JsAny?>() }

@JsFun("""() => new Promise(r => { if (document.visibilityState === 'hidden') { r(); return; } const f = () => { if (document.visibilityState === 'hidden') { document.removeEventListener('visibilitychange', f); r(); } }; document.addEventListener('visibilitychange', f) })""")
private external fun jsHidden(): Promise<JsAny?>
/** 탭이 가려질 때까지 기다린다(이미 가려져 있으면 바로). 앱의 "백그라운드로 감"과 같은 때. */
internal suspend fun webAwaitHidden() { jsHidden().await<JsAny?>() }

@JsFun("""() => new Promise(r => { const f = e => { if (e.type === 'dcc-app-shown' || document.visibilityState === 'visible') { document.removeEventListener('visibilitychange', f); document.removeEventListener('dcc-app-shown', f); r(); } }; document.addEventListener('visibilitychange', f); document.addEventListener('dcc-app-shown', f) })""")
private external fun jsNextShown(): Promise<JsAny?>
/** 닫은 덮개를 다시 열거나(로더가 dcc-app-shown을 보낸다) 가려진 탭이 다시 보일 때까지 기다린다. */
internal suspend fun webAwaitShownAgain() { jsNextShown().await<JsAny?>() }

/**
 * 클리너 탭 설정을 앱 PC·안드로이드처럼 남긴다: 지울 대상·함께 지울 때 순서·삭제 조건은 계정 구분 없이 하나, 고른 갤러리는 계정·종류별.
 * 디시 페이지가 못 읽는 Userscripts 저장소에 둔다. 권한 모드가 아니면 남지 않아 이번 실행만 쓴다. 로그아웃해도 지우지 않는다(앱과 같음).
 */
internal class WebCleanerSettings(
    private val read: suspend (String) -> String? = ::webSecureGet,
    private val write: suspend (String, String) -> Boolean = ::webSecureSet,
    private val remove: suspend (String) -> Boolean = ::webSecureDelete
) {
    /**
     * 저장소에서 한 번도 읽지 못한 설정이 있다(실패·[GM_READ_TIMEOUT_MS] 넘김): 이번 실행은 기본값으로 쓰고 저장하지 않는다(저장분을 기본값으로 덮지 않게).
     * 한 번 읽었거나 이 탭이 적은 설정은 나중 읽기가 실패해도 그 값을 쓴다(1분마다 다시 읽는 갤러리 선택이 한 번 늦었다고 지워지거나 막히지 않게).
     */
    var readFailed by mutableStateOf(false)
        private set
    private val known = mutableMapOf<String, String?>()

    private suspend fun get(key: String): String? {
        val r = gmRead { read(key) }
        if (r.isSuccess) return r.getOrNull().also { known[key] = it }
        if (key !in known) readFailed = true
        return known[key]
    }
    private suspend fun put(key: String, value: String) {
        if (readFailed) return
        known[key] = value
        catchingFailure { write(key, value) }
    }

    /** 마지막에 고른 지울 대상. 저장한 적 없으면 아무것도 안 고른 상태(앱과 같음). */
    suspend fun deleteTargets(): Set<String> = get(TARGETS).orEmpty().split(',').filterTo(mutableSetOf()) { it == "posting" || it == "comment" }
    suspend fun saveDeleteTargets(targets: Set<String>) = put(TARGETS, targets.sorted().joinToString(","))

    suspend fun commentFirst(): Boolean = get(COMMENT_FIRST)?.toBooleanStrictOrNull() ?: true
    suspend fun saveCommentFirst(commentFirst: Boolean) = put(COMMENT_FIRST, commentFirst.toString())

    suspend fun conditions(): DeleteConditions = DeleteConditionsCodec.decode(get(CONDITIONS))
    suspend fun saveConditions(conditions: DeleteConditions) = put(CONDITIONS, DeleteConditionsCodec.encode(conditions))

    /** [loginId] 계정의 [type] 갤러리 선택. 저장한 적 없거나 전체를 골랐으면 null. */
    suspend fun gallerySelection(loginId: String, type: String): List<String>? =
        get(selectionKey(loginId, type))?.split(',')?.filter(String::isNotEmpty)
    /** null이면(전체를 고름) 지운다. */
    suspend fun saveGallerySelection(loginId: String, type: String, selection: List<String>?) {
        val key = selectionKey(loginId, type)
        if (selection == null) { if (!readFailed) { known[key] = null; catchingFailure { remove(key) } } } else put(key, selection.joinToString(","))
    }

    private fun selectionKey(loginId: String, type: String) = "$SELECTION.$type.${loginId.lowercase()}"

    private companion object {
        const val TARGETS = "dcc-delete-targets"
        const val COMMENT_FIRST = "dcc-delete-comment-first"
        const val CONDITIONS = "dcc-delete-conditions"
        const val SELECTION = "dcc-gallery-selection"
    }
}

/** 지울 대상으로 설정 중인 종류(앱과 같음: 댓글만 골랐을 때만 댓글). */
internal fun editedTypeOf(targets: Set<String>): String = if (targets == setOf("comment")) "comment" else "posting"

/**
 * 목록을 처음 받았을 때 설정 중이 아닌 종류에 되살릴 선택(앱 restoreSavedGallerySelection). null이면 그 종류 전체 그대로.
 * 목록을 못 받았으면(빈 목록) 다음에 받을 때 되살린다.
 */
internal fun restoredOtherSelection(saved: List<String>?, listWasEmpty: Boolean, gallList: Map<String, String>): List<String>? =
    saved?.takeIf { listWasEmpty && gallList.isNotEmpty() }?.let { DeleteTaskStartValidator.initialSelection(it, gallList) }

/** [refreshedSelections]의 결과. [other]가 null이면 설정 중이 아닌 종류는 전체 그대로. */
internal class RefreshedSelections(val selected: List<String>, val other: List<String>?, val remembered: Map<String, List<String>>)

/**
 * 갤러리 목록을 [before]에서 [after]로 다시 받은 뒤의 선택. [editedType]은 다 받은 지금 설정 중인 종류이고 [selected]·[other]도 지금 값이다
 * (받는 사이 종류를 바꿔도 글 선택을 댓글 목록으로 거르지 않게 다른 종류를 여기서 정한다). [other]가 null이면 그 종류 전체.
 */
internal fun refreshedSelections(
    editedType: String, selected: List<String>, other: List<String>?, beforeEmpty: Map<String, List<String>>,
    before: Map<String, Map<String, String>>, after: Map<String, Map<String, String>>, saved: Map<String, List<String>?>
): RefreshedSelections {
    val remembered = mutableMapOf<String, List<String>>()
    fun refreshed(type: String, selection: List<String>) = DeleteTaskStartValidator.refreshSelection(
        selection, beforeEmpty[type], before.getValue(type).isEmpty(), after.getValue(type), saved.getValue(type), previous = before.getValue(type).keys
    ).also { it.remembered?.let { r -> remembered[type] = r } }.selection
    val otherType = if (editedType == "posting") "comment" else "posting"
    return RefreshedSelections(
        refreshed(editedType, selected),
        if (other != null) refreshed(otherType, other)
            else restoredOtherSelection(saved.getValue(otherType), before.getValue(otherType).isEmpty(), after.getValue(otherType)),
        remembered
    )
}

/**
 * 글·댓글 갤러리 목록을 둘 다 다시 읽어 함께 돌려준다(못 받은 종류는 [before] 그대로, 로그인이 풀렸으면 null).
 * 하나씩 화면에 넣으면 그 사이 끊겼다 다시 시작할 때 받은 종류를 "처음"으로 보지 않아 저장한 선택을 되살리지 못한다.
 */
internal suspend fun readGalleryLists(before: Map<String, Map<String, String>>, read: suspend (String) -> GallListResult): Map<String, Map<String, String>>? {
    val after = before.toMutableMap()
    for (type in listOf("posting", "comment")) {
        // 로그인 직후 목록을 잠깐 못 받으면(500 등) 빈 목록으로 두지 않고 한 번 더 받는다(앱 로그인과 같음).
        val result = read(type).let { if (it is GallListResult.Blocked && before.getValue(type).isEmpty()) { delay(2_000); read(type) } else it }
        when (result) {
            GallListResult.SessionExpired -> return null
            is GallListResult.Success -> after[type] = result.galleries
            GallListResult.Blocked -> Unit
        }
    }
    return after
}

/** 삭제 제한 말머리 질문의 답. 멈춘 뒤의 "삭제"는 다른 탭 확인을 기다렸다가 저장분 작업을 시작하고, 그동안 다시 누른 "삭제"는 무시한다. */
internal class RestrictedAnswer(private val controller: DccleanerTaskController) {
    private var waiting = false

    fun press(scope: CoroutineScope, gallery: String, delete: Boolean, blocked: suspend () -> Boolean, start: (List<RestrictedGallery>) -> Unit) {
        fun targets() = controller.restrictedPending.value.filter { gallery == RESTRICTED_ALL_GALLERIES || it.key == gallery }
        if (!delete || controller.isDeleting.value || targets().isEmpty()) {
            controller.answerRestricted(gallery, delete)
            return
        }
        if (waiting) return
        waiting = true
        scope.launch {
            try {
                // 다른 탭이 지우는 중이거나 그사이 이 탭에서 삭제가 시작됐으면 답하지 않고 질문을 남긴다(나중에 다시 답할 수 있게).
                if (blocked() || controller.isDeleting.value) return@launch
                // 기다리는 동안 "건너뛰기"로 답한 갤러리는 질문에서 빠져 여기 없다.
                val targets = targets()
                // 다른 계정의 질문이었으면 버려지고 false: 저장분 작업을 시작하지 않는다.
                if (targets.isNotEmpty() && controller.answerRestricted(gallery, true)) start(targets)
            } finally {
                waiting = false
            }
        }
    }
}

/** 실패만 담고 취소는 다시 던진다(runCatching은 취소까지 실패로 삼켜 코루틴이 멈추지 않는다). */
internal suspend inline fun <T> catchingFailure(block: () -> T): Result<T> =
    try { Result.success(block()) } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Throwable) { Result.failure(e) }

/** Userscripts 저장소 읽기. 실패하거나 [GM_READ_TIMEOUT_MS]를 넘기면 실패(없음과 구분한다). */
internal suspend fun <T> gmRead(block: suspend () -> T): Result<T> =
    withTimeoutOrNull(GM_READ_TIMEOUT_MS) { catchingFailure { block() } } ?: Result.failure(IllegalStateException("저장소 읽기 시간 초과"))

/** 저장소 읽기를 기다리는 한도. 넘으면 저장분이 없는 것으로 본다(목록 받기가 멈추지 않게). */
internal const val GM_READ_TIMEOUT_MS = 5_000L
/** 지우는 탭이 "아직 살아 있음"을 적는 간격과, 다른 탭이 그 표시를 믿는 시간. */
internal const val TRACE_BEAT_MS = 10_000L
internal const val TRACE_ALIVE_MS = 30_000L

/** 저장된 멈춤 표시와 지우는 탭이 마지막으로 살아 있다고 적은 시각. */
internal data class StoredStopTrace(val trace: StopTrace, val aliveAt: Long)

private fun sameRun(a: StopTrace, b: StopTrace) = a.startedAtMillis == b.startedAtMillis && a.loginId.equals(b.loginId, ignoreCase = true)

/**
 * 다른 탭이 지금 이 계정([loginId])을 지우는 중인지: 그 계정의 돌던 중 표시를 최근 [TRACE_ALIVE_MS] 안에 살아 있다고 적었고, 이 탭이 남긴 표시([mine])가 아니다.
 * 사파리는 뒤로 간 탭을 멈춰 두어 그 탭의 표시는 곧 오래돼 보인다: 그때는 [takenOverByOtherTab]이 한 탭만 지우게 한다.
 */
internal fun deletingInOtherTab(stored: StoredStopTrace?, mine: StopTrace?, now: Long, loginId: String?): Boolean =
    stored != null && stored.trace.running && stored.trace.loginId.equals(loginId, ignoreCase = true) && (mine == null || !sameRun(stored.trace, mine)) && now - stored.aliveAt < TRACE_ALIVE_MS

/** 열 때 띄울 방명록 멈춤 표시. 다른 탭이 지금 보내는 중이면(최근 살아 있음) 멈춘 게 아니라 띄우지 않는다. */
internal fun shownGuestbookStopTrace(stored: StoredStopTrace?, now: Long): StopTrace? =
    stored?.takeUnless { deletingInOtherTab(it, null, now, it.trace.loginId) }?.trace

/** 다른 탭의 살아 있음 표시가 오래돼(그 탭이 멈췄거나 닫힘) 다시 읽어 볼 때까지 남은 시간. */
internal fun otherTabRecheckInMs(stored: StoredStopTrace, now: Long): Long = (stored.aliveAt + TRACE_ALIVE_MS - now).coerceAtLeast(0) + 500

/**
 * 멈춤 줄("지난 삭제가 멈췄어요 · 다시 시작")을 띄울 계정. 설정·갤러리 목록을 다 받기 전엔 "다시 시작"이 목록 오류를 내서 미루고,
 * 저장한 조건을 못 읽었으면(기본값: 조건 없음·갤러리 전체) 다시 시작하면 남기려던 것까지 지울 수 있어 띄우지 않는다.
 */
internal fun shownStopTraceLoginId(loginId: String?, settingsLoaded: Boolean, listsLoading: Boolean, hasLists: Boolean, settingsUnread: Boolean): String? =
    loginId?.takeIf { settingsLoaded && !listsLoading && hasLists && !settingsUnread }

/**
 * 이 탭이 지우는 동안 다른 탭이 같은 계정을 새로 시작해 표시를 바꿨다: 이 탭이 물러난다(한 계정은 한 탭에서만 지운다).
 * 표시가 지워졌거나 다른 계정 것이면 그대로 둔다.
 */
internal fun takenOverByOtherTab(stored: StopTrace?, mine: StopTrace?): Boolean =
    mine != null && mine.running && stored != null && stored.loginId.equals(mine.loginId, ignoreCase = true) && !sameRun(stored, mine)

/**
 * 앱 StopTraceStore와 같은 멈춤 표시(계정·시작 시각·돌던 중)에 살아 있음 시각을 더해 Userscripts 저장소 [key]에 둔다.
 * 엔진이 부른 순서대로 저장소에 닿게 바로 보낸다. 권한 모드가 아니면 남지 않는다(이번 실행만).
 */
internal class WebStopTraceStore(
    private val key: String,
    private val read: suspend (String) -> String? = ::webSecureGet,
    private val write: suspend (String, String) -> Boolean = ::webSecureSet,
    private val remove: suspend (String) -> Boolean = ::webSecureDelete,
    private val now: () -> Long = ::currentTimeMillis
) : StopTraceSink {
    /** 이 탭이 마지막으로 남긴 표시. */
    var last: StopTrace? = null
        private set
    // 다른 탭에 넘겨 멈춘 뒤에는 엔진이 지우거나 멈춤으로 바꾸려 해도 그 탭의 표시를 건드리지 않는다.
    private var yielded = false
    private val writes = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 저장된 표시(다른 탭 것일 수도 있다). 못 읽거나 [GM_READ_TIMEOUT_MS]가 지나면 실패(없음과 구분한다). */
    suspend fun readChecked(): Result<StoredStopTrace?> = gmRead { read(key) }.map(::decodeStoredStopTrace)
    /** 화면 표시용: 못 읽으면 없는 것으로 본다. */
    suspend fun read(): StoredStopTrace? = readChecked().getOrNull()
    suspend fun load(): StopTrace? = read()?.trace

    override fun save(trace: StopTrace?) {
        if (trace == null && yielded) return
        if (trace != null) yielded = false
        last = trace
        put(trace)
    }

    override fun markStopped() { if (!yielded) last?.takeIf { it.running }?.let { save(it.copy(running = false)) } }

    /** 지우는 동안 "살아 있음"을 다시 적는다. */
    fun beat() { if (!yielded) last?.takeIf { it.running }?.let(::put) }

    /** 탭을 닫거나 다른 페이지로 간다: 돌던 표시는 남기되 "살아 있음"을 지워 다시 연 탭이 곧바로 멈춘 것으로 보게 한다. */
    fun leave() { if (!yielded) last?.takeIf { it.running }?.let { put(it, aliveAt = 0) } }

    /** 다른 탭이 이어받았다: 이 탭은 표시에서 손을 뗀다. */
    fun yieldToOtherTab() { yielded = true; last = null }

    /** 다 지울 때까지 기다린다(바로 페이지를 떠날 때). */
    suspend fun clear() { last = null; runCatching { remove(key) } }

    private fun put(trace: StopTrace?, aliveAt: Long? = null) {
        val at = aliveAt ?: now()
        writes.launch(start = CoroutineStart.UNDISPATCHED) {
            runCatching { if (trace == null) remove(key) else write(key, encodeStopTrace(trace, at)) }
        }
    }
}

internal fun encodeStopTrace(trace: StopTrace, aliveAt: Long = trace.startedAtMillis): String =
    "${trace.loginId}\n${trace.startedAtMillis}\n${if (trace.running) 1 else 0}\n$aliveAt"
/** 예전 판(살아 있음 시각 없음)은 시작 시각을 살아 있음 시각으로 본다. */
internal fun decodeStoredStopTrace(text: String?): StoredStopTrace? = runCatching {
    val lines = text?.lines() ?: return null
    val trace = StopTrace(lines[0].takeIf(String::isNotBlank) ?: return null, lines[1].toLong(), lines.getOrNull(2) == "1")
    StoredStopTrace(trace, lines.getOrNull(3)?.toLongOrNull() ?: trace.startedAtMillis)
}.getOrNull()
internal fun decodeStopTrace(text: String?): StopTrace? = decodeStoredStopTrace(text)?.trace

internal const val DELETE_STOP_TRACE_KEY = "dcc-delete-stop-trace"
internal const val GUESTBOOK_STOP_TRACE_KEY = "dcc-guestbook-stop-trace"
