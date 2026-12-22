// Sprawdza most strony do aplikacji: odpowiedzi jako tekst, brak nieobsłużonych błędów i brak wywołań przy każdej
// klatce przewijania. node tests/page-bridge/verify-bridge.cjs
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const read = (f) => fs.readFileSync(path.join(__dirname, '../../app/src/main/assets/JavaScript', f), 'utf8');

const src = read('clint_runtime.js');
const part = (from, to) => src.slice(src.indexOf(from), src.indexOf(to));
const context = {
  // Bez „w” nikt nie czeka na wynik; odrzucenie nie może wtedy zostawić błędu w konsoli strony.
  browser: { runtime: { sendNativeMessage: (_, m) => m.w ? Promise.resolve('{"r":"granted"}') : Promise.reject(undefined) } },
  permCache: {}, CFG: { perm: {}, snap: {}, dsx: [] }, W: { Promise }, exportFunction: (f) => f, Promise, JSON,
};
vm.createContext(context);
vm.runInContext(part('function post(msg)', 'function ser(v)') + part('function toArgs', 'function exposeInterface'), context);

let unhandled = 0;
process.on('unhandledRejection', () => { unhandled++; });
(async () => {
  assert.strictEqual(context.invoke('B', 'state', 'p', ['h']), 'default');
  context.invoke('B', 'report', 'v', [true]);
  await new Promise((done) => setTimeout(done, 20));
  assert.strictEqual(context.invoke('B', 'state', 'p', ['h']), 'granted');
  assert.strictEqual(await context.invoke('B', 'read', 'a', []), 'granted');
  assert.strictEqual(unhandled, 0);

  const calls = [];
  const on = {};
  const document = { addEventListener: (name, f) => { on[name] = f; }, documentElement: {}, body: {} };
  vm.runInNewContext(read('scroll_tracker.js'), { window: {}, document, Date, NestedScrollBridge: { onNestedScroll: (v) => calls.push(v) } });
  for (let i = 0; i < 100; i++) on.scroll({ target: document });
  assert.deepStrictEqual(calls, [false]);
  for (let i = 0; i < 20; i++) on.scroll({ target: { scrollTop: 5 } });
  on.scroll({ target: document });
  assert.deepStrictEqual(calls, [false, true, false]);
  console.log('OK: most strony i przewijanie');
})().catch((e) => { console.error(e); process.exit(1); });
