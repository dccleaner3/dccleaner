package com.dccleaner.app.desktop

import com.dccleaner.app.model.DeleteTaskStartValidator
import com.dccleaner.app.runtime.sameSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** 새로고침 답이 오기 전에 로그아웃하고 다른(또는 같은) 계정으로 로그인하면, 늦은 답은 화면 목록과 저장한 갤러리 선택에 닿지 않는다. */
class LateRefreshAfterLogoutTest {
    @Test fun lateListOfTheOldAccountDoesNotTouchTheNewSavedSelection() = runBlocking {
        val root = Files.createTempDirectory("dccleaner-late-refresh").toFile()
        try {
            val store = DesktopGallerySelectionStore(File(root, "gallery_selection.properties"))
            store.save("b", "posting", listOf("b1"))
            var session = 0
            var account = "a"
            val reply = CompletableDeferred<Map<String, String>>()
            // DesktopApp의 새로고침처럼: 받은 목록에 맞춘 선택을 지금 로그인한 계정 이름으로 저장한다.
            val refresh = launch {
                val list = sameSession(0, { session }) { reply.await() }
                store.save(account, "posting", DeleteTaskStartValidator.selectionToSave(list.keys.toList(), list))
            }
            yield()
            session++ // 로그아웃
            account = "b"
            reply.complete(mapOf("a1" to "가", "a2" to "나"))
            refresh.join()
            assertEquals(listOf("b1"), store.get("b", "posting"))
        } finally { root.deleteRecursively() }
    }

    @Test fun replyInTheSameSessionIsUsed() = runBlocking {
        assertEquals("답", sameSession(3, { 3 }) { yield(); "답" })
    }
}
