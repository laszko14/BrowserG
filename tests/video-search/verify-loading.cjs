// Sprawdza odczyt strony, która jeszcze się wczytuje: node verify-loading.cjs
// Reklama wstrzymuje koniec wczytywania, a część listy dopisuje skrypt. Sonda (PageLoader) musi pokazać gotową listę
// przed końcem wczytywania, a późniejszy odczyt dać brakujące filmy. Regułę czasu sprawdza PageAcceptanceTest.
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const main = path.join(__dirname, '../../app/src/main');
const extract = require('./extract.cjs');
const kotlin = fs.readFileSync(path.join(main, 'java/com/jhaiian/clint/browser/videosearch/VideoSearchPageLoader.kt'), 'utf8');
const probe = [...kotlin.slice(kotlin.indexOf('const val PROBE = ')).matchAll(/"((?:[^"\\]|\\.)*)"/g)].map((m) => m[1]).join('');
const AD_MS = 2500;

(async () => {
  const browser = await chromium.launch();
  const failures = [];
  for (const name of ['wordpress', 'kvs']) {
    const p = JSON.parse(fs.readFileSync(path.join(__dirname, 'pages', `${name}.json`), 'utf8'));
    const page = await browser.newPage({ viewport: { width: 412, height: 900 } });
    // Trzy ostatnie kafelki znikają z HTML i wracają po 1,5 s.
    const late = `<script>(function(){var seen={},cards=[].filter.call(document.querySelectorAll('a[href]'),function(a){if(!a.querySelector('img')||seen[a.href])return false;seen[a.href]=1;return true}).slice(-3);` +
      `var back=cards.map(function(a){var c=a.closest('article,li,.item')||a,m=document.createComment('');c.replaceWith(m);return function(){m.replaceWith(c)}});setTimeout(function(){back.forEach(function(f){f()})},1500)})()</script>`;
    const html = p.html.replace('</body>', `${late}<iframe src="https://ads.example.net/f.html"></iframe></body>`);
    await page.route('**/*', async (r) => {
      const url = r.request().url();
      if (url === p.url) return r.fulfill({ contentType: 'text/html; charset=utf-8', body: html });
      if (!url.includes('ads.example')) return r.abort();
      await new Promise((s) => setTimeout(s, AD_MS));
      return r.fulfill({ contentType: 'text/html', body: '' }).catch(() => {});
    });
    await page.goto(p.url, { waitUntil: 'domcontentloaded' });
    const early = { probe: await page.evaluate(probe), items: (await page.evaluate(extract)).items.length };
    await page.waitForTimeout(AD_MS + 400);
    const done = { probe: await page.evaluate(probe), items: (await page.evaluate(extract)).items.length };
    const check = (ok, text) => { if (!ok) failures.push(`${name}: ${text} ${JSON.stringify({ early, done })}`); };
    check(early.probe.rs === 'interactive' && early.items > 0, 'brak listy przed końcem wczytywania');
    check(done.probe.rs === 'complete' && done.items === p.expected.items && done.items > early.items, 'późniejszy odczyt nie dał całej listy');
    check(done.probe.n !== early.probe.n && done.probe.doc !== '', 'sonda nie zauważyła zmiany strony');
    check(early.probe.t0 > 0 && done.probe.le >= AD_MS && done.probe.di > 0 && done.probe.di < done.probe.le, 'błędne czasy');
    await page.close();
  }
  await browser.close();
  if (failures.length) { console.log(failures.join('\n')); process.exit(1); }
  console.log('OK: odczyt w trakcie wczytywania');
})();
