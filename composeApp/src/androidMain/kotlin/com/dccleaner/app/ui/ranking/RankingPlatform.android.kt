package com.dccleaner.app.ui.ranking

import com.dccleaner.app.ui.dialog.keepWords
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.dccleaner.app.ranking.GalleryRankingService
import com.dccleaner.app.ranking.clearEdgeBackground
import com.dccleaner.app.ranking.rankingFontBytes
import com.dccleaner.app.ranking.writeFileSafely
import com.dccleaner.app.ui.screen.KeyValueStore
import com.dccleaner.app.ui.screen.androidRankingOptionsStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

@Composable
internal actual fun rememberRankingPlatform(): JvmRankingPlatform {
    val context = LocalContext.current.applicationContext
    return remember(context) { AndroidRankingPlatform(context) }
}

private class AndroidRankingPlatform(private val context: Context) : JvmRankingPlatform {
    override val keepsRunningInBackground = "다른 화면으로 가거나 앱을 내려도 계속 만들어요"
    override val recapKeepsRunning = "앱을 내려도 계속돼요"

    override fun onStarted() {
        ContextCompat.startForegroundService(context, Intent(context, GalleryRankingService::class.java))
    }

    override fun onRecapStarted() {
        ContextCompat.startForegroundService(context, Intent(context, com.dccleaner.app.recap.MyRecapService::class.java))
    }

    override fun onUserPostsStarted() {
        ContextCompat.startForegroundService(context, Intent(context, com.dccleaner.app.userposts.UserPostSearchService::class.java))
    }

    override fun onUserPostsShown() = com.dccleaner.app.userposts.UserPostSearchService.cancelResultNotification(context)

    override val options: KeyValueStore by lazy { androidRankingOptionsStorage(context) }

    // 안드로이드 Font는 파일에서만 읽어서 리소스를 캐시 폴더에 한 번 풀어 둔다.
    override val rankingFont: FontFamily by lazy {
        val file = File(context.cacheDir, "DCCleanerRanking-Medium.ttf")
        val bytes = rankingFontBytes()
        // 업데이트로 글꼴이 바뀌었거나 쓰다 죽어 반쪽만 남았으면 다시 쓴다. 임시 파일에 다 쓴 뒤 이름을 바꾼다.
        if (file.length() != bytes.size.toLong()) {
            File(context.cacheDir, "DCCleanerRanking-Medium.ttf.tmp").apply { writeBytes(bytes) }.renameTo(file)
        }
        FontFamily(Font(file, FontWeight.Medium))
    }

    override fun decodeIcon(bytes: ByteArray): ImageBitmap? {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        clearEdgeBackground(pixels, bitmap.width, bitmap.height)
        return Bitmap.createBitmap(pixels, bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    override fun decodeImage(bytes: ByteArray): ImageBitmap? =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

    override suspend fun saveImage(name: String, folder: String, write: (OutputStream) -> Unit): String = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            insertImage(name, write)
            "사진 앱의 '$ALBUM' 앨범에 저장했어요"
        } else {
            // Android 9 이하는 권한 없이 쓸 수 있는 앱 전용 사진 폴더에 둔다.
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), ALBUM).apply { mkdirs() }
            writeFileSafely(File(dir, name), write)
            "${dir.parentFile?.path?.plus(File.separator).orEmpty()}${dir.name.keepWords()}\u2060에 저장했어요" // 화면 문구 전용: 끝 폴더 이름은 낱말 가운데서 꺾이지 않고 "에"와 붙게
        }
    }

    override val canShare: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    // 사진 앱 항목(content://media)은 읽기 권한을 붙여 넘기면 받는 앱이 읽을 수 있다. Android 9 이하는 그런 공유 주소가 없어 저장만 한다.
    override suspend fun shareImage(name: String, write: (OutputStream) -> Unit): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val uri = withContext(Dispatchers.IO) { insertImage(name, write) }
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "사진 앱의 '$ALBUM' 앨범에도 저장했어요"
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun insertImage(name: String, write: (OutputStream) -> Unit): android.net.Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
            put(MediaStore.Images.Media.IS_PENDING, 1)
            put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        // 다 쓰기 전에는 갤러리에 안 보이게 두고, 실패하면 반쯤 쓴 사진을 지운다.
        try {
            requireNotNull(resolver.openOutputStream(uri)).buffered().use { write(it) }
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        return uri
    }

    private companion object {
        const val ALBUM = "디시클리너"
    }
}
