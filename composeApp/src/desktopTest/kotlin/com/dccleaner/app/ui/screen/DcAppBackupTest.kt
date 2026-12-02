package com.dccleaner.app.ui.screen

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class BackupStore : KeyValueStore {
    val values = mutableMapOf<String, Any>()
    override fun getString(key: String, default: String) = values[key] as? String ?: default
    override fun putString(key: String, value: String) { values[key] = value }
    override fun getInt(key: String, default: Int) = values[key] as? Int ?: default
    override fun putInt(key: String, value: Int) { values[key] = value }
    override fun getBoolean(key: String, default: Boolean) = values[key] as? Boolean ?: default
    override fun putBoolean(key: String, value: Boolean) { values[key] = value }
}

class DcAppBackupTest {
    private val con = "62b5df2be09d3ca567b1c5bc12d46b394aa3b1058c6e4d0ca41648b65fe9256e"

    // 2026-11-22 실제 디시 앱 백업과 같은 모양(값만 바꿈).
    private fun backupJson(globalEnabled: Boolean = true) = """{
      "appSettingList":[{"key":"settings","value":{}}],
      "userBlockList":[
        {"galleryId":"baseball_new13","isBlockEnable":true,"isHidden":false,"words":["가","나","야구광고"],"ids":["galluser1"],"nicks":[],"ips":[]},
        {"galleryId":"","isBlockEnable":$globalEnabled,"isHidden":false,
         "words":["광고","ㅋ","홍보 문의","IP:헷갈림","광고"],
         "ids":["abc1234","잘못된 아이디"],
         "nicks":["광고봇"],
         "ips":["118.235","not-ip"]}
      ],
      "userBlockDcConList":[
        {"groupIndex":111111,"groupName":"빈 그룹","groupImageUrl":"https://dcimg5.dcinside.com/dccon.php?no=aaaa","dcConList":[],"groupTotalCount":80},
        {"groupIndex":222222,"groupName":"차단 팩","groupImageUrl":"https://dcimg5.dcinside.com/dccon.php?no=bbbb",
         "dcConList":[{"blockDate":"2026-11-01","imageUrl":"https://dcimg5.dcinside.com/dccon.php?no=$con"},{"blockDate":"x","imageUrl":"https://example.com/x.png"}],
         "groupTotalCount":100}
      ],
      "version":1}"""

    private fun encoded(json: String) = Base64.getEncoder().encodeToString(json.toByteArray())

    @Test fun takesOnlyTheEnabledAllGalleryListAndConsActuallyBlocked() {
        val backup = parseDcAppBackup(encoded(backupJson()))!!
        assertEquals(listOf("광고", "ㅋ", "홍보 문의"), backup.words) // 한 글자도 그대로
        assertEquals(listOf("abc1234"), backup.ids)
        assertEquals(listOf("118.235"), backup.ips)
        assertEquals(listOf("광고봇"), backup.nicks)
        assertEquals(listOf(BlockedDccon(con, "차단 팩")), backup.dccons) // 콘이 빈 그룹은 차단이 아님
        assertEquals(4, backup.skipped) // "IP:" 단어, 잘못된 아이디, IP 아닌 줄, 디시콘 아닌 주소
    }

    @Test fun aDisabledListImportsNothing() {
        val backup = parseDcAppBackup(encoded(backupJson(globalEnabled = false)))!!
        assertTrue(backup.words.isEmpty() && backup.ids.isEmpty() && backup.ips.isEmpty() && backup.nicks.isEmpty())
        assertEquals(1, backup.dccons.size) // 디시콘 차단은 갤러리 칸과 따로라 그대로
    }

    @Test fun rejectsOtherFiles() {
        assertNull(parseDcAppBackup("그냥 글자"))
        assertNull(parseDcAppBackup(encoded("""{"other":1}""")))
        assertNull(parseDcAppBackup(""))
        // 줄바꿈이 섞여도, 감싸지 않은 JSON이어도 읽는다.
        assertEquals(listOf("광고", "ㅋ", "홍보 문의"), parseDcAppBackup(encoded(backupJson()).chunked(76).joinToString("\n"))!!.words)
        assertEquals(listOf("광고", "ㅋ", "홍보 문의"), parseDcAppBackup(backupJson())!!.words)
    }

    @Test fun importAddsToTheCurrentListsOnce() {
        val prefs = BackupStore()
        val state = CommentMonitorState(prefs)
        state.editKeywords("광고\n도배")
        val backup = parseDcAppBackup(encoded(backupJson()))!!

        assertEquals(6, state.importBackup(backup)) // ㅋ·홍보 문의·abc1234·118.235·광고봇·콘
        assertEquals("광고\n도배\nㅋ\n홍보 문의", state.keywords)
        val rules = loadSavedCommentMonitor(prefs).keywords
        assertTrue(listOf("광고", "도배", "ㅋ", "홍보 문의", "유저:abc1234", "IP:118.235", "닉:광고봇", "디시콘:$con").all { it in rules })

        // 다시 넣으면 더할 게 없다.
        assertEquals(0, state.importBackup(backup))
    }

    @Test fun dropsValuesThatWouldSplitIntoOtherRules() {
        val json = """{"userBlockList":[{"galleryId":"","isBlockEnable":true,
            "words":["광고\rㅋ","x\r정규식:.","😀","도배"],"ids":["abc1234\nzz"],"ips":["118.235\r1.1"],"nicks":["광고봇\nㅇㅇ","봇"]}],
          "userBlockDcConList":[{"groupName":"g","dcConList":[{"imageUrl":"https://dcimg5.dcinside.com/dccon.php?no=aa\tx\nbb"}]}]}"""
        val backup = parseDcAppBackup("\uFEFF" + encoded(json))!! // 앞의 BOM도 읽는다
        assertEquals(listOf("😀", "도배"), backup.words)
        assertEquals(listOf("봇"), backup.nicks)
        assertTrue(backup.dccons.isEmpty() && backup.ids.isEmpty() && backup.ips.isEmpty())
        assertEquals(6, backup.skipped)
    }

    @Test fun refusesHugeFiles() {
        assertEquals("", readBackupText(30L * 1024 * 1024) { error("열면 안 됨") })
        assertEquals("", readBackupText(-1) { java.io.ByteArrayInputStream(ByteArray(21 * 1024 * 1024)) })
        assertEquals("abc", readBackupText(3) { "abc".byteInputStream() })
    }
}
