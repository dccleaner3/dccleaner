package com.dccleaner.app.ui.dm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.dccleaner.app.dm.shrinkPhoto
import com.dccleaner.app.ui.ranking.rememberRankingPlatform
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberDmPhotoTools(onPicked: (ByteArray?) -> Unit): DmPhotoTools {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onPicked)
    val files = rememberRankingPlatform()
    // 시스템 사진 고르기 창: 권한 없이 고른 사진 하나만 읽는다.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { done(withContext(Dispatchers.Default) { runCatching { readPhoto(context, uri) }.getOrNull() }) }
    }
    return remember(files, launcher) { object : DmPhotoTools {
        override val pick = { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        override suspend fun save(name: String, jpeg: ByteArray) = files.saveImage(name) { it.write(jpeg) }
    } }
}

/** 긴 캡처를 필요보다 줄이지 않게 긴 변이 아니라 넓이로 본다. 푼 크기 64MB까지. */
private const val READ_AREA = 16_777_216L

private fun readPhoto(context: Context, uri: Uri): ByteArray? {
    val photo = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height))
    } else readOld(context, uri)) ?: return null
    return shrinkPhoto(photo.width, photo.height) { width, height, quality ->
        // 투명한 곳은 흰 바탕으로 보낸다(JPEG에는 투명이 없다).
        val small = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(small).apply { drawColor(Color.WHITE); drawBitmap(photo, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG)) }
        ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
    }
}

private fun sampleSize(width: Int, height: Int): Int { var size = 1; while ((width / size).toLong() * (height / size) > READ_AREA) size *= 2; return size }

/** Android 8: 사진에 적힌 방향대로 직접 돌린다. */
private fun readOld(context: Context, uri: Uri): Bitmap? {
    fun <T> open(read: (java.io.InputStream) -> T) = context.contentResolver.openInputStream(uri)!!.use(read)
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open { BitmapFactory.decodeStream(it, null, size) }
    val photo = open { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sampleSize(size.outWidth, size.outHeight) }) } ?: return null
    val turn = Matrix()
    when (open { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> turn.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> turn.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> turn.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { turn.setRotate(90f); turn.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> turn.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { turn.setRotate(270f); turn.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> turn.setRotate(270f)
        else -> return photo
    }
    return Bitmap.createBitmap(photo, 0, 0, photo.width, photo.height, turn, true)
}
