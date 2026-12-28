// Sprawdza pliki filmów z odpowiedzi API VK. node verify-player-files.cjs
const assert = require('assert');
const P = require('../../app/src/main/assets/clint-ext/player_files.js');

const cdn = (id, type) => `https://vkvd1.okcdn.ru/?expires=1&srcAg=GECKO&type=${type}&sig=a-b_${type}&ct=0&id=${id}`;
const json = (files) => JSON.stringify({ response: { items: [{ files }] } }).replace(/\//g, '\\/');
const film = json({ dash_webm: cdn(7, 4), hls: cdn(7, 9), mp4_144: cdn(7, 5), mp4_720: cdn(7, 3), failover_host: 'x' });

assert.deepStrictEqual(P.parse(film), { 7: { files: [{ u: cdn(7, 5), l: '144p' }, { u: cdn(7, 3), l: '720p' }], hls: cdn(7, 9) } });
assert.deepStrictEqual(P.parse('{"url480":"https:\\/\\/a.ru\\/?id=8\\u0026b=1"}')['8'].files, [{ u: 'https://a.ru/?id=8&b=1', l: '480p' }]);
assert.deepStrictEqual(P.parse('{"mp4_720":"","mp4_480":"https://a.ru/bez-numeru.mp4"}'), {});

// Zgłaszany jest tylko film, który strona pobiera, i nie przy każdym kawałku.
const store = P.create();
store.remember(film);
store.remember(json({ mp4_360: cdn(9, 1) }));
store.remember(json({ hls: cdn(10, 9) }));
const part = (id) => new URL(cdn(id, 3) + '&bytes=0-7168');
assert.strictEqual(store.playing(part(11), 1, 0), null);
assert.strictEqual(store.playing(new URL('https://a.ru/x'), 1, 0), null);
assert.deepStrictEqual(store.playing(part(7), 1, 0).map((f) => f.l), ['144p', '720p']);
assert.strictEqual(store.playing(part(7), 1, 1000), null);
assert.strictEqual(store.playing(part(7), 2, 1000).length, 2);
assert.strictEqual(store.playing(part(7), 1, 5000).length, 2);
assert.deepStrictEqual(store.playing(part(10), 1, 0), [{ u: cdn(10, 9), l: '' }]);

assert(P.isPiece('?id=1&bytes=0-7168') && P.isPiece('?range=5-9&id=1'));
assert(!P.isPiece('?id=1&bytes=0-') && !P.isPiece('?kbytes=1-2') && !P.isPiece(''));

const wants = (host, path, ct = 'application/json', type = 'xmlhttprequest', length = -1) => P.wants(type, 200, host, path, ct, length);
assert(wants('api.vk.ru', '/method/video.getByIds') && wants('api.vkvideo.ru', '/method/catalog.getVideo') && wants('vk.com', '/al_video.php', 'text/html'));
assert(!wants('api.vk.ru', '/method/messages.get') && !wants('evilvk.com', '/method/video.get') && !wants('vk.com.evil.pl', '/al_video.php'));
assert(!wants('vk.com', '/al_video.php', 'text/html', 'main_frame') && !wants('vk.com', '/al_video.php', 'image/png') && !wants('api.vk.ru', '/method/video.get', 'application/json', 'fetch', 9e6));

// Odpowiedź dociera do strony bez zmian, a adresy są znane, zanim strona dostanie jej koniec.
const enc = new TextEncoder();
function run(chunks) {
  const log = { out: [], order: [], text: null };
  const filter = { write: (d) => log.out.push(Buffer.from(d)), disconnect: () => log.order.push('disconnect'), close: () => log.order.push('close') };
  P.read(filter, (t) => { log.text = t; log.order.push('found'); });
  for (const c of chunks) if (!log.order.length) filter.ondata({ data: c.buffer.slice(c.byteOffset, c.byteOffset + c.byteLength) });
  if (!log.order.length) filter.onstop();
  return log;
}
const bytes = enc.encode('{"a":"ż"}');
let r = run([bytes.slice(0, 7), bytes.slice(7)]);
assert.strictEqual(r.text, '{"a":"ż"}');
assert.deepStrictEqual(r.order, ['found', 'close']);
assert(Buffer.concat(r.out).equals(Buffer.from(bytes)));
r = run([new Uint8Array(5 * 1024 * 1024)]);
assert.deepStrictEqual([r.order, r.text], [['disconnect'], null]);
console.log('OK');
