// Sprawdza „Badaj odtwarzacz strony” (`player_probe*.js`). Bez Firefoksa działają tylko testy reguł.
// FIREFOX=/ścieżka/do/firefox node tests/logs/verify-player-probe.cjs   (potrzebny też ffmpeg)
const assert = require('assert');
const crypto = require('crypto');
const fs = require('fs');
const http = require('http');
const net = require('net');
const os = require('os');
const path = require('path');
const { spawn, execFileSync } = require('child_process');
const EXT = path.join(__dirname, '../../app/src/main/assets/clint-ext');
const K = require(path.join(EXT, 'player_kinds.js'));
const P = require(path.join(EXT, 'player_probe.js'));
const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

// --- Rozpoznawanie danych ---
const bytes = (text, size) => { const b = Buffer.alloc(size || text.length); b.write(text, 'latin1'); return new Uint8Array(b); };
const tsBytes = (size) => { const b = Buffer.alloc(size, 0x11); for (let i = 0; i < size; i += 188) b[i] = 0x47; return b; };
const noise = (size) => crypto.createHash('shake256', { outputLength: size }).update('x').digest();
assert.strictEqual(K.kindOf(bytes('\xEF\xBB\xBF#EXTM3U\n')), 'hls');
assert.strictEqual(K.kindOf(bytes('<?xml version="1.0"?>\n<MPD type="static">')), 'dash');
assert.strictEqual(K.kindOf(bytes('\0\0\0\x18ftypmp42', 50)), 'mp4');
assert.strictEqual(K.kindOf(new Uint8Array(tsBytes(1000))), 'ts');
const masked = Buffer.concat([Buffer.from([0x89, 0x50, 0x4E, 0x47, 13, 10, 26, 10]), Buffer.alloc(60), tsBytes(1000)]);
assert.strictEqual(K.kindOf(new Uint8Array(masked)), 'image+ts');
assert.strictEqual(K.kindOf(new Uint8Array(noise(8192))), '?');
assert.strictEqual(K.kindOf(bytes('{"file":"#EXTM3U\\n#EXTINF:4,"}')), 'text+hls');
assert.strictEqual(K.kindOf(bytes('{"a":1,"b":"zwykła odpowiedź"}')), 'text');
assert(K.protectedMp4(bytes('\0\0\0\x18ftypiso6....encv....sinf....')) && !K.protectedMp4(bytes('\0\0\0\x18ftypiso6....avc1....')));
const facts = K.listFacts('hls', '#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI="https://tajne.pl/k?token=1"\n#EXTINF:4.5,\nhttps://tajne.pl/1.ts\n#EXTINF:4.5,\nblob:x\n', false);
assert.deepStrictEqual([facts.parts, facts.seconds, facts.key, facts.keyAt, facts.at], [2, 9, 'AES-128', 'http', 'http']);
assert(!JSON.stringify(facts).includes('tajne'));
// Listy jakości wpisane w główną jako data: (base64 i zwykły tekst).
const inside = '#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI="https://tajne.pl/k?token=1"\n#EXTINF:4,\nhttps://tajne.pl/1.ts?t=1\n#EXT-X-ENDLIST';
const outer = K.listFacts('hls', '#EXTM3U\n#EXT-X-STREAM-INF:RESOLUTION=1920x1080\ndata:application/x-mpegurl;base64,' + Buffer.from(inside).toString('base64') + '\n#EXT-X-STREAM-INF:RESOLUTION=854x480\ndata:,' + encodeURIComponent(inside.replace(/https:..tajne.pl./g, '')), false);
assert.deepStrictEqual(outer.inner.map((l) => [l.parts, l.end, l.at, l.key, l.keyAt, l.query, l.hosts, l.keys]), [[1, true, 'http', 'AES-128', 'http', true, 1, 1], [1, true, 'względny', 'AES-128', 'względny', false, 0, 1]]);
assert(!JSON.stringify(outer).includes('tajne'));
assert.strictEqual(K.listFacts('hls', '#EXTM3U\n#EXT-X-KEY:METHOD=NONE\n#EXTINF:4,\n1.ts', false).key, '');

// --- Ocena ---
const MB = 1024 * 1024;
const judge = (page, responses, more) => {
  const n = P.newNet();
  (responses || []).forEach((r, i) => P.addResponse(n, Object.assign({ bytes: MB, file: 'f' + i, range: false }, r)));
  if (more && more.net) n.lists.push(...more.net);
  return P.judge(P.clean({ page, videos: (more && more.videos) || [], locked: !!(more && more.locked) }), n);
};
const mse = (extra) => Object.assign({ sources: 1, buffers: [{ mime: 'video/mp4; codecs="avc1.4d401f"', n: 5, bytes: 4 * MB, kinds: ['mp4'] }] }, extra);
const four = (kind) => [1, 2, 3, 4].map(() => ({ kind }));
const pair = (r) => [r.grade, r.enc];
assert.deepStrictEqual(pair(judge({}, four('?'))), ['', ''], 'bez odtwarzania nie ma oceny ani wniosku o szyfrowaniu');
assert.deepStrictEqual(pair(judge(mse(), four('?'))), ['E', 'unknown'], 'nierozpoznany format to nie szyfrowanie');
assert.deepStrictEqual(pair(judge(mse({ decrypt: { n: 1, bytes: 64, name: 'AES-CBC' } }), four('?'))), ['E', 'unknown'], 'drobne odszyfrowanie nie dotyczy filmu');
assert.deepStrictEqual(pair(judge(mse({ decrypt: { n: 4, bytes: 4 * MB, name: 'AES-CBC' } }), four('?'))), ['E', 'page']);
assert.deepStrictEqual(pair(judge(mse({ lists: [{ kind: 'hls', key: 'AES-128', keyAt: 'http' }] }), four('?'))), ['D', 'list']);
assert.deepStrictEqual(pair(judge(mse({ lists: [{ kind: 'hls', key: 'AES-128', keyAt: 'blob' }] }), four('?'))), ['E', 'list']);
assert.deepStrictEqual(pair(judge(mse(), [{ kind: 'ts' }])), ['F', 'none']);
assert.deepStrictEqual(pair(judge(mse(), [])), ['F', 'unknown']);
// Regresja z telefonu (0.9.99): serwer nie podał rozmiaru, a nierozpoznane części znikały i wychodziło fałszywe F.
const unsized = four('?').map((r) => Object.assign(r, { bytes: 8192, seen: 8192, looked: true, unsized: true }));
assert.deepStrictEqual(pair(judge(mse(), unsized)), ['E', 'unknown'], 'brak rozmiaru to nie brak danych ani szyfrowanie');
assert.deepStrictEqual(pair(judge(mse(), [{ kind: '?', bytes: 900, seen: 900, looked: true, unsized: true }])), ['F', 'unknown'], 'drobna odpowiedź to nie film');
assert.deepStrictEqual(pair(judge(mse(), four('mp4').map((r) => Object.assign(r, { file: 'jeden', range: true })))), ['G', 'none']);
assert.deepStrictEqual(pair(judge(mse({ buffers: [{ mime: 'video/mp4', n: 1, bytes: 9, kinds: ['mp4'], locked: true }] }), four('mp4'))), ['H', 'drm']);
// Strona może podrobić zgłoszenie. Przechodzą tylko znane pola.
const forged = JSON.stringify(P.clean({ page: { sources: 'https://tajne.pl', buffers: [{ mime: 'https://tajne.pl', kinds: ['tajne'] }], keys: ['tajne'], blobs: { tajne: 1 }, lists: [{ key: 'tajne.pl', keyAt: 'tajne', at: 'tajne', heights: ['tajne'] }], decrypt: { name: 'tajne' } }, videos: [{ src: 'tajne', w: 'tajne' }], tajne: 1 }));
assert(!forged.includes('tajne'), forged);
console.log('OK: rozpoznawanie danych, listy i oceny');

const FIREFOX = process.env.FIREFOX;
if (!FIREFOX) { console.log('Pominięto próbę w przeglądarce: podaj FIREFOX=/ścieżka/do/firefox'); process.exit(0); }

// --- Prawdziwa przeglądarka ---
const work = fs.mkdtempSync(path.join(os.tmpdir(), 'player-'));
const film = path.join(work, 'film.mp4');
execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'lavfi', '-i', 'testsrc=s=640x360:r=25:d=40', '-c:v', 'libvpx-vp9', '-b:v', '900k', '-minrate', '900k', '-g', '50', '-deadline', 'realtime', '-cpu-used', '8', '-movflags', '+frag_keyframe+empty_moov+default_base_moof', film]);
const whole = fs.readFileSync(film);
const pieces = [];
for (let at = 0, from = 0; at < whole.length;) {
  const size = whole.readUInt32BE(at), name = whole.toString('latin1', at + 4, at + 8);
  if (name === 'moof' || name === 'mfra') { pieces.push(whole.subarray(from, at)); from = at; if (name === 'mfra') break; }
  at += size;
  if (at >= whole.length) pieces.push(whole.subarray(from));
}
const KEY = Buffer.from('0123456789abcdef'), IV = Buffer.alloc(16);
const encrypt = (b) => { const c = crypto.createCipheriv('aes-128-cbc', KEY, IV); return Buffer.concat([c.update(b), c.final()]); };
const shapes = { mp4: (b) => b, ts: (b) => tsBytes(b.length), xor: (b) => Buffer.from(b.map((x) => x ^ 0x5A)), aes: encrypt };

const posts = [];
const playlist = (key) => '#EXTM3U\n#EXT-X-TARGETDURATION:2\n' + (key ? '#EXT-X-KEY:METHOD=AES-128,URI="/klucz?token=tajne"\n' : '') + pieces.slice(1).map((_, i) => `#EXTINF:2.0,\n/czesc/ts/${i + 1}?token=tajne\n`).join('') + '#EXT-X-ENDLIST\n';
// Strona udaje kolejne sposoby dostarczania filmu. `gotowe` niesie dane MP4 tam, gdzie prawdziwa strona przepakowałaby TS.
const PLAYER = `<!doctype html><title>tajne</title><video id=v muted></video><script src=/gotowe.js></script><script>
(async () => {
  const q = new URLSearchParams(location.search), shape = q.get('s'), list = q.get('l'), v = document.getElementById('v');
  const t0 = performance.now(); window.bledy = []; onerror = (m) => bledy.push(String(m)); onunhandledrejection = (e) => bledy.push(String(e.reason));
  v.addEventListener('playing', () => { window.start = performance.now() - t0; }, { once: true });
  const hash = async (b) => Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', b))).slice(0, 8).join();
  if (q.get('drm')) { const a = await navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{ initDataTypes: ['cenc'], videoCapabilities: [{ contentType: 'video/mp4; codecs="vp09.00.10.08"' }] }]); await v.setMediaKeys(await a.createMediaKeys()); }
  if (list === 'net') await (await fetch('/lista?token=tajne')).text();
  if (list === 'json') await (await fetch('/dane')).json();
  if (list === 'data') URL.createObjectURL(new Blob(['#EXTM3U\\n#EXT-X-STREAM-INF:RESOLUTION=640x360\\ndata:application/vnd.apple.mpegurl;base64,' + await (await fetch('/tekst')).text() + '\\n']));
  if (/^blob/.test(list)) { const u = URL.createObjectURL(new Blob([await (await fetch('/tekst' + (list === 'blobkey' ? 'klucz' : ''))).text()].map((t) => atob(t)), { type: '' })); await (await fetch(u)).text(); }
  const key = shape === 'aes' ? await crypto.subtle.importKey('raw', new TextEncoder().encode('0123456789abcdef'), 'AES-CBC', false, ['decrypt']) : null;
  const ms = new MediaSource(); v.src = URL.createObjectURL(ms); await new Promise((r) => ms.onsourceopen = r);
  const sb = ms.addSourceBuffer('video/mp4; codecs="vp09.00.10.08"');
  window.zgodne = 0;
  for (let i = 0; i < GOTOWE.length; i++) {
    const ready = Uint8Array.from(atob(GOTOWE[i]), (c) => c.charCodeAt(0)); let out = ready;
    if (shape) {
      const u = location.origin + '/czesc/' + shape + '/' + i + '?token=tajne' + (q.get('cz') ? '&cz=1' : '');
      const load = async (u) => { const r = await fetch(u); return [await r.arrayBuffer(), r.headers.get('x-skrot')]; };
      if (q.get('w')) window.W = window.W || new Worker(URL.createObjectURL(new Blob(['const load = ' + load + '; onmessage = async (e) => postMessage(await load(e.data));'], { type: 'text/javascript' })));
      let [got, skrot] = q.get('w') ? await new Promise((k) => { W.onmessage = (e) => k(e.data); W.postMessage(u); }) : await load(u);
      if (await hash(got) === skrot) zgodne++;
      if (shape === 'mp4') out = got; if (shape === 'xor') out = new Uint8Array(got).map((x) => x ^ 0x5A);
      if (shape === 'aes') out = await crypto.subtle.decrypt({ name: 'AES-CBC', iv: new Uint8Array(16) }, key, got);
    }
    sb.appendBuffer(out); await new Promise((r) => sb.onupdateend = r);
    if (i === 1) { v.playbackRate = 4; v.play(); }
  }
  ms.endOfStream(); window.wszystko = true;
})();</script>`;
const server = http.createServer((req, res) => {
  const [name] = req.url.split('?');
  if (req.method === 'POST') { let b = ''; req.on('data', (p) => { b += p; }).on('end', () => { posts.push(JSON.parse(b)); res.end(); }); return; }
  const reply = (body, type, more) => { res.writeHead(200, Object.assign({ 'content-type': type || 'text/html; charset=utf-8', 'cache-control': 'no-store', 'content-length': Buffer.byteLength(body) }, more)); res.end(body); };
  const part = /^\/czesc\/(\w+)\/(\d+)$/.exec(name);
  // cz=1: bez rozmiaru, tak jak serwer PervTube na telefonie.
  if (part && /cz=1/.test(req.url)) { const b = shapes[part[1]](pieces[+part[2]]); res.writeHead(200, { 'content-type': 'application/octet-stream', 'cache-control': 'no-store', 'x-skrot': Array.from(crypto.createHash('sha256').update(b).digest()).slice(0, 8).join() }); for (let i = 0; i < b.length; i += 30000) res.write(b.subarray(i, i + 30000)); return res.end(); }
  if (part) { const b = shapes[part[1]](pieces[+part[2]]); return reply(b, 'application/octet-stream', { 'x-skrot': Array.from(crypto.createHash('sha256').update(b).digest()).slice(0, 8).join() }); }
  if (name === '/gotowe.js') return reply('var GOTOWE = ' + JSON.stringify(pieces.map((p) => p.toString('base64'))), 'text/javascript');
  if (name === '/film') return reply(PLAYER);
  if (name === '/ramka') return reply(`<iframe allow=autoplay src="http://ramka.localhost:${server.address().port}/film?${req.url.split('?')[1]}"></iframe>`);
  if (name === '/lista') return reply(playlist(), 'application/vnd.apple.mpegurl');
  // Lista zakodowana, żeby w sieci nie było jej widać.
  if (name === '/tekst') return reply(Buffer.from(playlist()).toString('base64'), 'text/plain');
  if (name === '/tekstklucz') return reply(Buffer.from(playlist(true)).toString('base64'), 'text/plain');
  if (name === '/dane') return reply(JSON.stringify({ zrodlo: playlist() }), 'application/json');
  if (name === '/plik') return reply('<video muted autoplay src=/plik.mp4?token=tajne></video>');
  if (name === '/plik.mp4') {
    const range = /bytes=(\d+)-(\d*)/.exec(req.headers.range || ''); if (!range) return reply(whole, 'video/mp4', { 'accept-ranges': 'bytes' });
    const from = +range[1], to = range[2] ? +range[2] : whole.length - 1;
    res.writeHead(206, { 'content-type': 'video/mp4', 'content-range': `bytes ${from}-${to}/${whole.length}`, 'content-length': to - from + 1 }); return res.end(whole.subarray(from, to + 1));
  }
  if (name === '/odmowa') return reply('<video></video><script>fetch("/zakaz?token=tajne");fetch("/zakaz")</script>');
  if (name === '/pusta') return reply('<p>nic');
  res.writeHead(name === '/zakaz' ? 403 : 404); res.end();
});

/** Najprostszy klient Marionette: polecenie i odpowiedź po kolei. */
function marionette(port) {
  const socket = net.connect(port, '127.0.0.1');
  let buffer = Buffer.alloc(0), id = 0;
  const waiting = new Map();
  socket.on('error', () => {});
  socket.on('data', (part) => {
    buffer = Buffer.concat([buffer, part]);
    for (;;) {
      const colon = buffer.indexOf(':');
      if (colon < 0) return;
      const size = Number(buffer.subarray(0, colon));
      if (buffer.length < colon + 1 + size) return;
      const message = JSON.parse(buffer.subarray(colon + 1, colon + 1 + size));
      buffer = buffer.subarray(colon + 1 + size);
      if (!Array.isArray(message)) continue;
      const call = waiting.get(message[1]);
      waiting.delete(message[1]);
      if (message[2]) call.reject(new Error(JSON.stringify(message[2]).slice(0, 400)));
      else call.resolve(message[3]);
    }
  });
  return (name, params) => new Promise((resolve, reject) => {
    waiting.set(++id, { resolve, reject });
    const text = JSON.stringify([0, id, name, params || {}]);
    socket.write(Buffer.byteLength(text) + ':' + text);
  });
}

(async () => {
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const port = server.address().port, mport = 3500 + Math.floor(Math.random() * 500);
  const profile = path.join(work, 'profile'), own = path.join(work, 'own');
  fs.mkdirSync(profile); fs.mkdirSync(own);
  fs.writeFileSync(path.join(profile, 'user.js'), `user_pref("marionette.port", ${mport});user_pref("network.proxy.type", 0);user_pref("media.autoplay.default", 0);user_pref("media.eme.enabled", true);\n`);
  ['player_kinds.js', 'player_probe.js', 'player_probe_page.js', 'player_probe_relay.js', 'manifest_reader.js'].forEach((n) => fs.copyFileSync(path.join(EXT, n), path.join(own, n)));
  fs.writeFileSync(path.join(own, 'manifest.json'), JSON.stringify({ manifest_version: 2, name: 'proba', version: '1', browser_specific_settings: { gecko: { id: 'test@browserg' } },
    permissions: ['webRequest', 'webRequestBlocking', 'tabs', 'scripting', '<all_urls>'], background: { scripts: ['manifest_reader.js', 'player_kinds.js', 'player_probe.js', 'bg.js'] } }));
  // Obok działa prawdziwy czytnik list BrowserG na tych samych odpowiedziach.
  fs.writeFileSync(path.join(own, 'bg.js'), `var send = function (m) { fetch("http://127.0.0.1:${port}/", { method: "POST", body: JSON.stringify(m) }); };
    browser.webRequest.onHeadersReceived.addListener(function (d) { if (/czesc|lista/.test(d.url)) ClintManifestReader.read(browser.webRequest.filterResponseData(d.requestId), function () { send({ reader: true }); }, function () { send({ reader: false }); }); return {}; }, { urls: ["<all_urls>"] }, ["blocking", "responseHeaders"]);
    browser.webRequest.onBeforeRequest.addListener(function (d) { if (/wlacz/.test(d.url)) ClintPlayerProbe.start(send); if (/koniec/.test(d.url)) ClintPlayerProbe.stop(); return {}; }, { urls: ["*://ster.localhost/*"] });`);
  const firefox = spawn(FIREFOX, ['--marionette', '--headless', '--no-remote', '--profile', profile], { stdio: 'ignore', env: Object.assign({}, process.env, { MOZ_DISABLE_CONTENT_SANDBOX: '1', HOME: work }) });
  let failed = null;
  try {
    for (let i = 0; i < 60; i++) {
      if (await new Promise((resolve) => { const s = net.connect(mport, '127.0.0.1', () => { s.destroy(); resolve(true); }).on('error', () => resolve(false)); })) break;
      await wait(500);
    }
    const run = marionette(mport);
    await run('WebDriver:NewSession', { capabilities: { alwaysMatch: {} } });
    await run('Addon:Install', { path: own, temporary: true });
    await wait(500);
    const go = (host, where) => run('WebDriver:Navigate', { url: `http://${host}.localhost:${port}${where}` });
    const evaluate = async (script) => (await run('WebDriver:ExecuteScript', { script: 'const w = window.wrappedJSObject || window; ' + script, args: [] })).value;
    const until = async (check, ms) => { for (let t = 0; t < ms; t += 100) { const v = await check(); if (v) return v; await wait(100); } return null; };
    const startTimes = async (n) => { const out = []; for (let i = 0; i < n; i++) { await go('strona', '/film?s=mp4&l=net'); out.push(await until(() => evaluate('return w.start || 0'), 6000)); } return out.sort((a, b) => a - b)[n >> 1]; };

    await go('strona', '/pusta');
    const nameOf = 'return [typeof w.__browsergPlayerKinds, String(w.URL.createObjectURL), Object.getOwnPropertyDescriptor(w.URL, "createObjectURL").value.name].join("|")';
    const off = await startTimes(9);
    assert.strictEqual(posts.filter((p) => p.k).length, 0, 'wyłączone nic nie wysyła');

    await go('ster', '/wlacz');
    assert(await until(() => posts.some((p) => p.playersOn), 5000), 'badanie nie ruszyło: ' + JSON.stringify(posts));
    const on = await startTimes(9);

    // [adres, ocena, szyfrowanie, w ramce, ile części ma przyjść bez zmian]
    const cases = [
      ['/film?s=mp4&l=net', 'A', 'none'], ['/film?s=ts&l=blob', 'B', 'none'], ['/ramka?s=ts&l=blob', 'B', 'none', true], ['/film?s=ts', 'C', 'none'],
      ['/film?s=ts&l=json', 'C', 'none'], ['/film?s=aes&l=blobkey', 'D', 'list'], ['/film?s=xor', 'E', 'unknown'], ['/film?s=aes', 'E', 'page'],
      ['/film', 'F', 'unknown'], ['/plik', 'G', 'unknown'], ['/film?s=mp4&drm=1', 'H', 'drm'], ['/film?s=xor&cz=1', 'E', 'unknown'], ['/ramka?s=aes&cz=1&w=1&l=data', 'E', 'page', true], ['/film?s=ts&cz=1', 'C', 'none'], ['/odmowa', '', '']
    ];
    const seen = [];
    for (const [where, , , inFrame] of cases) {
      await go('strona', where);
      if (/film/.test(where)) await until(() => evaluate('return !!w.wszystko'), 9000);
      await wait(inFrame ? 5000 : 3500);
      const state = /film/.test(where) ? await evaluate('return [w.zgodne, w.bledy.join()]') : null;
      const from = posts.length;
      await go('strona', '/pusta');
      const last = await until(() => posts.slice(from).flatMap((p) => p.players || []).find((p) => p.final), 3000);
      seen.push({ where, last, state });
    }
    if (process.env.SHOW) fs.writeFileSync(process.env.SHOW, JSON.stringify(seen, null, 1));
    cases.forEach(([where, grade, enc, inFrame], i) => {
      const { last, state } = seen[i];
      const frame = last && last.frames[0];
      if (!grade) { assert(last && !last.frames.length && last.errors[403] === 2 && last.player, where + ': ' + JSON.stringify(last)); return; }
      assert(frame, where + ': brak wyniku ' + JSON.stringify(last));
      assert.deepStrictEqual([frame.grade, frame.enc, frame.frame], [grade, enc, !!inFrame], where + ': ' + JSON.stringify(frame));
      if (state) assert.deepStrictEqual(state, [/s=/.test(where) ? pieces.length : 0, ''], where + ': dane albo błędy strony ' + state);
      console.log('  ' + where + ' → ' + frame.grade + ', ' + frame.enc);
    });
    assert(seen[4].last.frames[0].lists.some((l) => l.from === 'text' && l.parts > 0), 'lista w JSON');
    assert(seen[1].last.frames[0].lists[0].parts === pieces.length - 1 && seen[1].last.frames[0].blobs.hls === 1);
    const like = seen.find((s) => /cz=1&w=1/.test(s.where)).last.frames[0];
    assert(like.net.unsized >= pieces.length - 1 && like.net.fromPage === 0, 'części z workera bez rozmiaru: ' + JSON.stringify(like.net));
    assert(like.lists.some((l) => l.from === 'data' && l.parts === pieces.length - 1 && l.end), 'lista data: w głównej');
    assert.strictEqual(seen.find((s) => s.where === '/film?s=xor&cz=1').last.frames[0].net.fromPage, pieces.length - 1);
    assert(posts.some((p) => p.reader === true) && posts.some((p) => p.reader === false), 'czytnik list działa obok');
    assert(!/tajne|localhost|token|czesc/.test(JSON.stringify(posts)), 'adresy nie mogą wyjść ze strony');
    // Podmianę widać po braku nazwy w tekście funkcji. Świadomie jej nie maskujemy.
    assert(/^undefined\|function[^{]*\{\s*\[native code\]\s*\}\|createObjectURL$/.test(await evaluate(nameOf)), 'nazwa pomocnicza została na stronie');

    // Obiekty z innej ramki i dokument napisany od nowa.
    const from = posts.length;
    await go('strona', '/pusta?2');
    await evaluate(`const s = w.document.createElement("script"); s.textContent = 'var f = document.createElement("iframe"); document.body.append(f); var g = f.contentWindow; document.open(); document.write("<p>od nowa"); document.close(); URL.createObjectURL(new g.Blob(["#EXTM3U\\\\n#EXTINF:4,\\\\n1.ts\\\\n"])); URL.createObjectURL(new g.MediaSource());'; w.document.body.append(s);`);
    const cross = await until(() => posts.slice(from).flatMap((p) => p.players || []).flatMap((p) => p.frames).find((f) => f.sources === 1 && f.blobs.hls === 1), 7000);
    assert(cross, 'obiekty z innej ramki: ' + JSON.stringify(posts.slice(from)));

    // Po wyłączeniu nowe strony są czyste.
    await go('ster', '/koniec');
    await wait(500);
    const before = posts.filter((p) => p.k).length;
    await go('strona', '/film?s=mp4&l=net');
    await wait(4000);
    assert.strictEqual(posts.filter((p) => p.k).length, before);
    console.log(`Start filmu, mediana z 9 wczytań: bez badania ${Math.round(off)} ms, z badaniem ${Math.round(on)} ms`);
    assert(on - off <= 200, 'badanie opóźnia start');
    console.log('OK: badanie odtwarzacza w Firefoksie');
  } catch (e) { failed = e; }
  firefox.kill('SIGKILL');
  server.close();
  await wait(300);
  fs.rmSync(work, { recursive: true, force: true });
  if (failed) { console.error(failed); process.exit(1); }
  process.exit(0);
})();
