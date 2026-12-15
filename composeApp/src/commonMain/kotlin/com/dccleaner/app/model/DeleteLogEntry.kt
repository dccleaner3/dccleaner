package com.dccleaner.app.model

const val DELETE_PROGRESS_LOG_MARKER = "[[DCCLEANER_PROGRESS]]"

fun String.isDeleteProgressLog(): Boolean =
    substringAfter("] ", this).startsWith(DELETE_PROGRESS_LOG_MARKER)

// 줄 앞 이모지(✅·⚠️·🗑️ 등)는 줄 종류 표시로만 남기고 화면엔 그리지 않는다(사용자 2026-12-05: 기기마다 모양이 다름).
// 판단 코드는 원문을 보므로 그대로 동작하고, 예전에 저장된 로그도 같이 깨끗해진다. ℹ️는 글자 분류가 달라서,
// 🧹(유니코드 11)는 안드로이드 9 이하가 기호로 모를 수 있어서 따로 둔다.
// 정규식(\p{So})은 웹(Wasm)에서 큰 번호 이모지(🚀·🗑·🧹)를 못 잡아서, 맨 앞 글자를 직접 본다: 자바·웹이 같은 결과.
private fun String.dropLeadingEmoji(): String {
    val first = firstOrNull() ?: return this
    var i = when {
        first.isHighSurrogate() && getOrNull(1)?.isLowSurrogate() == true -> 2
        first.category == CharCategory.OTHER_SYMBOL || first == '\u2139' -> 1
        else -> return this
    }
    if (getOrNull(i) == '\uFE0F') i++
    val spaces = drop(i).takeWhile { it in " \t\n\u000B\u000C\r" }.length
    return if (spaces == 0) this else drop(i + spaces)
}

fun String.deleteLogDisplayText(): String {
    val text = replace(DELETE_PROGRESS_LOG_MARKER, "").trimStart()
    val head = if (text.startsWith("[") && "] " in text) text.substringBefore("] ") + "] " else ""
    return head + text.removePrefix(head).dropLeadingEmoji()
}

/** 경고·오류 줄(⚠️·❌로 시작). 화면은 이모지 대신 오류 색으로 구분한다. */
internal fun String.isDeleteProblemLog(): Boolean = deleteLogMessage().let { it.startsWith("⚠") || it.startsWith("❌") }

internal fun List<String>.replaceDeleteProgressLog(timestampedMessage: String): List<String> {
    val progressIndex = indexOfLast { it.contains(DELETE_PROGRESS_LOG_MARKER) }
    if (progressIndex < 0) return this + timestampedMessage

    return toMutableList().apply {
        removeAt(progressIndex)
        add(timestampedMessage)
    }
}

private const val DELETE_PROGRESS_LINE_PREFIX = "🗑️"

/**
 * The proxy server strips the progress marker from log lines, so the last "🗑️" line stands in for
 * the live progress line. It stops being live once its gallery has completed or a new one started,
 * mirroring how the local engine replaces the marker line when a gallery finishes.
 */
internal fun List<String>.withDeleteProgressMarked(): List<String> {
    val index = indexOfLast { it.deleteLogMessage().removePrefix(DELETE_PROGRESS_LOG_MARKER).startsWith(DELETE_PROGRESS_LINE_PREFIX) }
    if (index < 0 || this[index].isDeleteProgressLog()) return this
    if (drop(index + 1).any { it.isDeleteGalleryCompletionLog() || it.isDeleteGalleryStartLog() }) return this
    val line = this[index]
    val markedLine = if ("] " in line) line.substringBefore("] ") + "] " + DELETE_PROGRESS_LOG_MARKER + line.substringAfter("] ")
    else DELETE_PROGRESS_LOG_MARKER + line
    return toMutableList().also { it[index] = markedLine }
}

/** 갤러리 결과 한 줄: "삭제 5개 · 남김 1개 · 못 지움 1개 · 캡챠 해결 2개". 삭제 말고는 0이면 뺀다. [skipped]는 지우지 않은 전부. */
internal fun galleryResultText(deleted: Int, skipped: Int, failed: Int, captchaSolved: Int = 0): String = buildList {
    add("삭제 ${deleted}개")
    (skipped - failed).takeIf { it > 0 }?.let { add("남김 ${it}개") }
    failed.takeIf { it > 0 }?.let { add("못 지움 ${it}개") }
    captchaSolved.takeIf { it > 0 }?.let { add("캡챠 해결 ${it}개") }
}.joinToString(" · ")

/** 진행 중인 갤러리 한 줄: "🗑️ 140/420 (33%)". 남김·못 지움은 진행 화면이 숫자 칸으로 따로 보여 줘서 넣지 않는다. */
@Suppress("UNUSED_PARAMETER")
internal fun deleteGalleryProgressMessage(
    deleted: Int,
    skipped: Int,
    total: Int?,
    failed: Int = 0
): String {
    val processed = deleted + skipped
    return if (total != null) {
        val percent = if (total > 0) (processed * 100 / total).coerceIn(0, 100) else 100
        "🗑️ $processed/$total ($percent%)"
    } else {
        "🗑️ $processed/? (전체 수 알 수 없음)"
    }
}

internal fun String.isDeleteGalleryStartLog(): Boolean {
    val message = deleteLogMessage()
    return message.startsWith("🚀 ") && message.endsWith(" 삭제 시작")
}

internal fun String.isDeleteGalleryCompletionLog(): Boolean {
    val message = deleteLogMessage()
    return message.startsWith("✅ ") && " 삭제 완료 " in message
}

internal fun String.isGuestbookRunLogStart(): Boolean =
    deleteLogMessage() == "📝 방명록 가동 기록 작성 중"

internal fun String.isGuestbookRunLogCompletion(): Boolean {
    val message = deleteLogMessage()
    return message == "✅ 방명록 가동 기록 작성 완료" ||
        message == "⚠️ 방명록 가동 기록 작성 실패"
}

private fun String.deleteLogMessage(): String =
    substringAfter("] ", this)
        .removePrefix(DELETE_PROGRESS_LOG_MARKER)

private val GALLERY_PROGRESS_REGEX = Regex("""🗑️ (\d+)/(\d+|\?)""")

/**
 * 진행 중인 갤러리의 "🗑️ 처리/전체" 줄에서 숫자만 꺼낸다. 서버는 로그 원문 대신 이 숫자만 기록한다.
 * 전체 수를 모르면 second가 null, 진행 중인 갤러리가 없으면 null.
 */
fun List<String>.currentGalleryProgress(): Pair<Int, Int?>? {
    val line = lastOrNull { it.contains(DELETE_PROGRESS_LOG_MARKER) } ?: return null
    val match = GALLERY_PROGRESS_REGEX.find(line) ?: return null
    return match.groupValues[1].toInt() to match.groupValues[2].toIntOrNull()
}

private val RECENT_PAGE_SEARCH_REGEX = Regex("""최근 (\S+) 찾는 중: (\d+)페이지""")

/**
 * "최근 N일만"에서 지울 쪽을 찾느라 1쪽부터 읽는 중이면 (글·댓글, 읽는 쪽). 같은 진행 줄이 바뀌는 것이라
 * [currentGalleryProgress]와 동시에 있지 않다.
 */
fun List<String>.currentRecentPageSearch(): Pair<String, Int>? {
    val line = lastOrNull { it.contains(DELETE_PROGRESS_LOG_MARKER) } ?: return null
    val match = RECENT_PAGE_SEARCH_REGEX.find(line) ?: return null
    return match.groupValues[1] to match.groupValues[2].toInt()
}

/** 진행 화면 상태 줄에 올릴 지금 일. [warning]이면 주황. */
data class DeleteLiveNote(val text: String, val warning: Boolean)

private val TWO_CAPTCHA_SOLVING_REGEX = Regex("""^2Captcha 캡챠 해결 중 \((\d+)/(\d+)\)""")
private val TWO_CAPTCHA_RETRY_REGEX = Regex("""^⚠️ 2captcha 실패 - 재시도 중\.\.\. \((\d+)/(\d+)\)""")

/**
 * 일반 삭제 진행 줄(로그 맨 아래 한 줄을 없앤 대신)에서 상태 줄로 올릴 것: 2Captcha 푸는 중·재시도, 방명록 기록.
 * 다시 푸는 중(2번째부터)도 한 번 실패한 뒤라 주황으로 둔다. 그 밖의 진행 줄은 null.
 */
fun List<String>.deleteLiveNote(): DeleteLiveNote? {
    val message = lastOrNull { it.contains(DELETE_PROGRESS_LOG_MARKER) }?.deleteLogMessage() ?: return null
    TWO_CAPTCHA_RETRY_REGEX.find(message)?.let { return DeleteLiveNote("2Captcha가 다시 시도해요 (${it.groupValues[1]}/${it.groupValues[2]})", true) }
    TWO_CAPTCHA_SOLVING_REGEX.find(message)?.let {
        val attempt = it.groupValues[1].toInt()
        return if (attempt <= 1) DeleteLiveNote("2Captcha가 캡챠를 푸는 중이에요", false)
        else DeleteLiveNote("2Captcha가 다시 푸는 중이에요 (${it.groupValues[1]}/${it.groupValues[2]})", true)
    }
    if (message.isGuestbookRunLogStart()) return DeleteLiveNote("방명록에 가동 기록을 남기는 중이에요", false)
    return null
}
