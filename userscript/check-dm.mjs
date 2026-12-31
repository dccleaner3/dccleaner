// 아이폰판 디엠을 두 사람(alice·bob)이 가짜 디시에서 끝까지 주고받아 본다. 진짜 디시로는 요청하지 않는다(모든 요청을 여기서 답하거나 막는다).
// PLAYWRIGHT=<.../node_modules/playwright> node userscript/check-dm.mjs <wasmJs 배포 폴더> <캡처 폴더> [chat|tabs|broken|photo]  (WIDTH=360이면 좁은 폭, BROWSER=chromium CHANNEL=chrome이면 깔린 크롬, photo는 PHOTO=<사진 파일>)
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';
import assert from 'node:assert/strict';

const playwright = createRequire(import.meta.url)(process.env.PLAYWRIGHT || 'playwright');
const [dist, shots, only] = process.argv.slice(2);
fs.mkdirSync(shots, { recursive: true });

const dc = { posts: [], no: 0, unknown: new Set(), photos: new Map(), downloads: [] };
const esc = s => s.replace(/&/g, '&amp;').replace(/</g, '&lt;');
const stamp = t => new Date(t + 9 * 3600e3).toISOString().slice(0, 19).replace(/-/g, '.').replace('T', ' ');
const guestbook = (owner, me) => '<div class="cmt_write_box"><form id="gb_form"><a class="writer_info" href="/' + me + '"></a></form></div><ul id="gb_comments">'
  + dc.posts.filter(p => p.owner === owner && (owner === me || p.writer === me)).reverse().map(p =>
    `<li data-no="${p.no}" data-headnum="h${p.no}"><div class="user_data_list"><a href="/${p.writer}"></a></div><span class="nickname">${p.writer}닉</span><span class="date">${stamp(p.at)}</span><div class="txt memo">${esc(p.memo).replace(/\n/g, '<br>')}</div></li>`).join('') + '</ul>';
const home = me => `<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body{margin:0;height:100%}#dcc-app{position:fixed;inset:0;z-index:2147483646}</style></head><body>
  <a class="btn_top_loginout" href="#">로그아웃</a><div class="galler_info"><span class="nick_name">${me}닉</span></div><div id="dcc-app"></div><script src="/dcc/dccleaner-web.js"></script></body></html>`;

const browser = await playwright[process.env.BROWSER || 'webkit'].launch({ channel: process.env.CHANNEL });
async function person(me, dark) {
  const gm = new Map();
  const ctx = await browser.newContext({ viewport: { width: +(process.env.WIDTH || 390), height: 760 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true, colorScheme: dark ? 'dark' : 'light', locale: 'ko-KR', timezoneId: 'Asia/Seoul' });
  await ctx.addCookies([{ name: 'ci_c', value: 'tok', domain: '.dcinside.com', path: '/' }]);
  await ctx.route('**/*', async route => {
    const req = route.request(), url = new URL(req.url()), name = path.basename(url.pathname);
    const html = body => route.fulfill({ contentType: 'text/html; charset=utf-8', body });
    if (['blob:', 'data:'].includes(url.protocol)) return route.continue();
    const file = [path.join(dist, name), path.join(dist, url.pathname.replace(/^.*composeResources/, 'composeResources'))].find(f => name && fs.existsSync(f) && fs.statSync(f).isFile());
    if (file) return route.fulfill({ path: file, contentType: file.endsWith('.wasm') ? 'application/wasm' : /js$/.test(file) ? 'text/javascript' : 'application/octet-stream' });
    if (url.hostname === 'dcimg5.dcinside.com') return route.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="100" height="100"><circle cx="50" cy="50" r="45" fill="#ff9f0a"/><text x="50" y="62" font-size="34" text-anchor="middle">콘</text></svg>' });
    // 앱이 없는 글자(이모지)의 글꼴을 받는 곳. 공개 글꼴 파일이라 그대로 받는다.
    if (url.hostname === 'fonts.gstatic.com') return route.continue();
    if (name === 'pricing.json') return route.fulfill({ contentType: 'application/json', headers: { 'access-control-allow-origin': '*' }, body: '{}' });
    if (url.hostname !== 'gallog.dcinside.com') { dc.unknown.add(url.origin + url.pathname); return route.abort(); }
    if (url.pathname === '/') return html(`<script>location.replace("https://gallog.dcinside.com/${me}")</script>`);
    let m = url.pathname.match(/^\/(\w+)\/guestbook$/);
    if (m) return html(guestbook(m[1], me));
    m = url.pathname.match(/^\/(\w+)\/ajax\/guestbook_ajax\/(write|delete)$/);
    if (m) {
      const f = new URLSearchParams(req.postData());
      if (m[2] === 'write') { assert.equal(f.get('is_secret'), '1'); dc.posts.push({ no: ++dc.no, owner: m[1], writer: me, memo: f.get('memo'), at: Date.now() }); }
      else {
        const p = dc.posts.find(x => 'h' + x.no === f.get('headnum'));
        assert.ok(p && p.owner === m[1] && (p.owner === me || p.writer === me), '남의 글을 지우려 함');
        dc.posts.splice(dc.posts.indexOf(p), 1);
      }
      return route.fulfill({ contentType: 'application/json', body: '{"result":"success"}' });
    }
    if (/^\/\w+\/?$/.test(url.pathname)) return html(home(me));
    if (/^\/\w+\/(posting|comment)$/.test(url.pathname)) return html('<div class="gallog_cont"><ul class="cont_listbox"></ul></div>');
    dc.unknown.add(url.pathname); return route.fulfill({ status: 404, body: '' });
  });
  await ctx.exposeBinding('gmGet', (_, k) => gm.get(k) ?? null);
  await ctx.exposeBinding('gmSet', (_, k, v) => { gm.set(k, v); });
  await ctx.exposeBinding('gmDel', (_, k) => { gm.delete(k); });
  await ctx.exposeBinding('gmXhr', (_, url, data) => {
    if (url === 'https://gall.dcinside.com/dccon/lists') return { status: 200, response: JSON.stringify(dcconLists(new URLSearchParams(data).get('target'))) };
    const at = new URL(url);
    if (at.href === 'https://gall.dcinside.com/mini/board/write/?id=byung1234') return { status: 200, response: '<input name="_GALLTYPE_" value="MI"><input name="gallery_no" value="3430"><input name="r_key" value="abc">' };
    if (at.host === 'upimg.dcinside.com') {
      assert.equal(data.r_key, 'abc'); const no = String(dc.photos.size + 1).padStart(60, 'a'); dc.photos.set(no, data['files[]']);
      return { status: 200, response: JSON.stringify({ files: [{ url: 'https://dcimg2.dcinside.co.kr/viewimage.php?id=2f&no=' + no }] }) };
    }
    if (at.host === 'dcimg2.dcinside.co.kr' && at.searchParams.has('no')) { dc.downloads.push(me); return { status: 200, bytes: dc.photos.get(at.searchParams.get('no')) }; }
    dc.unknown.add(url); return { status: 404, response: '' };
  });
  await ctx.addInitScript(() => {
    window.__dccGM = { info: { script: { version: '3.3.0' } }, getValue: (k, d) => window.gmGet(k).then(v => v ?? d), setValue: (k, v) => window.gmSet(k, v), deleteValue: k => window.gmDel(k),
      xmlHttpRequest: o => {
        const b64 = async f => { let t = ''; for (const x of new Uint8Array(await f.arrayBuffer())) t += String.fromCharCode(x); return btoa(t); };
        const plain = async d => d instanceof FormData ? Object.fromEntries(await Promise.all([...d.entries()].map(async ([k, v]) => [k, typeof v === 'string' ? v : await b64(v)]))) : d;
        plain(o.data).then(d => window.gmXhr(o.url, d)).then(r => o.onload({ ...r, response: r.bytes ? Uint8Array.from(atob(r.bytes), x => x.charCodeAt(0)).buffer : r.response, responseURL: o.url })); return { abort() {} }; } };
  });
  const open = async (at, hash = '') => {
    const page = await ctx.newPage(); page.errors = [];
    page.on('pageerror', e => page.errors.push(String(e))); page.on('console', c => { if (c.type() === 'error') page.errors.push(c.text()); });
    await page.goto(`https://gallog.dcinside.com/${at}${hash}`);
    await page.waitForFunction(() => window.__dccReady, null, { timeout: 30000 });
    await page.waitForTimeout(1500);
    return page;
  };
  return { me, gm, ctx, open };
}
const dcconLists = target => {
  const cons = n => Array.from({ length: n }, (_, i) => ({ list_img: `https://dcimg5.dcinside.com/dccon.php?no=${'c'.repeat(20)}${i}` }));
  return { list: target === 'recent' ? { detail: cons(2) } : [{ title: '시험콘', detail: cons(6) }] };
};
let shot = 0;
const snap = (page, name) => page.screenshot({ path: path.join(shots, `${only || 'all'}-${String(++shot).padStart(2, '0')}-${name}.png`) });

// Compose는 캔버스에 그리고 읽기용 요소를 겹쳐 둔다: 그 요소의 자리를 찾아 진짜로 누른다.
const nodes = page => page.evaluate(() => {
  const out = [];
  const walk = r => r.querySelectorAll('*').forEach(e => {
    if (e.shadowRoot) walk(e.shadowRoot);
    const own = [...e.childNodes].filter(n => n.nodeType === 3).map(n => n.nodeValue).join(''), label = e.getAttribute('aria-label') || own;
    if (label && !/^(STYLE|SCRIPT)$/.test(e.tagName)) { const b = e.getBoundingClientRect(); out.push({ label: label.replace(/[\u2060\u00a0]/g, m => m === '\u00a0' ? ' ' : ''), x: b.x + b.width / 2, y: b.y + b.height / 2, w: b.width }); }
  });
  walk(document.getElementById('dcc-app')); return out;
});
const find = async (page, text) => (await nodes(page)).filter(n => n.w && (text instanceof RegExp ? text.test(n.label) : n.label.trim() === text)).at(-1);
const see = async (page, text, ms = 20000) => {
  for (const end = Date.now() + ms; Date.now() < end; await page.waitForTimeout(200)) { const n = await find(page, text); if (n) return n; }
  await snap(page, '못찾음'); throw new Error(`안 보임: ${text}\n` + (await nodes(page)).map(n => n.label).join(' | '));
};
const tap = async (page, text) => { const n = await see(page, text); await page.touchscreen.tap(n.x, n.y); await page.waitForTimeout(500); };
const say = async (page, text) => { await tap(page, '메시지'); await page.keyboard.type(text, { delay: 40 }); await page.waitForTimeout(300); await tap(page, '보내기'); };

const t0 = Date.now(), lap = m => console.log(`${only || ''} ${((Date.now() - t0) / 1000).toFixed(0)}초 ${m}`);
const saved = p => JSON.parse(p.gm.get('dcc-dm:' + p.me));
const inDm = async page => { await tap(page, '더보기'); await tap(page, /^디엠/); };

// 초대 링크로 와서 켜고, 보내고, 요청을 받고, 답하고, 디시콘을 보낸다.
async function chat(a, b, alice) {
  await see(b, 'alice님이 디엠에 초대했어요'); await snap(b, 'bob-초대링크로-엶');
  await tap(a, '더보기'); await snap(a, 'alice-더보기'); await tap(a, /^디엠/); await snap(a, 'alice-디엠-첫화면'); await tap(a, '디엠 켜기'); await see(a, /아직 대화가 없어요/); await snap(a, 'alice-빈-목록');
  await tap(b, '디엠 켜기'); await see(b, '메시지'); await snap(b, 'bob-초대-대화'); await say(b, '초대받고 왔어요'); await snap(b, 'bob-보낸-직후'); lap('보냄');
  await tap(a, /모르는 사람 요청/); await see(a, /초대받고 왔어요/); await snap(a, 'alice-요청'); await tap(a, /초대받고 왔어요/); await snap(a, 'alice-요청-대화'); lap('요청 받음');
  await tap(a, '대화하기'); await say(a, '반가워요 👋'); await see(b, /반가워요/); await snap(b, 'bob-답-받음'); lap('답 받음');
  await tap(b, '디시콘'); await see(b, '시험콘 1'); await b.waitForTimeout(800); await snap(b, 'bob-디시콘-고르기');
  await tap(b, '시험콘 1'); await b.waitForTimeout(1200); await snap(b, 'bob-디시콘-고른-뒤');
  for (let i = 0; i < 100 && saved(alice).chats[0].messages.length < 3; i++) await a.waitForTimeout(200);
  assert.equal(saved(alice).chats[0].messages.length, 3, '디시콘을 못 받음'); await a.waitForTimeout(1200); await snap(a, 'alice-디시콘-받음');
  await tap(a, '대화 메뉴'); await snap(a, 'alice-대화-메뉴'); assert.ok(!(await find(a, '알림 끄기')), '아이폰엔 알림이 없다'); await tap(a, '대화 정보'); await snap(a, 'alice-대화-정보'); await tap(a, /^닫기$/);
  await tap(b, '디엠 목록으로 돌아가기'); await snap(b, 'bob-목록'); await tap(b, '디엠 설정'); await snap(b, 'bob-디엠-설정'); assert.ok(!(await find(b, /알림에 닉네임/)), '아이폰엔 알림이 없다');
  // 저장소에는 대화가 남고, 방명록에는 원문이 보이지 않는다.
  assert.ok(saved(alice).chats[0].messages.some(m => m.text === '초대받고 왔어요'));
  assert.ok(!dc.posts.some(p => /초대받고|반가워/.test(p.memo)), '방명록에 원문이 보임');
}

// 같은 계정의 둘째 탭이 이어받으면 첫 탭은 멈추고, 첫 탭을 누르면 되찾는다. 새로고침해도 대화가 그대로다.
async function tabs(a, b, alice, bob) {
  await tap(b, '디엠 켜기'); await say(b, '첫 탭에서'); await b.waitForTimeout(3000); lap('첫 탭 보냄');
  await b.reload(); await b.waitForFunction(() => window.__dccReady); await b.waitForTimeout(1500);
  await inDm(b); await snap(b, 'bob-목록'); await tap(b, /첫 탭에서/); await see(b, /첫 탭에서/); lap('새로고침 뒤 이어짐');
  await tap(b, '메시지'); await b.keyboard.type('둘째 탭에서', { delay: 40 }); await b.waitForTimeout(1500);
  const b2 = await bob.open('bob'); await inDm(b2); await tap(b2, /첫 탭에서|둘째 탭에서/); await see(b2, '둘째 탭에서'); await tap(b2, '보내기'); await b2.waitForTimeout(1500);
  await see(b, /다른 탭에서/); await snap(b, 'bob-첫탭-양보'); lap('둘째 탭이 이어받음');
  assert.deepEqual(saved(bob).chats[0].messages.map(m => m.text), ['첫 탭에서', '둘째 탭에서']);
  // 띠가 떠 있는 채로 이미 나간 글을 또 보내도 한 번만 나가고, 칸도 비어 있다.
  await tap(b, '보내기'); await see(b, /둘째 탭에서/); await see(b, '메시지'); await snap(b, 'bob-첫탭-되찾음'); lap('첫 탭이 되찾음');
  await see(b2, /다른 탭에서/);
  await tap(b2, '여기서 쓰기'); await see(b, /다른 탭에서/); lap('여기서 쓰기로 되찾음');
  // 쓰던 글은 다른 탭 칸으로 이어지고, 거기서 보내면 이 탭 칸에서도 사라진다.
  await tap(b2, '메시지'); await b2.keyboard.type('셋째', { delay: 40 }); await b2.waitForTimeout(1500);
  await tap(b, '여기서 쓰기'); await see(b, '셋째'); await tap(b, '보내기'); await b.waitForTimeout(1500);
  await see(b2, '셋째'); await tap(b2, '여기서 쓰기'); await see(b2, '메시지'); lap('쓰던 글이 두 탭에서 맞음');
  assert.deepEqual(saved(bob).chats[0].messages.map(m => m.text), ['첫 탭에서', '둘째 탭에서', '셋째']);
}

// 사진을 골라 보내고, 받은 사람이 처음 하나를 누르면 다음 사진은 누르지 않아도 받는다. 메뉴에서 끄면 다시 눌러야 하고, 눌러도 켜지지 않는다.
async function photo(a, b) {
  await tap(a, '더보기'); await tap(a, /^디엠/); await tap(a, '디엠 켜기'); await tap(b, '디엠 켜기'); await say(b, '사진 보낼게');
  await tap(a, /모르는 사람 요청/); await tap(a, /사진 보낼게/); await tap(a, '대화하기'); assert.ok(!(await find(b, '사진')), '답이 오기 전에는 사진 단추가 없다');
  await say(a, '응'); await see(b, /^응/);
  const send = async () => {
    const [choose] = await Promise.all([b.waitForEvent('filechooser'), tap(b, '사진')]); await choose.setFiles(process.env.PHOTO);
    await see(b, '이 사진을 보낼까요?'); await b.waitForTimeout(900); await snap(b, 'bob-보낼까요'); await tap(b, '보내기');
  };
  await send(); await see(b, /보낸 사진/); lap('사진 보냄'); await see(a, /받은 사진/, 40000); await a.waitForTimeout(800); await snap(a, 'alice-안-연-사진');
  assert.deepEqual(dc.downloads, ['bob'], '누르기 전에는 받지 않는다');
  await tap(a, /받은 사진/); await a.waitForTimeout(1500); await snap(a, 'alice-연-사진'); assert.deepEqual(dc.downloads, ['bob', 'alice']);
  await tap(a, '대화 메뉴'); await snap(a, 'alice-메뉴-켬'); assert.equal(saved(alice).chats[0].showsPhotos, true); await a.keyboard.press('Escape'); await a.waitForTimeout(500);
  await send(); for (let i = 0; i < 200 && dc.downloads.length < 4; i++) await a.waitForTimeout(200);
  assert.deepEqual(dc.downloads, ['bob', 'alice', 'bob', 'alice'], '바로 보기면 누르지 않아도 받는다'); await a.waitForTimeout(1000); await snap(a, 'alice-바로-보임');
  await tap(a, '대화 메뉴'); await tap(a, /사진 바로 보기/); await snap(a, 'alice-메뉴-끔'); await a.keyboard.press('Escape'); await a.waitForTimeout(500);
  await send(); for (let i = 0; i < 200 && saved(alice).chats[0].messages.filter(m => m.photo).length < 3; i++) await a.waitForTimeout(200);
  await a.waitForTimeout(1500); await snap(a, 'alice-끈-뒤'); assert.equal(dc.downloads.length, 5, '끄면 누르기 전에는 받지 않는다');
  const last = (await nodes(a)).filter(n => n.w && n.label.trim() === '받은 사진').sort((p, q) => q.y - p.y)[0];
  await a.touchscreen.tap(last.x, last.y); await a.waitForTimeout(2000); await snap(a, 'alice-끈-뒤-하나만'); assert.equal(dc.downloads.length, 6); assert.equal(saved(alice).chats[0].showsPhotos, false);
  assert.equal(saved(alice).chats[0].messages.filter(m => m.photo).length, 3);
}

// 못 읽는 기록이면 덮지 않고 알리고, 지우고 새로 시작할 수 있다.
async function broken(a, alice) {
  await see(a, /대화를 열지 못했어요/); await snap(a, 'alice-못-엶'); assert.equal(alice.gm.get('dcc-dm:alice'), '{망가짐');
  await tap(a, '지우고 새로 시작'); await snap(a, 'alice-지울까요'); await a.waitForTimeout(700); /* 창이 뜬 직후의 누름은 버린다 */ await tap(a, '모두 지우기'); await see(a, '디엠 켜기'); await tap(a, '디엠 켜기');
  await see(a, /아직 대화가 없어요/); await a.waitForTimeout(500); assert.ok(saved(alice).enabled);
  await tap(a, '새 디엠'); await tap(a, /식별코드 또는/); await a.keyboard.type('bob'); await a.waitForTimeout(500); await snap(a, 'alice-새-디엠'); await tap(a, '취소');
  // 엔진을 아직 못 연 둘째 탭도 까닭을 보이고 이어받는다.
  const a2 = await alice.open('alice'); await inDm(a2); await see(a2, /아직 대화가 없어요/);
}

const alice = await person('alice', false), bob = await person('bob', true);
try {
  if (only === 'broken') { alice.gm.set('dcc-dm:alice', '{망가짐'); const a = await alice.open('alice'); await inDm(a); await broken(a, alice); }
  else {
  const [a, b] = await Promise.all([alice.open('alice'), bob.open('alice', '#dcc-dm')]);
  if (only === 'photo') await photo(a, b); else if (only !== 'tabs') await chat(a, b, alice); else await tabs(a, b, alice, bob);
  }
  for (const p of [alice, bob]) for (const page of p.ctx.pages()) assert.deepEqual(page.errors, []);
  lap('통과');
} finally {
  console.log(only, '남은 방명록 글', dc.posts.length, '모르는 갤로그 주소', [...dc.unknown].filter(u => u.startsWith('/')));
  await browser.close();
}
