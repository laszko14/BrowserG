// Sprawdza skaner filmów (cała strona i same zmiany), wykrywanie dolnego paska i łączenie skryptów stron.
// node tests/page-scripts/verify-page-scripts.cjs   (potrzebny Playwright)
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');
const read = (f) => fs.readFileSync(path.join(__dirname, '../../app/src/main/assets/JavaScript', f), 'utf8');
const runtime = read('clint_runtime.js');
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

const scanner = `var W = window, found = [], fulls = 0;
  function shadowOf(e) { return e.shadowRoot; }
  function post(m) { m.items.forEach(function (i) { found.push(i.u.split("/").pop()); }); }
  var realAll = document.querySelectorAll.bind(document);
  document.querySelectorAll = function (s) { if (s === "a[href]") fulls++; return realAll(s); };
  ${read('media_scanner.js')}
  mediaScan({ full: false });`;

// Każda zmiana ma dać dokładnie te pliki, które znalazłby przegląd całej strony.
const changes = [
  ['link', `add('<div><p><a href="/f/link.mp4?x=1">a</a></p></div>')`, ['link.mp4?x=1']],
  ['zwykłe linki', `add('<a href="/film-mp4/1">a</a><a href="/x.html?f=.mp4x">b</a>')`, []],
  ['sam element', `var a = document.createElement('a'); a.href = '/f/sam.m3u8'; document.body.append(a)`, ['sam.m3u8']],
  ['src później', `document.getElementById('v').setAttribute('src', '/f/pozniej.mp4')`, ['pozniej.mp4']],
  ['href później', `document.getElementById('a').href = '/f/href.webm'`, ['href.webm']],
  ['dane', `add('<div data-setup=\\'{"src":"https://c.pl/f/dane.mp4"}\\'></div>')`, ['dane.mp4']],
  ['data-src', `add('<source data-src="/f/leniwy.mp4">')`, ['leniwy.mp4']],
  ['napisy', `add('<video><track kind="captions" src="/f/pl.vtt"></video>')`, ['pl.vtt']],
  ['meta', `var m = document.createElement('meta'); m.setAttribute('property', 'og:video'); m.content = '/f/meta'; document.head.append(m)`, ['meta']],
  ['skrypt', `var s = document.createElement('script'); s.type = 'application/json'; s.textContent = '{"u":"https://c.pl/f/skrypt.mpd"}'; document.body.append(s)`, ['skrypt.mpd']],
  ['tekst skryptu', `var s = document.createElement('script'); s.type = 'application/json'; document.body.append(s); setTimeout(function () { s.append('{"u":"https://c.pl/f/tekst.mp4"}'); }, 50)`, ['tekst.mp4']],
  ['odtwarzacz', `window.jwplayer = function (i) { return i ? null : { getPlaylist: function () { return [{ file: 'https://c.pl/f/jw.mp4' }]; } }; }; add('<i></i>')`, ['jw.mp4']],
  ['duża zmiana', `for (var i = 0; i < 400; i++) add('<b></b>'); add('<a href="/f/duza.mp4">a</a>')`, ['duza.mp4']],
];

const nav = (style, inner) => `<!doctype html><body style="margin:0;height:3000px">${inner || ''}<nav style="${style}">x</nav>`;
const navs = [
  ['przyklejony na dole', nav('position:sticky;top:750px;height:50px'), true],
  ['wąski, z prawej', nav('position:sticky;top:700px;height:50px;width:46%;margin-left:54%'), true],
  ['za wąski', nav('position:sticky;top:750px;height:50px;width:40%'), false],
  ['za wysoki', nav('position:sticky;top:500px;height:300px'), false],
  ['u góry', nav('position:sticky;top:0;height:50px'), false],
  ['ukryty', nav('position:sticky;top:750px;height:50px;visibility:hidden'), false],
  ['zwykły element', nav('margin-top:750px;height:50px'), false],
  ['bez dotyku, z przyciskiem', '<!doctype html><body style="margin:0;height:3000px"><nav style="position:sticky;top:750px;height:50px;pointer-events:none"><button style="pointer-events:auto;width:100%;height:40px">x</button></nav>', true],
];

(async () => {
  // Skrypty stron: kolejność, błąd jednego nie rusza reszty, ramki bez skryptów głównej strony.
  const join = new Function(runtime.slice(runtime.indexOf('function joinScripts'), runtime.indexOf('var pageScripts')) + '; return joinScripts;')();
  const parts = [{ c: 'out.push(1) // koniec' }, { c: 'throw new Error("x")' }, { c: '"use strict"; out.push(2);', top: true }, { c: '(function () { out.push(3); })()' }];
  const run = (top) => { const out = []; new Function('out', join(parts, top))(out); return out; };
  assert.deepStrictEqual([run(true), run(false), join([], true)], [[1, 2, 3], [1, 3], '']);

  const browser = await chromium.launch();
  // Każda próba na osobnej stronie, wszystkie naraz: skaner potrzebuje 9 s na dwa zaplanowane przeglądy całości.
  await Promise.all(changes.map(async ([name, code, want]) => {
    const page = await browser.newPage();
    await page.route('**/*', (r) => r.fulfill({ contentType: 'text/html', body: r.request().url().endsWith('/strona') ? '<!doctype html><video id=v></video><a id=a href="/x">x</a><a href="/f/start.mp4">s</a>' : '' }));
    await page.goto('https://proba.pl/strona');
    await page.evaluate(scanner + ';window.add = function (h) { document.body.insertAdjacentHTML("beforeend", h); }; window.state = function () { return { found: found.splice(0), fulls: fulls }; };');
    await wait(9000);
    const before = await page.evaluate('state()');
    assert.deepStrictEqual(before.found, ['start.mp4']);
    await page.evaluate(code + ';0');
    await wait(4000);
    const now = await page.evaluate('state()');
    assert.deepStrictEqual(now.found, want, name + ': ' + now.found);
    // Mała zmiana nie przegląda całej strony, duża robi to raz.
    assert.strictEqual(now.fulls - before.fulls, name === 'duża zmiana' ? 1 : 0, name + ': przeglądy całości');
  }));

  const page = await browser.newPage({ viewport: { width: 400, height: 800 } });
  for (const [name, html, want] of navs) {
    await page.setContent(html);
    const got = await page.evaluate(`new Promise(function (done) { delete window.__clintBottomNavDetected; window.BottomNavBridge = { onBottomNavDetected: done }; setTimeout(done, 900, false); ${read('bottom_nav_detector.js')} })`);
    assert.strictEqual(got, want, 'pasek: ' + name);
  }
  await browser.close();
  console.log('OK: skaner filmów, dolny pasek i skrypty stron');
})().catch((e) => { console.error(e); process.exit(1); });
