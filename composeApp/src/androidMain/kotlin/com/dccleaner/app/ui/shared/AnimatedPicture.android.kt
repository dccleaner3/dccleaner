package com.dccleaner.app.ui.shared

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

internal actual fun decodeAnimatedPicture(bytes: ByteArray): AnimatedPicture? = runCatching {
    val first = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    // 시간이 0·1(1/100초)인 장면은 Movie가 시각으로 고를 수 없어 건너뛴다: 사본에서 브라우저처럼 100ms([gifFrameDelay])로 고쳐 쓴다.
    val patched = bytes.copyOf()
    fun u(i: Int) = patched[i].toInt() and 0xFF
    val delays = gifFrameDelays(patched) { at -> if ((u(at) or (u(at + 1) shl 8)) <= 1) { patched[at] = 10; patched[at + 1] = 0 } }
        ?.takeIf { it.size > 1 } ?: return StillPicture(first.asImageBitmap())
    // 장면 목록을 주는 API가 없어(AnimatedImageDrawable은 스스로만 돈다) Movie를 장면 시작 시각에 맞춰 그린다.
    @Suppress("DEPRECATION")
    val movie = Movie.decodeByteArray(patched, 0, patched.size)?.takeIf { it.width() > 0 && it.height() > 0 }
        ?: return StillPicture(first.asImageBitmap())
    // 장면 시간 칸이 없는 장면(시간 0)은 Movie가 따로 보여 주지 않아 뺀다.
    MoviePicture(movie, delays).takeIf { it.delaysMs.size > 1 } ?: StillPicture(first.asImageBitmap())
}.getOrNull()

/** 장면을 한 장 크기 그림에 그려 쓴다(같은 그림 객체, 내용만 바뀐다). */
@Suppress("DEPRECATION")
private class MoviePicture(private val movie: Movie, raw: List<Int>) : AnimatedPicture(raw.filter { it > 0 }) {
    // Movie는 시각이 장면 끝과 같으면 그 장면을 고른다(경계에선 앞 장면이 나온다): 장면 가운데 시각으로 뽑는다.
    private val middles = raw.runningFold(0) { at, d -> at + d }.zip(raw).filter { it.second > 0 }.map { (start, d) -> start + d / 2 }
    private val bitmap = Bitmap.createBitmap(movie.width(), movie.height(), Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val image = bitmap.asImageBitmap()
    private var shown = -1

    override fun frame(index: Int): ImageBitmap {
        if (index != shown) {
            bitmap.eraseColor(Color.TRANSPARENT)
            movie.setTime(middles[index])
            movie.draw(canvas, 0f, 0f)
            shown = index
        }
        return image
    }
}
