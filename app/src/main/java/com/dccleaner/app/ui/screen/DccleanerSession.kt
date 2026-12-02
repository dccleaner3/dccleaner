package com.dccleaner.app.ui.screen

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.AndroidViewModel
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.CleanerLogSink
import com.dccleaner.app.network.GalleryKinds
import com.dccleaner.app.ui.screen.CommentDccons
import com.dccleaner.app.storage.DeleteTaskStore
import com.dccleaner.app.util.LogManager
import kotlinx.coroutines.Dispatchers
import java.io.File

/** Credentials and the authenticated client survive configuration changes only in memory. */
class DccleanerSession(application: Application) : AndroidViewModel(application) {
    // Preserve the order of blocking credential reads, saves and removals off Main.
    val storageDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val logManager = LogManager(application)
    val cleaner = Cleaner(CleanerLogSink { tag, message -> logManager.addLog(tag, message) }).also {
        GalleryKinds.storeFile = File(application.filesDir, "gallery_kinds.tsv")
        com.dccleaner.app.runtime.KeptPosts.storeFile = File(application.filesDir, "kept_posts.tsv")
        CommentDccons.cleaner = it
    }
    val deleteTaskStore = DeleteTaskStore(application)
    val id = mutableStateOf("")
    val password = mutableStateOf("")
    val loginInfo = mutableStateOf<UserInfo?>(null)
    val postingGalleries = mutableStateOf<Map<String, String>>(emptyMap())
    val commentGalleries = mutableStateOf<Map<String, String>>(emptyMap())
    val guestbookUsers = mutableStateOf("")
    val guestbookMessage = mutableStateOf("")
    val selectedGalleries = mutableStateOf<List<String>>(emptyList())
    /** 설정 중이 아닌 다른 종류(글/댓글)의 선택 갤러리. null이면 아직 안 건드려서 그 종류 전체. */
    val otherSelectedGalleries = mutableStateOf<List<String>?>(null)
    /** 종류별로 갤러리 목록이 비기 직전의 선택. 목록이 돌아오면 되살린다(DeleteTaskStartValidator.refreshSelection). */
    val selectionBeforeEmpty = mutableStateOf<Map<String, List<String>>>(emptyMap())
}
