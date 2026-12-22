// Sprawdza tło rozszerzenia przy szukaniu wideo: odczyt pobranego HTML daje to samo co karta, a w ukrytych kartach
// znikają tylko obce ramki i ciężkie zasoby. Przeglądarkę (`browser.*`) udaje prosty obiekt: node verify-light.cjs
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const ext = path.join(__dirname, '../../app/src/main/assets/clint-ext');
const extract = require('./extract.cjs');
const scripts = JSON.parse(fs.readFileSync(path.join(ext, 'manifest.json'), 'utf8')).background.scripts;
const failures = [];
const check = (name, got, want) => { if (JSON.stringify(got) !== JSON.stringify(want)) failures.push(`${name}: jest ${JSON.stringify(got)}, ma być ${JSON.stringify(want)}`); };

(async () => {
  const browser = await chromium.launch();
  const bg = await browser.newPage();
  await bg.evaluate(() => {
    window.sent = [];
    window.hooks = {};
    const event = (name) => ({ addListener: (f) => { (window.hooks[name] = window.hooks[name] || []).push(f); }, removeListener() {} });
    // Każde nieznane API to pusta funkcja albo zdarzenie, więc liczy się tylko to, czego używa test.
    const any = (name) => new Proxy(function () {}, {
      get: (_, k) => typeof k === 'symbol' || k === 'then' ? undefined : k === 'addListener' ? event(name).addListener : any(`${name}.${k}`),
      apply: () => Promise.resolve({}),
    });
    const port = { onMessage: event('message'), onDisconnect: event('disconnect'), postMessage: (m) => window.sent.push(m) };
    window.browser = new Proxy({}, { get: (_, k) => k === 'runtime' ? { connectNative: () => port, onMessage: event('page'), onConnect: event('connect'), getURL: (x) => x } : any(k) });
  });
  for (const s of scripts) await bg.addScriptTag({ path: path.join(ext, s) });
  const ask = (m) => bg.evaluate((msg) => { window.sent = []; window.hooks.message.forEach((f) => f(msg)); return window.sent[0]; }, m);

  const dir = path.join(__dirname, 'pages');
  const files = fs.readdirSync(dir).filter((f) => f.endsWith('.json'));
  for (const file of files) {
    const p = JSON.parse(fs.readFileSync(path.join(dir, file), 'utf8'));
    const page = await browser.newPage({ viewport: { width: 412, height: 900 } });
    await page.route('**/*', (r) => r.request().isNavigationRequest() ? r.fulfill({ contentType: 'text/html; charset=utf-8', body: p.html }) : r.abort());
    await page.goto(p.url);
    const tab = await page.evaluate(extract);
    const reply = await ask({ k: 'videoPage', id: 7, html: p.html, url: p.url, want: ['jan nowak'] });
    check(`${file} odpowiedź`, [reply.k, reply.id, reply.res.error], ['videoPage', 7, undefined]);
    check(`${file} filmy`, reply.res.items, tab.items);
    check(`${file} dalej`, reply.res.next, tab.next);
    await page.close();
  }
  check('zły adres', !!(await ask({ k: 'videoPage', id: 8, html: '', url: 'nic' })).res.error, true);

  const cancelled = async (tabId, type, url) => bg.evaluate(async (d) => {
    for (const f of window.hooks['webRequest.onBeforeRequest'] || []) { const r = await f(d); if (r && r.cancel) return true; }
    return false;
  }, { tabId, type, url, requestId: String(Math.random()), documentUrl: 'https://filmy.example/szukaj', originUrl: 'https://filmy.example/szukaj', frameId: 1, parentFrameId: 0, method: 'GET', requestHeaders: [] });
  // Karta 5 jest zwykła, karta 9 ukryta (szukanie wideo).
  await bg.evaluate(() => window.hooks.message.forEach((f) => f({ k: 'light', tab: 9, on: true })));
  const requests = [
    ['obca ramka', 'sub_frame', 'https://reklamy.example.net/baner', true],
    ['własna ramka', 'sub_frame', 'https://m.filmy.example/lista', false],
    ['weryfikacja', 'sub_frame', 'https://challenges.cloudflare.com/turnstile', false],
    ['obrazek', 'image', 'https://filmy.example/a.jpg', true],
    ['skrypt', 'script', 'https://filmy.example/a.js', false],
  ];
  for (const [name, type, url, want] of requests) {
    check(`ukryta karta, ${name}`, await cancelled(9, type, url), want);
    check(`zwykła karta, ${name}`, await cancelled(5, type, url), false);
  }
  await browser.close();
  if (failures.length) { console.error(failures.join('\n')); process.exit(1); }
  console.log(`OK: odczyt bez karty (${files.length} stron) i ramki w ukrytych kartach`);
})();
