package com.dccleaner.app.recap

import kotlinx.datetime.number
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.dccleaner.app.text.grouped
import kotlin.math.roundToLong

/** 공유 이미지 폭과 빠른 이미지 높이(인스타 세로 4:5). 디시에 올리면 가로 850으로 줄지만 세로가 짧아 글자가 뭉개지지 않는다. */
internal const val RECAP_IMAGE_WIDTH = 1080
internal const val RECAP_IMAGE_HEIGHT = 1350
/** 완성 이미지 높이: 빠른 이미지(4:5) 전부 + 아래 덧붙인 한 줄(갤러리·자주 쓴 말·디시콘). 디시 모바일 글에서 너무 길지 않게 최소로. */
internal const val RECAP_IMAGE_FULL_HEIGHT = 1640

private const val W = RECAP_IMAGE_WIDTH.toFloat()
private const val PAD = 72f
private const val INNER = W - PAD * 2
private const val GAP = 20f
private const val CELL_W = (INNER - GAP) / 2
private const val CELL_H = 128f
/** 빠른 이미지 칸들이 끝나는 곳(덧붙인 줄은 그 아래부터). */
private const val QUICK_END = 1266f
private const val EXTRA_H = 276f
/** 덧붙인 줄 오른쪽: 자주 쓴 말(두 줄, 5개까지) 위, 디시콘 댓글(한 줄) 아래. */
private const val WORDS_H = 172f
private const val DCCON_H = EXTRA_H - GAP - WORDS_H
private val Top = Color(0xFF39B6F5)
private val Bottom = Color(0xFF1F5BE0)
// 흰 글자가 또렷하게 읽히도록 바탕보다 어두운 칸.
private val Tile = Color(0xFF0A1E5E).copy(alpha = 0.28f)
private val Strong = Color.White
private val Soft = Color.White.copy(alpha = 0.92f)
private val Faint = Color.White.copy(alpha = 0.55f)
private val Px = Density(1f)

/** 갤 이름을 가릴 때 쓰는 이름(순위 순). */
internal fun hiddenGalleryName(index: Int) = "갤러리 ${'A' + index}"

/** 목록을 읽는 동안 미리보기에서 잠그는 칸(목록을 다 읽어야 아는 것, 모두 완성 이미지 아래 덧붙인 줄에 있다). */
enum class RecapLock { GALLERIES, WORDS, DCCON }

/**
 * 미리보기에서 잠글 칸. 목록을 읽는 중([filling])인 빠른 리캡만 덧붙인 줄 세 칸을 잠근다(사용자 2026-12-10: 위 4:5는 빠른 이미지 그대로).
 * 저장 이미지는 잠그지 않는다(덧붙인 줄 없는 빠른 이미지, 디시에 올라가는 이미지라).
 */
fun recapImageLocks(recap: MyRecap, filling: Boolean): Set<RecapLock> =
    if (recap.detailed || !filling) emptySet() else RecapLock.entries.toSet()

/** 잠긴 칸의 도는 표시 크기(이미지 px). */
internal const val RECAP_LOCK_SPIN = 40f

/**
 * 잠긴 칸 값 자리에 화면이 겹칠 도는 표시의 왼쪽 위(이미지 px). 이미지는 잠긴 칸에 이름표만 그리고 값 자리를 비우므로
 * 자리 숫자는 여기 한 곳뿐이다. 상태 문장은 미리보기 아래에 따로 쓴다(칸 안에 넣으면 폰에서 글자가 너무 작거나 칸을 가린다).
 */
internal fun recapLockSpots(locks: Set<RecapLock>): List<Offset> {
    val y = QUICK_END + GAP
    val rightX = PAD + CELL_W + GAP
    return locks.map {
        when (it) {
            RecapLock.GALLERIES -> Offset(PAD + 32f, y + 72f)
            RecapLock.WORDS -> Offset(rightX + 32f, y + 70f)
            RecapLock.DCCON -> Offset(rightX + CELL_W - 32f - RECAP_LOCK_SPIN, y + WORDS_H + GAP + (DCCON_H - RECAP_LOCK_SPIN) / 2)
        }
    }
}

/**
 * 자주 쓴 말을 [maxLines]줄에 나눠 담는다(줄 안은 " · "로 잇고, 말 중간에서 자르지 않는다). 다 못 담으면 앞에서부터 들어가는 만큼.
 * 한 줄보다 긴 말은 혼자 한 줄(그리면서 말줄임). [width]는 " · "로 이은 한 줄의 폭.
 */
internal fun recapWordLines(words: List<String>, maxWidth: Float, maxLines: Int, width: (String) -> Float): List<List<String>> {
    val lines = mutableListOf<List<String>>()
    var line = emptyList<String>()
    for (w in words) {
        if (line.isEmpty() || width((line + w).joinToString(" · ")) <= maxWidth) { line = line + w; continue }
        lines += line
        if (lines.size == maxLines) return lines
        line = listOf(w)
    }
    if (line.isNotEmpty()) lines += line
    return lines
}

/** 이미지 높이: 다 읽었거나 잠긴 칸을 보이는 미리보기면 덧붙인 줄까지, 아니면 빠른 이미지(4:5). */
internal fun recapImageHeight(recap: MyRecap, locks: Set<RecapLock>): Int =
    if (recap.detailed || locks.isNotEmpty()) RECAP_IMAGE_FULL_HEIGHT else RECAP_IMAGE_HEIGHT

/**
 * 리캡 요약 한 장. 위 4:5는 늘 빠른 이미지와 같은 칸이고(완성돼도 빠지는 정보가 없게, 사용자 2026-12-10), 다 읽었으면 아래에
 * 많이 간 갤러리·자주 쓴 말·디시콘 댓글 한 줄을 덧붙인다. [nickname]이 null이면 닉을 가린다("나의 2026년 디시").
 * [hideGalleries]면 갤 이름을 "갤러리 A"처럼 바꾼다. [locks]의 칸은 이름표만 그리고 값 자리를 비운다
 * (미리보기만, 도는 표시는 화면이 [recapLockSpots] 자리에 겹친다).
 * 글자 재기([measurer])는 한 번에 한 곳만 써야 한다(갤창랭킹 이미지와 같은 제약).
 */
internal fun renderRecapImage(
    recap: MyRecap, nickname: String?, hideGalleries: Boolean, measurer: TextMeasurer, font: FontFamily,
    locks: Set<RecapLock> = emptySet()
): ImageBitmap {
    val height = recapImageHeight(recap, locks)
    val image = ImageBitmap(RECAP_IMAGE_WIDTH, height)
    val size = Size(W, height.toFloat())
    CanvasDrawScope().draw(Px, LayoutDirection.Ltr, Canvas(image), size) {
        drawRect(Brush.linearGradient(listOf(Top, Bottom), Offset.Zero, Offset(W * 0.4f, size.height)))
        val pen = RecapPen(this, measurer, font)
        val year = recap.from.year
        // 로그인 없이 넣은 갤로그면 늘 그 닉네임(남의 갤로그일 수 있어 "나의"라고 하지 않는다, 사용자 2026-12-13).
        val name = recap.owner ?: nickname
        pen.text(if (name.isNullOrBlank()) "나의 ${year}년 디시" else "${name}님의 ${year}년 디시", PAD, 84f, 68f, Strong,
            bold = true, maxWidth = INNER, shrink = true)
        // 날짜 범위만(사용자 2026-12-10: 기준 문구는 뺌). 여러 계정을 합쳤으면 맨 앞에 굵게 밝힌다
        // (사용자 2026-12-16: 디시에 올렸을 때 한 계정 기록으로 읽히지 않게, 칸 배치는 그대로).
        val dates = "${recap.from.month.number}월 ${recap.from.day}일 – ${recap.to.month.number}월 ${recap.to.day}일"
        if (recap.accounts > 1) {
            // 흰 배지로 감싸 훑어봐도 눈에 띄게(파란 바탕 배지는 묻혔음, 읽기 시험 2026-12-16), 날짜는 그 오른쪽.
            val badge = "계정 ${recap.accounts}개를 합친 리캡"
            val badgeW = pen.width(badge, 32f, bold = true) + 40f
            drawRoundRect(Strong, Offset(PAD, 166f), Size(badgeW, 60f), CornerRadius(30f))
            pen.text(badge, PAD + 20f, 176f, 32f, Bottom, bold = true)
            pen.text(dates, PAD + badgeW + 20f, 176f, 32f, Strong, maxWidth = INNER - badgeW - 20f, shrink = true)
        } else pen.text(dates, PAD, 176f, 32f, Strong, maxWidth = INNER, shrink = true)

        // 올해의 나: 칭호·이유·가장 많이 쓴 날
        var y = 252f
        tile(PAD, y, INNER, 250f)
        pen.text(recapTypeHead(recap, hideGalleries), PAD + 36f, y + 30f, 30f, Soft, maxWidth = INNER - 72f)
        pen.text(recapTypeTitle(recap, hideGalleries), PAD + 36f, y + 70f, 60f, Strong, bold = true, maxWidth = INNER - 72f, shrink = true)
        pen.text(recapTypeReason(recap, hideGalleries), PAD + 36f, y + 148f, 32f, Strong, maxWidth = INNER - 72f, shrink = true)
        pen.text(recapImageNote(recap, hideGalleries), PAD + 36f, y + 196f, 28f, Soft, maxWidth = INNER - 72f)

        // 합계 한 칸(가장 큰 숫자) + 숫자 4칸
        y = 522f
        tile(PAD, y, INNER, CELL_H)
        pen.text("남긴 글·댓글", PAD + 32f, y + 24f, 30f, Soft)
        pen.text("${n(recap.total)}개", PAD + 32f, y + 60f, 50f, Strong, bold = true)
        val split = "글 ${n(recap.posts)}개 · 댓글 ${n(recap.comments)}개"
        pen.text(split, PAD + INNER - 32f - pen.width(split, 30f), y + 72f, 30f, Soft)
        y += CELL_H + GAP
        listOf(
            "글·댓글을 쓴 날" to "${n(recap.activeDays)}일",
            "최장 연속" to "${n(recap.longestStreak)}일",
            "글댓비" to (recap.ratioText ?: "−"),
            "주말에 쓴 비율" to (if (recap.total > 0) "${((recap.weekdays[5] + recap.weekdays[6]) * 100.0 / recap.total).roundToLong()}%" else "−")
        ).forEachIndexed { i, (label, value) ->
            val x = PAD + (i % 2) * (CELL_W + GAP)
            val top = y + (i / 2) * (CELL_H + GAP)
            tile(x, top, CELL_W, CELL_H)
            pen.text(label, x + 32f, top + 24f, 30f, Soft)
            pen.text(value, x + 32f, top + 60f, 50f, Strong, bold = true, maxWidth = CELL_W - 64f, shrink = true)
        }

        // 많이 쓴 요일 · 가장 바빴던 달(같은 모양: 이름·큰 값·막대, 가장 많은 것만 흰색)
        y = 966f
        val colH = QUICK_END - y
        tile(PAD, y, CELL_W, colH)
        pen.text("많이 쓴 요일", PAD + 32f, y + 24f, 30f, Soft)
        val topDay = recap.busiestWeekday
        pen.text(topDay?.let(::weekdayName) ?: "−", PAD + 32f, y + 60f, 50f, Strong, bold = true)
        bars(pen, PAD, y, recap.weekdays, topDay?.minus(1)) { d -> "월화수목금토일"[d].toString() }
        val rightX = PAD + CELL_W + GAP
        tile(rightX, y, CELL_W, colH)
        pen.text("가장 바빴던 달", rightX + 32f, y + 24f, 30f, Soft)
        pen.text(recap.busiestMonth?.let { "${it}월" } ?: "−", rightX + 32f, y + 60f, 50f, Strong, bold = true)
        bars(pen, rightX, y, recap.monthly, recap.busiestMonth?.minus(1), null)

        // 덧붙인 줄: 많이 간 갤러리(왼쪽 큰 칸) · 자주 쓴 말 · 디시콘 댓글(오른쪽 두 칸)
        if (height > RECAP_IMAGE_HEIGHT) {
            y = QUICK_END + GAP
            tile(PAD, y, CELL_W, EXTRA_H)
            pen.text("많이 간 갤러리", PAD + 32f, y + 24f, 30f, Soft)
            if (RecapLock.GALLERIES !in locks) galleries(pen, recap, hideGalleries, y, EXTRA_H)
            tile(rightX, y, CELL_W, WORDS_H)
            pen.text("자주 쓴 말", rightX + 32f, y + 24f, 30f, Soft)
            if (RecapLock.WORDS !in locks) pen.fitWords(recapWords(recap, hideGalleries).take(5), rightX + 32f, y + 64f, CELL_W - 64f)
            // 디시콘 댓글은 한 줄: 이름표 왼쪽, 값 오른쪽(잠겼으면 값 자리에 도는 표시).
            val dcconY = y + WORDS_H + GAP
            tile(rightX, dcconY, CELL_W, DCCON_H)
            pen.text("디시콘 댓글", rightX + 32f, dcconY + (DCCON_H - 30f) / 2, 30f, Soft)
            if (RecapLock.DCCON !in locks) {
                val value = recap.dcconPercent?.let { "$it%" } ?: "−"
                pen.text(value, rightX + CELL_W - 32f - pen.width(value, 40f, bold = true), dcconY + (DCCON_H - 40f) / 2, 40f, Strong, bold = true)
            }
        }

        pen.text("디시클리너 · 내 디시 리캡", W / 2 - pen.width("디시클리너 · 내 디시 리캡", 26f, bold = true) / 2, height - 54f, 26f, Soft, bold = true)
    }
    return image
}

/** 칸 아래쪽 막대(요일 7개·달 12개). [label]이 없으면 첫 달·끝 달만 아래에 쓴다. */
private fun DrawScope.bars(pen: RecapPen, x: Float, y: Float, values: List<Int>, top: Int?, label: ((Int) -> String)?) {
    val barTop = y + 140f
    val barH = 104f
    val slot = (CELL_W - 64f) / values.size
    val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1
    values.forEachIndexed { i, count ->
        val h = maxOf(4f, barH * count / max)
        drawRoundRect(if (i == top) Strong else Faint, Offset(x + 32f + i * slot + slot * 0.2f, barTop + barH - h), Size(slot * 0.6f, h), CornerRadius(4f))
        label?.let { val t = it(i); pen.text(t, x + 32f + i * slot + (slot - pen.width(t, 26f)) / 2, barTop + barH + 8f, 26f, Soft) }
    }
    if (label == null) {
        // 올해 끝 달은 아직 진행 중이라 낮다.
        pen.text("1월", x + 32f, barTop + barH + 8f, 26f, Soft)
        pen.text("${values.size}월", x + CELL_W - 32f - pen.width("${values.size}월", 26f), barTop + barH + 8f, 26f, Soft)
    }
}

/** 많이 간 갤러리 칸 내용(이름표 아래). 한두 곳뿐이면 줄 목록 아래가 비어 1위를 크게 쓰고 전체 중 몫을 막대로. */
private fun DrawScope.galleries(pen: RecapPen, recap: MyRecap, hideGalleries: Boolean, y: Float, h: Float) {
    val galleries = recap.topGalleries
    if (galleries.size in 1..2) {
        val first = galleries[0]
        pen.text(if (hideGalleries) hiddenGalleryName(0) else first.name, PAD + 32f, y + 60f, 44f, Strong, bold = true,
            maxWidth = CELL_W - 64f, shrink = true)
        pen.text("${n(first.count)}개 · 전체의 ${recap.topShare}%", PAD + 32f, y + 118f, 28f, Soft, maxWidth = CELL_W - 64f)
        galleries.getOrNull(1)?.let { second ->
            val count = n(second.count)
            val countW = pen.width(count, 28f)
            pen.text("2", PAD + 32f, y + 166f, 28f, Soft, bold = true)
            pen.text(if (hideGalleries) hiddenGalleryName(1) else second.name, PAD + 70f, y + 166f, 28f, Strong,
                maxWidth = CELL_W - 70f - 32f - countW - 16f)
            pen.text(count, PAD + CELL_W - 32f - countW, y + 166f, 28f, Soft)
        }
        val barY = y + h - 32f - 24f
        drawRoundRect(Faint, Offset(PAD + 32f, barY), Size(CELL_W - 64f, 24f), CornerRadius(12f))
        drawRoundRect(Strong, Offset(PAD + 32f, barY), Size(maxOf(24f, (CELL_W - 64f) * recap.topShare / 100f), 24f), CornerRadius(12f))
        return
    }
    if (galleries.isEmpty()) pen.text("−", PAD + 32f, y + 70f, 30f, Strong)
    galleries.forEachIndexed { i, g ->
        val rowY = y + 70f + i * 39f
        val name = if (hideGalleries) hiddenGalleryName(i) else g.name
        val count = n(g.count)
        val countW = pen.width(count, 28f)
        pen.text("${i + 1}", PAD + 32f, rowY, 28f, if (i == 0) Strong else Soft, bold = true)
        pen.text(name, PAD + 70f, rowY, 28f, Strong, bold = i == 0, maxWidth = CELL_W - 70f - 32f - countW - 16f)
        pen.text(count, PAD + CELL_W - 32f - countW, rowY, 28f, Soft)
    }
}

/** [image]를 PNG 파일 내용으로. */
internal expect fun encodeRecapPng(image: ImageBitmap): ByteArray

private fun n(value: Int) = grouped(value.toLong())

/** 칭호 칸 아래 한 줄: 가장 많이 쓴 날(자주 쓴 말은 덧붙인 줄에 있다). 없으면 쓴 날 수. */
@Suppress("UNUSED_PARAMETER")
internal fun recapImageNote(recap: MyRecap, hideGalleries: Boolean): String {
    val day = recap.busiestDay ?: return "글·댓글을 쓴 날 ${n(recap.activeDays)}일"
    return "가장 많이 쓴 날: ${day.month.number}월 ${day.day}일 · ${n(recap.busiestDayCount)}개"
}

private fun DrawScope.tile(x: Float, y: Float, w: Float, h: Float) =
    drawRoundRect(Tile, Offset(x, y), Size(w, h), CornerRadius(32f))

private class RecapPen(private val scope: DrawScope, private val measurer: TextMeasurer, private val font: FontFamily) {
    private fun style(size: Float, bold: Boolean, color: Color) =
        TextStyle(color = color, fontSize = size.sp, fontFamily = font, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium)

    private fun layout(value: String, size: Float, bold: Boolean, color: Color, maxWidth: Float) =
        measurer.measure(value, style(size, bold, color), overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = maxWidth.toInt().coerceAtLeast(1)), density = Px)

    /** 자주 쓴 말 5개까지 두 줄에: 다 들어가는 가장 큰 글자(36→26)로, 26에도 안 들어가면 들어가는 만큼. 없으면 "−". */
    fun fitWords(words: List<String>, x: Float, y: Float, maxWidth: Float) {
        if (words.isEmpty()) return text("−", x, y, 36f, Strong, bold = true)
        val sizes = (36 downTo 26 step 2).map { it.toFloat() }
        val size = sizes.firstOrNull { s -> recapWordLines(words, maxWidth, 2) { width(it, s, bold = true) }.sumOf { it.size } == words.size } ?: sizes.last()
        recapWordLines(words, maxWidth, 2) { width(it, size, bold = true) }.forEachIndexed { i, line ->
            text(line.joinToString(" · "), x, y + i * 48f, size, Strong, bold = true, maxWidth = maxWidth)
        }
    }

    fun width(value: String, size: Float, bold: Boolean = false) = layout(value, size, bold, Strong, 4000f).size.width.toFloat()

    /** [y]는 글자 윗변. 넘치면 [shrink]일 때 글자를 70%까지 줄이고, 그래도 넘치면 말줄임. */
    fun text(value: String, x: Float, y: Float, size: Float, color: Color, bold: Boolean = false, maxWidth: Float = 4000f, shrink: Boolean = false) {
        val fitted = if (!shrink) size else generateSequence(size) { it - 1f }.first { it <= size * 0.7f || width(value, it, bold) <= maxWidth }
        scope.drawText(layout(value, fitted, bold, color, maxWidth), topLeft = Offset(x, y + (size - fitted) / 2))
    }
}
