package com.dccleaner.userscript

import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.await
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLDivElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLTextAreaElement
import org.w3c.fetch.INCLUDE
import org.w3c.fetch.RequestCredentials
import org.w3c.fetch.RequestInit
import kotlin.js.Date
import kotlin.js.Promise
import kotlin.js.json

// 0단계 시험: 아이폰 사파리에서 읽기만 해서 (1) 갤로그 달력을 읽는지 (2) 다른 디시 주소로 요청이 되는지 (3) 화면을 끄면 멈추는지 본다.
// 아무것도 지우지 않는다. 쿠키 값은 화면에 쓰지 않고 있는지만 쓴다.

private const val LOG_KEY = "dcc-probe-log"
private const val ALIVE_KEY = "dcc-probe-alive"
private const val YEAR = 2026

private val scope = MainScope()
private lateinit var out: HTMLDivElement
private val lines = mutableListOf<String>()

private fun now() = Date().toLocaleTimeString("ko-KR")

private fun line(text: String) {
    lines += "[${now()}] $text"
    out.textContent = lines.joinToString("\n")
    out.scrollTop = out.scrollHeight.toDouble()
    localStorage.setItem(LOG_KEY, lines.joinToString("\n"))
}

private fun button(label: String, onClick: () -> Unit) = (document.createElement("button") as HTMLButtonElement).apply {
    textContent = label
    style.cssText = "margin:0 6px 8px 0;padding:8px 12px;border:0;border-radius:8px;background:#1F5BE0;color:#fff;font:600 14px -apple-system,sans-serif"
    onclick = { onClick(); null }
}

fun main() {
    if (document.getElementById("dcc-probe") != null) return
    val box = (document.createElement("div") as HTMLDivElement).apply {
        id = "dcc-probe"
        style.cssText = "position:fixed;left:8px;right:8px;bottom:8px;z-index:2147483647;background:#fff;color:#111;" +
            "border:1px solid #ccc;border-radius:12px;padding:12px;font:13px/1.45 -apple-system,sans-serif;box-shadow:0 4px 16px rgba(0,0,0,.25)"
    }
    val title = (document.createElement("div") as HTMLElement).apply {
        textContent = "디시클리너 아이폰 시험 (읽기만 해요)"
        style.cssText = "font-weight:700;margin-bottom:8px"
    }
    out = (document.createElement("div") as HTMLDivElement).apply {
        style.cssText = "white-space:pre-wrap;max-height:40vh;overflow:auto;background:#f4f5f7;border-radius:8px;padding:8px;margin-top:4px"
    }
    box.append(title)
    box.append(button("시험 시작") { scope.launch { runProbe() } })
    box.append(button("결과 복사") { copyLog() })
    box.append(button("닫기") { box.remove() })
    box.append(out)
    document.body?.append(box)

    val previous = localStorage.getItem(LOG_KEY)
    val alive = localStorage.getItem(ALIVE_KEY)?.toDoubleOrNull()
    if (previous != null) {
        lines += previous.split("\n")
        lines += "──── 페이지 다시 열림 ────"
    }
    if (alive != null) line("이전 시험이 도는 중에 페이지가 새로 열렸어요(마지막 신호 ${((Date.now() - alive) / 1000).toInt()}초 전)")
    line("스크립트 실행됨 · ${window.location.host}${maskedPath()}")
    watchVisibility()
}

/** 주소 경로의 칸마다 앞 두 글자만 남긴다(갤로그 아이디는 로그인 아이디라, 앱 로그 maskIdForLog처럼). */
private fun maskedPath(): String = window.location.pathname.split('/').joinToString("/") { if (it.length > 2) it.take(2) + "***" else it }

private fun copyLog() {
    val text = lines.joinToString("\n")
    val area = (document.createElement("textarea") as HTMLTextAreaElement).apply { value = text }
    document.body?.append(area)
    area.select()
    val ok = runCatching { document.asDynamic().execCommand("copy") as Boolean }.getOrDefault(false)
    area.remove()
    line(if (ok) "결과를 복사했어요. 대화창에 붙여 넣어 주세요" else "복사가 안 됐어요. 위 글을 길게 눌러 복사해 주세요")
}

/** 화면을 끄거나 다른 앱으로 갔다 오면, 그동안 1초 타이머가 몇 번 돌았는지 적는다(안 돌면 사파리가 스크립트를 멈춘 것). */
private fun watchVisibility() {
    var ticks = 0
    window.setInterval({
        ticks++
        localStorage.setItem(ALIVE_KEY, Date.now().toString())
    }, 1000)
    var hiddenAt = 0.0
    var ticksAtHide = 0
    document.addEventListener("visibilitychange", {
        if (document.asDynamic().visibilityState == "hidden") {
            hiddenAt = Date.now()
            ticksAtHide = ticks
        } else if (hiddenAt > 0) {
            val seconds = ((Date.now() - hiddenAt) / 1000).toInt()
            line("화면 밖 ${seconds}초 동안 타이머 ${ticks - ticksAtHide}번 돎(멈추지 않았다면 약 ${seconds}번)")
            hiddenAt = 0.0
        }
    })
    window.addEventListener("pagehide", { localStorage.removeItem(ALIVE_KEY) })
}

private suspend fun runProbe() {
    line("── 시험 시작 ──")
    val ua = window.navigator.userAgent
    line("기기: " + when {
        "iPhone" in ua -> "아이폰"
        "iPad" in ua -> "아이패드"
        "Macintosh" in ua -> "맥(또는 아이패드 데스크톱 모드)"
        else -> "기타"
    } + " · 사파리 판 " + (Regex("""Version/([\d.]+)""").find(ua)?.groupValues?.get(1) ?: "모름"))
    val hasGm = js("typeof GM !== 'undefined' && !!GM.xmlHttpRequest") as Boolean
    val ciCookie = document.cookie.split("; ").any { it.startsWith("ci_c=") }
    val ciInput = document.querySelector("input[name=ci_t]") as? HTMLInputElement
    line("GM.xmlHttpRequest 있음: $hasGm · ci_c 쿠키 읽힘: $ciCookie · 페이지 안 ci_t 칸: ${ciInput != null}")

    val host = window.location.host
    val uid = window.location.pathname.trim('/').split('/').let { parts ->
        if (host == "m.dcinside.com") parts.getOrNull(1).takeIf { parts.firstOrNull() == "gallog" } else parts.firstOrNull()
    }?.takeIf { it.isNotBlank() }
    if (host == "m.dcinside.com") line("모바일 페이지로 열렸어요(${maskedPath()})")
    if (uid == null) {
        line("갤로그 아이디를 주소에서 못 찾았어요. gallog.dcinside.com/아이디 페이지에서 다시 눌러 주세요")
    } else {
        // 갤로그 주소의 아이디는 로그인 아이디라 앱 로그(maskIdForLog)처럼 앞 두 글자만 남긴다.
        line("갤로그 아이디: ${uid.take(2)}***")
        val token = document.cookie.split("; ").firstOrNull { it.startsWith("ci_c=") }?.removePrefix("ci_c=") ?: ciInput?.value
        if (token == null) line("달력에 보낼 값(ci_c)이 없어서 같은 주소 달력 시험은 건너뛰어요")
        else readCalendar(uid, token, sameOrigin = host == "gallog.dcinside.com", hasGm = hasGm)
    }

    if (hasGm) {
        val reply = gmGet("https://gall.dcinside.com/board/lists/?id=programming")
        line("다른 디시 주소(gall) 요청: $reply")
    } else line("GM.xmlHttpRequest가 없어서 다른 디시 주소 요청은 못 해요")
    line("── 시험 끝 ── 이제 화면을 30초 끄거나 다른 앱에 갔다 와 주세요")
}

private suspend fun readCalendar(uid: String, token: String, sameOrigin: Boolean, hasGm: Boolean) {
    var days = 0
    var ok = 0
    for (month in 1..12) {
        val url = "https://gallog.dcinside.com/$uid/ajax/calendar_ajax/get_history?ci_t=${js("encodeURIComponent")(token)}&y=$YEAR&m=$month&o=0"
        val (status, body) = if (sameOrigin) {
            runCatching {
                val r = window.fetch(url, RequestInit(credentials = RequestCredentials.INCLUDE, headers = json("X-Requested-With" to "XMLHttpRequest"))).await()
                r.status.toInt() to r.text().await()
            }.getOrElse { 0 to "오류 ${it.message}" }
        } else if (hasGm) gmRaw(url) else 0 to "요청 수단 없음"
        val found = Regex("""set_day_popup\(\s*\d{1,2}\s*,""").findAll(body).count()
        if (status == 200) ok++
        days += found
        line("달력 ${month}월: HTTP $status · 활동한 날 ${found}일")
        delay(1500)
    }
    line("달력 결과: 12달 중 ${ok}달 받음 · 활동한 날 합계 ${days}일")
}

private suspend fun gmRaw(url: String): Pair<Int, String> = Promise<Pair<Int, String>> { resolve, _ ->
    val gm = js("GM")
    gm.xmlHttpRequest(json(
        "method" to "GET",
        "url" to url,
        "headers" to json("X-Requested-With" to "XMLHttpRequest"),
        "onload" to { r: dynamic -> resolve((r.status as Number).toInt() to ((r.responseText as? String) ?: "")) },
        "onerror" to { _: dynamic -> resolve(0 to "") },
        "ontimeout" to { _: dynamic -> resolve(0 to "") },
        "timeout" to 20000,
    ))
}.await()

private suspend fun gmGet(url: String): String {
    val (status, body) = gmRaw(url)
    return if (status == 0) "실패" else "HTTP $status · ${body.length}자" + if ("gall_list" in body || "ub-content" in body) " · 글 목록 보임" else ""
}
