// 설치 스크립트(pack-web.py 결과)를 Playwright WebKit에서 가짜 GitHub·가짜 갤로그(둘 다 이 맥의 https)로 돌려 본다.
// 디시·GitHub로는 요청하지 않는다(localhost 밖은 모두 막음).
//
// PLAYWRIGHT=<.../node_modules/playwright> node userscript/check-bootstrap.mjs <wasmJs 배포 폴더> [예전 한 파일 .user.js]
// 예전 파일을 주면 같은 자리에서 지금 구조와 숫자를 비교하고, 예전 → 새 설치 스크립트 이행도 본다.
import { createRequire } from 'node:module';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import https from 'node:https';
import os from 'node:os';
import path from 'node:path';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';

const { webkit } = createRequire(import.meta.url)(process.env.PLAYWRIGHT || 'playwright');
const [dist, oldScript] = process.argv.slice(2);
const here = path.dirname(fileURLToPath(import.meta.url));
const work = fs.mkdtempSync(path.join(os.tmpdir(), 'dcc-boot-'));
execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1', '-subj', '/CN=localhost',
  '-keyout', path.join(work, 'key.pem'), '-out', path.join(work, 'cert.pem')], { stdio: 'ignore' });
const tls = { key: fs.readFileSync(path.join(work, 'key.pem')), cert: fs.readFileSync(path.join(work, 'cert.pem')) };
const listen = handler => new Promise(res => { const s = https.createServer(tls, handler); s.listen(0, '127.0.0.1', () => res(s)); });

// 가짜 GitHub: /<판>/<파일>. 받은 바이트를 세고, 시험마다 일부러 막거나(503) 바꿔치기(tamper)하거나 앞부분만 주고 멈춘다(stall).
const gh = { bytes: 0, down: new Set(), tamper: new Map(), cors: true, rate: 0, stall: new Set(), stalled: [] };
const unstall = () => { gh.stall.clear(); for (const r of gh.stalled.splice(0)) r.destroy(); };
const ghServer = await listen((req, res) => {
  const [, dir, file] = req.url.split('/');
  const p = path.join(work, 'gh', dir || '', file || '');
  const cors = gh.cors ? { 'access-control-allow-origin': '*' } : {};
  if (gh.down.has(dir) || gh.down.has(file) || gh.down.has(`${dir}/${file}`)) { res.writeHead(503, cors); res.end(); return; }
  const body = gh.tamper.get(file) || (fs.existsSync(p) && fs.statSync(p).isFile() ? fs.readFileSync(p) : null);
  if (!body) { res.writeHead(404, cors); res.end(); return; }
  if (gh.stall.has(dir)) { res.writeHead(200, { ...cors, 'content-type': 'application/octet-stream' }); res.write(body.subarray(0, 1000)); gh.stalled.push(res); return; }
  gh.bytes += body.length;
  res.writeHead(200, { ...cors, 'content-type': 'application/octet-stream', 'content-length': body.length });
  if (!gh.rate) { res.end(body); return; }
  // 느린 연결 흉내: 64KB씩 초당 gh.rate 바이트로 보낸다(같은 때 받는 파일끼리 나눠 쓰지는 않는다).
  let off = 0;
  const step = () => { res.write(body.subarray(off, off += 65536)); if (off < body.length) setTimeout(step, 65536 / gh.rate * 1000); else res.end(); };
  step();
});
const GH = `https://localhost:${ghServer.address().port}`;
// 가짜 갤로그: 로그아웃 상태 갤로그 첫 화면. 앱이 부르는 다른 갤로그 주소는 빈 404.
const gallogServer = await listen((req, res) => {
  if (/^\/testuid\/?$/.test(req.url)) {
    res.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
    res.end('<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=1100"></head>'
      + '<body><a class="btn_top_loginout" href="#">로그인</a><div style="height:3000px">갤로그</div></body></html>');
  } else { res.writeHead(404); res.end(); }
});
const GALLOG = `https://localhost:${gallogServer.address().port}/testuid`;

// 설치 스크립트 두 판: v1(그대로)과 v2(앱 js만 한 줄 다른 것). 받는 곳은 가짜 GitHub의 <판>과 <판>-mirror.
const pack = (name, distDir) => {
  const out = path.join(work, 'gh', name);
  execFileSync('python3', [path.join(here, 'pack-web.py'), distDir, path.join(here, 'src/jsMain/resources/recap-header.txt'),
    path.join(out, 'dccleaner.user.js'), 'userscript-test', `${GH}/${name},${GH}/${name}-mirror`], { stdio: 'ignore' });
  fs.cpSync(out, path.join(work, 'gh', `${name}-mirror`), { recursive: true });
  const code = fs.readFileSync(path.join(out, 'dccleaner.user.js'), 'utf8');
  const body = JSON.parse(code.match(/const BODY = (\{[\s\S]*?\n\});/)[1]);
  return { code, body, gz: k => fs.statSync(path.join(out, `dccleaner-body-${k}.gz`)).size };
};
const v1 = pack('v1', dist);
const dist2 = path.join(work, 'dist2');
fs.cpSync(dist, dist2, { recursive: true });
fs.appendFileSync(path.join(dist2, 'dccleaner-web.js'), '\n// v2\n');
const v2 = pack('v2', dist2);
const old = oldScript ? fs.readFileSync(oldScript, 'utf8') : null;
const wasmKeys = Object.keys(v1.body.files).filter(k => v1.body.files[k][0] === 'application/wasm');

// Userscripts 흉내: GM 저장소(이 컨텍스트 안에서 유지)와, 스크립트를 Function으로 콘텐츠 쪽에 돌리기.
const GM_SHIM = `window.__gmStore = JSON.parse(localStorage.getItem('__gm') || '{}');
window.__testGM = {
  getValue: async (k, d) => k in __gmStore ? __gmStore[k] : d,
  setValue: async (k, v) => { __gmStore[k] = v; localStorage.setItem('__gm', JSON.stringify(__gmStore)); },
  deleteValue: async k => { delete __gmStore[k]; localStorage.setItem('__gm', JSON.stringify(__gmStore)); },
  xmlHttpRequest: d => { setTimeout(() => d.onerror && d.onerror({}), 0); return { abort() {} }; },
};`;
let browser = await webkit.launch();
const logs = [];
const newContext = async () => {
  const ctx = await browser.newContext({ ignoreHTTPSErrors: true, viewport: { width: 390, height: 844 } });
  await ctx.route('**/*', r => /^(blob:|data:)?https:\/\/localhost:|^data:/.test(r.request().url()) ? r.continue() : r.abort());
  await ctx.addInitScript(GM_SHIM);
  // 로더·앱 기록과 페이지 오류를 보인다(실패하면 원인 찾기용).
  ctx.on('page', p => {
    p.on('console', m => { if (/\[dcc\]/.test(m.text())) logs.push(m.text()); if (process.env.VERBOSE || /\[dcc\]/.test(m.text())) console.log('  ·', m.text().slice(0, 300)); });
    p.on('pageerror', e => console.log('  ! 페이지 오류', String(e).slice(0, 300)));
  });
  return ctx;
};
// 갤로그를 열고 스크립트를 돌린다(@run-at document-end). 스크립트 실행 시간(ms)을 돌려준다.
async function visit(page, code) {
  await page.goto(GALLOG);
  return page.evaluate(code => { const t = performance.now(); Function('{GM}', code)({ GM: window.__testGM }); return performance.now() - t; }, code);
}
const label = page => page.$eval('#dcc-open', b => b.textContent);
// 버튼 상태 화면(폰 폭)을 남긴다: 화면 점검용.
const shots = path.join(work, 'shots');
fs.mkdirSync(shots);
const shot = (page, name) => page.screenshot({ path: path.join(shots, name + '.png') });
const ready = page => page.waitForFunction(() => window.__dccReady === true, null, { timeout: 30000 });
// 버튼 → 앱 첫 화면까지 ms와 받은 바이트.
async function openApp(page) {
  const b0 = gh.bytes;
  const t = Date.now();
  await page.click('#dcc-open');
  await ready(page);
  return { ms: Date.now() - t, bytes: gh.bytes - b0 };
}
// 버튼이 실패 글자로 바뀔 때까지 기다린다(앱은 시작하지 않아야 한다).
async function openFails(page, text) {
  const b0 = gh.bytes;
  await page.click('#dcc-open');
  await page.waitForFunction(t => document.getElementById('dcc-open').textContent.includes(t) && !document.getElementById('dcc-open').disabled, text, { timeout: 30000 });
  assert.equal(await page.evaluate(() => !!document.getElementById('dcc-app') || window.__dccReady === true), false, '앱이 시작되면 안 된다');
  return gh.bytes - b0;
}
const storedKeys = page => page.evaluate(() => new Promise((res, rej) => {
  const r = indexedDB.open('dccleaner-body', 1);
  r.onupgradeneeded = () => r.result.createObjectStore('files');
  r.onsuccess = () => { const q = r.result.transaction('files').objectStore('files').getAllKeys(); q.onsuccess = () => { r.result.close(); res(q.result.sort()); }; };
  r.onerror = () => rej(r.error);
}));
// 디시 페이지 스크립트처럼 저장분을 바꿔치기한다.
const tamperStored = (page, key, text) => page.evaluate(([key, text]) => new Promise(res => {
  const r = indexedDB.open('dccleaner-body', 1);
  r.onsuccess = () => { const t = r.result.transaction('files', 'readwrite'); t.objectStore('files').put(new TextEncoder().encode(text).buffer, key); t.oncomplete = () => { r.result.close(); res(); }; };
}), [key, text]);
// WebKit 프로세스 전체 메모리(RSS 합, MB). 읽기만 한다.
const rssMb = () => Math.round(execFileSync('ps', ['-axo', 'rss=,command=']).toString().split('\n')
  .filter(l => l.includes('ms-playwright/webkit')).reduce((s, l) => s + Number(l.trim().split(/\s+/)[0]), 0) / 1024);
const results = [];
const note = (name, data) => { results.push({ name, ...data }); console.log(name, JSON.stringify(data)); };
const sortedKeys = body => Object.keys(body.files).sort();
const total = body => Object.keys(body.files).reduce((s, k) => s + body.files[k][1], 0);

// 1) 첫 열기(받기 → 저장 → 실행), 2) 두 번째 열기(저장분, 받기 0)
{
  const ctx = await newContext();
  let page = await ctx.newPage();
  const exec = await visit(page, v1.code);
  const first = await openApp(page);
  assert.equal(first.bytes, total(v1.body), '첫 열기는 본체 전부를 한 번 받는다');
  assert.deepEqual(await storedKeys(page), sortedKeys(v1.body));
  note('첫 열기', { 스크립트_ms: +exec.toFixed(1), 버튼에서_앱_ms: first.ms, 받은_바이트: first.bytes });
  await page.close();
  page = await ctx.newPage();
  const exec2 = await visit(page, v1.code);
  const second = await openApp(page);
  assert.equal(second.bytes, 0, '두 번째는 저장분을 쓴다');
  note('두 번째 열기', { 스크립트_ms: +exec2.toFixed(1), 버튼에서_앱_ms: second.ms, 받은_바이트: second.bytes });

  // 3) 저장분 바꿔치기(디시 페이지 스크립트가 고친 경우): 그 파일만 지우고 다시 받아 연다. 바꾼 js는 돌지 않는다.
  await page.close();
  page = await ctx.newPage();
  await page.goto(GALLOG);
  await tamperStored(page, v1.body.js, 'window.__evil = 1;');
  await tamperStored(page, wasmKeys[0], 'not wasm');
  await visit(page, v1.code);
  const healed = await openApp(page);
  assert.equal(healed.bytes, v1.gz(v1.body.js) + v1.gz(wasmKeys[0]), '틀린 두 파일만 다시 받는다');
  assert.equal(await page.evaluate(() => window.__evil), undefined, '바꿔치기한 js가 돌면 안 된다');
  note('저장분 바꿔치기', { 버튼에서_앱_ms: healed.ms, 받은_바이트: healed.bytes });

  // 4) 새 버전(v2, 앱 js만 다름): 바뀐 파일만 받고, 다 맞은 뒤 옛 js를 지운다.
  await page.close();
  page = await ctx.newPage();
  await visit(page, v2.code);
  const upd = await openApp(page);
  assert.equal(upd.bytes, v2.gz(v2.body.js), '바뀐 js 하나만 받는다');
  assert.deepEqual(await storedKeys(page), sortedKeys(v2.body), '옛 js는 지워진다');
  note('새 버전 교체', { 버튼에서_앱_ms: upd.ms, 받은_바이트: upd.bytes });
  await ctx.close();
}

// 4-1) 느린 연결(초당 약 1.25MB, 10Mbps)에서 첫 열기: 걸린 시간과 버튼에 보인 진행 글자.
{
  const ctx = await newContext();
  const page = await ctx.newPage();
  await visit(page, v1.code);
  gh.rate = 1.25e6;
  const seen = new Set();
  let shotTaken = null;
  const poll = setInterval(() => label(page).then(t => { seen.add(t); if (!shotTaken && /받는 중 .* [3-9]\d%$/.test(t)) shotTaken = shot(page, '받는-중'); }).catch(() => {}), 200);
  const r = await openApp(page);
  clearInterval(poll);
  await shotTaken;
  gh.rate = 0;
  const shown = [...seen].filter(t => t.includes('받는 중'));
  assert.ok(shown.length >= 3 && shown.every(t => /^처음 받는 중 · \d+%$/.test(t)), '받는 동안 진행률을 보인다: ' + shown.join(' | '));
  note('느린 연결 첫 열기', { 버튼에서_앱_ms: r.ms, 받은_바이트: r.bytes, 보인_글자_예: [shown[0], shown[shown.length - 1]] });
  await ctx.close();
}

// 5) 받은 파일의 해시가 틀림(두 받는 곳 모두 바꿔치기): 실행하지 않고 안내. 고쳐지면 다시 눌러 열린다.
{
  const ctx = await newContext();
  const page = await ctx.newPage();
  await visit(page, v1.code);
  gh.tamper.set(`dccleaner-body-${v1.body.js}.gz`, zlib.gzipSync('window.__evil = 1;'));
  await openFails(page, '받기 오류');
  await shot(page, '해시-불일치');
  assert.equal(await page.evaluate(() => window.__evil), undefined, '해시가 틀린 js는 돌면 안 된다');
  assert.equal((await storedKeys(page)).includes(v1.body.js), false, '틀린 파일은 저장하지 않는다');
  gh.tamper.clear();
  const retry = await openApp(page);
  assert.equal(retry.bytes, v1.gz(v1.body.js), '다시 누르면 못 받은 파일만 받는다');
  note('받은 해시 불일치 → 다시', { 다시_받은_바이트: retry.bytes });
  await ctx.close();
}

// 6) 오프라인: 안내 → 연결되면 다시 눌러 열림
{
  const ctx = await newContext();
  const page = await ctx.newPage();
  await visit(page, v1.code);
  await ctx.setOffline(true);
  await openFails(page, '받지 못했어요');
  await shot(page, '받기-실패');
  await ctx.setOffline(false);
  const r = await openApp(page);
  note('오프라인 → 다시', { 버튼에서_앱_ms: r.ms, 받은_바이트: r.bytes });
  await ctx.close();
}

// 7) 첫 받는 곳이 막힘(503): 둘째 받는 곳에서 받는다. 8) 한 파일만 둘 다 막힘: 실패 → 그 파일만 다시.
{
  const ctx = await newContext();
  let page = await ctx.newPage();
  gh.down.add('v1');
  await visit(page, v1.code);
  const m = await openApp(page);
  gh.down.clear();
  note('첫 받는 곳 막힘 → 둘째 곳', { 버튼에서_앱_ms: m.ms, 받은_바이트: m.bytes });
  await ctx.close();
  const ctx2 = await newContext();
  page = await ctx2.newPage();
  const f = `dccleaner-body-${wasmKeys[1]}.gz`;
  gh.down.add(f);
  await visit(page, v1.code);
  await openFails(page, '받지 못했어요');
  assert.deepEqual(await storedKeys(page), sortedKeys(v1.body).filter(k => k !== wasmKeys[1]), '받은 파일은 남겨 둔다');
  gh.down.clear();
  const again = await openApp(page);
  assert.equal(again.bytes, v1.gz(wasmKeys[1]), '실패한 파일만 다시 받는다');
  note('한 파일 실패 → 그 파일만 다시', { 다시_받은_바이트: again.bytes });
  await ctx2.close();
}

// 9) CORS가 없는 받는 곳: 브라우저가 막는다(GM.xmlHttpRequest로 돌아가지 않는다) → 안내.
{
  const ctx = await newContext();
  const page = await ctx.newPage();
  gh.cors = false;
  await visit(page, v1.code);
  await openFails(page, '받지 못했어요');
  gh.cors = true;
  note('CORS 없음 → 안내', {});
  await ctx.close();
}

// 9-1) 받는 곳이 앞부분만 주고 멈춤: 15초 동안 바이트가 안 오면 끊고 둘째 곳에서 받는다.
{
  const ctx = await newContext();
  const page = await ctx.newPage();
  gh.stall.add('v1');
  await visit(page, v1.code);
  const r = await openApp(page);
  unstall();
  assert.ok(r.ms >= 15000, '15초를 기다린 뒤 넘어간다: ' + r.ms);
  assert.equal(r.bytes, total(v1.body), '둘째 곳에서 전부 받는다');
  note('받는 곳 멈춤 → 15초 뒤 둘째 곳', { 버튼에서_앱_ms: r.ms });
  await ctx.close();
}

// 9-2) 저장소(IndexedDB)가 답을 안 함: 3초 뒤 저장 없이 메모리로 연다.
{
  const ctx = await newContext();
  const page = await ctx.newPage();
  await page.addInitScript(() => { indexedDB.open = () => ({}); });
  await visit(page, v1.code);
  const r = await openApp(page);
  assert.ok(r.ms >= 3000 && r.ms < 15000, '3초 뒤 메모리로 연다: ' + r.ms);
  assert.ok(logs.some(t => t.includes('저장소를 못 열어요: timeout')));
  note('저장소 멈춤 → 메모리로 열림', { 버튼에서_앱_ms: r.ms, 받은_바이트: r.bytes });
  await ctx.close();
}

// 9-3) 크기를 넘는 파일: 크게 풀리는 gzip(압축 폭탄)과 너무 큰 받기는 중간에 멈추고 실행하지 않는다.
{
  const ctx = await newContext();
  const page = await ctx.newPage();
  await visit(page, v1.code);
  const [, gzSize, rawSize] = v1.body.files[v1.body.js];
  const name = `dccleaner-body-${v1.body.js}.gz`;
  logs.length = 0;
  gh.tamper.set(name, zlib.gzipSync(Buffer.alloc(rawSize * 20)));
  await openFails(page, '받기 오류');
  assert.ok(logs.some(t => t.includes('(크기 넘음)')), '풀린 크기에서 멈춘다');
  gh.tamper.set(name, Buffer.alloc(Math.max(gzSize, rawSize) + 200000, 7));
  logs.length = 0;
  await openFails(page, '받기 오류');
  assert.ok(logs.some(t => /본체 받기 실패.*: size$/.test(t)), '받은 크기에서 멈춘다');
  gh.tamper.clear();
  assert.equal(await page.evaluate(() => window.__evil), undefined);
  const again = await openApp(page);
  assert.equal(again.bytes, v1.gz(v1.body.js), '고쳐지면 그 파일만 다시 받는다');
  note('크기 넘는 파일 거부', {});
  await ctx.close();
}

// 10) 예전 한 파일 스크립트(A) → 새 설치 스크립트(B): GM 값·갤로그 저장값 그대로, 이름·키 그대로.
if (old) {
  const ctx = await newContext();
  let page = await ctx.newPage();
  await visit(page, old);
  await openApp(page);
  await page.evaluate(() => { window.__testGM.setValue('probe', 'kept'); localStorage.setItem('dcc-pref:dark', 'true'); });
  await page.close();
  page = await ctx.newPage();
  await visit(page, v1.code);
  await openApp(page);
  assert.equal(await page.evaluate(() => window.__testGM.getValue('probe')), 'kept');
  assert.equal(await page.evaluate(() => localStorage.getItem('dcc-pref:dark')), 'true');
  assert.equal(await page.evaluate(() => getComputedStyle(document.getElementById('dcc-app')).backgroundColor), 'rgb(17, 17, 20)', '다크 설정이 이어진다');
  note('예전 → 새 이행', { 저장값: '그대로' });
  await ctx.close();
}

// 11) 지금 구조와 비교: 갤로그 페이지마다 스크립트 실행 시간·WebKit 메모리, 버튼 → 앱(같은 자리, 매번 새 브라우저).
async function compare(name, code, warm) {
  const rows = [];
  for (let i = 0; i < 3; i++) {
    await browser.close();
    browser = await webkit.launch();
    const ctx = await newContext();
    if (warm) { const p = await ctx.newPage(); await visit(p, code); await openApp(p); await p.close(); }
    const page = await ctx.newPage();
    await page.goto(GALLOG);
    await page.waitForTimeout(1500);
    const base = rssMb();
    const exec = await page.evaluate(code => { const t = performance.now(); Function('{GM}', code)({ GM: window.__testGM }); return performance.now() - t; }, code);
    await page.waitForTimeout(1500);
    const afterScript = rssMb();
    const o = await openApp(page);
    await page.waitForTimeout(2000);
    rows.push({ exec, scriptMb: afterScript - base, openMs: o.ms, appMb: rssMb() - base, bytes: o.bytes });
    await ctx.close();
  }
  const med = k => rows.map(r => r[k]).sort((a, b) => a - b)[1];
  note(name, { 스크립트_크기_KB: Math.round(code.length / 1024), 스크립트_ms: +med('exec').toFixed(1), 스크립트_뒤_메모리_MB: med('scriptMb'),
    버튼에서_앱_ms: med('openMs'), 앱_뒤_메모리_MB: med('appMb'), 받은_바이트: med('bytes') });
}
if (old) await compare('비교: 예전 한 파일', old, false);
await compare('비교: 새 설치(저장분 있음)', v1.code, true);
await compare('비교: 새 설치(처음, 받기 포함)', v1.code, false);

await browser.close();
ghServer.close();
gallogServer.close();
fs.writeFileSync(path.join(work, 'results.json'), JSON.stringify(results, null, 1));
console.log('모두 통과 ·', path.join(work, 'results.json'));
