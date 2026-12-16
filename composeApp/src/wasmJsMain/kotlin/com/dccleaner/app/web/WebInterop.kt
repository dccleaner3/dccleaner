package com.dccleaner.app.web

import kotlinx.coroutines.await
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.get
import org.khronos.webgl.set
import org.w3c.dom.Document
import org.w3c.dom.parsing.DOMParser
import kotlin.js.Promise

// 아이폰 사파리(Wasm 판)에서 브라우저 기능 부르기(@JsFun). 바이트는 Int8Array와 한 칸씩 옮긴다.

/** 같은 사이트 요청(쿠키 자동). 연결이 안 되면 status 0, text에 까닭. [url]은 옮겨 간 뒤 주소. */
internal class WebReply(val status: Int, val text: String, val url: String)

/** 이미지를 크게 띄워 길게 눌러 저장하게 하는 화면(PC 브라우저는 내려받기 단추도). */
private const val SHOW_IMAGE_JS = """
  var url = URL.createObjectURL(new Blob([bytes], { type: 'image/png' }));
  var box = document.createElement('div');
  box.style.cssText = 'position:fixed;inset:0;z-index:2147483647;background:rgba(0,0,0,.96);display:flex;flex-direction:column;align-items:center;justify-content:center;gap:14px;padding:16px;box-sizing:border-box';
  var img = document.createElement('img');
  img.src = url; img.alt = name;
  img.style.cssText = 'max-width:100%;max-height:72vh;border-radius:12px;-webkit-touch-callout:default';
  var tip = document.createElement('div');
  tip.textContent = '이미지를 길게 눌러 사진에 저장해 주세요';
  tip.style.cssText = 'color:#fff;font:600 16px -apple-system,sans-serif';
  var row = document.createElement('div');
  row.style.cssText = 'display:flex;gap:8px';
  var down = document.createElement('a');
  down.href = url; down.download = name; down.textContent = '파일 앱에 받기';
  var close = document.createElement('button');
  close.textContent = '닫기';
  var btn = 'padding:12px 18px;border-radius:12px;border:0;background:#fff;color:#1F5BE0;font:600 15px -apple-system,sans-serif;text-decoration:none';
  down.style.cssText = btn; close.style.cssText = btn;
  close.onclick = function () { box.remove(); URL.revokeObjectURL(url); };
  row.append(down, close); box.append(img, tip, row);
  // 여러 장을 차례로 띄우면 앞 장이 위에 오게 새 장은 이미 뜬 장들 아래(앞)에 넣는다: 닫을 때마다 다음 장이 보인다.
  box.setAttribute('data-dcc-shown', '');
  var shown = document.querySelector('[data-dcc-shown]');
  if (shown) shown.before(box); else document.body.appendChild(box);
"""

// 응답이 30초 안에 다 오지 않으면 끊는다(앱 OkHttp 30초와 같음). 끊으면 status 0, 까닭 "AbortError".
private const val ABORT_30S_JS = """const ac = new AbortController(); const tm = setTimeout(() => ac.abort(), 30000);"""

@JsFun("""(url, xhr) => { """ + ABORT_30S_JS + """
  return fetch(url, { credentials: 'include', signal: ac.signal, headers: xhr ? { 'X-Requested-With': 'XMLHttpRequest' } : {} })
  .then(r => r.text().then(t => [r.status, t, r.url]))
  .catch(e => [0, String(e && e.name || e), ''])
  .finally(() => clearTimeout(tm)) }""")
private external fun jsGet(url: String, xhr: Boolean): Promise<JsAny>

@JsFun("(a, i) => a[i]")
private external fun jsAt(array: JsAny, index: Int): JsAny

internal suspend fun webGet(url: String, xhr: Boolean): WebReply {
    val r = jsGet(url, xhr).await<JsAny>()
    return WebReply((jsAt(r, 0) as JsNumber).toInt(), (jsAt(r, 1) as JsString).toString(), (jsAt(r, 2) as JsString).toString())
}

private fun Int8Array.toBytes() = ByteArray(length) { this[it] }
private fun ByteArray.toInt8Array(): Int8Array = Int8Array(size).also { a -> forEachIndexed { i, b -> a[i] = b } }

@JsFun("() => Date.now()") private external fun jsNow(): Double
@JsFun("() => performance.now()") private external fun jsMonotonic(): Double
// 문자열 모양은 ICU 판마다 다를 수 있어 연·월·일 조각으로 직접 붙인다.
@JsFun("""() => { const p = {}; for (const x of new Intl.DateTimeFormat('en-US', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(new Date())) p[x.type] = x.value; return p.year + '-' + p.month + '-' + p.day }""")
private external fun jsSeoulDate(): String
@JsFun("(s) => encodeURIComponent(s)") private external fun jsEncodeUri(text: String): String

internal fun webNow(): Double = jsNow()
internal fun webMonotonic(): Double = jsMonotonic()
/** 오늘 날짜(한국 시간) "YYYY-MM-DD". */
internal fun webSeoulDate(): String = jsSeoulDate()
internal fun webEncodeUri(text: String): String = jsEncodeUri(text)
internal fun parseHtml(html: String): Document = DOMParser().parseFromString(html, "text/html".toJsString().unsafeCast())

@JsFun("(bytes, name) => {" + SHOW_IMAGE_JS + "}")
private external fun jsShowImage(bytes: Int8Array, name: String)

internal fun webShowImage(png: ByteArray, name: String) = jsShowImage(png.toInt8Array(), name)

@JsFun("""(bytes, name) => {
  try {
    const file = new File([bytes], name, { type: 'image/png' });
    if (!navigator.canShare || !navigator.canShare({ files: [file] })) return Promise.resolve(false);
    return navigator.share({ files: [file] }).then(() => true, e => !!(e && e.name === 'AbortError'));
  } catch (e) { return Promise.resolve(false); }
}""")
private external fun jsShare(bytes: Int8Array, name: String): Promise<JsBoolean>

/** 공유 창을 열었으면(또는 사람이 닫았으면) true, 못 열면 false. */
internal suspend fun webShare(png: ByteArray, name: String): Boolean = jsShare(png.toInt8Array(), name).await<JsBoolean>().toBoolean()

@JsFun("() => !!(navigator.share && navigator.canShare)") private external fun jsCanShare(): Boolean
internal fun webCanShare(): Boolean = jsCanShare()

@JsFun("() => fetch('dcc-font.ttf').then(r => r.arrayBuffer())")
private external fun loadFontBuffer(): Promise<ArrayBuffer>

internal suspend fun webFontBytes(): ByteArray? = runCatching { Int8Array(loadFontBuffer().await<ArrayBuffer>()).toBytes() }.getOrNull()

@JsFun("() => { try { sessionStorage.removeItem('dcc-was-open') } catch (e) {} const h = document.getElementById('dcc-app'); if (h) h.style.display = 'none'; document.documentElement.style.overflow = ''; if (window.__dccViewport) window.__dccViewport.restore(); const b = document.getElementById('dcc-open'); if (b) b.style.display = '' }")
private external fun jsCloseApp()
internal fun webCloseApp() = jsCloseApp()

@JsFun("() => location.reload()") private external fun jsReload()
internal fun webReload() = jsReload()

/** 덮개를 닫아 둔 동안 갤로그 위 버튼 글자(일반 삭제·방명록이 도는 중). null이면 원래 "디시클리너". 로더가 버튼을 다시 그릴 때도 이 값을 쓴다. */
@JsFun("(label) => { window.__dccBusyLabel = label; if (window.__dccShowLabel) window.__dccShowLabel() }")
private external fun jsSetOpenLabel(label: String?)
internal fun webSetOpenLabel(label: String?) = jsSetOpenLabel(label)

// 앱 칸 바탕·사파리 위 상태 표시줄(theme-color)·color-scheme을 앱 테마로. 원래 값은 로더가 기억했다가 닫을 때 되돌린다.
@JsFun("(dark) => { if (window.__dccViewport && window.__dccViewport.theme) window.__dccViewport.theme(dark) }")
private external fun jsApplyTheme(dark: Boolean)
internal fun webApplyTheme(dark: Boolean) = jsApplyTheme(dark)

@JsFun("(url) => { location.href = url }")
private external fun jsGo(url: String)
internal fun webGo(url: String) = jsGo(url)

/** 첫 화면이 떴다고 로더에 알린다(못 뜨면 로더가 덮개를 걷고 실패를 보인다). 로더가 이미 실패를 보였으면 false(그 뒤엔 아무것도 하지 않는다). */
@JsFun("() => { if (window.__dccFailed) return false; window.__dccReady = true; if (window.__dccOnReady) window.__dccOnReady(); return true }")
private external fun jsMarkReady(): Boolean
internal fun webMarkReady(): Boolean = jsMarkReady()

/** 로그인 화면으로 가기 전 확인(만들기 중단 버튼과 같은 자리라 연달아 누르면 페이지를 떠나 버린다). */
@JsFun("(text) => window.confirm(text)")
private external fun jsConfirm(text: String): Boolean
internal fun webConfirm(text: String): Boolean = jsConfirm(text)

/**
 * 로그인하고 이 탭에서 [uid] 갤로그로 돌아오면 로더가 덮개를 연다: [tab]이 "recap"이면 리캡을 열고 바로 만들고, "cleaner"면 클리너를 연다
 * (sessionStorage는 탭·사이트마다 따로라 다른 탭엔 안 번진다).
 * [hop]이면 로그인 뒤 내 갤로그로 옮겨 가는 길이라 그 페이지에서는 다시 옮기지 않는다(끝없이 오가지 않게).
 */
@JsFun("(uid, hop, tab) => { if (hop) window.__dccMoved = true; try { sessionStorage.setItem('dcc-recap-return', JSON.stringify({ t: Date.now(), uid: uid, hop: hop, tab: tab })) } catch (e) {} }")
private external fun jsMarkLoginReturn(uid: String, hop: Boolean, tab: String)
internal fun webMarkLoginReturn(uid: String, hop: Boolean = false, tab: String = "recap") = jsMarkLoginReturn(uid, hop, tab)

/** 로더가 "로그인하고 돌아옴"으로 열었는지(한 번만 참). */
@JsFun("() => { const v = !!window.__dccAutoStart; window.__dccAutoStart = false; return v }")
private external fun jsTakeAutoStart(): Boolean
internal fun webTakeAutoStart(): Boolean = jsTakeAutoStart()
/** 로그인 뒤 내 갤로그로 옮겨 와서 열었는지. */
@JsFun("() => !!window.__dccAutoHop") private external fun jsAutoHop(): Boolean
internal fun webAutoHop(): Boolean = jsAutoHop()

// 화면 켜 두기: 읽는 동안 잡고, 다른 앱에 다녀오면(사파리가 놓는다) 다시 잡는다. 못 잡으면 window.__dccWakeOk = false.
@JsFun("""() => {
  const s = { lock: null, want: true, asking: false };
  const req = () => {
    // 요청이 끝나기 전에 다시 보이면(탭 오가기) 또 요청하지 않는다(잠금이 둘 생겨 하나가 안 풀린다).
    if (!s.want || s.asking || document.visibilityState !== 'visible') return;
    if (!navigator.wakeLock) { window.__dccWakeOk = false; return; }
    s.asking = true;
    navigator.wakeLock.request('screen').then(l => { s.asking = false; if (!s.want) { l.release().catch(() => {}); return; } s.lock = l; window.__dccWakeOk = true; }, () => { s.asking = false; window.__dccWakeOk = false; });
  };
  const onVis = () => { if (!s.lock || s.lock.released) req(); };
  document.addEventListener('visibilitychange', onVis);
  req();
  return () => { s.want = false; document.removeEventListener('visibilitychange', onVis); if (s.lock) s.lock.release().catch(() => {}); };
}""")
private external fun jsHoldAwake(): JsAny
@JsFun("(f) => f()") private external fun jsCall(f: JsAny)
internal fun webHoldAwake(): AutoCloseable { val release = jsHoldAwake(); return AutoCloseable { jsCall(release) } }
@JsFun("() => window.__dccWakeOk !== false && !!navigator.wakeLock") private external fun jsAwakeOk(): Boolean
/** 화면 켜 두기를 쓸 수 있고 실패한 적 없는지. */
internal fun webAwakeOk(): Boolean = jsAwakeOk()

// 탭 사이 갤로그 문: 잠금 안에서 지난 시작(저장값과 이 탭 값 중 늦은 쪽)을 읽고 내 시작 시각을 바로 적는다(식은 reserveStart와 같다).
// 잠금은 이 동기 함수가 끝나면 풀려 요청하는 동안 쥐지 않는다. navigator.locks가 없으면 null(이 탭 안에서만 지킨다).
@JsFun("""(key, gap, mem) => {
  if (!navigator.locks) return Promise.resolve(null);
  // 멈춘 탭이 잠금을 오래 쥐고 있으면 5초 뒤 포기하고 이 탭 안에서만 지킨다(null).
  const opt = typeof AbortSignal !== 'undefined' && AbortSignal.timeout ? { signal: AbortSignal.timeout(5000) } : {};
  return navigator.locks.request('dcc-gallog', opt, () => {
    const now = Date.now();
    const saved = Number(localStorage.getItem(key)) || 0;
    const last = Math.max(saved, mem || 0);
    const at = !last ? now : last - now > 60000 ? now + gap : Math.max(now, last + gap);
    try { localStorage.setItem(key, String(at)); } catch (e) {}
    return at;
  }).catch(() => null);
}""")
private external fun jsReserveStart(key: String, gap: Double, mem: Double): Promise<JsAny?>
internal suspend fun webReserveStart(key: String, gap: Long, mem: Double?): Double? =
    (jsReserveStart(key, gap.toDouble(), mem ?: 0.0).await<JsAny?>() as? JsNumber)?.toDouble()

@JsFun("() => { const d = new Date(); const p = n => String(n).padStart(2, '0'); return p(d.getHours()) + ':' + p(d.getMinutes()) + ':' + p(d.getSeconds()) }")
private external fun jsClock(): String
/** 진행 로그 줄 앞 시각 "HH:mm:ss"(기기 시간, 앱과 같음). */
internal fun webClock(): String = jsClock()

// 갤로그 삭제·방명록 POST(같은 사이트, 쿠키 자동). 앱 Cleaner의 요청과 같은 폼·머리. Origin은 브라우저가 붙이고,
// Referer는 [referrer](같은 사이트 주소, 앱이 보내는 값)가 있으면 그것, 없으면 이 갤로그 페이지.
@JsFun("""(url, form, ref) => { """ + ABORT_30S_JS + """
  return fetch(url, { method: 'POST', credentials: 'include', signal: ac.signal, referrer: ref || 'about:client', headers: {
    'Accept': 'application/json, text/javascript, */*; q=0.01',
    'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8',
    'X-Requested-With': 'XMLHttpRequest' }, body: form })
  .then(r => r.text().then(t => [r.status, t, r.url]))
  .catch(e => [0, String(e && e.name || e), ''])
  .finally(() => clearTimeout(tm)) }""")
private external fun jsPost(url: String, form: String, referrer: String?): Promise<JsAny>

internal suspend fun webPost(url: String, form: String, referrer: String? = null): WebReply {
    val r = jsPost(url, form, referrer).await<JsAny>()
    return WebReply((jsAt(r, 0) as JsNumber).toInt(), (jsAt(r, 1) as JsString).toString(), (jsAt(r, 2) as JsString).toString())
}

// 다른 사이트(2Captcha 옛 API, header_acao=1로 사파리 허용) GET. 쿠키·머리 없이(단순 요청).
@JsFun("""(url) => fetch(url, { credentials: 'omit' })
  .then(r => r.text().then(t => [r.status, t, r.url]))
  .catch(e => [0, String(e && e.name || e), ''])""")
private external fun jsGetCross(url: String): Promise<JsAny>

internal suspend fun webGetCross(url: String): WebReply {
    val r = jsGetCross(url).await<JsAny>()
    return WebReply((jsAt(r, 0) as JsNumber).toInt(), (jsAt(r, 1) as JsString).toString(), (jsAt(r, 2) as JsString).toString())
}

// Userscripts 권한(로더가 window.__dccGM에 둔 GM). 확장 쪽에서 보내 다른 사이트(게시판·모바일 디시)도 받는다.
// Referer는 붙지 않지만 사파리의 디시 로그인 쿠키는 붙는다(2026-12-15 시뮬레이터 확인, anonymous 칸은 앱 스토어판이 무시). 받는 화면이 로그인 상태일 수 있다.
// 아이폰 사파리라 게시판 PC 주소는 모바일 주소로 옮겨 갈 수 있다([WebReply.url]).
// Userscripts가 timeout 칸을 무시해도 30초 뒤에는 끝낸다(답이 영영 안 오면 기다리던 일이 멈추지 않게).
private const val GM_REQUEST_JS = """
  const gm = window.__dccGM;
  if (!gm || !gm.xmlHttpRequest) { res([0, 'no-gm', '']); return; }
  let h = {};
  try { h = JSON.parse(headers || '{}'); } catch (e) {}
  let done = false, req = null;
  const end = v => { if (done) return; done = true; clearTimeout(tm); res(v); };
  const tm = setTimeout(() => { try { if (req && req.abort) req.abort(); } catch (e) {} end([0, 'timeout', '']); }, 30000);
  const opts = { method: method, url: url, headers: h, data: body === null ? undefined : body, timeout: 30000,
    onerror: () => end([0, 'error', '']), ontimeout: () => end([0, 'timeout', '']), onabort: () => end([0, 'abort', '']) };
"""

@JsFun("""(method, url, headers, body) => new Promise(res => {""" + GM_REQUEST_JS + """
  opts.onload = x => end([x.status | 0, String(x.response == null ? '' : x.response), String(x.responseURL || url)]);
  try { req = gm.xmlHttpRequest(opts); } catch (e) { end([0, String(e && e.message || e), '']); }
})""")
private external fun jsGmRequest(method: String, url: String, headers: String, body: String?): Promise<JsAny>

// 그림 같은 바이트(arraybuffer, 없으면 blob으로 오는 판도 받는다). [max]바이트를 넘으면 버린다. [status, Int8Array|null].
@JsFun("""(url, headers, max) => new Promise(res => { const method = 'GET', body = null;""" + GM_REQUEST_JS + """
  opts.responseType = 'arraybuffer';
  const kind = v => Object.prototype.toString.call(v);
  opts.onload = x => {
    const r = x.response, st = x.status | 0;
    const fit = b => b && b.byteLength <= max ? new Int8Array(b) : null;
    if (kind(r) === '[object ArrayBuffer]') end([st, fit(r)]);
    else if (r && ArrayBuffer.isView(r)) end([st, fit(r.buffer.slice(r.byteOffset, r.byteOffset + r.byteLength))]);
    else if (r && typeof r.arrayBuffer === 'function') r.arrayBuffer().then(b => end([st, fit(b)]), () => end([st, null]));
    else end([st, null]);
  };
  try { req = gm.xmlHttpRequest(opts); } catch (e) { end([0, null]); }
})""")
private external fun jsGmBytes(url: String, headers: String, max: Int): Promise<JsAny>

/** Userscripts로 쓸 수 있는지(권한 모드로 돌고 있는지). */
@JsFun("() => !!(window.__dccGM && window.__dccGM.xmlHttpRequest)") private external fun jsHasGm(): Boolean
internal fun webHasGm(): Boolean = jsHasGm()

/**
 * 다른 사이트 요청(Userscripts GM.xmlHttpRequest). [headers]는 이름→값. 연결이 안 되면 status 0.
 * 사파리가 막는 머리(Referer·User-Agent·Cookie 등)는 넣어도 빠진다.
 */
internal suspend fun webCrossRequest(method: String, url: String, headers: Map<String, String> = emptyMap(), body: String? = null): WebReply {
    val r = jsGmRequest(method, url, headers.toJsonText(), body).await<JsAny>()
    return WebReply((jsAt(r, 0) as JsNumber).toInt(), (jsAt(r, 1) as JsString).toString(), (jsAt(r, 2) as JsString).toString())
}

/**
 * 다른 사이트의 그림 바이트(Userscripts 요청 — 사파리는 갤로그 페이지에서 다른 사이트 그림을 fetch로 받지 못한다).
 * 2xx이고 [maxBytes] 이하일 때만. 사파리가 막는 머리(Referer 등)는 넣어도 빠질 수 있다.
 */
internal suspend fun webCrossBytes(url: String, headers: Map<String, String> = emptyMap(), maxBytes: Int): ByteArray? {
    val r = jsGmBytes(url, headers.toJsonText(), maxBytes).await<JsAny>()
    if ((jsAt(r, 0) as JsNumber).toInt() !in 200..299) return null
    return (jsAtOrNull(r, 1) as? Int8Array)?.toBytes()?.takeIf { it.size <= maxBytes }
}

@JsFun("(a, i) => a[i] == null ? null : a[i]")
private external fun jsAtOrNull(array: JsAny, index: Int): JsAny?

private fun Map<String, String>.toJsonText(): String =
    entries.joinToString(",", "{", "}") { (k, v) -> "\"${k.jsonEscape()}\":\"${v.jsonEscape()}\"" }

private fun String.jsonEscape(): String = buildString {
    for (c in this@jsonEscape) when {
        c == '"' -> append("\\\"")
        c == '\\' -> append("\\\\")
        c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
        else -> append(c)
    }
}

// Userscripts 저장소(디시 페이지 스크립트가 못 읽는다). 값은 글자. 없거나 권한 모드가 아니면 null, 읽다 실패하면 거절(없음과 구분한다).
@JsFun("(k) => window.__dccGM ? new Promise(r => r(window.__dccGM.getValue(k, null))).then(v => v == null ? null : String(v)) : Promise.resolve(null)")
private external fun jsGmGet(key: String): Promise<JsString?>
@JsFun("(k, v) => window.__dccGM ? Promise.resolve(window.__dccGM.setValue(k, v)).then(() => true, () => false) : Promise.resolve(false)")
private external fun jsGmSet(key: String, value: String): Promise<JsBoolean>
@JsFun("(k) => window.__dccGM ? Promise.resolve(window.__dccGM.deleteValue(k)).then(() => true, () => false) : Promise.resolve(false)")
private external fun jsGmDelete(key: String): Promise<JsBoolean>

/** 없으면 null. 읽다 실패하면 던진다: 실패를 "없음"으로 보면 기본값이 저장분을 덮는다. */
internal suspend fun webSecureGet(key: String): String? = jsGmGet(key).await<JsString?>()?.toString()
/** 저장했으면 true(권한 모드가 아니면 false — 그때는 저장하지 않는다). */
internal suspend fun webSecureSet(key: String, value: String): Boolean = jsGmSet(key, value).await<JsBoolean>().toBoolean()
internal suspend fun webSecureDelete(key: String): Boolean = jsGmDelete(key).await<JsBoolean>().toBoolean()

@JsFun("(name) => { const p = document.cookie.split('; ').find(c => c.startsWith(name + '=')); return p ? p.substring(name.length + 1) : null }")
private external fun jsCookie(name: String): String?
/** 이 사이트 쿠키 값(화면·로그에 내지 않는다). */
internal fun webCookie(name: String): String? = jsCookie(name)

/** 로더가 처음 열 탭("cleaner"·"recap"). 한 번만 읽는다. */
@JsFun("() => { const v = window.__dccOpenTab || ''; window.__dccOpenTab = ''; return v }")
private external fun jsTakeOpenTab(): String
internal fun webTakeOpenTab(): String = jsTakeOpenTab()
