package com.dccleaner.app.web

import com.dccleaner.app.ranking.GalleryRankingStore
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.userposts.UserPostSearchStore
import com.dccleaner.app.ui.card.isVersionNewer
import com.dccleaner.app.ui.cleaner.twoCaptchaKeyAfterCheck
import kotlinx.browser.localStorage
import kotlinx.browser.sessionStorage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// 가짜 Userscripts 저장소(GM.getValue·setValue·deleteValue만). 다른 사이트 요청은 없어 권한 모드로 보이지 않는다.
@JsFun("""() => { const m = new Map(); window.__dccTestGm = m; window.__dccGM = {
  getValue: (k, d) => Promise.resolve(m.has(k) ? m.get(k) : d),
  setValue: (k, v) => { m.set(k, v); return Promise.resolve() },
  deleteValue: k => { m.delete(k); return Promise.resolve() } } }""")
private external fun installFakeGm()
@JsFun("() => { delete window.__dccGM; delete window.__dccTestGm }") private external fun removeFakeGm()
// 읽기를 거절하는 Userscripts 저장소.
@JsFun("() => { window.__dccGM = { getValue: () => Promise.reject(new Error('x')), setValue: () => Promise.resolve(), deleteValue: () => Promise.resolve() } }")
private external fun installFailingGm()
@JsFun("(k) => window.__dccTestGm.has(k)") private external fun fakeGmHas(k: String): Boolean
@JsFun("(v) => { for (const s of [localStorage, sessionStorage]) for (let i = 0; i < s.length; i++) if (String(s.getItem(s.key(i))).includes(v)) return true; return false }")
private external fun siteStorageHolds(value: String): Boolean

class WebPrefsTest {
    @Test
    fun latestReleaseIsNewerOnlyWhenTheTagIsAhead() {
        assertEquals("2.13.1", latestReleaseVersion("""{"tag_name":"v2.13.1","assets":[]}"""))
        assertNull(latestReleaseVersion("""{"message":"API rate limit exceeded"}"""))
        assertNull(latestReleaseVersion("not json"))
        assertTrue(isVersionNewer("2.13.1", "2.13.0"))
        assertFalse(isVersionNewer("2.13.0", "2.13.0"))
        // 머리 버전을 모르면(@version 없음) 알리지 않는다.
        assertFalse(isVersionNewer("2.13.1", ""))
    }

    @Test
    fun twoCaptchaKeyLivesOnlyInUserscriptsStorage() = runTest {
        installFakeGm()
        try {
            assertEquals("", webLoadTwoCaptchaKey())
            webSaveTwoCaptchaKey("abcdef0123456789abcdef0123456789")
            assertEquals("abcdef0123456789abcdef0123456789", webLoadTwoCaptchaKey())
            assertFalse(siteStorageHolds("abcdef0123456789abcdef0123456789"))
            webSaveTwoCaptchaKey("")
            assertFalse(fakeGmHas("twocaptcha-key"))
            assertEquals("", webLoadTwoCaptchaKey())
        } finally {
            removeFakeGm()
        }
        // 권한 모드가 아니면 저장하지 않는다(이 사이트 저장소로 옮겨 가지 않는다).
        webSaveTwoCaptchaKey("abcdef0123456789abcdef0123456789")
        assertEquals("", webLoadTwoCaptchaKey())
        assertFalse(siteStorageHolds("abcdef0123456789abcdef0123456789"))
    }

    @Test
    fun twoCaptchaOffSurvivesClearedSiteDataSoTheSavedKeyStaysUnused() = runTest {
        installFakeGm()
        try {
            val key = "abcdef0123456789abcdef0123456789"
            webSaveTwoCaptchaKey(key)
            webSaveTwoCaptchaOff(true)
            // 사파리가 이 사이트 데이터만 지웠다.
            localStorage.clear(); sessionStorage.clear()
            val off = webTwoCaptchaOff()
            assertTrue(off)
            assertEquals(key, webLoadTwoCaptchaKey())
            // 저장된 키를 확인해도 삭제에는 빈 키가 들어간다.
            assertEquals("", twoCaptchaKeyAfterCheck(key, key, true, off))
            webSaveTwoCaptchaOff(false)
            assertFalse(webTwoCaptchaOff())
        } finally {
            removeFakeGm()
        }
    }

    @Test
    fun twoCaptchaOffFromTheOldSiteStorageMovesToUserscriptsStorageOnce() = runTest {
        installFakeGm()
        try {
            localStorage.setItem("dcc-pref:twocaptcha-off", "true")
            assertTrue(webTwoCaptchaOff())
            assertTrue(fakeGmHas("dcc-pref:twocaptcha-off"))
            assertNull(localStorage.getItem("dcc-pref:twocaptcha-off"))
            assertTrue(webTwoCaptchaOff())
        } finally {
            removeFakeGm()
        }
    }

    @Test
    fun unreadableUserscriptsStorageKeepsTheSavedTwoCaptchaKeyOff() = runTest {
        installFailingGm()
        try {
            // 읽기 실패는 "없음"이 아니라 던지고, 2Captcha는 꺼짐으로 본다(저장된 키를 저절로 쓰지 않게).
            assertTrue(runCatching { webSecureGet("dcc-pref:twocaptcha-off") }.isFailure)
            assertTrue(webTwoCaptchaOff())
        } finally {
            removeFakeGm()
        }
    }

    @Test
    fun aResultTooBigForTheSiteStorageDoesNotLeaveTheOldOneBehind() {
        val name = ResultFiles.forAccount("recap", "big")
        assertTrue(ResultFiles.write(name, "{}"))
        // 사이트 저장소 한도(약 5MB)를 넘는 결과: 못 적었으면 옛 결과도 지워 다시 열 때 되살아나지 않는다.
        assertFalse(ResultFiles.write(name, "x".repeat(12_000_000)))
        assertFalse(ResultFiles.exists(name))
        // 반고닉 글 찾기 중간 저장은 이어 찾을 지점이라 남긴다.
        assertTrue(ResultFiles.write(UserPostSearchStore.FILE, "{}"))
        assertFalse(ResultFiles.write(UserPostSearchStore.FILE, "x".repeat(12_000_000)))
        assertEquals("{}", ResultFiles.read(UserPostSearchStore.FILE))
        ResultFiles.delete(UserPostSearchStore.FILE)
    }

    @Test
    fun logoutRemovesRankingRecapAndUserPostResultsFromTheSiteStorage() {
        localStorage.setItem("dcc-pref:dark", "true")
        val names = listOf(GalleryRankingStore.FILE, UserPostSearchStore.FILE, ResultFiles.forAccount("recap", "someone"), ResultFiles.forAccount("recap", "-guest"))
        names.forEach { assertTrue(ResultFiles.write(it, "{}")) }
        clearAccountResults()
        names.forEach { assertFalse(ResultFiles.exists(it), it) }
        assertTrue((0 until localStorage.length).none { localStorage.key(it)!!.startsWith("dcc-result:") })
        // 화면 설정은 계정 것이 아니라 남긴다.
        assertEquals("true", localStorage.getItem("dcc-pref:dark"))
        localStorage.removeItem("dcc-pref:dark")
    }

    // 캡챠 버튼이 새 탭에 여는 곳: 댓글을 지우던 중이면 댓글 목록, 글·모름이면 글 목록.
    @Test fun captchaOpensTheListThatHasDeleteButtons() {
        assertEquals("https://gallog.dcinside.com/me1/comment#dcc-captcha", captchaGallogUrl("me1", "comment"))
        assertEquals("https://gallog.dcinside.com/me1/posting#dcc-captcha", captchaGallogUrl("me1", "posting"))
        assertEquals("https://gallog.dcinside.com/me1/posting#dcc-captcha", captchaGallogUrl("me1", ""))
    }
}
