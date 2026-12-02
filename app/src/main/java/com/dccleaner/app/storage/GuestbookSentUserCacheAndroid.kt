package com.dccleaner.app.storage

import android.content.Context
import java.io.File

/** Android는 백업에서 빠지는 폴더에 둔다(예전 판과 같은 자리라 기록이 그대로 이어진다). */
fun GuestbookSentUserCache(context: Context) = GuestbookSentUserCache(
    File(context.applicationContext.noBackupFilesDir, GuestbookSentUserCache.DIRECTORY_NAME)
)
