// Sprawdza odczyt wyników wyszukiwarki wideo na zapisanych stronach: node verify-pages.cjs [nazwa]
// Każda strona jest czytana dwa razy: jako otwarta karta i jako dokument pobrany w tle (DOMParser), tak jak w aplikacji.
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const assets = path.join(__dirname, '../../app/src/main/assets/JavaScript');
const read = (f) => fs.readFileSync(path.join(assets, f), 'utf8');
const extract = require('./extract.cjs');
const actions = read('video_search_actions.js');
const sample = read('video_search_sample.js');
const act = (name) => `window.__bgvsAct=${JSON.stringify(name)};window.__bgvsArg='';\n${actions}`;
// Musi odpowiadać fetchReadScript w VideoSearchEngine.kt.
const background = (html, url) => `(function(){var D=new DOMParser().parseFromString(${JSON.stringify(html)},'text/html');var L=new URL(${JSON.stringify(url)});var W={};` +
  `var G=function(){return {visibility:'visible',display:'block',pointerEvents:'auto'};};return (function(document,location,window,getComputedStyle){return ${extract};})(D,L,W,G);})()`;

const summary = (r) => ({
  items: r.items.length, thumbs: r.items.filter((x) => x.i).length, durations: r.items.filter((x) => x.d > 0).length, side: r.items.filter((x) => x.g > 0).length, dates: r.items.filter((x) => x.p).length,
  next: r.next, pager: r.pl.length, cur: r.cur, more: r.more, wp: r.wp,
});

(async () => {
  const dir = path.join(__dirname, 'pages');
  const only = process.argv[2];
  const files = fs.readdirSync(dir).filter((f) => f.endsWith('.json') && (!only || f.startsWith(only)));
  const browser = await chromium.launch();
  const failures = [];
  const compare = (name, how, expected, got) => {
    for (const [k, v] of Object.entries(expected)) if (k in got && got[k] !== v) failures.push(`${name} (${how}) ${k}: jest ${JSON.stringify(got[k])}, ma być ${JSON.stringify(v)}`);
  };
  const open = async (html, url) => {
    const page = await browser.newPage({ viewport: { width: 412, height: 900 } });
    await page.route('**/*', (r) => r.request().isNavigationRequest() ? r.fulfill({ contentType: 'text/html; charset=utf-8', body: html }) : r.abort());
    await page.goto(url);
    return page;
  };
  for (const file of files) {
    const name = file.replace('.json', '');
    const p = JSON.parse(fs.readFileSync(path.join(dir, file), 'utf8'));
    const page = await open(p.html, p.url);
    const live = await page.evaluate(extract);
    const got = summary(live);
    if (live.items.some((x) => /\.mp4/.test(x.i))) failures.push(`${name}: film podany jako miniatura`);
    if (p.first) compare(name, '1. film', p.first, live.items[0] || {});
    if (p.previews) compare(name, 'podgląd', p.previews, live.items.map((x) => x.v || ''));
    const gate = await page.evaluate(act('gate'));
    compare(name, 'karta', p.expected, { ...got, gate: gate.gate, none: gate.none });
    const { more, ...back } = summary(await page.evaluate(background(p.html, p.url)));
    compare(name, 'w tle', p.expected, back);
    if (p.app) { await page.close(); continue; }
    // Anonimizacja: próbka zrobiona ze strony musi dać ten sam wynik i nie może zawierać jej tytułów, domen ani numerów.
    const s = await page.evaluate(sample);
    if (!s.ok) { failures.push(`${name} (próbka) ${s.error}`); await page.close(); continue; }
    const copy = await open(s.html, s.url);
    const again = summary(await copy.evaluate(extract));
    const gate2 = await copy.evaluate(act('gate'));
    const { next, dates, ...rest } = p.expected;
    compare(name, 'próbka', rest, { ...again, gate: gate2.gate, none: gate2.none });
    if ('next' in p.expected && !!next !== !!again.next) failures.push(`${name} (próbka) next: ${again.next || 'brak'}`);
    for (const secret of ['jeziorem', 'latarnia', 'pociąg', 'gotowanie', 'spacer', '/video/1001/']) if (s.html.toLowerCase().includes(secret)) failures.push(`${name} (próbka) został tekst „${secret}”`);
    await copy.close();
    await page.close();
  }
  await browser.close();
  if (failures.length) { console.log(failures.join('\n')); console.log(`BŁĄD: ${failures.length} niezgodności na ${files.length} stronach`); process.exit(1); }
  console.log(`OK: ${files.length} stron testowych`);
})();
