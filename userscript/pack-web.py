"""웹용 Compose 빌드 결과(wasm·글꼴·js)를 작은 설치 스크립트 + 본체 파일들로 나눈다.

python3 userscript/pack-web.py <dist 폴더> <머리말 파일> <출력 .user.js> <본체 태그> [받는 곳1,받는 곳2]
- 출력 .user.js: 갤로그를 열 때마다 읽히는 작은 스크립트. 본체 파일마다 SHA-256을 박아 둔다.
- 같은 폴더의 dccleaner-body-<sha256>.gz: 본체(웹어셈블리 2개·앱 js·글꼴). 버튼을 처음 누를 때 받아 갤로그 사이트 IndexedDB에 둔다.
  <본체 태그>(예: userscript-v3.0.0)에 올려 두는 파일이라 주소는 늘 같은 내용이다(release.yml publish-userscript).
갤로그 저장소는 디시 페이지 스크립트도 고칠 수 있어서, 버튼을 누를 때마다 해시를 대조하고 맞을 때만 실행한다.
해시를 원격 목록으로 바꾸는 길은 두지 않는다: 본체가 바뀌면 설치 스크립트도 새 버전(업데이트는 Userscripts가).
"""
import gzip, hashlib, json, pathlib, shutil, subprocess, sys, tempfile

dist, header, out = map(pathlib.Path, sys.argv[1:4])
ref = sys.argv[4]
# 받는 곳 두 군데(둘 다 CORS 허용, 태그 주소라 내용이 바뀌지 않는다). 해시를 대조하니 어느 쪽이 주든 안전하다. 시험 때만 바꾼다.
bases = sys.argv[5].split(",") if len(sys.argv) > 5 else [
    f"https://raw.githubusercontent.com/dccleaner3/dccleaner/{ref}",
    f"https://cdn.jsdelivr.net/gh/dccleaner3/dccleaner@{ref}",
]
types = {".wasm": "application/wasm", ".ttf": "font/ttf", ".js": "text/javascript"}
JS = "dccleaner-web.js"
out.parent.mkdir(parents=True, exist_ok=True)
for old in out.parent.glob("dccleaner-body-*.gz"):
    old.unlink()
# 같은 내용의 파일(webpack이 이름만 바꿔 한 벌 더 둔 skiko.wasm 등)은 한 번만 넣고 이름만 더 붙인다.
files, names, js_key = {}, {}, None
for p in sorted(dist.iterdir()):
    if p.suffix not in types or (p.suffix == ".js" and p.name != JS):
        continue
    raw = p.read_bytes()
    key = hashlib.sha256(raw).hexdigest()
    if key not in files:
        gz = gzip.compress(raw, 9, mtime=0)
        (out.parent / f"dccleaner-body-{key}.gz").write_bytes(gz)
        files[key] = [types[p.suffix], len(gz), len(raw)]
    if p.name == JS:
        js_key = key
    else:
        names[p.name] = key
assert js_key, f"{JS}가 없어요"
body_js = json.dumps({"bases": bases, "js": js_key, "files": files, "names": names}, indent=1)
loader = """
(function () {
  'use strict';
  if (window.top !== window.self || document.getElementById('dcc-open')) return;
  // 캡챠를 풀려고 앱이 연 새 탭(#dcc-captcha)엔 버튼을 두지 않는다: 원래 탭이 지우는 중이라 여기서 또 시작하지 않게. 지우면 갤로그가 새로고침해도 표시는 남는다.
  // 새 탭은 원래 탭의 sessionStorage를 물려받는다: "열려 있었음" 표시를 지워 이 탭에서 길을 옮겨도 저절로 열리지 않게 한다.
  if (location.hash === '#dcc-captcha') { try { sessionStorage.removeItem('dcc-was-open'); } catch (e) {} return; }
  // Userscripts 권한(GM.*)을 앱(Kotlin)이 부르게 이 실행 공간에만 둔다. 디시 페이지 스크립트는 이 공간을 못 본다.
  if (typeof GM !== 'undefined') window.__dccGM = GM;
  const LABEL = '디시클리너';
  // 버튼·안내 카드 모양. 아이디 선택자라 디시의 button 스타일보다 앞선다. --dcc-k(확대 보정 배율)·--dcc-w(화면 폭)는 아래 fit()이 넣는다.
  const css = document.createElement('style');
  css.id = 'dcc-style';
  css.textContent = [
    '#dcc-open,#dcc-notice{position:fixed;z-index:2147483647;box-sizing:border-box;margin:0;font-family:-apple-system,BlinkMacSystemFont,sans-serif;letter-spacing:0;transform-origin:right bottom;transform:scale(var(--dcc-k,1));right:calc((16px + env(safe-area-inset-right)) * var(--dcc-k,1));bottom:calc((16px + env(safe-area-inset-bottom)) * var(--dcc-k,1))}',
    '#dcc-open{display:inline-flex;align-items:center;justify-content:center;gap:8px;min-height:48px;max-width:calc(var(--dcc-w,100vw) - 32px);padding:14px 20px;border:0;border-radius:24px;background:#1F5BE0;color:#fff;opacity:1;font-size:15px;font-weight:600;line-height:20px;font-variant-numeric:tabular-nums;text-align:left;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;box-shadow:0 4px 12px rgba(0,0,0,.25);cursor:pointer;-webkit-appearance:none;appearance:none;-webkit-tap-highlight-color:transparent}',
    '#dcc-open:disabled{cursor:default}',
    '#dcc-open:active:not(:disabled){filter:brightness(.86)}',
    '#dcc-open:focus-visible{outline:2px solid #fff;outline-offset:0;box-shadow:0 0 0 4px #0A84FF,0 4px 12px rgba(0,0,0,.25)}',
    '#dcc-open[data-state=fail]{background:#D92D20}',
    '#dcc-open[data-state=running]{background:#0F2E73}',
    '#dcc-open .dcc-t{min-width:0;overflow:hidden;text-overflow:ellipsis}',
    '#dcc-open svg,#dcc-open .dcc-sp,#dcc-open .dcc-dot{flex:none;display:block}',
    '#dcc-open .dcc-sp{width:16px;height:16px;box-sizing:border-box;border:2px solid #fff;border-left-color:transparent;border-radius:999px;animation:dcc-spin .8s linear infinite}',
    '#dcc-open .dcc-dot{width:8px;height:8px;border-radius:999px;background:#34C759;animation:dcc-blink .6s ease-in-out infinite alternate}',
    '@keyframes dcc-spin{to{transform:rotate(360deg)}}',
    '@keyframes dcc-blink{from{opacity:1}to{opacity:.3}}',
    '@media (prefers-reduced-motion:reduce){#dcc-open .dcc-sp,#dcc-open .dcc-dot{animation:none}}',
    '#dcc-notice{display:flex;align-items:center;gap:8px;width:calc(var(--dcc-w,100vw) - 32px - env(safe-area-inset-left) - env(safe-area-inset-right));padding:10px 14px;border-radius:16px;background:#F2F2F7;color:#1C1C1E;font-size:13px;line-height:1.35;box-shadow:0 4px 16px rgba(0,0,0,.18)}',
    '#dcc-notice b{font-weight:600}',
    '#dcc-notice .dcc-t{flex:1;min-width:0}',
    '#dcc-notice button{flex:none;width:44px;height:44px;margin:-10px -10px -10px 0;padding:0;border:0;background:none;color:inherit;font:400 22px/44px -apple-system,sans-serif;cursor:pointer;-webkit-appearance:none;appearance:none}',
    '#dcc-notice button:focus-visible{outline:2px solid #0A84FF;border-radius:12px}',
    '@media (prefers-color-scheme:dark){#dcc-notice{background:#2C2C2E;color:#fff}}',
  ].join('\\n');
  // 앱 아이콘(하늘색→파랑 바탕 위 흰 지우기 키)을 작게 직접 그린다. 실패는 "!" 원.
  const ICONS = {
    // 파란 버튼 위에서 묻히지 않게 흰 타일에 파란(앱 그라데이션) 지우기 키를 올린다.
    idle: '<svg width="18" height="18" viewBox="0 0 18 18" aria-hidden="true"><defs><linearGradient id="dcc-ig" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#3AA8F8"/><stop offset="1" stop-color="#0050F0"/></linearGradient></defs>'
      + '<rect width="18" height="18" rx="5" fill="#fff"/>'
      + '<path d="M6.4 5.3H13a1.3 1.3 0 0 1 1.3 1.3v4.8a1.3 1.3 0 0 1-1.3 1.3H6.4L3.4 9z" fill="url(#dcc-ig)"/>'
      + '<path d="M8.4 7.6l2.8 2.8M11.2 7.6l-2.8 2.8" stroke="#fff" stroke-width="1.3" stroke-linecap="round"/></svg>',
    fail: '<svg width="16" height="16" viewBox="0 0 16 16" aria-hidden="true"><circle cx="8" cy="8" r="8" fill="#fff"/><rect x="7" y="3.5" width="2" height="6" rx="1" fill="#D92D20"/><circle cx="8" cy="11.8" r="1.1" fill="#D92D20"/></svg>',
    loading: '<span class="dcc-sp"></span>',
    running: '<span class="dcc-dot"></span>',
  };
  // 버튼 상태(idle 기본·loading 여는 중/받는 중·fail 실패·running 닫아 둔 채 삭제·방명록 중)와 글자. 같은 상태면 글자만 바꿔 스피너가 다시 돌지 않게 한다.
  const setState = (btn, state, text) => {
    if (btn.dataset.state !== state) {
      btn.dataset.state = state;
      btn.innerHTML = ICONS[state] + '<span class="dcc-t"></span>';
    }
    btn.lastChild.textContent = text;
    btn.setAttribute('aria-label', text);
  };
  const makeButton = () => {
    if (!css.isConnected) (document.head || document.documentElement).appendChild(css);
    const b = document.createElement('button');
    b.id = 'dcc-open';
    b.type = 'button';
    setState(b, 'idle', LABEL);
    // 사파리는 터치 처리기가 있어야 :active(눌림 모양)를 보인다.
    b.addEventListener('touchstart', () => {}, { passive: true });
    return b;
  };
  // 아이폰은 갤로그 링크가 보통 모바일 갤로그(m.dcinside.com/gallog/아이디)로 간다. 삭제·리캡은 PC 갤로그 주소에서만 할 수 있어서(같은 사이트 요청)
  // 모바일 갤로그에는 버튼만 두고, 누르면 PC 갤로그로 옮겨 가 바로 연다.
  if (location.hostname === 'm.dcinside.com') {
    const m = location.pathname.match(new RegExp('^/gallog/([A-Za-z0-9_]{2,40})(/|$)'));
    if (!m) return;
    const go = makeButton();
    go.onclick = () => { location.href = 'https://gallog.dcinside.com/' + m[1] + '#dcc-open'; };
    document.body.appendChild(go);
    return;
  }
  // 갤로그 주소에서만(글 목록·방명록 등 아래 칸도). 아이디 없는 첫 주소(/)는 로그인 안내라 띄우지 않는다.
  if (!new RegExp('^/[A-Za-z0-9_]{2,40}(/|$)').test(location.pathname)) return;
  // 본체 목록: 파일마다 [종류, 받을(압축) 크기, 원래 크기]. 열쇠가 내용의 SHA-256이다(빌드 때 pack-web.py가 넣는다).
  const BODY = %s;
  const urls = {};
  const netFetch = window.fetch.bind(window);
  const hex = buf => crypto.subtle.digest('SHA-256', buf).then(d => Array.from(new Uint8Array(d), b => b.toString(16).padStart(2, '0')).join(''));
  // 저장분은 갤로그 사이트의 IndexedDB에 둔다(용량 한도가 넉넉하고 바이트를 그대로 둔다). 디시 페이지 스크립트도 읽고 고칠 수 있는 곳이라 꺼낼 때마다 해시를 본다.
  const req = r => new Promise((res, rej) => { r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error); });
  // 3초 안에 열리지 않으면(사파리가 가끔 답을 안 한다) 저장 없이 메모리로 연다. 늦게 열린 연결은 바로 닫는다.
  const idb = () => new Promise((res, rej) => {
    let late = false;
    const timer = setTimeout(() => { late = true; rej(new Error('timeout')); }, 3000);
    const r = indexedDB.open('dccleaner-body', 1);
    r.onupgradeneeded = () => r.result.createObjectStore('files');
    r.onsuccess = () => { clearTimeout(timer); if (late) r.result.close(); else res(r.result); };
    r.onerror = () => { clearTimeout(timer); rej(r.error); };
    r.onblocked = () => { clearTimeout(timer); rej(new Error('blocked')); };
  });
  const tx = (db, mode, fn) => new Promise((res, rej) => {
    const t = db.transaction('files', mode);
    fn(t.objectStore('files'));
    t.oncomplete = () => res();
    t.onerror = t.onabort = () => rej(t.error);
  });
  async function gunzip(bytes, max) {
    // 권한 모드(확장 쪽 실행)에서는 Blob 스트림 조각이 페이지 쪽 것이라 DecompressionStream이 받지 않는다: 이쪽 바이트를 직접 넣는다.
    const ds = new DecompressionStream('gzip');
    const wr = ds.writable.getWriter();
    wr.write(bytes).catch(() => {});
    wr.close().catch(() => {});
    const parts = [];
    const rd = ds.readable.getReader();
    let n = 0;
    for (;;) {
      const { done, value } = await rd.read();
      if (done) break;
      // 풀린 크기가 본체 크기를 넘으면 바로 멈춘다(작은 파일이 크게 풀리는 압축 폭탄).
      if ((n += value.length) > max) { rd.cancel().catch(() => {}); throw new Error('size'); }
      parts.push(value);
    }
    return new Blob(parts).arrayBuffer();
  }
  // 한 파일을 받는 곳 차례로 받아 풀고 해시가 맞는 것만 돌려준다. GM.xmlHttpRequest는 쓰지 않는다(Userscripts가 바이트를 숫자 배열로 넘겨 메모리가 크게 붓는다).
  async function download(key, onBytes) {
    let why = 'net';
    const [, gzSize, rawSize] = BODY.files[key];
    for (const base of BODY.bases) {
      // 15초 동안 한 바이트도 안 오면 끊고 다음 받는 곳으로 간다.
      const ctl = new AbortController();
      let idle = 0;
      const arm = () => { clearTimeout(idle); idle = setTimeout(() => ctl.abort(), 15000); };
      arm();
      try {
        const r = await netFetch(base + '/dccleaner-body-' + key + '.gz', { credentials: 'omit', referrerPolicy: 'no-referrer', signal: ctl.signal });
        if (!r.ok) throw new Error('HTTP ' + r.status);
        const parts = [];
        let n = 0;
        const rd = r.body.getReader();
        for (;;) {
          const { done, value } = await rd.read();
          if (done) break;
          arm();
          // 받는 곳이 풀어서 줄 수도 있어(Content-Encoding) 압축·원래 크기 중 큰 쪽까지만 받는다.
          if ((n += value.length) > Math.max(gzSize, rawSize)) { why = 'hash'; ctl.abort(); throw new Error('size'); }
          parts.push(value);
          onBytes(n);
        }
        const gz = new Uint8Array(n);
        n = 0;
        for (const p of parts) { gz.set(p, n); n += p.length; }
        // 받는 곳이 gzip을 풀어서 주면(Content-Encoding) 받은 그대로가 본체다(gzip이 아니면 풀기가 실패한다).
        const raw = await gunzip(gz, rawSize).catch(e => e && e.message === 'size' ? null : gz.buffer);
        if (raw && await hex(raw) === key) return raw;
        why = 'hash';
        console.log('[dcc] 받은 본체가 맞지 않아요' + (raw ? '' : '(크기 넘음)') + ': ' + base);
      } catch (e) {
        console.log('[dcc] 본체 받기 실패(' + base + '): ' + (e && e.message || e));
      } finally {
        clearTimeout(idle);
      }
      onBytes(0);
    }
    const e = new Error(why);
    e.dcc = why;
    throw e;
  }
  // 받은 것(이번 실행 동안 메모리에 둔다: 저장이 안 되는 사파리에서도 실패한 파일만 다시 받는다).
  const got = {};
  // 본체를 꺼내거나 받아 해시를 확인한다. 하나라도 못 받으면 오류(받은 것은 남겨 두고 다시 누르면 나머지만 받는다).
  async function load(progress) {
    let db = null;
    try { db = await idb(); } catch (e) { console.log('[dcc] 저장소를 못 열어요: ' + (e && e.message || e)); }
    const keys = Object.keys(BODY.files);
    try {
      const missing = [];
      for (const key of keys) {
        if (got[key]) continue;
        let buf = null;
        try { if (db) buf = await req(db.transaction('files').objectStore('files').get(key)); } catch (e) {}
        let ok = false;
        try { ok = buf != null && await hex(buf) === key; } catch (e) {}
        if (ok) { got[key] = buf; continue; }
        if (buf != null) {
          console.log('[dcc] 저장된 본체가 맞지 않아 지우고 다시 받아요');
          try { await tx(db, 'readwrite', s => s.delete(key)); } catch (e) {}
        }
        missing.push(key);
      }
      if (missing.length) {
        const total = missing.reduce((sum, k) => sum + BODY.files[k][1], 0);
        const seen = {};
        progress(0, total);
        const results = await Promise.allSettled(missing.map(async key => {
          got[key] = await download(key, n => { seen[key] = n; progress(Object.values(seen).reduce((a, b) => a + b, 0), total); });
          // 하나씩 바로 둔다: 다른 파일이 실패해도 이건 다시 받지 않는다. 저장이 안 되면(용량·사생활 보호 모드) 이번엔 메모리 것으로 연다.
          if (db) try { await tx(db, 'readwrite', s => s.put(got[key], key)); } catch (e) { console.log('[dcc] 본체 저장 실패: ' + (e && e.message || e)); }
        }));
        const bad = results.filter(r => r.status === 'rejected').map(r => r.reason);
        if (bad.length) throw bad.find(e => e && e.dcc === 'hash') || bad[0];
      }
      // 새 본체가 다 맞은 뒤에만 옛 버전 파일을 지운다.
      if (db) try { await tx(db, 'readwrite', s => { const c = s.getAllKeys(); c.onsuccess = () => { for (const k of c.result) if (!(k in BODY.files)) s.delete(k); }; }); } catch (e) {}
    } finally {
      // 받기가 실패해도 연결을 닫는다(다음에 누를 때 새로 연다).
      if (db) db.close();
    }
    const byKey = {};
    for (const [key, [type]] of Object.entries(BODY.files)) if (key !== BODY.js) byKey[key] = URL.createObjectURL(new Blob([got[key]], { type }));
    for (const [name, key] of Object.entries(BODY.names)) urls[name] = byKey[key];
    window.fetch = (input, init) => {
      const name = String(input && input.url || input).split(/[/?#]/).filter(Boolean).pop();
      return urls[name] ? netFetch(urls[name]) : netFetch(input, init);
    };
    const js = new TextDecoder().decode(got[BODY.js]);
    // 앱이 다 뜬 뒤엔 메모리에서 놓는다(다음에 누르면 저장분을 다시 대조한다).
    for (const k of keys) delete got[k];
    return js;
  }
  // 확인한 앱 js를 이 실행 공간(콘텐츠 월드)에서 돌린다. Userscripts도 스크립트를 이렇게(Function) 돌린다.
  // 예전엔 이 'use strict' 함수 안에 넣어 돌려서 엄격 모드였다: 그대로 맞춘다.
  const startApp = js => Function("'use strict';\\n" + js)();
  // Kotlin/Wasm은 Wasm GC가 있어야 돈다(사파리 18.2부터). 작은 GC 구조체 형식 하나로 미리 본다.
  const gcOk = (() => { try { return WebAssembly.validate(new Uint8Array([0,97,115,109,1,0,0,0,1,5,1,95,1,127,0])); } catch (e) { return false; } })();
  // 앱 다크 설정(앱 WebPrefs와 같은 값): 고른 적 없으면 기기 설정. 바탕색은 앱 UiColors.background.
  const prefDark = () => {
    try { const v = localStorage.getItem('dcc-pref:dark'); if (v === 'true' || v === 'false') return v === 'true'; } catch (e) {}
    try { return matchMedia('(prefers-color-scheme: dark)').matches; } catch (e) { return false; }
  };
  const appBg = dark => dark ? '#111114' : '#F2F2F7';
  // 갤로그는 PC 페이지라 아이폰이 980px로 그리고 축소해 보여 준다. 열 때만 폰 폭으로 바꾸고 닫으면 되돌린다.
  // 사파리 위 상태 표시줄 색(theme-color)·color-scheme도 열 때 앱 바탕으로 바꾸고 닫으면 되돌린다.
  const viewport = (() => {
    let saved = null;
    let savedTheme = null;
    return {
      apply() {
        let vp = document.querySelector('meta[name=viewport]');
        if (saved === null) saved = vp ? vp.getAttribute('content') : false;
        if (!vp) { vp = document.createElement('meta'); vp.name = 'viewport'; document.head.appendChild(vp); }
        vp.content = 'width=device-width, initial-scale=1, maximum-scale=1, viewport-fit=cover';
        this.theme(prefDark());
      },
      theme(dark) {
        for (const id of ['dcc-app', 'dcc-cover']) { const el = document.getElementById(id); if (el) el.style.background = appBg(dark); }
        // 닫혀 있으면(로그인 확인 뒤 화면을 새로 만들 때 등) 사파리 위 색은 건드리지 않는다. 다시 열 때 apply()가 칠한다.
        const host = document.getElementById('dcc-app');
        if (!host || host.style.display === 'none') return;
        let m = document.querySelector('meta[name=theme-color]');
        if (savedTheme === null) savedTheme = { color: m ? m.getAttribute('content') : false, scheme: document.documentElement.style.colorScheme };
        if (!m) { m = document.createElement('meta'); m.name = 'theme-color'; document.head.appendChild(m); }
        m.setAttribute('content', appBg(dark));
        document.documentElement.style.colorScheme = dark ? 'dark' : 'light';
      },
      restore() {
        if (savedTheme !== null) {
          const m = document.querySelector('meta[name=theme-color]');
          if (m) { if (savedTheme.color === false) m.remove(); else m.setAttribute('content', savedTheme.color); }
          document.documentElement.style.colorScheme = savedTheme.scheme;
          savedTheme = null;
        }
        if (saved === null) return;
        const vp = document.querySelector('meta[name=viewport]');
        // 설정이 없던 페이지는 지워도 사파리가 폰 폭에 머물러서, 사파리 기본값(980px)을 적어 원래 모양으로 돌린다.
        if (vp) vp.setAttribute('content', saved === false ? 'width=980' : saved);
        saved = null;
      }
    };
  })();
  window.__dccViewport = viewport;
  const open = makeButton();
  let notice = null;
  let started = false;
  let failed = false;
  let ticking = null;
  // 덮개가 열려 있었는지(탭 표시). 사파리가 메모리 때문에 탭을 다시 불러오면 닫힌 채 버튼만 남아서, 열려 있었으면 다시 연다. X로 닫으면 앱이 지운다.
  // 새 탭은 sessionStorage를 물려받으므로 이 탭 이름(window.name, 다시 불러와도 남는다)에 둔 표와 같을 때만 이 탭의 표시로 본다.
  const markOpen = () => {
    try {
      if (!/^dcc-tab-/.test(window.name)) window.name = 'dcc-tab-' + Math.random().toString(36).slice(2);
      sessionStorage.setItem('dcc-was-open', window.name);
    } catch (e) {}
  };
  // 닫아 둔 채 삭제·방명록이 돌면 앱이 window.__dccBusyLabel을 바꾸고 이걸 부른다(여는 중·실패 글자는 건드리지 않는다).
  const showLabel = () => { if (window.__dccReady && !failed) setState(open, window.__dccBusyLabel ? 'running' : 'idle', window.__dccBusyLabel || LABEL); };
  window.__dccShowLabel = showLabel;
  function fail(reason) {
    if (failed || window.__dccReady) return;
    failed = true;
    window.__dccFailed = true;
    clearInterval(ticking);
    const host = document.getElementById('dcc-app');
    if (host) host.remove();
    const cover = document.getElementById('dcc-cover');
    if (cover) cover.remove();
    document.documentElement.style.overflow = '';
    viewport.restore();
    console.log('[dcc] 열기 실패: ' + reason);
    // 새로고침해도 또 실패하면(두 번째부터) 사파리를 다시 켜 보라고 한다.
    let n = 1;
    try { n = Number(sessionStorage.getItem('dcc-open-fail') || 0) + 1; sessionStorage.setItem('dcc-open-fail', String(n)); } catch (e) {}
    setState(open, 'fail', n >= 2 ? '또 실패 · 사파리 재시작' : '열기 실패 · 다시 시도');
    open.style.minWidth = '';
    open.style.display = '';
    open.disabled = false;
    open.onclick = () => location.reload();
  }
  open.onclick = async () => {
    // 닫았다 다시 열면 만들던 것을 그대로 보인다(같은 화면).
    if (started) {
      document.getElementById('dcc-app').style.display = '';
      viewport.apply();
      document.documentElement.style.overflow = 'hidden';
      open.style.display = 'none';
      markOpen();
      // 앱으로 돌아온 것과 같다: 캡챠 대기 중인 삭제가 바로 다시 지워 본다(갤로그에서 하나 지우고 왔을 때).
      document.dispatchEvent(new Event('dcc-app-shown'));
      return;
    }
    if (!gcOk) {
      // 사파리는 iOS와 함께 올라가서 iOS 버전과 올리는 곳을 알린다(아이패드는 iPadOS지만 같은 메뉴).
      // 버튼 대신 화면 아래 안내 카드를 띄우고, 닫으면 버튼을 되돌린다.
      notice = document.createElement('div');
      notice.id = 'dcc-notice';
      notice.setAttribute('role', 'status');
      notice.innerHTML = '<span class="dcc-t"><b>iOS 18.2 이상이 필요해요</b><br>설정 › 일반 › 소프트웨어 업데이트</span><button type="button" aria-label="닫기">×</button>';
      notice.lastChild.onclick = () => { notice.remove(); notice = null; open.style.display = ''; open.focus(); };
      fit();
      document.body.appendChild(notice);
      open.style.display = 'none';
      return;
    }
    // 처음 여는 데 몇 초 걸릴 수 있어 지난 초를 보인다(멈춘 게 아니라는 표시). 본체를 받는 동안은 받은 몫을 보인다.
    const opened = Date.now();
    let dl = '';
    // 여는 동안 버튼 폭은 줄지 않게 한다(오른쪽 아래에 붙어 있어 글자 수가 바뀌면 왼쪽 끝이 흔들린다).
    const busy = text => { setState(open, 'loading', text); open.style.minWidth = Math.max(open.offsetWidth, parseFloat(open.style.minWidth) || 0) + 'px'; };
    busy('여는 중…');
    ticking = setInterval(() => { if (!dl) busy('여는 중… ' + Math.round((Date.now() - opened) / 1000) + '초'); }, 1000);
    open.disabled = true;
    const t0 = performance.now();
    let js;
    try {
      const full = Object.values(BODY.files).reduce((sum, f) => sum + f[1], 0);
      js = await load((n, total) => {
        // 버튼은 짧게(용량은 docs/iphone.md 안내에 둔다).
        dl = (total >= full ? '처음 받는 중' : '새 버전 받는 중') + ' · ' + Math.floor(n * 100 / total) + '%%';
        busy(dl);
      });
    } catch (e) {
      // 받기·대조 실패: 앱을 시작하지 않는다. 받은 파일은 남겨 두고 다시 누르면 나머지만 받는다.
      clearInterval(ticking);
      open.disabled = false;
      open.style.minWidth = '';
      setState(open, 'fail', e && e.dcc === 'hash' ? '받기 오류 · 다시 받기' : '받지 못했어요 · 다시 시도');
      console.log('[dcc] 본체 준비 실패: ' + (e && e.message || e));
      return;
    }
    if (dl) { open.style.minWidth = ''; busy('여는 중…'); }
    dl = '';
    try {
      // 폭을 바꾸면 그 순간 갤로그가 확대돼 보여서, 화면이 뜰 때까지 앱 바탕색 덮개로 가린다(앱 덮개 바로 아래, 버튼은 위).
      const bg = appBg(prefDark());
      const cover = document.createElement('div');
      cover.id = 'dcc-cover';
      cover.style.cssText = 'position:fixed;inset:0;z-index:2147483645;background:' + bg;
      document.body.appendChild(cover);
      const host = document.createElement('div');
      host.id = 'dcc-app';
      // 글꼴로 첫 프레임을 그리기 전에는 덮개를 숨겨 둔다(그 전엔 한글이 네모로 보인다). 그동안 버튼이 "여는 중…".
      host.style.cssText = 'position:fixed;inset:0;z-index:2147483646;background:' + bg + ';visibility:hidden';
      document.body.appendChild(host);
      viewport.apply();
      document.documentElement.style.overflow = 'hidden';
      // 화면이 뜨면 Kotlin이 window.__dccReady를 켜고 이 함수를 부른다. 20초 안에 안 뜨면 덮개를 걷고 알린다.
      // (처리 안 된 Promise 오류는 디시 페이지 자체 오류일 수 있어 실패로 보지 않는다.)
      window.__dccOnReady = () => {
        // 20초 실패를 보인 뒤 늦게 뜬 첫 프레임이 "새로고침" 버튼을 숨기지 않게.
        if (failed) return;
        clearInterval(ticking);
        cover.remove();
        host.style.visibility = '';
        open.style.display = 'none';
        open.disabled = false;
        open.style.minWidth = '';
        showLabel();
        markOpen();
        try { sessionStorage.removeItem('dcc-open-fail'); } catch (e) {}
        // 웹어셈블리는 시작 때, 글꼴은 첫 프레임 전에 다 받았고(앱이 바이트를 들고 공유 이미지에도 쓴다) 다시 받는 곳이 없어 Blob을 놓는다.
        // X로 닫았다 열면 같은 화면을 다시 보일 뿐이고, 새로고침은 스크립트가 처음부터 다시 돈다. fetch 가로채기는 남겨 또 받아도 디시로 가지 않는다.
        for (const u of new Set(Object.values(urls))) URL.revokeObjectURL(u);
        console.log('[dcc] 여는 데 ' + Math.round(performance.now() - t0) + 'ms');
      };
      setTimeout(() => fail('20초 안에 화면이 뜨지 않음'), 20000);
      startApp(js);
      started = true;
    } catch (e) {
      fail(e && e.message || e);
    }
  };
  // 아이폰은 이 PC 페이지를 축소해 보여 줘서 버튼이 아주 작아진다: 확대 배율만큼 키워 늘 같은 크기로 보이게 한다.
  // 위치·폭 한도도 같은 배율로 맞춘다(--dcc-w는 화면 폭, 축소돼도 아이폰 폭 그대로).
  const fit = () => {
    const vv = window.visualViewport;
    if (!vv) return;
    for (const el of [open, notice]) if (el) { el.style.setProperty('--dcc-k', 1 / vv.scale); el.style.setProperty('--dcc-w', vv.width * vv.scale + 'px'); }
  };
  if (window.visualViewport) window.visualViewport.addEventListener('resize', fit);
  fit();
  document.body.appendChild(open);
  // "디시 로그인"(클리너) 또는 리캡의 "로그인하고 만들기"로 로그인하고 같은 갤로그로 돌아왔으면(10분 안, 로그인한 채) 연다(리캡이면 바로 만든다).
  // 로그인을 그만두고 뒤로 와 사파리가 예전 페이지를 그대로 되살리면 이 스크립트가 다시 돌지 않으니 그때 표시를 지운다.
  const forget = () => { try { sessionStorage.removeItem('dcc-recap-return'); } catch (e) {} };
  window.addEventListener('pageshow', e => {
    if (!e.persisted) return;
    forget();
    // 로그인하고 돌아와 내 갤로그로 옮겨 간 페이지면 리캡 화면이 빈 채로 되살아나서 새로 읽는다.
    if (window.__dccMoved) location.reload();
  });
  let back = null;
  try { back = JSON.parse(sessionStorage.getItem('dcc-recap-return') || 'null'); } catch (e) {}
  forget();
  // 읽고 바로 지운다: 여는 도중 탭이 또 죽으면 다시 불러와도 저절로 열지 않는다(되풀이 방지). 화면이 뜨면 다시 적는다.
  let wasOpen = false;
  try { const v = sessionStorage.getItem('dcc-was-open'); wasOpen = !!v && v === window.name; sessionStorage.removeItem('dcc-was-open'); } catch (e) {}
  const pageUid = (location.pathname.split('/')[1] || '').toLowerCase();
  const loginBtn = document.querySelector('a.btn_top_loginout');
  const loggedIn = !!loginBtn && loginBtn.textContent.trim() === '로그아웃';
  if (back && back.uid && back.uid.toLowerCase() === pageUid && loggedIn && Date.now() - Number(back.t) < 10 * 60000) {
    // 예전 표시(tab 없음)는 리캡이다.
    const tab = back.tab || 'recap';
    window.__dccOpenTab = tab;
    window.__dccAutoStart = tab === 'recap';
    window.__dccAutoHop = !!back.hop;
    open.click();
  } else if (location.hash === '#dcc-open' || location.hash === '#dcc-recap') {
    // 모바일 갤로그의 버튼으로 왔으면 바로 연다(주소의 표시는 지워 새로고침해도 다시 열리지 않게).
    history.replaceState(null, '', location.pathname + location.search);
    open.click();
  } else if (wasOpen) {
    open.click();
  }
})();
""" % body_js
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(header.read_text(encoding="utf-8") + "\n" + loader, encoding="utf-8")
print(out, f"{out.stat().st_size / 1e3:.0f}KB", f"본체 {len(files)}개 {sum(f[1] for f in files.values()) / 1e6:.1f}MB")
# 한 줄이 너무 길면 사파리가 설치 페이지를 못 그린다(예전 한 파일 판에서 760만 자 한 줄이 안 됐다).
MAX_LINE = 1_000_000
longest = max(len(line) for line in out.read_text(encoding="utf-8").splitlines())
if longest > MAX_LINE:
    out.unlink()
    sys.exit(f"한 줄이 {longest:,}자라 사파리가 설치 페이지를 못 그려요(최대 {MAX_LINE:,}자): 출력 파일을 지웠어요")
# 로더 글자 하나만 틀려도 버튼이 아예 안 뜬다: node가 있으면 문법을 본다(.js 이름이라야 node가 읽는다). CI(release.yml)는 node가 있다.
if shutil.which("node"):
    with tempfile.TemporaryDirectory() as d:
        js = pathlib.Path(d) / "check.js"
        shutil.copy(out, js)
        if subprocess.run(["node", "--check", str(js)]).returncode != 0:
            out.unlink()
            sys.exit("로더 문법 오류: 출력 파일을 지웠어요")
