package com.dccleaner.app.recap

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
import com.dccleaner.app.ranking.PngWriter
import java.io.OutputStream

/** 공유 이미지 크기(인스타 세로 4:5). 디시에 올리면 가로 850으로 줄지만 세로가 짧아 글자가 뭉개지지 않는다. */
internal const val RECAP_IMAGE_WIDTH = 1080
internal const val RECAP_IMAGE_HEIGHT = 1350

private const val W = RECAP_IMAGE_WIDTH.toFloat()
private const val PAD = 72f
private const val INNER = W - PAD * 2
private const val GAP = 20f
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

/**
 * 리캡 요약 한 장. [nickname]이 null이면 닉을 가린다("나의 2026년 디시"). [hideGalleries]면 갤 이름을 "갤러리 A"처럼 바꾼다.
 * 글자 재기([measurer])는 한 번에 한 곳만 써야 한다(갤창랭킹 이미지와 같은 제약).
 */
internal fun renderRecapImage(recap: MyRecap, nickname: String?, hideGalleries: Boolean, measurer: TextMeasurer, font: FontFamily): ImageBitmap {
    val image = ImageBitmap(RECAP_IMAGE_WIDTH, RECAP_IMAGE_HEIGHT)
    val size = Size(W, RECAP_IMAGE_HEIGHT.toFloat())
    CanvasDrawScope().draw(Px, LayoutDirection.Ltr, Canvas(image), size) {
        drawRect(Brush.linearGradient(listOf(Top, Bottom), Offset.Zero, Offset(W * 0.4f, size.height)))
        val pen = RecapPen(this, measurer, font)
        val year = recap.from.year
        pen.text(if (nickname.isNullOrBlank()) "나의 ${year}년 디시" else "${nickname}님의 ${year}년 디시", PAD, 84f, 68f, Strong,
            bold = true, maxWidth = INNER, shrink = true)
        // 남이 볼 이미지라 "지운 글은 빠졌다"는 기준을 제목 바로 아래 또렷하게 둔다.
        pen.text("${recap.from.monthValue}월 ${recap.from.dayOfMonth}일 – ${recap.to.monthValue}월 ${recap.to.dayOfMonth}일 · 지금 남아 있는 글·댓글 기준",
            PAD, 176f, 32f, Strong, maxWidth = INNER, shrink = true)

        // 올해의 나: 유형·이유·자주 쓴 말
        var y = 252f
        tile(PAD, y, INNER, 250f)
        pen.text("${year}년의 나는", PAD + 36f, y + 30f, 30f, Soft)
        pen.text(recapTypeTitle(recap, hideGalleries), PAD + 36f, y + 70f, 60f, Strong, bold = true, maxWidth = INNER - 72f, shrink = true)
        pen.text(recapTypeReason(recap), PAD + 36f, y + 148f, 32f, Strong, maxWidth = INNER - 72f, shrink = true)
        val words = recapWords(recap, hideGalleries)
        pen.text(if (words.isEmpty()) "자주 쓴 말: 아직 없어요" else "자주 쓴 말: " + words.joinToString(" · "),
            PAD + 36f, y + 196f, 28f, Soft, maxWidth = INNER - 72f)

        // 합계 한 칸(가장 큰 숫자) + 숫자 4칸
        y = 522f
        val cellW = (INNER - GAP) / 2
        val cellH = 128f
        tile(PAD, y, INNER, cellH)
        pen.text("남긴 글·댓글", PAD + 32f, y + 24f, 30f, Soft)
        val total = "${n(recap.total)}개"
        pen.text(total, PAD + 32f, y + 60f, 50f, Strong, bold = true)
        val split = "글 ${n(recap.posts)}개 · 댓글 ${n(recap.comments)}개"
        pen.text(split, PAD + INNER - 32f - pen.width(split, 30f), y + 72f, 30f, Soft)
        y += cellH + GAP
        listOf(
            "글·댓글을 쓴 날" to "${n(recap.activeDays)}일",
            "최장 연속" to "${n(recap.longestStreak)}일",
            "글댓비" to (recap.ratioText ?: "−"),
            "디시콘 댓글" to (recap.dcconPercent?.let { "$it%" } ?: "−")
        ).forEachIndexed { i, (label, value) ->
            val x = PAD + (i % 2) * (cellW + GAP)
            val top = y + (i / 2) * (cellH + GAP)
            tile(x, top, cellW, cellH)
            pen.text(label, x + 32f, top + 24f, 30f, Soft)
            pen.text(value, x + 32f, top + 60f, 50f, Strong, bold = true, maxWidth = cellW - 64f, shrink = true)
        }

        // 많이 간 갤러리 · 가장 바빴던 달
        y = 966f
        val colH = 300f
        tile(PAD, y, cellW, colH)
        pen.text("많이 간 갤러리", PAD + 32f, y + 24f, 30f, Soft)
        if (recap.topGalleries.isEmpty()) pen.text("−", PAD + 32f, y + 70f, 30f, Strong)
        recap.topGalleries.forEachIndexed { i, g ->
            val rowY = y + 74f + i * 42f
            val name = if (hideGalleries) hiddenGalleryName(i) else g.name
            val count = n(g.count)
            val countW = pen.width(count, 28f)
            pen.text("${i + 1}", PAD + 32f, rowY, 28f, if (i == 0) Strong else Soft, bold = true)
            pen.text(name, PAD + 70f, rowY, 28f, Strong, bold = i == 0, maxWidth = cellW - 70f - 32f - countW - 16f)
            pen.text(count, PAD + cellW - 32f - countW, rowY, 28f, Soft)
        }
        val rightX = PAD + cellW + GAP
        tile(rightX, y, cellW, colH)
        pen.text("가장 바빴던 달", rightX + 32f, y + 24f, 30f, Soft)
        pen.text(recap.busiestMonth?.let { "${it}월" } ?: "−", rightX + 32f, y + 60f, 50f, Strong, bold = true)
        // 1~12월 막대. 가장 바빴던 달만 흰색으로 띄운다.
        val barTop = y + 140f
        val barH = 104f
        val slot = (cellW - 64f) / 12
        val max = recap.monthly.maxOrNull()?.takeIf { it > 0 } ?: 1
        recap.monthly.forEachIndexed { m, count ->
            val h = maxOf(4f, barH * count / max)
            drawRoundRect(if (m + 1 == recap.busiestMonth) Strong else Faint, Offset(rightX + 32f + m * slot + slot * 0.2f, barTop + barH - h),
                Size(slot * 0.6f, h), CornerRadius(4f))
        }

        // 막대 아래 첫 달·끝 달 표시(올해 끝 달은 아직 진행 중이라 낮다).
        pen.text("1월", rightX + 32f, barTop + barH + 8f, 26f, Soft)
        pen.text("${recap.monthly.size}월", rightX + cellW - 32f - pen.width("${recap.monthly.size}월", 26f), barTop + barH + 8f, 26f, Soft)

        pen.text("디시클리너 · 내 디시 리캡", W / 2 - pen.width("디시클리너 · 내 디시 리캡", 26f, bold = true) / 2, 1296f, 26f, Soft, bold = true)
    }
    return image
}

/** [image]를 PNG로 [out]에 쓴다. */
internal fun writeRecapPng(image: ImageBitmap, out: OutputStream) {
    val row = IntArray(image.width)
    PngWriter(out, image.width, image.height).use { png ->
        for (y in 0 until image.height) {
            image.readPixels(row, startY = y, width = image.width, height = 1)
            png.writeRow(row)
        }
        png.finish()
    }
}

private fun n(value: Int) = "%,d".format(value)

private fun DrawScope.tile(x: Float, y: Float, w: Float, h: Float) =
    drawRoundRect(Tile, Offset(x, y), Size(w, h), CornerRadius(32f))

private class RecapPen(private val scope: DrawScope, private val measurer: TextMeasurer, private val font: FontFamily) {
    private fun style(size: Float, bold: Boolean, color: Color) =
        TextStyle(color = color, fontSize = size.sp, fontFamily = font, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium)

    private fun layout(value: String, size: Float, bold: Boolean, color: Color, maxWidth: Float) =
        measurer.measure(value, style(size, bold, color), overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = maxWidth.toInt().coerceAtLeast(1)), density = Px)

    fun width(value: String, size: Float, bold: Boolean = false) = layout(value, size, bold, Strong, 4000f).size.width.toFloat()

    /** [y]는 글자 윗변. 넘치면 [shrink]일 때 글자를 70%까지 줄이고, 그래도 넘치면 말줄임. */
    fun text(value: String, x: Float, y: Float, size: Float, color: Color, bold: Boolean = false, maxWidth: Float = 4000f, shrink: Boolean = false) {
        val fitted = if (!shrink) size else generateSequence(size) { it - 1f }.first { it <= size * 0.7f || width(value, it, bold) <= maxWidth }
        scope.drawText(layout(value, fitted, bold, color, maxWidth), topLeft = Offset(x, y + (size - fitted) / 2))
    }
}
