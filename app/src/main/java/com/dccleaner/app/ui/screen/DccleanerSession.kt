package com.dccleaner.app.ui.screen

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.AndroidViewModel
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.CleanerLogSink
import com.dccleaner.app.network.GalleryKinds
import com.dccleaner.app.service.DcCleanerService
import com.dccleaner.app.service.sessionToAdopt
import com.dccleaner.app.ui.screen.CommentDccons
import com.dccleaner.app.storage.deleteOldTaskRecords
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import com.dccleaner.app.util.LogManager
import kotlinx.coroutines.Dispatchers
import java.io.File

/** Credentials and the authenticated client survive configuration changes only in memory. */
class DccleanerSession(application: Application) : AndroidViewModel(application) {
    // Preserve the order of blocking credential reads, saves and removals off Main.
    val storageDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val logManager = LogManager(application)
    // 앱을 밀었다 다시 열었는데 댓글 자동 정리가 로그인된 세션으로 돌고 있으면 그 세션(같은 객체)을 이어받아 로그인 창을 건너뛴다.
    // 내 정보는 화면이 열리며 다시 읽는다(DcinsideScreen의 첫 requestUserDataRefresh).
    private val adopted = sessionToAdopt(DcCleanerService.commentCleanerSession, Cleaner::getUserId)
    val cleaner = (adopted ?: Cleaner(CleanerLogSink { tag, message -> logManager.addLog(tag, message) })).also {
        GalleryKinds.storeFile = File(application.filesDir, "gallery_kinds.tsv")
        // 갤창랭킹·반고닉 결과와 방명록 초안(백업 제외 폴더, PRIVACY.md).
        com.dccleaner.app.runtime.ResultFiles.dir = File(application.noBackupFilesDir, "results")
        com.dccleaner.app.runtime.deleteOldRecapResults()
        com.dccleaner.app.runtime.KeptPosts.storeFile = File(application.filesDir, "kept_posts.tsv")
        // 갤로그 막힘(남은 시각·예전 속도로 돌아감)을 앱을 다시 켜도 지킨다.
        com.dccleaner.app.runtime.GallogWork.storeFile = File(application.filesDir, "gallog_block.txt")
        CommentDccons.cleaner = it
    }
    init {
        // 예전 판이 남긴 이어하기 기록을 지운다(지금 판은 쓰지 않는다).
        viewModelScope.launch(storageDispatcher) { deleteOldTaskRecords(application) }
    }
    val id = mutableStateOf(adopted?.getUserId().orEmpty())
    val password = mutableStateOf("")
    val loginInfo = mutableStateOf(adopted?.let { UserInfo(nickname = "", article_num = "", comment_num = "", userId = it.getUserId()) })
    val postingGalleries = mutableStateOf<Map<String, String>>(emptyMap())
    val commentGalleries = mutableStateOf<Map<String, String>>(emptyMap())
    val guestbookUsers = mutableStateOf("")
    val guestbookMessage = mutableStateOf("")
    val guestbookSecret = mutableStateOf(false)
    val selectedGalleries = mutableStateOf<List<String>>(emptyList())
    /** 설정 중이 아닌 다른 종류(글/댓글)의 선택 갤러리. null이면 아직 안 건드려서 그 종류 전체. */
    val otherSelectedGalleries = mutableStateOf<List<String>?>(null)
    /** 종류별로 갤러리 목록이 비기 직전의 선택. 목록이 돌아오면 되살린다(DeleteTaskStartValidator.refreshSelection). */
    val selectionBeforeEmpty = mutableStateOf<Map<String, List<String>>>(emptyMap())
}
