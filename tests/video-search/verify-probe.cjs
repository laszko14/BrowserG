// Sprawdza skrypt „Dokładnego testu strony”: gdzie jest nazwa, jak wyglądają linki i czy opis nie zawiera treści strony.
// node verify-probe.cjs
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const script = fs.readFileSync(path.join(__dirname, '../../app/src/main/assets/JavaScript/video_search_probe.js'), 'utf8');
const failures = [];
const check = (name, got, want) => { if (JSON.stringify(got) !== JSON.stringify(want)) failures.push(`${name}: jest ${JSON.stringify(got)}, ma być ${JSON.stringify(want)}`); };
const O = 'https://filmy.example';
const html = `<!doctype html><head><meta property="video:actor" content="Anna Kowalska"><meta property="og:title" content="Tajny spacer">
<script type="application/ld+json">{"@type":"VideoObject","name":"Tajny spacer","uploadDate":"2026-05-14T10:20:30Z","actor":[{"@type":"Person","name":"Jan Nowak"}]}</script></head>
<body><nav><a href="/models/">Modelki</a></nav><h1>Tajny spacer: Jan Nowak</h1>
<div class="info"><span>Występują:</span> <a href="/babes/jan-nowak/">Jan Nowak</a> <a href="/babes/anna-kowalska/">Anna Kowalska</a> <a href="/babes/ewa-lis/">Ewa <i>Lis</i></a></div>
<div class="info"><b>Tagi</b> <a href="/tags/12/plaza/">plaża</a> <a href="/tags/15/letni-koncert/">letni koncert</a></div>
<div class="post tag-sekret" data-model="Ewa Lis"></div><a href="/film/123/tajny-spacer-brzegiem/">Tajny spacer brzegiem morza o zachodzie</a>
<div class="info"><span>Submitted: <em>7 months ago</em></span> <span class="d">Kowalska May 14, 2026</span></div><footer><a href="/film/?q=tajny&sort_by=post_date">Latest</a><a href="/latest/">Newest</a><a href="#" data-parameters="q:tajny;sort_by:video_viewed">Najczęściej</a></footer>
<a href="https://obca.example/jan-nowak">Jan Nowak</a><script id="stan">window.S={"actor":"Zofia Ukryta"}</script></body>`;

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage();
  await page.route('**/*', (r) => r.request().isNavigationRequest() ? r.fulfill({ contentType: 'text/html; charset=utf-8', body: html }) : r.abort());
  await page.goto(`${O}/film/?q=tajny`);
  const run = (arg) => page.evaluate(`window.__bgvsProbe=${JSON.stringify(arg)};\n${script}`);
  const place = (r, w, f) => r.places.find((p) => p.w.startsWith(w) && (!f || p.f === f));

  const jan = await run('where:Jan Nowak');
  const link = place(jan, 'text', '/babes/{name-}/');
  check('link osoby', link && [link.k, link.l, link.e, link.m], ['-', 'Występują:', true, false]);
  check('nazwa w tytule', !!jan.places.find((p) => p.w === 'text' && p.p === 'h1' && !p.e), true);
  check('dane strony', !!place(jan, 'script[application/ld+json]'), true);
  check('obca strona', !!place(jan, 'text', 'other-host'), true);
  check('nazwa rozbita na znaczniki', !!place(await run('where:ewa lis'), 'text', '/babes/{name-}/'), true);
  check('atrybut', !!place(await run('where:Ewa Lis'), '@data-model'), true);
  check('tylko w skrypcie', (await run('where:Zofia Ukryta')).places.map((p) => p.w.split(' ')[0]), ['script#stan']);
  const tag = place(await run('where:plaza'), 'text');
  check('tag z numerem', [tag.f, tag.k, tag.l], ['/tags/N/{name}/', 'T', 'Tagi']);
  check('brak', (await run('where:nie ma takiej')).places, []);

  const map = await run('map');
  check('grupa działów', map.groups.filter((g) => g.f === '/babes/{name-}/').map((g) => [g.n, g.k]), [[3, '-']]);
  check('dane filmu', [map.ld.VideoObject, map.ld.Person, map.metas['video:actor']], ['name,uploadDate,actor', 'name', 1]);
  check('daty', map.dates.map((d) => [d.w, d.s, d.l]).sort(), [['ld.uploadDate', '9999-99-99t99:99:99z', ''], ['text', '9 months ago', 'Submitted:'], ['text', 'xxxxxxxx xxx 99, 9999', '']]);
  check('sortowanie', map.sorts.map((s) => [s.v, s.d, s.q]), [['sort_by=post_date', true, true], ['', true, false], ['sort_by:video_viewed', false, true]]);
  // Opis budowy nie może zdradzać treści: nazwisk, tytułów ani tagów.
  const all = JSON.stringify([map, jan, tag]).toLowerCase();
  check('treść w opisie', ['nowak', 'kowalska', 'lis"', 'tajny', 'spacer', 'plaża', 'plaza', 'sekret', 'koncert', 'filmy.example', 'obca'].filter((w) => all.includes(w)), []);
  await browser.close();
  if (failures.length) { console.error('BŁĄD\n' + failures.join('\n')); process.exit(1); }
  console.log('OK: opis budowy strony do testu');
})();
