package com.dccleaner.app.ranking

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.floor

private const val WIDTH = 900f
/**
 * 저장 폭. 디시는 가로 850px 이상을 업로드하면 가로 850px로 줄이고, 그때 세로가 9,999px을 넘으면 세로 9,999px에 맞춰
 * 이미지 전체를 줄인다(가로 1800, 세로 10만이면 가로 180px이 되어 뭉개진다). 849px 이하는 세로가 길어도 원본 그대로 올라간다.
 */
private const val OUTPUT_WIDTH = 840
private const val SCALE = OUTPUT_WIDTH / WIDTH
/** 좌표 15칸이 저장 줄 14개다. 띠 시작을 이 단위로 맞춰야 좌표가 정수로 떨어져 띠 경계에서 어긋나지 않는다. */
private const val SCALE_ROWS = 14
private const val SCALE_UNITS = 15
/** 한 장의 세로 줄 수. 디시 업로드는 가로 840px에서 세로 49,834px은 되고 74,752px은 안 됐다(직접 올려 확인). 넘으면 나눠 저장한다. */
private const val MAX_ROWS = 49_000
private const val MAX_HEIGHT = MAX_ROWS / SCALE_ROWS * SCALE_UNITS * 1f
private const val BLOCK_MARGIN = 30f
private const val PREVIEW_ROWS = 1500

/*
 * 배치(좌표는 900 기준). 디시 앱에서는 폰 폭으로 줄여 보므로(저장 840px이 약 0.45배) 글자는 28 이상(저장 26px),
 * 순위·닉·주인공 값은 32 이상(저장 30px)으로 쓴다. 바탕은 검정, 묶음은 둥근 회색 판(iOS 설정 목록처럼),
 * 위계는 흰색 → 밝은 회색 → 회색 세 단계로만 나누고 1~3위만 메달 색 동그라미로 살짝 띄운다.
 */
private const val TITLE = 300f
private const val FOOTER = 120f
private const val SECTION_HEAD = 100f
private const val SECTION_GAP = 32f
/** 판 위의 작은 회색 머리말. */
private const val CAPTION = 56f
private const val GROUP_GAP = 24f
/** 판의 왼쪽·오른쪽 바깥 여백. */
private const val SIDE = 24f
/** 판 안 글자가 시작·끝나는 x. */
private const val LEFT = 52f
private const val RIGHT = WIDTH - 52f
/** 큰 제목(머리·기준 이름)의 x. */
private const val TITLE_X = 40f
private const val RADIUS = 26f
private const val MIN_TEXT = 28f
/** 카드에서 닉이 시작하는 x. 그 왼쪽은 순위 자리. */
private const val CARD_X = 128f
private const val TABLE_X = 116f
private const val EMPTY = 104f
/** 타임라인 시각 눈금 줄(판 맨 위). */
private const val AXIS_HEAD = 56f
/** 갤 요약 세 칸짜리 줄. */
private const val SUMMARY_ROW = 108f
private const val SUMMARY_COLUMNS = 3
private const val AWARD_ROW = 84f
/** 값 이름이 길어 값 아래 작은 줄로 내린 부문별 1위 줄. */
private const val AWARD_ROW_TALL = 116f
/** 부문별 1위 닉에 남길 최소 폭. 이보다 좁아지면 값 이름을 아래 줄로 내린다. */
private const val AWARD_NICK_MIN = 220f
private const val AWARD_NICK_X = 236f
private const val POPULAR_ROW = 108f
private const val CLOUD_HEIGHT = 440f
private const val KEYWORD_ROW = 68f

private val Background = Color(0xFF000000)
private val Cell = Color(0xFF1C1C1E)
private val Fill = Color(0xFF2C2C2E)
private val Separator = Color(0xFF38383A)
private val Label = Color.White
/** 주인공이 아닌 값. */
private val Body = Color(0xFFD1D1D6)
private val Secondary = Color(0xFFAEAEB2)
private val Tertiary = Color(0xFF7C7C80)
private val Accent = Color(0xFF64D2FF)
private val Medal = listOf(Color(0xFFFFD60A), Color(0xFFD1D1D6), Color(0xFFD9A066))
/** 각 순위 1위 줄에 까는 아주 옅은 금색. */
private val FirstTint = Color(0xFFFFD60A).copy(alpha = 0.07f)
/** 1위 줄의 주인공 값은 이만큼 크게. */
private const val FIRST_SCALE = 1.25f
/** 이미지는 기기 밀도와 상관없이 픽셀 단위로 잰다(1sp = 1px). */
private val Px = Density(1f)

/**
 * Pretendard Medium에서 영문·숫자·기호·자주 쓰는 한글 2,350자만 남긴 글꼴(SIL OFL 1.1, 옆의 DCCleanerRanking-OFL.txt).
 * OFL 예약 이름이라 고친 글꼴 이름은 'DCCleaner Ranking'이다. 빠진 글자는 기기 글꼴로 그려진다.
 * 굵은 글씨는 Medium을 굵게 합성한다.
 */
internal fun rankingFontBytes(): ByteArray =
    requireNotNull(GalleryRankingResult::class.java.getResourceAsStream("/dccleaner/DCCleanerRanking-Medium.ttf")) {
        "DCCleanerRanking-Medium.ttf is missing"
    }.use { it.readBytes() }

/**
 * autoM처럼 아이콘 가장자리부터 이어진 흰 배경을 투명하게 만든다(ARGB 픽셀을 바로 고친다).
 * 흰색에 가깝고(최소 채널 225 이상) 회색 끼가 적은(채널 차 20 이하) 픽셀만 배경으로 본다.
 */
internal fun clearEdgeBackground(pixels: IntArray, width: Int, height: Int) {
    fun background(p: Int): Boolean {
        val c = pixels[p]
        val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
        val min = minOf(r, g, b)
        return c ushr 24 > 0 && min >= 225 && maxOf(r, g, b) - min <= 20
    }
    val visited = BooleanArray(width * height)
    val queue = ArrayDeque<Int>()
    fun visit(p: Int) {
        if (!visited[p] && background(p)) { visited[p] = true; queue += p }
    }
    for (x in 0 until width) { visit(x); visit((height - 1) * width + x) }
    for (y in 0 until height) { visit(y * width); visit(y * width + width - 1) }
    while (queue.isNotEmpty()) {
        val p = queue.removeFirst()
        pixels[p] = pixels[p] and 0x00FFFFFF
        val x = p % width
        if (x > 0) visit(p - 1)
        if (x + 1 < width) visit(p + 1)
        if (p >= width) visit(p - width)
        if (p + width < pixels.size) visit(p + width)
    }
}

/**
 * 고른 [sorts]를 위에서 아래로 이어 붙인 이미지. 디시에 올릴 수 있는 길이를 넘을 때만 여러 장으로 나눈다.
 * [timeline]이 꺼져 있거나 기간이거나 댓글을 건너뛰었으면 하루 타임라인을 빼고 줄인다. 기간이면 [perDay]일 때 하루 평균, 아니면 기간 합계로 적는다.
 * 긴 이미지는 통째로 그리면 메모리가 터진다. 그래서 짧은 띠 하나를 돌려쓰며 위에서부터 그리고
 * 그린 줄은 바로 PNG로 흘려보낸다. 메모리는 이미지 길이와 상관없이 띠 하나 크기다.
 */
internal class RankingImage(
    result: GalleryRankingResult,
    measurer: TextMeasurer,
    font: FontFamily,
    icons: Map<String, ImageBitmap>,
    timeline: Boolean = true,
    perDay: Boolean = false,
    sorts: List<RankingSort> = RankingSort.entries,
    /** 갤 요약은 순위 앞에, 부문별 1위·인기글·키워드는 뒤에 붙는다(먼저 찾는 순위가 빨리 나오게). */
    extras: Collection<RankingExtra> = emptyList(),
    /** 갤 대문. [RankingExtra.COVER]를 고르고 결과에 대문이 있을 때만 머리에 그린다. */
    cover: ImageBitmap? = null
) {
    /** 세로 [top]부터 [height]만큼 차지하는 조각. 띠에 걸리는 조각만 그린다. [draw]는 띠 안의 y를 받는다. */
    private class Block(val top: Float, val height: Float, val draw: DrawScope.(y: Float) -> Unit)

    private class Page {
        val blocks = ArrayList<Block>()
        var bottom = 0f
    }

    private val pages = ArrayList<Page>()

    /** 첫 장에서 첫 순위 묶음(이름 줄)이 시작하는 저장 줄. 앱 미리보기가 처음에 이 근처를 보여 1~3위가 바로 보이게 한다. 없으면 0. */
    var rankStartRow = 0
        private set

    init {
        val pen = Pen(measurer, font, perDay)
        val headCover = cover?.takeIf { RankingExtra.COVER in extras && RankingExtra.COVER in result.availableExtras }
        val withTimeline = timeline && result.dates.isSingleDay && !result.commentsSkipped
        var page = Page()
        var section = ""
        var note = ""
        fun place(height: Float, advance: Float = height, draw: DrawScope.(y: Float) -> Unit) {
            page.blocks += Block(page.bottom, height, draw)
            page.bottom += advance
        }
        fun startPage() {
            page = Page().also(pages::add)
            val number = pages.size
            place(headerHeight(result)) { y -> pen.header(this, result, if (pages.size > 1) " ($number/${pages.size})" else "", y, headCover) }
        }
        fun sectionHead() {
            val (label, caption) = section to note
            place(SECTION_HEAD) { y -> pen.sectionHead(this, label, caption, y) }
        }
        fun finishPage() = place(FOOTER) { y -> pen.footer(this, y) }
        /** 바닥글 자리를 뺀 남은 높이. */
        fun room() = MAX_HEIGHT - FOOTER - page.bottom
        /** 다음 장으로 넘어가 어느 묶음을 잇는지 이름부터 다시 단다. */
        fun nextPage() {
            finishPage()
            startPage()
            sectionHead()
        }
        var sections = 0
        /** 이름만 남고 내용이 다음 장으로 밀리지 않게 [first](첫 판 높이)까지 들어갈 자리가 있을 때만 이어 붙인다. */
        fun beginSection(label: String, caption: String, first: Float) {
            section = label
            note = caption
            val gap = if (sections++ > 0) SECTION_GAP else 0f
            if (room() < gap + SECTION_HEAD + first) nextPage() else {
                page.bottom += gap
                sectionHead()
            }
        }
        /** 한 덩어리로 그리는 판. [title]이 있으면 판 위에 작은 머리말을 단다. */
        fun group(title: String?, height: Float, draw: DrawScope.(y: Float) -> Unit) {
            val top = if (title != null) CAPTION else 0f
            if (room() < top + height + GROUP_GAP) nextPage()
            if (title != null) place(CAPTION) { y -> pen.caption(this, title, y) }
            place(height, advance = height + GROUP_GAP, draw)
        }
        /** 줄 여러 개로 된 판. 장 끝에서 나누고, 장마다 둥근 판과 판 머리([drawHead])를 다시 깐다. */
        fun rows(headHeight: Float, drawHead: DrawScope.(y: Float) -> Unit, heights: List<Float>,
                 drawRow: DrawScope.(i: Int, first: Boolean, y: Float) -> Unit) {
            var start = 0
            while (true) {
                var end = start
                var height = headHeight
                while (end < heights.size && height + heights[end] + GROUP_GAP <= room()) height += heights[end++]
                if (end == start) height += heights[end++]
                val frame = height
                place(frame, advance = 0f) { y -> pen.frame(this, y, frame) }
                if (headHeight > 0f) place(headHeight, draw = drawHead)
                for (i in start until end) {
                    val first = i == start
                    place(heights[i]) { y -> drawRow(i, first, y) }
                }
                page.bottom += GROUP_GAP
                start = end
                if (start == heights.size) break
                nextPage()
            }
        }
        val shownExtras = result.availableExtras.filter(extras::contains)
        startPage()
        if (RankingExtra.SUMMARY in shownExtras) result.summaryLines().let { lines ->
            val height = summaryHeight(lines.size)
            beginSection(RankingExtra.SUMMARY.label, "", height + GROUP_GAP)
            group(null, height) { y -> pen.summary(this, lines, y) }
        }
        val shownSorts = sorts.filter(result.availableSorts::contains)
        shownSorts.forEach { sort ->
            val users = result.users(sort)
            // 보이는 값이 같으면 같은 순위 번호·메달.
            val places = displayRanks(users.map { result.value(it, sort, perDay) })
            fun markRankStart() {
                if (rankStartRow == 0 && pages.size == 1) rankStartRow = ((page.bottom - SECTION_HEAD) * SCALE).toInt()
            }
            val caption = result.heroCaption(sort, perDay)
            if (users.isEmpty()) {
                beginSection(sort.title, caption, EMPTY + GROUP_GAP)
                markRankStart()
                group(null, EMPTY) { y -> pen.empty(this, emptyLabel(sort), y) }
            } else {
                // 타임라인은 활동시간과 바로 이어지는 시간순에만 넣는다(다른 묶음까지 넣으면 길기만 하다).
                val bars = withTimeline && sort == RankingSort.TIME
                val layouts = users.map { pen.cardLines(result, sort, it) }
                val heights = layouts.map { cardHeight(it, bars) }
                val head = if (bars) AXIS_HEAD else 0f
                beginSection(sort.title, caption, head + heights.first() + GROUP_GAP)
                markRankStart()
                rows(head, { y -> pen.axisHead(this, CARD_X, y) }, heights) { i, first, y ->
                    pen.card(this, result, sort, users[i], icons[users[i].iconUrl], i, places[i], first, layouts[i], y, bars)
                }
            }
        }
        if (RankingExtra.AWARDS in shownExtras) result.awards().let { awards ->
            val heights = awards.map { (sort, user) -> if (pen.awardFits(result, sort, user)) AWARD_ROW else AWARD_ROW_TALL }
            beginSection(RankingExtra.AWARDS.label, "", heights.sum() + GROUP_GAP)
            group(null, heights.sum()) { y -> pen.awards(this, result, awards, heights, icons, y) }
        }
        if (RankingExtra.POPULAR in shownExtras) {
            val groups = result.popularGroups()
            beginSection(RankingExtra.POPULAR.label, "조회수·댓글 순위 평균", CAPTION + popularHeight(groups.first().second.size) + GROUP_GAP)
            groups.forEach { (head, posts) -> group(head, popularHeight(posts.size)) { y -> pen.popular(this, head, posts, y) } }
        }
        if (RankingExtra.KEYWORDS in shownExtras) {
            val cloud = layoutCloud(result.keywords, pen)
            beginSection(RankingExtra.KEYWORDS.label, "", CLOUD_HEIGHT + GROUP_GAP)
            group(null, CLOUD_HEIGHT) { y -> pen.cloud(this, cloud, y) }
            group("키워드 순위", keywordListHeight(result.keywords.size)) { y -> pen.keywordList(this, result.keywords, y) }
        }
        finishPage()
    }

    /** 나눠 저장할 장 수. 대부분 1이고 디시 업로드 한도를 넘을 때만 늘어난다. */
    val pageCount get() = pages.size

    fun pageRows(page: Int): Int = (ceil(pages[page].bottom).toInt() * SCALE_ROWS + SCALE_UNITS - 1) / SCALE_UNITS

    /** 미리보기에 다 못 담고 앞부분만 보여 주면 true. */
    val previewCut get() = cutAt(PREVIEW_ROWS)

    /** 앞에서 [maxRows]줄까지만 그리면 잘리는지(여러 장이면 늘 잘린다). */
    fun cutAt(maxRows: Int) = pages.size > 1 || pageRows(0) > maxRows

    /**
     * 크게 보기용: 첫 장 앞에서 [maxRows]줄까지를 [STRIP_ROWS] 높이 띠 여러 장으로 그린다.
     * 한 장으로 길게 그리면 기기 텍스처 한도에 걸려 안 보일 수 있어 나눈다. 띠를 이어 붙이면 저장한 그림과 같다.
     */
    fun previewStrips(maxRows: Int): List<ImageBitmap> {
        val rows = minOf(pageRows(0), maxRows)
        return (0 until rows step STRIP_ROWS).map { start ->
            ImageBitmap(OUTPUT_WIDTH, minOf(STRIP_ROWS, rows - start)).also { draw(it, pages[0], (start / SCALE_ROWS * SCALE_UNITS).toFloat()) }
        }
    }

    /** 앞부분만 저장할 때와 같은 크기로 그린다(긴 이미지를 그대로 띄우면 메모리·텍스처 한도에 걸린다). */
    fun preview(): ImageBitmap =
        ImageBitmap(OUTPUT_WIDTH, minOf(pageRows(0), PREVIEW_ROWS)).also { draw(it, pages[0], 0f) }

    private fun draw(target: ImageBitmap, page: Page, from: Float) {
        val to = from + target.height / SCALE
        CanvasDrawScope().draw(Px, LayoutDirection.Ltr, Canvas(target), Size(target.width.toFloat(), target.height.toFloat())) {
            drawRect(Background)
            scale(SCALE, Offset.Zero) {
                page.blocks.forEach { block ->
                    // 글자가 조각 밖으로 살짝 나가는 곳이 있어 여유를 두고 고른다.
                    if (block.top - BLOCK_MARGIN < to && block.top + block.height + BLOCK_MARGIN > from) block.draw(this, block.top - from)
                }
            }
        }
    }

    /** [page]번째 장을 PNG로 [out]에 쓴다. 띠를 다 쓸 때마다 [onProgress]로 0~100을 알린다. 시작하면 화면을 떠나도 끝까지 쓴다. */
    fun writePng(out: OutputStream, page: Int = 0, stripRows: Int = STRIP_ROWS, onProgress: (Int) -> Unit = {}) {
        require(stripRows % SCALE_ROWS == 0) { "stripRows must be a multiple of $SCALE_ROWS" }
        val rows = pageRows(page)
        val strip = ImageBitmap(OUTPUT_WIDTH, stripRows)
        val row = IntArray(OUTPUT_WIDTH)
        PngWriter(out, OUTPUT_WIDTH, rows).use { png ->
            for (start in 0 until rows step stripRows) {
                draw(strip, pages[page], (start / SCALE_ROWS * SCALE_UNITS).toFloat())
                for (y in 0 until minOf(strip.height, rows - start)) {
                    strip.readPixels(row, startY = y, width = OUTPUT_WIDTH, height = 1)
                    png.writeRow(row)
                }
                onProgress(((start + strip.height).coerceAtMost(rows).toLong() * 100 / rows).toInt())
            }
            png.finish()
        }
    }

    internal companion object {
        /** 띠 높이. [SCALE_ROWS]의 배수여야 한다. */
        const val STRIP_ROWS = 2044
    }
}

/** [fitName]이 정한 이름 줄: 보일 닉·글자 크기, 꼬리, 아이콘을 그릴지. */
internal data class NameFit(val nick: String, val nickSize: Float, val tail: String, val icon: Boolean)

/**
 * 닉 + 꼬리(아이디) + 아이콘을 [maxWidth] 안에 맞춘다. 닉이 주인공이라 적어도 한 글자(+…)는 남긴다.
 * 1. 닉 글자를 [floor]까지 줄인다. 2. 그래도 모자라면 아이콘을 뺀다. 3. 꼬리를 "(아이…)"처럼 줄이고, 그래도 안 되면 뺀다.
 * 4. 남은 자리에 닉을 말줄임한다. 순위 카드와 부문별 1위(공동 1위면 이름 여럿)가 오른쪽 값과 겹치지 않게 한다.
 * [iconWidth]는 아이콘과 그 앞 간격(없으면 0), 꼬리 앞 간격 4는 여기서 더한다.
 */
internal fun fitName(nick: String, tail: String, iconWidth: Float, maxWidth: Float, size: Float, floor: Float,
                     nickWidth: (String, Float) -> Float, tailWidth: (String) -> Float): NameFit {
    fun tailSpace(t: String) = if (t.isEmpty()) 0f else tailWidth(t) + 4f
    val shortest = if (nick.length > 1) nick.take(1) + "…" else nick
    val minNick = nickWidth(shortest, floor)
    var icon = iconWidth > 0f
    var shownTail = tail
    fun others() = tailSpace(shownTail) + if (icon) iconWidth else 0f
    if (maxWidth - others() < minNick) icon = false
    if (maxWidth - others() < minNick && shownTail.isNotEmpty()) {
        val inner = shownTail.removeSurrounding("(", ")")
        shownTail = (inner.length - 1 downTo 1).asSequence().map { "(${inner.take(it)}…)" }
            .firstOrNull { maxWidth - tailSpace(it) >= minNick } ?: ""
    }
    val room = maxWidth - others()
    val fitted = generateSequence(size) { it - 1f }.first { it <= floor || nickWidth(nick, it) <= room }
    var shown = nick
    if (nickWidth(shown, fitted) > room) {
        var n = shown.length
        while (n > 1 && nickWidth(shown.take(n) + "…", fitted) > room) n--
        shown = if (n == 1 && nickWidth(shown.take(1) + "…", fitted) > room) shown.take(1) else shown.take(n) + "…"
    }
    return NameFit(shown, fitted, shownTail, icon)
}

/** 하루짜리는 제목에 날짜가 이미 있어 날짜 줄을 뺀다. */
private fun GalleryRankingResult.dateLine(perDay: Boolean): String? =
    if (dates.isSingleDay) null else dateLabel() + if (perDay) "  ·  하루 평균" else ""

private fun headerHeight(result: GalleryRankingResult) = if (result.dates.isSingleDay) TITLE - 44f else TITLE

/**
 * 갤 대문 자리(트로피 자리). 대문은 550×350이라 같은 비율로 자르지 않고 담는다.
 * 시안 3개(작은 네모·동그라미·맨 위 띠) 중 채점 1등: 동그라미는 로고 양끝이 잘리고, 띠는 위아래가 잘리고 순위가 밀렸다.
 */
private const val COVER_W = 236f
private const val COVER_H = 150f
private const val COVER_RADIUS = 22f

/** 색이 다른 글자 조각. 한 줄을 여러 조각으로 이어 그린다. */
private class Span(val text: String, val color: Color, val bold: Boolean = false)

/** 카드 아래 회색 한 줄(없으면 null)과 말버릇 줄. */
private class CardLines(val stats: List<Span>?, val habit: String) {
    val count get() = (if (stats == null) 0 else 1) + if (habit.isEmpty()) 0 else 1
}

/** 카드 회색 줄 글자 크기(저장 28px)와 줄 간격. */
private const val CARD_LINE = 32f
private const val CARD_LINE_GAP = 46f

/** 위아래 여백 + 닉 줄 48 + 회색 줄마다 46 + 타임라인 32. */
private fun cardHeight(lines: CardLines, timeline: Boolean): Float = 100f + lines.count * CARD_LINE_GAP + if (timeline) 32f else 0f

/**
 * 카드 아래 회색 줄에 적는 기준: 시간·글·댓글 중 지금 보는 기준을 뺀 나머지(그 부문 순위와 함께)만.
 * 평균·비율 같은 다른 지표는 각자 순위 기준으로 고를 수 있어 카드에 다시 적지 않는다. 댓글을 건너뛰었으면 댓글이 필요한 기준은 없다.
 */
internal fun GalleryRankingResult.cardDetailSorts(sort: RankingSort): List<RankingSort> =
    RankingSort.MAIN.filter { it != sort && it in availableSorts }

/** 한 줄 칸 수. 세 칸이면 칸이 남는데 두 칸이면 꼭 맞을 때(댓글을 건너뛴 4칸)는 두 칸으로(혼자 남은 칸이 빠진 것처럼 보인다). */
private fun summaryColumns(tiles: Int) = if (tiles % SUMMARY_COLUMNS != 0 && tiles % 2 == 0) 2 else SUMMARY_COLUMNS

private fun summaryHeight(tiles: Int) = (tiles + summaryColumns(tiles) - 1) / summaryColumns(tiles) * SUMMARY_ROW
private fun popularHeight(posts: Int) = if (posts == 0) EMPTY else posts * POPULAR_ROW
private fun keywordListHeight(words: Int) = (words.coerceAtMost(10) + 1) / 2 * KEYWORD_ROW

/** 구름에 놓인 말 하나. [x]는 이미지 기준, [y]는 판 안. */
private class CloudWord(val text: String, val x: Float, val y: Float, val size: Float, val color: Color)

private val CloudColors = listOf(Label, Color(0xFFAEAEB2), Accent, Color(0xFF8E8E93))
/** 구름 1위 글자 크기. 2위(최대 64)보다 확실히 크다. */
private const val CLOUD_FIRST = 84f
/** 구름에 꼭 넣는 앞쪽 말 수(아래 키워드 순위와 같다). */
private const val CLOUD_MUST = 10

/**
 * 많이 나온 말일수록 크게, 가운데부터 나선을 따라 돌며 다른 말과 겹치지 않는 첫 자리에 놓는다. 자리가 없으면 그 말은 뺀다.
 * 같은 입력이면 늘 같은 그림이 나온다.
 */
private fun layoutCloud(words: List<Pair<String, Int>>, pen: Pen): List<CloudWord> {
    if (words.isEmpty()) return emptyList()
    val left = LEFT; val right = RIGHT; val top = 20f; val bottom = CLOUD_HEIGHT - 20f
    val cx = (left + right) / 2; val cy = (top + bottom) / 2
    val (low, high) = kotlin.math.sqrt(words.minOf { it.second }.toFloat()) to kotlin.math.sqrt(words.maxOf { it.second }.toFloat())
    val placed = ArrayList<FloatArray>()
    val out = ArrayList<CloudWord>()
    words.forEachIndexed { index, (word, count) ->
        // 1위는 다른 말보다 확실히 크게. 나머지는 많이 나온 만큼 키운다.
        var size = when {
            index == 0 -> CLOUD_FIRST
            high == low -> 36f
            else -> 24f + (kotlin.math.sqrt(count.toFloat()) - low) / (high - low) * 40f
        }
        // 아주 긴 말은 칸에 들어갈 때까지 줄인다.
        while (size > 20f && pen.measure(word, size, true).size.width > right - left) size -= 2f
        // 아래 키워드 순위(1~10위)에 나온 말은 구름에도 꼭 넣는다. 자리가 없으면 줄여서 다시 찾는다.
        while (true) {
            val box = pen.measure(word, size, true).size
            val w = box.width.toFloat(); val h = box.height.toFloat()
            val spot = (0 until 3000).asSequence().map { step ->
                val angle = step * 0.25f
                val r = 1.6f * angle
                cx + r * kotlin.math.cos(angle) * 1.8f - w / 2 to cy + r * kotlin.math.sin(angle) - h / 2
            }.firstOrNull { (x, y) ->
                x >= left && x + w <= right && y >= top && y + h <= bottom &&
                    placed.none { p -> x < p[2] + 10 && x + w + 10 > p[0] && y < p[3] && y + h > p[1] }
            }
            if (spot != null) {
                val (x, y) = spot
                placed += floatArrayOf(x, y, x + w, y + h)
                out += CloudWord(word, x, y, size, if (index < 3) Accent else CloudColors[index % CloudColors.size])
                break
            }
            if (index >= CLOUD_MUST || size <= 16f) break
            size -= 4f
        }
    }
    return out
}

/** [days]가 1이면 그대로, 아니면 하루 평균(10개 미만은 소수 한 자리). 0은 −, 0이 아닌데 0.1로 안 올라가면 '0.1개 미만'. */
private fun countValue(count: Int, days: Int): String {
    if (count == 0) return "−"
    if (days == 1) return "${"%,d".format(count)}개"
    val v = count.toDouble() / days
    if (v < 0.05) return "0.1개 미만"
    return if (v >= 10) "${"%,d".format(Math.round(v))}개" else "%.1f개".format(v).replace(".0개", "개")
}

/** 하루면 그날 값. 기간이면 [perDay]일 때 하루 평균, 아니면 기간 합계. */
private fun GalleryRankingResult.value(user: RankedUser, sort: RankingSort, perDay: Boolean): String {
    val days = if (perDay) dates.days else 1
    return when (sort) {
        RankingSort.TIME -> if (days == 1) formatMinutes(user.activityMinutes) else activityValue(user)
        RankingSort.POST -> countValue(user.posts, days)
        RankingSort.COMMENT -> countValue(user.comments, days)
        RankingSort.RECEIVED -> countValue(user.received, days)
        RankingSort.CONCEPT -> countValue(user.concepts, days)
        RankingSort.DCCON -> countValue(user.dccons, days)
        RankingSort.NO_REPLY -> countValue(user.noReply, days)
        RankingSort.REAL -> countValue(user.realComments, days)
        RankingSort.AVG_REPLIES -> user.avgReplies?.let { "${decimal(it)}개" } ?: "−"
        RankingSort.AVG_VIEWS -> user.avgViews?.let { "%,d회".format(Math.round(it)) } ?: "−"
        RankingSort.RATIO, RankingSort.ANSWER_RATIO -> metricValue(user, sort, perDay = false)
    }
}

private fun GalleryRankingResult.heroLabel(sort: RankingSort, perDay: Boolean): String {
    // 평균·비율은 기간 합계·하루 평균이 따로 없다.
    if (sort == RankingSort.AVG_REPLIES || sort == RankingSort.AVG_VIEWS || sort == RankingSort.RATIO || sort == RankingSort.ANSWER_RATIO)
        return metricPrefix(sort)
    val prefix = when {
        dates.isSingleDay -> ""
        perDay -> "하루 평균 "
        else -> "총 "
    }
    // '총 받은 댓글'처럼 이름에 '총'이 이미 있으면 겹치지 않게 뗀다.
    return if (prefix.isEmpty()) shortLabel(sort) else prefix + shortLabel(sort).removePrefix("총 ")
}

/** 기준 이름 오른쪽의 회색 설명. 이름만 되풀이하면(하루짜리 '글') 비운다. */
private fun GalleryRankingResult.heroCaption(sort: RankingSort, perDay: Boolean) =
    heroLabel(sort, perDay).takeIf { it != metricPrefix(sort) }.orEmpty()

/** 이미지에서 쓰는 값 이름. 시간순은 어디서나 '활동시간' 하나로 부른다. */
private fun shortLabel(sort: RankingSort) = if (sort == RankingSort.TIME) "활동시간" else metricPrefix(sort)

private fun habits(user: RankedUser) = listOfNotNull(
    user.topComment?.let { (content, percent) -> "댓글 $percent%가 “${content.take(14)}${if (content.length > 14) "…" else ""}”" },
    user.dcconPercent?.let { "댓글 $it%가 디시콘" }
).joinToString("  ·  ")

private enum class Align { START, CENTER, END }

private class Pen(private val measurer: TextMeasurer, private val font: FontFamily, private val perDay: Boolean) {
    private fun style(size: Float, bold: Boolean, color: Color) =
        TextStyle(color = color, fontSize = size.sp, fontFamily = font, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium)

    fun measure(value: String, size: Float, bold: Boolean, maxWidth: Float = 4000f): TextLayoutResult =
        measurer.measure(value, style(size, bold, Color.White), overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = maxWidth.toInt().coerceAtLeast(1)), density = Px)

    /**
     * [y]는 글자 윗변, [x]는 [align] 기준점. 넘치면 말줄임.
     * [shrink]면 먼저 글자를 1px씩 줄여 맞추되 [MIN_TEXT](폰에서 읽히는 하한) 밑으로는 줄이지 않고, 줄인 만큼 세로 가운데를 유지한다.
     */
    fun text(scope: DrawScope, value: String, x: Float, y: Float, size: Float, color: Color, bold: Boolean = false,
             align: Align = Align.START, maxWidth: Float = 4000f, shrink: Boolean = false): TextLayoutResult {
        val floor = minOf(size, maxOf(size * 0.6f, MIN_TEXT))
        val fitted = if (!shrink) size else generateSequence(size) { it - 1f }
            .first { it <= floor || measure(value, it, bold).size.width <= maxWidth }
        val layout = measurer.measure(value, style(fitted, bold, color), overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = maxWidth.toInt().coerceAtLeast(1)), density = Px)
        scope.drawText(layout, topLeft = Offset(left(x, layout, align), y + (size - fitted) / 2))
        return layout
    }

    /** 세로 가운데가 [cy]가 되게 그린다(Pretendard 줄 높이는 글자 크기의 약 1.2배). */
    fun centered(scope: DrawScope, value: String, x: Float, cy: Float, size: Float, color: Color, bold: Boolean = false,
                 align: Align = Align.START, maxWidth: Float = 4000f, shrink: Boolean = false) =
        text(scope, value, x, cy - size * 0.6f, size, color, bold, align, maxWidth, shrink)

    private fun left(x: Float, layout: TextLayoutResult, align: Align) = when (align) {
        Align.START -> x; Align.CENTER -> x - layout.size.width / 2f; Align.END -> x - layout.size.width
    }

    fun measureSpans(spans: List<Span>, size: Float, maxWidth: Float = 4000f): TextLayoutResult =
        measurer.measure(buildAnnotatedString {
            spans.forEach { s -> withStyle(SpanStyle(color = s.color, fontWeight = if (s.bold) FontWeight.Bold else FontWeight.Medium)) { append(s.text) } }
        }, style(size, false, Label), overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = maxWidth.toInt().coerceAtLeast(1)), density = Px)

    /** [shrink]면 [text]처럼 [MIN_TEXT]까지 줄여 맞춘다(숫자가 말줄임으로 잘리지 않게). */
    fun spans(scope: DrawScope, spans: List<Span>, x: Float, y: Float, size: Float, maxWidth: Float = 4000f,
              align: Align = Align.START, shrink: Boolean = false): TextLayoutResult {
        val floor = minOf(size, MIN_TEXT)
        val fitted = if (!shrink) size else generateSequence(size) { it - 1f }
            .first { it <= floor || measureSpans(spans, it).size.width <= maxWidth }
        val layout = measureSpans(spans, fitted, maxWidth)
        scope.drawText(layout, topLeft = Offset(left(x, layout, align), y + (size - fitted) / 2))
        return layout
    }

    fun header(scope: DrawScope, result: GalleryRankingResult, pageLabel: String, top: Float, cover: ImageBitmap? = null) = with(scope) {
        val width = WIDTH - TITLE_X * 2
        var y = top
        var beside = width - 140f
        val date = result.dateLine(perDay)
        if (cover == null) {
            // 오른쪽 위 장식: 회색 동그라미 안 금색 트로피(도형으로 그려 기기마다 같다).
            drawCircle(Cell, 56f, Offset(WIDTH - 96f, y + 118f))
            trophy(this, WIDTH - 96f, y + 118f, 60f, Medal[0])
        } else {
            // 갤 이름부터 집계 줄까지 묶음의 세로 가운데에 맞춘다.
            val textBottom = if (date == null) 218f else 262f
            coverImage(this, cover, WIDTH - TITLE_X - COVER_W, y + (52f + textBottom - COVER_H) / 2, COVER_W, COVER_H)
            beside = width - COVER_W - 28f
        }
        text(this, result.gallery.name, TITLE_X, y + 52f, 30f, Accent, bold = true, maxWidth = beside)
        text(this, result.title() + pageLabel, TITLE_X, y + 96f, 56f, Label, bold = true, maxWidth = beside, shrink = true)
        if (date != null) text(this, date, TITLE_X, y + 184f, 30f, Secondary, maxWidth = beside)
        val counts = buildList {
            add(Span("글 ", Secondary)); add(Span("%,d".format(result.postCount), Label, true)); add(Span("개", Secondary))
            if (!result.commentsSkipped) {
                add(Span("  ·  댓글 ", Secondary)); add(Span("%,d".format(result.commentCount), Label, true)); add(Span("개", Secondary))
            }
            if (result.commentsSkipped) add(Span("  ·  댓글 제외", Secondary))
        }
        spans(this, counts, TITLE_X, y + if (date == null) 184f else 228f, 30f, beside)
    }

    /**
     * 대문을 둥근 네모에 자르지 않고 담는다(비율이 다르면 남는 칸은 판 색). 흰 바탕 로고는 1위보다 튀지 않게 15% 어둡게 하고,
     * 어두운 사진이 검정 바탕에 녹지 않게 아주 옅은 테두리를 두른다.
     */
    private fun coverImage(scope: DrawScope, image: ImageBitmap, left: Float, top: Float, w: Float, h: Float) = with(scope) {
        val fit = minOf(w / image.width, h / image.height)
        val (dw, dh) = image.width * fit to image.height * fit
        val shape = Path().apply { addRoundRect(RoundRect(left, top, left + w, top + h, CornerRadius(COVER_RADIUS))) }
        clipPath(shape) {
            drawRect(Cell, Offset(left, top), Size(w, h))
            drawImage(image, IntOffset.Zero, IntSize(image.width, image.height),
                IntOffset(floor(left + (w - dw) / 2).toInt(), floor(top + (h - dh) / 2).toInt()), IntSize(ceil(dw).toInt(), ceil(dh).toInt()),
                filterQuality = FilterQuality.High)
            if (brightEdges(image)) drawRect(Color.Black.copy(alpha = 0.15f), Offset(left, top), Size(w, h))
        }
        drawPath(shape, Color.White.copy(alpha = 0.14f), style = Stroke(1.5f))
    }

    /** 가장자리 픽셀 평균 밝기가 0.85를 넘으면(흰 바탕 로고) true. 띠마다 다시 그려 결과를 기억해 둔다. */
    private val bright = HashMap<ImageBitmap, Boolean>()
    private fun brightEdges(image: ImageBitmap) = bright.getOrPut(image) {
        val (w, h) = image.width to image.height
        val pixels = IntArray(w * h).also { image.readPixels(it) }
        val edge = (0 until w).flatMap { listOf(it, (h - 1) * w + it) } + (0 until h).flatMap { listOf(it * w, it * w + w - 1) }
        edge.map { p -> pixels[p].let { (it shr 16 and 0xFF) + (it shr 8 and 0xFF) + (it and 0xFF) } / 765.0 }.average() > 0.85
    }

    fun footer(scope: DrawScope, y: Float) {
        text(scope, "디시클리너 갤창랭킹", WIDTH / 2, y + 44f, 28f, Secondary, bold = true, align = Align.CENTER)
    }

    /** 묶음 이름(크게, 왼쪽)과 값 설명(회색, 오른쪽). */
    fun sectionHead(scope: DrawScope, label: String, caption: String, y: Float) = with(scope) {
        val captionWidth = if (caption.isEmpty()) 0f else minOf(measure(caption, 28f, false).size.width.toFloat(), (RIGHT - TITLE_X) / 2) + 24f
        text(this, label, TITLE_X, y + 32f, 44f, Label, bold = true, maxWidth = RIGHT - TITLE_X - captionWidth)
        if (caption.isNotEmpty()) text(this, caption, RIGHT, y + 46f, 28f, Secondary, align = Align.END, maxWidth = (RIGHT - TITLE_X) / 2)
    }

    fun caption(scope: DrawScope, value: String, y: Float) {
        text(scope, value, LEFT, y + 14f, 28f, Secondary, maxWidth = RIGHT - LEFT)
    }

    fun frame(scope: DrawScope, y: Float, height: Float) =
        scope.drawRoundRect(Cell, Offset(SIDE, y), Size(WIDTH - SIDE * 2, height), CornerRadius(RADIUS))

    /** iOS 목록처럼 글자 시작점부터 판 오른쪽 끝까지 긋는 가는 선. */
    private fun separator(scope: DrawScope, y: Float, from: Float, to: Float = WIDTH - SIDE, color: Color = Separator) =
        scope.drawLine(color, Offset(from, y), Offset(to, y), 1.5f)

    /** 1위 줄: 판 안쪽에 옅은 금색 판을 한 겹 더 깐다. */
    private fun firstTint(scope: DrawScope, y: Float, height: Float) =
        scope.drawRoundRect(FirstTint, Offset(SIDE + 8f, y + 6f), Size(WIDTH - SIDE * 2 - 16f, height - 12f), CornerRadius(20f))

    fun empty(scope: DrawScope, label: String, y: Float) {
        frame(scope, y, EMPTY)
        centered(scope, label, WIDTH / 2, y + EMPTY / 2, 30f, Secondary, align = Align.CENTER, maxWidth = RIGHT - LEFT)
    }

    /** 1~3위는 메달 색 동그라미 안에 검은 숫자, 나머지는 회색 숫자만. [index]는 0부터(같은 값이면 앞사람과 같은 번호). */
    private fun rank(scope: DrawScope, index: Int, cx: Float, cy: Float, radius: Float, size: Float, maxWidth: Float) {
        val number = "${index + 1}"
        if (index < 3) {
            scope.drawCircle(Medal[index], radius, Offset(cx, cy))
            centered(scope, number, cx, cy, size, Background, bold = true, align = Align.CENTER)
        } else centered(scope, number, cx, cy, size, Secondary, bold = true, align = Align.CENTER, maxWidth = maxWidth, shrink = true)
    }

    /**
     * 닉(흰 굵게) + 꼬리 "(아이디)"·"(IP)"(회색 작게) + 아이콘(28px, 베스트콘 40px)을 [maxWidth] 안에 그린다.
     * 줄이는 순서는 [fitName]. 그린 끝 x(아이콘까지)를 돌려준다.
     */
    private fun drawName(scope: DrawScope, user: RankedUser, icon: ImageBitmap?, x: Float, cy: Float, maxWidth: Float, size: Float): Float {
        val iconSize = if ("bestcon" in user.iconUrl) 40f else 28f
        val tailSize = maxOf(MIN_TEXT, size - 6f)
        val fit = fitName(user.nick, if (user.idLabel.isBlank()) "" else "(${user.idLabel})", if (icon != null) iconSize + 8f else 0f,
            maxWidth, size, minOf(size, maxOf(size * 0.6f, MIN_TEXT)),
            nickWidth = { text, s -> measure(text, s, true).size.width.toFloat() },
            tailWidth = { text -> measure(text, tailSize, false).size.width.toFloat() })
        val top = cy - size * 0.6f + (size - fit.nickSize) / 2
        val nick = text(scope, fit.nick, x, top, fit.nickSize, Label, bold = true)
        var end = x + nick.size.width
        if (fit.tail.isNotEmpty()) {
            // 줄인 닉과 꼬리의 글자 바닥선을 맞춘다.
            val tailLayout = measure(fit.tail, tailSize, false)
            text(scope, fit.tail, end + 4f, top + nick.firstBaseline - tailLayout.firstBaseline, tailSize, Secondary)
            end += tailLayout.size.width + 4f
        }
        if (icon != null && fit.icon) {
            scope.drawImage(icon,
                // y가 음수(띠 위로 걸침)여도 양수일 때와 같은 쪽으로 내려야 띠 경계에서 어긋나지 않는다.
                dstOffset = IntOffset((end + 8f).toInt(), floor(cy - iconSize / 2).toInt()),
                dstSize = IntSize(iconSize.toInt(), iconSize.toInt()))
            end += iconSize + 8f
        }
        return end
    }

    /** 갤 요약: 한 줄에 세 칸씩. 첫 숫자(참여, 댓글을 건너뛰었으면 글 쓴 사람)만 파랑으로 띄운다. 순위가 빨리 나오게 낮게 둔다. */
    fun summary(scope: DrawScope, lines: List<Pair<String, String>>, y: Float) = with(scope) {
        frame(this, y, summaryHeight(lines.size))
        val columns = summaryColumns(lines.size)
        val column = (WIDTH - SIDE * 2) / columns
        lines.forEachIndexed { i, (label, value) ->
            val col = i % columns
            val x = SIDE + col * column + 28f
            val top = y + (i / columns) * SUMMARY_ROW
            if (i >= columns && col == 0) separator(this, top, LEFT, RIGHT)
            if (col > 0) drawLine(Separator, Offset(SIDE + col * column, top + 22f), Offset(SIDE + col * column, top + SUMMARY_ROW - 22f), 1.5f)
            text(this, label, x, top + 18f, 28f, Secondary, maxWidth = column - 40f)
            text(this, value, x, top + 54f, 36f, if (i == 0) Accent else Label, bold = true, maxWidth = column - 40f, shrink = true)
        }
    }

    private fun awardValue(result: GalleryRankingResult, sort: RankingSort, user: RankedUser) =
        listOf(Span(shortLabel(sort) + " ", Secondary), Span(result.value(user, sort, perDay), Label, true))

    /**
     * 값 이름까지 한 줄에 넣어도 닉 자리가 [AWARD_NICK_MIN] 남는지. 아니면 값 이름을 값 아래 작은 줄로 내린다.
     * 공동 1위는 이름이 둘 이상 들어가야 해서 늘 아래로 내린다.
     */
    fun awardFits(result: GalleryRankingResult, sort: RankingSort, user: RankedUser) =
        result.awardWinners(sort, perDay).size <= 1 &&
            measureSpans(awardValue(result, sort, user), 28f).size.width + 20f + AWARD_NICK_MIN <= RIGHT - AWARD_NICK_X

    /** 부문별 1위: 부문 이름(금색) · 닉 · 값. 값(숫자)은 늘 다 보이고, 값 이름이 길면 값 아래 작은 줄로 내린다. */
    fun awards(scope: DrawScope, result: GalleryRankingResult, awards: List<Pair<RankingSort, RankedUser>>, heights: List<Float>,
               icons: Map<String, ImageBitmap>, y: Float) = with(scope) {
        frame(this, y, heights.sum())
        var top = y
        awards.forEachIndexed { i, (sort, user) ->
            val tall = heights[i] > AWARD_ROW
            val cy = top + if (tall) 42f else AWARD_ROW / 2
            if (i > 0) separator(this, top, LEFT)
            trophy(this, LEFT + 14f, cy, 30f, Medal[0])
            centered(this, sort.award.orEmpty(), LEFT + 38f, cy, 30f, Medal[0], bold = true, maxWidth = 140f)
            val valueWidth = if (!tall) {
                val value = awardValue(result, sort, user)
                spans(this, value, RIGHT, cy - 28f * 0.6f, 28f, align = Align.END).size.width
            } else {
                text(this, shortLabel(sort), RIGHT, top + 70f, 26f, Secondary, align = Align.END, maxWidth = RIGHT - AWARD_NICK_X)
                centered(this, result.value(user, sort, perDay), RIGHT, cy, 28f, Label, bold = true, align = Align.END).size.width
            }
            // 공동 1위면 한 명만 두지 않는다: 둘이면 "A·B", 셋 이상이면 "A 외 N명".
            val winners = result.awardWinners(sort, perDay).ifEmpty { listOf(user) }
            val room = RIGHT - valueWidth - 20f - AWARD_NICK_X
            when (winners.size) {
                1 -> drawName(this, user, icons[user.iconUrl], AWARD_NICK_X, cy, room, 32f)
                2 -> {
                    val end = drawName(this, winners[0], icons[winners[0].iconUrl], AWARD_NICK_X, cy, room / 2 - 16f, 32f)
                    centered(this, "·", end + 10f, cy, 30f, Secondary, bold = true, align = Align.CENTER)
                    drawName(this, winners[1], icons[winners[1].iconUrl], end + 22f, cy, AWARD_NICK_X + room - end - 22f, 32f)
                }
                else -> {
                    val others = result.awardOthers(sort, winners)
                    val othersWidth = measure(others, 28f, false).size.width + 10f
                    val end = drawName(this, winners[0], icons[winners[0].iconUrl], AWARD_NICK_X, cy, room - othersWidth, 32f)
                    centered(this, others, end + 10f, cy, 28f, Secondary)
                }
            }
            top += heights[i]
        }
    }

    /** 인기글 한 묶음: 순위 · 제목(크게), 아래에 값 · 개념글 · 글쓴이. */
    fun popular(scope: DrawScope, head: String, posts: List<PopularPost>, y: Float) = with(scope) {
        if (posts.isEmpty()) return@with empty(this, "해당하는 글이 없어요", y)
        frame(this, y, popularHeight(posts.size))
        posts.forEachIndexed { i, post ->
            val top = y + i * POPULAR_ROW
            if (i > 0) separator(this, top, TABLE_X)
            rank(this, i, 76f, top + 38f, 22f, 28f, 60f)
            text(this, post.title.ifBlank { "(제목 없음)" }, TABLE_X, top + 18f, 32f, Label, bold = true, maxWidth = RIGHT - TABLE_X)
            val meta = listOfNotNull(
                Span(popularValue(post), Body, true),
                if (post.concept) Span("  ·  개념글", Accent) else null,
                Span("  ·  ${post.writer}", Secondary)
            )
            spans(this, meta, TABLE_X, top + 62f, 28f, RIGHT - TABLE_X)
        }
    }

    fun cloud(scope: DrawScope, cloud: List<CloudWord>, y: Float) {
        frame(scope, y, CLOUD_HEIGHT)
        cloud.forEach { word -> text(scope, word.text, word.x, y + word.y, word.size, word.color, bold = true, maxWidth = RIGHT - word.x) }
    }

    /** 키워드 1~10위를 두 줄 목록으로. */
    fun keywordList(scope: DrawScope, words: List<Pair<String, Int>>, y: Float) = with(scope) {
        val top10 = words.take(10)
        val half = (top10.size + 1) / 2
        val height = keywordListHeight(words.size)
        frame(this, y, height)
        drawLine(Separator, Offset(WIDTH / 2, y + 20f), Offset(WIDTH / 2, y + height - 20f), 1.5f)
        top10.forEachIndexed { i, (word, count) ->
            val x = if (i < half) LEFT else WIDTH / 2 + 28f
            val right = if (i < half) WIDTH / 2 - 28f else RIGHT
            val top = y + (i % half) * KEYWORD_ROW
            val cy = top + KEYWORD_ROW / 2
            if (i % half > 0) separator(this, top, x, right)
            centered(this, "${i + 1}", x + 14f, cy, 30f, if (i < 3) Medal[i] else Secondary, bold = true, align = Align.CENTER)
            val countText = centered(this, "글 ${"%,d".format(count)}개", right, cy, 28f, Secondary, align = Align.END)
            // 긴 말은 개수 앞에서 말줄임한다.
            centered(this, word, x + 44f, cy, 30f, Label, bold = true, maxWidth = right - countText.size.width - 16f - (x + 44f))
        }
    }

    /** 카드 아래 회색 한 줄: [cardDetailSorts] 값과 그 부문 순위. 넘치면 글자를 줄여 맞춘다(숫자를 자르지 않게). */
    fun cardLines(result: GalleryRankingResult, sort: RankingSort, user: RankedUser): CardLines {
        val segments = result.cardDetailSorts(sort).map { s ->
            val value = result.value(user, s, perDay)
            val rank = when (s) { RankingSort.POST -> user.postRank; RankingSort.COMMENT -> user.commentRank; else -> 0 }
            listOfNotNull(Span(shortLabel(s) + " ", Secondary), Span(value, if (value == "−") Tertiary else Body, true),
                if (rank > 0 && value != "−") Span(" ${rank}위", Accent, true) else null)
        }
        val line = segments.takeIf { it.isNotEmpty() }?.reduce { line, segment -> line + Span("  ·  ", Tertiary) + segment }
        // 말버릇·디시콘 비율은 댓글로 센다.
        return CardLines(line, if (result.dates.isSingleDay && !result.commentsSkipped) habits(user) else "")
    }

    /** 카드형 한 줄: 순위 · 닉 · 오른쪽 주인공 값(파랑, 1위는 더 크게 + 옅은 금색 바탕), 아래에 회색 줄들과 타임라인. */
    fun card(scope: DrawScope, result: GalleryRankingResult, sort: RankingSort, user: RankedUser, icon: ImageBitmap?,
             index: Int, place: Int, first: Boolean, lines: CardLines, y: Float, timeline: Boolean) = with(scope) {
        if (place == 1) firstTint(this, y, cardHeight(lines, timeline))
        if (!first) separator(this, y, CARD_X)
        val cy = y + 50f
        rank(this, place - 1, 80f, cy, 26f, 30f, 64f)
        val heroSize = if (place == 1) 36f * FIRST_SCALE else 36f
        val hero = centered(this, result.value(user, sort, perDay), RIGHT, cy, heroSize, Accent, bold = true, align = Align.END,
            maxWidth = 300f, shrink = true)
        drawName(this, user, icon, CARD_X, cy, RIGHT - hero.size.width - 20f - CARD_X, 34f)
        var lineY = y + 82f
        lines.stats?.let { line ->
            spans(this, line, CARD_X, lineY, CARD_LINE, RIGHT - CARD_X, shrink = true)
            lineY += CARD_LINE_GAP
        }
        if (lines.habit.isNotEmpty()) {
            text(this, lines.habit, CARD_X, lineY, CARD_LINE, Accent, maxWidth = RIGHT - CARD_X)
            lineY += CARD_LINE_GAP
        }
        if (timeline) drawTimeline(this, user, CARD_X, lineY + 10f, RIGHT - CARD_X, 14f)
    }

    /** 카드형 판 맨 위 시각 눈금(타임라인과 같은 x). */
    fun axisHead(scope: DrawScope, x: Float, y: Float) {
        axis(scope, x, y + 10f, RIGHT - x)
        separator(scope, y + AXIS_HEAD, LEFT)
    }

    /** 시각 눈금. 좁으면 0·12·24시만. */
    private fun axis(scope: DrawScope, x: Float, y: Float, width: Float) =
        (if (width >= 400f) listOf(0, 6, 12, 18, 24) else listOf(0, 12, 24)).forEach { hour ->
            val align = when (hour) { 0 -> Align.START; 24 -> Align.END; else -> Align.CENTER }
            text(scope, "${hour}시", x + hour / 24f * width, y, 28f, Tertiary, align = align)
        }

    private fun drawTimeline(scope: DrawScope, user: RankedUser, x: Float, y: Float, width: Float, barHeight: Float) = with(scope) {
        drawRoundRect(Fill, Offset(x, y), Size(width, barHeight), CornerRadius(barHeight / 2))
        listOf(6, 12, 18).forEach { hour ->
            val hx = x + hour / 24f * width
            drawLine(Color(0xFF48484A), Offset(hx, y), Offset(hx, y + barHeight), 1.5f)
        }
        user.dayBlocks.forEach { block ->
            val bx = x + block.first / 1440f * width
            val bw = ((block.last - block.first + 1) / 1440f * width).coerceAtLeast(4f)
            drawRoundRect(Accent, Offset(bx, y), Size(bw, barHeight), CornerRadius(minOf(bw, barHeight) / 2))
        }
    }

    /** 도형으로 그린 트로피(잔·손잡이·기둥·받침). [size]는 대략의 높이. 글꼴·이모지에 기대지 않아 늘 같은 그림이다. */
    fun trophy(scope: DrawScope, cx: Float, cy: Float, size: Float, color: Color) = with(scope) {
        val u = size / 32f
        drawPath(Path().apply {
            addRoundRect(RoundRect(cx - 10 * u, cy - 15 * u, cx + 10 * u, cy + 3 * u,
                topLeftCornerRadius = CornerRadius(2 * u), topRightCornerRadius = CornerRadius(2 * u),
                bottomRightCornerRadius = CornerRadius(10 * u), bottomLeftCornerRadius = CornerRadius(10 * u)))
        }, color)
        val handle = Stroke(width = 3 * u)
        drawArc(color, 90f, 180f, false, Offset(cx - 16 * u, cy - 13 * u), Size(11 * u, 11 * u), style = handle)
        drawArc(color, -90f, 180f, false, Offset(cx + 5 * u, cy - 13 * u), Size(11 * u, 11 * u), style = handle)
        drawRect(color, Offset(cx - 2 * u, cy + 2 * u), Size(4 * u, 7 * u))
        drawRoundRect(color, Offset(cx - 9 * u, cy + 9 * u), Size(18 * u, 5 * u), CornerRadius(1.5f * u))
    }
}
