// Sprawdza odczyt osób i tagów z kafelków oraz linków do działów: node verify-sections.cjs
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const extract = require('./extract.cjs');
const want = '["jan nowak"]';
const names = ['Parostatek', 'Zachód', 'Spacer', 'Rejs'];
const img = (i) => `<img src="https://a.com/t/${i}.jpg" alt="">`;
// Linki osób i tagów poza kartą (najwyżej 2 linki), ale w polu jednego filmu.
const linked = names.map((t, i) => `<li class="item"><div class="top"><a href="/video/${i + 1}/film-${i}/">${img(i)}<strong class="title">${t}</strong></a></div>
  <div class="meta"><a href="/models/jan-nowak/">Jan Nowak (12)</a> <a href="/models/ola-lis/"><img src="/i/icon.png"></a> <a href="/tags/koncert/">koncert</a> <a href="/categories/">Kategorie</a></div></li>`).join('');
const classes = names.map((t, i) => `<article class="post-${i + 10} post type-post actors-jan-nowak tag-na-zywo category-pop star-rating"><a href="https://a.com/${t.toLowerCase()}-film/">${img(i)}</a><h2><a href="https://a.com/${t.toLowerCase()}-film/">${t}</a></h2></article>`).join('');
const plain = names.map((t, i) => `<div class="model-card tag-box"><a href="/video/${i}/x-${i}/">${img(i)}<b class="title">${t}</b></a></div>`).join('');
const ld = `<script type="application/ld+json">${JSON.stringify({ '@type': 'ItemList', itemListElement: names.map((t, i) => ({ '@type': 'VideoObject', name: t, url: `https://a.com/w/${i}`, thumbnailUrl: `https://a.com/t/${i}.jpg`, actor: [{ '@type': 'Person', name: 'Jan Nowak' }], keywords: 'pop, na żywo' })) })}</script>`;
const cloud = '<div class="cloud"><a href="/models/jan-nowak/">Jan Nowak</a><a href="/search/jan-nowak/">szukaj</a><a href="/models/jan-nowakowski/">inny</a><a href="https://b.com/models/jan-nowak/">obcy</a></div>';
// Wytwórnia przy filmie: link, klasa i dane; „channels” osobno, a „publisher” to sama strona.
const studio = names.map((t, i) => `<li class="item"><div class="top"><a href="/video/${i + 1}/film-${i}/">${img(i)}<strong class="title">${t}</strong></a></div>
  <div class="meta"><a href="/studios/dobra-wytwornia/">Dobra Wytwórnia</a> <a href="/channels/kanal-pierwszy/">Kanał Pierwszy</a> <a href="/studios/">Studia</a></div></li>`).join('');
const studioLd = `<script type="application/ld+json">${JSON.stringify({ '@type': 'ItemList', itemListElement: names.map((t, i) => ({ '@type': 'VideoObject', name: t, url: `https://a.com/w/${i}`, thumbnailUrl: `https://a.com/t/${i}.jpg`, publisher: { '@type': 'Organization', name: 'A.com' }, productionCompany: { '@type': 'Organization', name: 'Dobra Wytwórnia' } })) })}</script>`;
// Działy z numerem w adresie; film z takim samym adresem i inna nazwa się nie liczą. Spisy: tylko strony z samą nazwą działu.
const numbered = '<div><a href="/model/jan-nowak-77">Jan Nowak</a><a href="/tag/5-jan-nowak">x</a><a href="/film/jan-nowak-78">film</a><a href="/model/jan-nowak-junior-9">inny</a><a href="/category/jn-x/">Jan Nowak (12)</a><a href="/film/abc/">Jan Nowak</a></div>' +
  '<nav><a href="/models">M</a><a href="/models?sort=a">S</a><a href="/categories/">K</a><a href="/tags">T</a><a href="/about">O</a></nav>';
// Listy, w których nie każdy film ma te same kategorie, i dział, w którym reklam jest więcej niż filmów: [nazwa, treść, filmów na głównej liście].
const wp = (n, cls) => '<main><div>' + Array.from({ length: n }, (_, i) => `<article class="loop-video thumb-block post-${i} type-post ${cls(i)}"><a href="https://a.com/film-numer-${i}-x/" title="Film numer ${i}">${img(i)}<span>Film numer ${i}</span></a></article>`).join('') + '</div></main>';
const own = Array.from({ length: 13 }, (_, i) => `<div class="item item-${i}"><a href="https://a.com/video/film-${i}-y">${img('f' + i)}<strong class="title">Film ${i} nad wodą</strong></a></div>`).join('');
const ads = (n) => '<ul>' + Array.from({ length: n }, (_, i) => `<li><a href="https://ads.example/${i}?m=x">${img('a' + i)}<b class="title">Reklama numer ${i}</b></a></li>`).join('') + '</ul>';
const lists = [
  ['wspólna kategoria części filmów', wp(9, (i) => `tag-t${i} actors-ewka ${i < 6 ? 'category-duza' : ''}`), 9],
  ['różne kategorie', wp(7, (i) => ['a', 'b', 'c', 'd', 'e'].filter((_, k) => (i * 5 + k * 3) % 7 < 4).map((x) => 'tag-' + x).join(' ')), 7],
  ['mało kategorii', wp(12, (i) => `category-${i % 2 ? 'a' : 'b'}`).replace(/ post-\d+/g, ''), 12],
  ['reklamy obok filmów', `<div class="thumbs">${own}</div>${ads(22)}`, 13],
  ['strona z samymi linkami na zewnątrz', ads(30), 30],
];
const cases = [
  ['linki', `<h1>Jan Nowak</h1><ul>${linked}</ul>${cloud}`, ['Jan Nowak', 'ola lis'], ['koncert'], 2],
  ['numery w adresach', `<h1>Jan Nowak</h1><ul>${linked}</ul>${numbered}`, ['Jan Nowak', 'ola lis'], ['koncert'], 4, undefined, undefined, { p: ['https://a.com/models'], t: ['https://a.com/tags'], s: [], g: ['https://a.com/categories/'] }],
  ['klasy WordPressa', `<main>${classes}</main>`, ['jan nowak'], ['na zywo'], 0, undefined, undefined, undefined, ['pop']],
  ['zwykłe klasy', `<div>${plain}</div>`, undefined, undefined, 0],
  ['JSON-LD', ld, ['Jan Nowak'], ['pop', 'na żywo'], 0],
  ['wytwórnie', `<ul>${studio}</ul>`, undefined, undefined, 0, ['Dobra Wytwórnia'], ['Kanał Pierwszy']],
  ['wytwórnia w JSON-LD', studioLd, undefined, undefined, 0, ['Dobra Wytwórnia']],
];

// Napis „nic nie znaleziono” nad polecanymi filmami: [nazwa, treść przed filmami, czy pusto].
const offered = [
  ['nic nie znaleziono', '<div class="notfound-videos"><h1>Nothing found</h1><p>Zobacz inne filmy</p></div>', true],
  ['napis w bloku z filmami', '<div class="notfound-videos">Sorry, no results.</div>', true],
  ['zwykłe wyniki', '<h1>Wyniki: spacer</h1>', false],
  ['ukryty napis', '<p style="display:none">No results</p><template><p>No results</p></template>', false],
];

// Filtry strony: [nazwa, adres strony, linki, oczekiwane [adres, numer szukanej nazwy]].
const filters = [
  ['filtr w zapytaniu', 'https://a.com/search/?q=jan', '<a href="/search/?q=jan&cat=pop">Pop (12)</a><a href="/search/?cat=pop">Pop</a><a href="/category/pop/">Pop</a><a href="/search/?q=jan&cat=rock">Rock</a>', [['https://a.com/search/?q=jan&cat=pop', 1]]],
  ['filtr w ścieżce', 'https://a.com/models/jan-nowak/', '<a href="/models/jan-nowak/pop/">pop</a><a href="/models/jan-nowak/">Jan Nowak</a><a href="https://b.com/models/jan-nowak/pop/">Pop</a>', [['https://a.com/models/jan-nowak/pop/', 1]]],
  ['strona główna', 'https://a.com/', '<a href="/pop/">Pop</a>', []],
];

(async () => {
  const browser = await chromium.launch();
  const failures = [];
  for (const [name, body, people, tags, links, studios, channels, index, categories] of cases) {
    const html = `<!DOCTYPE html><html><head><title>t</title></head><body>${body}</body></html>`;
    const page = await browser.newPage({ viewport: { width: 412, height: 900 } });
    const url = 'https://a.com/search/jan-nowak/';
    await page.route('**/*', (r) => r.request().isNavigationRequest() ? r.fulfill({ contentType: 'text/html; charset=utf-8', body: html }) : r.abort());
    await page.goto(url);
    const live = await page.evaluate(`window.__bgvsWant=${want};\n${extract}`);
    const back = await page.evaluate(`(function(){var D=new DOMParser().parseFromString(${JSON.stringify(html).replace(/<\//g, '<\\/')},'text/html');var L=new URL(${JSON.stringify(url)});var W={__bgvsWant:${want}};` +
      `var G=function(){return {visibility:'visible',display:'block'};};return (function(document,location,window,getComputedStyle){return ${extract};})(D,L,W,G);})()`);
    for (const [how, r] of [['karta', live], ['w tle', back]]) {
      const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
      if (r.items.length !== 4) failures.push(`${name} (${how}): filmów ${r.items.length}`);
      for (const it of r.items) if (!same(it.a, people) || !same(it.k, tags) || !same(it.w, studios) || !same(it.c, channels) || !same(it.y, categories)) { failures.push(`${name} (${how}): ${JSON.stringify(it)}`); break; }
      if (index && !same(r.ix, index)) failures.push(`${name} (${how}): spisy ${JSON.stringify(r.ix)}`);
      if (r.sl.length !== links) failures.push(`${name} (${how}): linki ${JSON.stringify(r.sl)}`);
    }
    await page.close();
  }
  for (const [name, body, count] of lists) {
    const page = await browser.newPage();
    await page.route('**/*', (r) => r.request().isNavigationRequest() ? r.fulfill({ contentType: 'text/html; charset=utf-8', body: `<html><body>${body}</body></html>` }) : r.abort());
    await page.goto('https://a.com/s/');
    const main = (await page.evaluate(extract)).items.filter((x) => x.g === 0);
    if (main.length !== count || (count !== 30 && main.some((x) => x.u.includes('ads.example')))) failures.push(`${name}: na głównej liście ${main.length}`);
    await page.close();
  }
  for (const [name, before, empty] of offered) {
    const html = `<html><body>${before}${wp(6, () => 'tag-a')}</body></html>`;
    const page = await browser.newPage();
    await page.route('**/*', (r) => r.request().isNavigationRequest() ? r.fulfill({ contentType: 'text/html; charset=utf-8', body: html }) : r.abort());
    await page.goto('https://a.com/s/');
    const back = `(function(){var D=new DOMParser().parseFromString(${JSON.stringify(html).replace(/<\//g, '<\\/')},'text/html');return (function(document,location,window,getComputedStyle){return ${extract};})(D,new URL('https://a.com/s/'),{},function(){return {visibility:'visible',display:'block'};});})()`;
    for (const [how, code] of [['karta', extract], ['w tle', back]]) {
      const r = await page.evaluate(code);
      if (r.none !== empty || r.items.length !== 6) failures.push(`${name} (${how}): none=${r.none} filmów ${r.items.length}`);
    }
    await page.close();
  }
  for (const [name, url, links, expected] of filters) {
    const html = `<html><body>${links}<ul>${linked}</ul></body></html>`;
    const page = await browser.newPage();
    await page.route('**/*', (r) => r.request().isNavigationRequest() ? r.fulfill({ contentType: 'text/html; charset=utf-8', body: html }) : r.abort());
    await page.goto(url);
    const found = (await page.evaluate(`window.__bgvsWant=["jan nowak","pop"];\n${extract}`)).fl.map((x) => [x.u, x.n]);
    if (JSON.stringify(found) !== JSON.stringify(expected)) failures.push(`${name}: ${JSON.stringify(found)}`);
    await page.close();
  }
  await browser.close();
  if (failures.length) { console.log(failures.join('\n')); process.exit(1); }
  console.log('OK: osoby, tagi, wytwórnie i działy');
})();
