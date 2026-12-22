// Sprawdza czytanie list filmów z odpowiedzi strony. node verify-manifest-reader.cjs
const assert = require('assert');
const R = require('../../app/src/main/assets/clint-ext/manifest_reader.js');

const enc = new TextEncoder();
function run(chunks, end = 'onstop') {
  const log = { out: '', found: [], other: 0, disconnected: false, closed: false };
  const filter = {
    write(d) { assert(!log.disconnected && !log.closed); log.out += Buffer.from(d).toString('latin1'); },
    disconnect() { log.disconnected = true; }, close() { log.closed = true; }
  };
  R.read(filter, (t) => log.found.push(t), () => { log.other++; });
  for (const c of chunks) {
    if (log.disconnected) break;
    filter.ondata({ data: typeof c === 'string' ? enc.encode(c).buffer : c.buffer });
  }
  if (!log.disconnected) filter[end]();
  assert.strictEqual(log.found.length + log.other, 1);
  return log;
}

const hls = '#EXTM3U\n#EXTINF:4,\nzażółć.ts\n';
let r = run([hls]);
assert.deepStrictEqual(r.found, [hls]);
assert(r.closed && r.out === Buffer.from(hls).toString('latin1'));
assert.deepStrictEqual(run(['\uFEFF', '\n#EX', 'TM3U\n#EXTINF:1,\na.ts']).found, ['\n#EXTM3U\n#EXTINF:1,\na.ts']);
const bytes = enc.encode(hls);
assert.deepStrictEqual(run([bytes.slice(0, 23), bytes.slice(23)]).found, [hls]);
assert.strictEqual(run(['<?xml version="1.0"?>\n<!-- x -->', '<MPD type="static"></MPD>']).found.length, 1);
r = run(['{"a":1}', 'dalej']);
assert(r.other === 1 && r.disconnected && r.out === '{"a":1}');
assert.strictEqual(run(['<html><body>' + 'x'.repeat(2000)]).disconnected, true);
assert.strictEqual(run(['#EXT']).other, 1);
assert.strictEqual(run([]).other, 1);
assert.strictEqual(run([hls], 'onerror').other, 1);
assert.strictEqual(run([hls, 'x'.repeat(3 * 1024 * 1024)]).other, 1);

const wants = (type, ct, path = '/a', method = 'GET', status = 200, length = -1) => R.wants(type, method, status, path, ct, length);
assert(wants('xmlhttprequest', 'text/plain') && wants('xmlhttprequest', 'image/png') && wants('xmlhttprequest', '', '/a', 'POST'));
assert(wants('xmlhttprequest', 'application/json', '/list.m3u8') && wants('xmlhttprequest', 'audio/mpegurl') && wants('media', 'application/x-mpegurl'));
assert(!wants('xmlhttprequest', 'video/mp4') && !wants('xmlhttprequest', 'application/json') && !wants('sub_frame', 'text/html') && !wants('media', 'video/mp4'));
assert(!wants('xmlhttprequest', 'text/plain', '/a', 'GET', 206) && !wants('xmlhttprequest', 'text/plain', '/a', 'PUT') && !wants('xmlhttprequest', 'text/plain', '/a', 'GET', 200, 9e6));
console.log('OK');
