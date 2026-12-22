// Sprawdza liczenie klatek, sieci i filmów do okna „Logi”. node tests/logs/verify-logs.cjs
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const EXT = path.join(__dirname, '../../app/src/main/assets/clint-ext');
const L = require(path.join(EXT, 'logs.js'));

// Klatki: pierwszy odstęp to postój przed ruchem, ponad sekunda to przerwa, a nie klatka.
assert.strictEqual(L.frameStats([900, 16, 16, 16], 60), null);
assert.strictEqual(L.frameStats([], 60), null);
const smooth = L.frameStats([5000].concat(Array(60).fill(16.7)), 60);
assert.deepStrictEqual([smooth.count, smooth.late, smooth.longest, smooth.pauses], [60, 0, 17, 0]);
const janky = L.frameStats([0].concat(Array(50).fill(8.3), [400, 33], [3000]), 120);
assert.deepStrictEqual([janky.count, janky.late, janky.longest, janky.stops, janky.stopped, janky.pauses, janky.typical], [51, 1, 33, 1, 400, 1, 8.3]);
// Film 60 kl./s na ekranie 120 Hz nie jest spóźniony.
assert.strictEqual(L.frameStats([0].concat(Array(60).fill(16.7)), 120).late, 0);
assert.strictEqual(smooth.stopped, 0);

// Sieć: bez kart prywatnych i bez adresów, przerwane osobno.
const net = L.networkCounter();
const req = (id, more) => Object.assign({ requestId: id, tabId: 7, url: 'https://tajne.pl/?token=1', type: 'image', timeStamp: 0, incognito: false }, more);
net.start(req('1')); net.completed(req('1', { statusCode: 503, timeStamp: 100 }));
net.start(req('2')); net.completed(req('2', { statusCode: 200, timeStamp: 6000 }));
net.start(req('3', { type: 'media' })); net.completed(req('3', { type: 'media', statusCode: 200, timeStamp: 60000 }));
net.failed(req('4', { error: 'NS_BINDING_ABORTED' }));
net.failed(req('5', { type: 'main_frame', error: 'NS_ERROR_NET_TIMEOUT' }));
net.failed(req('6', { error: 'dziwny https://tajne.pl' }));
net.failed(req('7', { tabId: 8, incognito: true, error: 'NS_ERROR_NET_RESET' }));
net.failed(req('9', { tabId: 9, error: 'NS_ERROR_PARSED_DATA_CACHED' }));
net.completed(req('8', { tabId: 9, statusCode: 200 }));
const bad = net.take();
assert.deepStrictEqual(bad, [{ tab: 7, all: 6, cancelled: 1, slow: 1, slowest: 6000, codes: { 503: 1, 'strona NS_ERROR_NET_TIMEOUT': 1, INNY: 1 } }]);
assert(!JSON.stringify(bad).includes('tajne'));
assert.deepStrictEqual(net.take(), []);

// Film: tylko zmiany od poprzedniego odczytu.
const videos = L.videoCounter();
const video = (more) => Object.assign({ id: 'a1', width: 1, height: 1, paused: false, error: 0, waits: 0, waitedMs: 0, total: 0, dropped: 0, decoder: null }, more);
assert.deepStrictEqual([videos(7, video({ total: 100, dropped: 2 })).total], [100]);
const next = videos(7, video({ total: 160, dropped: 12, waits: 1, waitedMs: 300 }));
assert.deepStrictEqual([next.total, next.dropped, next.waits, next.waitedMs], [60, 10, 1, 300]);
assert.strictEqual(videos(7, video({ total: 160, dropped: 12, waits: 1, waitedMs: 300, paused: true })), null);
assert.strictEqual(videos(7, video({ total: 5, dropped: 0, waits: 1, waitedMs: 300 })).total, 5);
assert.strictEqual(videos(7, video({ total: 5, waits: 1, waitedMs: 300, error: 3, paused: true })).error, 3);

// Pomiar działa tylko od startu do stopu i nie dotyka kart prywatnych.
(async () => {
  const listeners = new Set();
  const hook = () => { const own = new Set(); return { addListener: (f) => { own.add(f); listeners.add(f); }, removeListener: (f) => { own.delete(f); listeners.delete(f); } }; };
  const calls = { start: 0, stop: 0, scripts: 0 };
  let tick = null;
  let hidden = true;
  const context = {
    browser: {
      webRequest: { onSendHeaders: hook(), onCompleted: hook(), onErrorOccurred: hook() },
      clintDiagnostics: {
        start: async () => { calls.start++; return { failure: '' }; },
        stop: async () => { calls.stop++; },
        sample: async () => ({ windows: [{ tab: 7, active: true, hidden, intervals: [0].concat(Array(20).fill(16)) }], errors: [] })
      },
      tabs: { query: async () => [], executeScript: async () => { calls.scripts++; return [{ videos: [video({ total: 50 })], raf: null }]; } }
    },
    setInterval: (f, ms, arg) => { tick = () => f(arg); return 1; }, clearInterval: () => { tick = null; }, Date, Map, Object, Array, Math, Promise, JSON, String
  };
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(path.join(EXT, 'logs.js'), 'utf8') + '\nthis.logs = ClintLogs;', context);
  assert.strictEqual(listeners.size, 0);
  const sent = [];
  context.logs.start(60, (m) => sent.push(m));
  await new Promise((r) => setTimeout(r, 5));
  assert.strictEqual(listeners.size, 3);
  await tick(); await tick();
  assert.strictEqual(sent.length, 2);
  assert.strictEqual(calls.scripts, 0);
  hidden = false;
  await tick(); await tick();
  assert.strictEqual(calls.scripts, 1);
  assert.strictEqual(sent[3].videos[0].total, 50);
  context.logs.stop();
  assert.deepStrictEqual([listeners.size, tick, calls.start, calls.stop], [0, null, 1, 1]);
  console.log('OK: klatki, sieć, film i włączanie pomiaru');
})().catch((e) => { console.error(e); process.exit(1); });
