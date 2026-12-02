/* Shared top-level content-script core. The native bridge owns persistence. */
function createVideoMarkers() {
  const KIND = "videoMarkers";
  const ATTRIBUTE = "data-clint-video-marked-v1";
  const LIMIT = 8192;
  const FIXTURE_TARGET = "https://browserg-marker.invalid/video/fixture-1";
  const mediaSelector = "img,video";
  const visualSelector = "img,video[poster]";
  const tileSelector = 'article,li,[role="article"],[data-video-id],[itemscope]';
  const encoder = new TextEncoder();
  const cache = new Map();
  const rendered = new Set();
  const deferred = new Set();
  const roots = [];
  const queued = [];
  const splitBatches = [];
  let bindings = new WeakMap();
  let retriedNodes = new WeakSet();
  let deferredNodes = new WeakSet();
  let deferredOverflow = false, recoverRender = false;
  let observer, timer, walker, walkingRoot, flight, connection, scope, hit, fixture, fixtureLink, dirtyTimer, waitingForBody;
  let route, base, hidden = false, dirty = false;
  let ready = false, lastProbeRevision = 0;
  let sequence = 0;
  let revision = 0;
  let storageRevision = null;
  let diagnostics;
  const token = () => Date.now().toString(36) + "-" + (++sequence).toString(36) + "-" + Math.random().toString(36).slice(2);
  const documentInstance = token();
  const UNKNOWN_REVISION = "UNKNOWN";
  const knownRevision = value => Number.isSafeInteger(value) && value >= 0;
  // Android JSONStringer escapes every slash. Reserve space for either escaping of line separators as well.
  const bytes = value => encoder.encode(JSON.stringify(value).replace(/\//g, "\\/")
    .replace(/[\u2028\u2029]/g, "\\u2028")).length;

  function note(stage, delta = 1) {
    const lab = diagnostics;
    if (!lab) return;
    try {
      const count = (lab.counts[stage] || 0) + delta;
      if (count > 2147483647) lab.failed = true;
      lab.counts[stage] = Math.min(2147483647, count);
      if (!lab.timer && !lab.failed) lab.timer = setTimeout(() => {
        lab.timer = undefined;
        if (diagnostics === lab) reportDiagnostics("LAB_COUNTS", lab.runId);
      }, 250);
    } catch (_) {
      lab.failed = true;
    }
  }

  function send(fields, p = connection) {
    if (!p) return false;
    const message = envelope(fields);
    try {
      if (bytes(message) > LIMIT) return false;
      p.postMessage(message);
      return true;
    } catch (_) {
      return false;
    }
  }

  function envelope(fields) {
    return Object.assign({ k: KIND, nativeApp: "clint", schemaVersion: 1, documentInstance }, scope || {}, fields);
  }

  function absolute(raw) {
    const value = raw?.trim();
    if (!value || value === "#" || value.length > 4096) return "";
    try { return new URL(value, document.baseURI).href; } catch (_) { return ""; }
  }

  function insideFixture(node) {
    return !fixture || fixture.contains(node);
  }

  function linkTarget(node) {
    if (node === fixtureLink) return node.hasAttribute("href") ? "" : FIXTURE_TARGET;
    return absolute(node.getAttribute("href"));
  }

  // Limit traversal even on malformed cards with thousands of siblings.
  function tileEvidence(tile) {
    const tree = document.createTreeWalker(tile, NodeFilter.SHOW_ELEMENT);
    const targets = new Set();
    const objectUrls = new Set();
    let visuals = 0;
    let node = tile;
    for (let i = 0; i <= 48; i++, node = tree.nextNode()) {
      if (!node) return { targets, visuals, objectUrls };
      if (node.matches(visualSelector)) visuals++;
      if (node !== fixtureLink && !node.matches("a[href]")) continue;
      const target = linkTarget(node);
      targets.add(target);
      if (targets.size > 1) return null;
      if (target && (node.getAttribute("itemprop") || "").trim().split(/\s+/).includes("url") &&
          ancestor(node, "[itemscope]", 16) === tile) objectUrls.add(target);
    }
    return null;
  }

  function ancestor(node, selector, limit) {
    for (let item = node, depth = 0; item && depth < limit; item = item.parentElement, depth++) {
      if (item === document.body || item === document.documentElement) break;
      if (item.matches(selector)) return item;
    }
    return null;
  }

  function extract(node) {
    if (!node.isConnected || node.ownerDocument !== document || node.getRootNode() !== document ||
        !node.matches(mediaSelector) || !insideFixture(node)) return { reason: "NO_VISUAL" };
    if (node.localName === "video" && !absolute(node.getAttribute("poster"))) return { reason: "VIDEO_NO_POSTER" };
    const tile = ancestor(node, tileSelector, 5);
    const actualLink = ancestor(node, "a[href]", 16);
    const synthetic = !!fixtureLink && fixtureLink.contains(node);
    if (synthetic && actualLink) return { reason: "FIXTURE_LINK_CHANGED" };
    const link = synthetic ? fixtureLink : actualLink;
    const itemType = tile?.getAttribute("itemtype") || "";
    const videoObject = tile?.hasAttribute("itemscope") &&
      /^https?:\/\/schema\.org\/VideoObject\/?$/.test(itemType);
    let target = link ? linkTarget(link) : "";
    if (link && !target) return { reason: "NO_TARGET" };
    if (link) {
      const evidence = tileEvidence(link);
      if (!evidence || evidence.visuals !== 1) return { reason: "NO_UNIQUE_VISUAL" };
    }
    let objectUrl = false;
    if (tile) {
      const evidence = tileEvidence(tile);
      if (!evidence || (target && evidence.targets.size && !evidence.targets.has(target))) return { reason: "CONFLICT_OR_LARGE_TILE" };
      if (!link && evidence.visuals !== 1) return { reason: "NO_UNIQUE_VISUAL" };
      if (!target && evidence.targets.size === 1) target = evidence.targets.values().next().value;
      objectUrl = videoObject && evidence.visuals === 1 && evidence.objectUrls.has(target);
    }
    if (!target) return { reason: "NO_TARGET" };
    const videoId = objectUrl ? (tile.getAttribute("data-video-id") || "").slice(0, 129) : "";
    const resourceEvidence = node.localName === "img" ? {
      current: node.currentSrc || "",
      source: absolute(node.getAttribute("src")),
      lazy: absolute(node.getAttribute("data-src")),
      hasSrcset: !!(node.getAttribute("srcset") || node.parentElement?.localName === "picture")
    } : { current: absolute(node.getAttribute("poster")), source: "", lazy: "", hasSrcset: false };
    const record = { target, proof: objectUrl ? "VIDEO_OBJECT_URL" : node.localName === "video" ? "VIDEO_POSTER" : "EXACT_ONLY", videoId };
    if (actualLink && rootAnchorConflict(actualLink, target)) return { reason: "CONFLICT_OR_LARGE_TILE" };
    return { record, resourceEvidence, signature: JSON.stringify(record), link: actualLink, tile, synthetic };
  }

  function rootAnchorConflict(link, target) {
    // The link itself is authoritative for a directly linked image. A nested
    // anchor can occur after script hydration, despite HTML parser rules.
    const parentLink = ancestor(link.parentElement, "a[href]", 16);
    return !!parentLink && absolute(parentLink.getAttribute("href")) !== target;
  }

  function removeMark(node) {
    if (rendered.delete(node)) {
      node.removeAttribute(ATTRIBUTE);
      if (deferred.size || deferredOverflow) recoverRender = true;
    }
  }

  function deferRender(node) {
    if (deferredNodes.has(node)) return;
    if (deferred.size >= 64) {
      deferredOverflow = true;
      note("deferred_overflow");
      return;
    }
    deferredNodes.add(node);
    deferred.add(new WeakRef(node));
  }

  function recoverDeferred() {
    for (let i = 0; i < 8 && deferred.size && roots.length < 64; i++) {
      const ref = deferred.values().next().value;
      deferred.delete(ref);
      const node = ref.deref();
      if (!node) continue;
      deferredNodes.delete(node);
      enqueue(node);
    }
    if (!deferred.size) {
      if (deferredOverflow) {
        deferredOverflow = false;
        enqueue(fixture || document.documentElement);
      }
      recoverRender = false;
    }
  }

  function clearMarks() {
    for (const node of rendered) node.removeAttribute(ATTRIBUTE);
    rendered.clear();
  }

  function apply(entry, state) {
    const { node, signature, binding } = entry;
    let current;
    try { current = extract(node); } catch (_) { note("element_error"); }
    if (!scope || hidden || route !== location.href || base !== document.baseURI ||
        bindings.get(node) !== binding || binding.revision !== revision || current?.signature !== signature ||
        current.link !== binding.link || current.tile !== binding.tile) {
      note("loss_binding");
      return;
    }
    note("binding_revalidated");
    if (state === "MARKED") {
      if (!rendered.has(node) && rendered.size >= 512) {
        note("visual_limit");
        note("loss_render");
        deferRender(node);
        return;
      }
      node.setAttribute(ATTRIBUTE, "");
      rendered.add(node);
      note("render_applied");
    } else {
      removeMark(node);
      note("binding_unmarked");
    }
  }

  function enqueue(root) {
    if (!root?.isConnected || root.nodeType !== Node.ELEMENT_NODE || !insideFixture(root)) return;
    if (roots.some(pending => pending.contains(root))) return;
    for (let i = roots.length - 1; i >= 0; i--) {
      if (root.contains(roots[i])) roots.splice(i, 1);
    }
    if (roots.length >= 64) {
      note("dirty_overflow");
      dirty = true;
      recoverLater();
      return;
    }
    roots.push(root);
  }

  function recoverLater() {
    if (dirtyTimer || !scope || !observer) return;
    dirtyTimer = setTimeout(() => {
      dirtyTimer = undefined;
      if (!observer || !dirty) return;
      if (roots.length || walker || queued.length || flight) {
        recoverLater();
        return;
      }
      dirty = false;
      note("dirty_recovery");
      enqueue(fixture || document.documentElement);
      schedule();
    }, 240);
  }

  function mutationRoot(node) {
    if (!node || node.nodeType !== Node.ELEMENT_NODE) return null;
    return ancestor(node, tileSelector, 5) || ancestor(node, "a[href],picture", 16) ||
      (node.localName === "source" ? node.parentElement : node);
  }

  function onMutations(records) {
    if (checkContext()) return;
    let overflow = records.length > 64;
    const changed = new Set();
    for (let i = 0; i < Math.min(records.length, 64); i++) {
      const mutation = records[i];
      const root = mutationRoot(mutation.target);
      const localChange = root && root.matches(tileSelector + ",a,picture,video");
      if (mutation.type === "attributes" || root !== mutation.target || localChange) {
        if (root) changed.add(root);
      }
      if (mutation.type === "childList") {
        const added = mutation.addedNodes;
        overflow ||= added.length > 64 || mutation.removedNodes.length > 64;
        for (let j = 0; j < Math.min(added.length, 64) && changed.size < 64; j++) {
          if (added[j].nodeType === Node.ELEMENT_NODE) changed.add(added[j]);
        }
        overflow ||= changed.size >= 64;
      }
    }
    if (overflow) {
      clearMarks();
      resetWork();
      dirty = true;
      note("mutation_overflow");
      recoverLater();
    } else {
      const changedRoots = [...changed];
      const affected = node => !node.isConnected || changedRoots.some(root => root.contains(node));
      for (const node of rendered) if (affected(node)) removeMark(node);
      for (const entry of queued) if (affected(entry.node)) bindings.delete(entry.node);
      for (const batch of [flight, ...splitBatches]) {
        for (const entry of batch?.entries.values() || []) {
          for (const occurrence of entry.occurrences) if (affected(occurrence.node)) bindings.delete(occurrence.node);
        }
      }
      const pressed = hit?.node.deref();
      if (pressed && affected(pressed)) hit = undefined;
      for (const root of changed) enqueue(root);
    }
    schedule();
  }

  function canRecoverRender() {
    return recoverRender && rendered.size < 512 && !flight && !splitBatches.length && !queued.length;
  }

  function schedule() {
    if (!timer && observer && ready && (roots.length || walker || canRecoverRender()) &&
        queued.length < 64) timer = setTimeout(slice, 16);
  }

  function slice() {
    timer = undefined;
    if (!observer || checkContext()) return;
    const start = performance.now();
    if (canRecoverRender()) recoverDeferred();
    note("slices");
    for (let visited = 0; visited < 64 && performance.now() - start < 4 && queued.length < 64; visited++) {
      if (!walker) {
        walkingRoot = roots.shift();
        if (!walkingRoot) break;
        if (!walkingRoot.isConnected) continue;
        walker = document.createTreeWalker(walkingRoot, NodeFilter.SHOW_ELEMENT);
      }
      const node = walkingRoot || walker.nextNode();
      walkingRoot = undefined;
      if (!node) { walker = undefined; continue; }
      note("nodes");
      try {
        if (!node.matches(mediaSelector)) continue;
        note("discovered");
        const result = extract(node);
        if (!result.record) {
          note(result.reason);
          note("loss_extraction");
          continue;
        }
        note("extracted");
        const binding = { revision, link: result.link, tile: result.tile };
        bindings.set(node, binding);
        const entry = { node, binding, signature: result.signature, record: result.record };
        if (cache.has(entry.signature)) {
          const state = cache.get(entry.signature);
          cache.delete(entry.signature);
          cache.set(entry.signature, state);
          note("cache_hit");
          note("identified");
          apply(entry, state);
        } else queued.push(entry);
      } catch (_) {
        note("element_error");
        removeMark(node);
        if (retriedNodes.has(node)) note("loss_extraction");
        else {
          retriedNodes.add(node);
          note("element_retry");
          enqueue(node);
        }
      }
    }
    const lab = diagnostics;
    if (lab) {
      try {
        lab.counts.maxSliceUs = Math.max(lab.counts.maxSliceUs || 0, Math.round((performance.now() - start) * 1000));
      } catch (_) {
        lab.failed = true;
      }
    }
    pump();
    schedule();
  }

  function pump() {
    if (flight || !scope || !observer || !ready) return;
    if (splitBatches.length) {
      flight = splitBatches.shift();
      transmit(flight);
      return;
    }
    if (!queued.length) return;
    const entries = new Map();
    const fields = { op: "LOOKUP", requestId: token(), records: [] };
    let count = 0;
    while (queued.length && count < 32) {
      const entry = queued[0];
      const existing = entries.get(entry.signature);
      if (existing) {
        existing.occurrences.push(entry);
      } else {
        const record = { ...entry.record, id: fields.records.length + 1 };
        fields.records.push(record);
        if (bytes(envelope(fields)) > LIMIT) {
          fields.records.pop();
          if (entries.size) break;
          note("envelope_limit");
          note("loss_transport");
          queued.shift();
          continue;
        }
        entries.set(entry.signature, { record, occurrences: [entry] });
      }
      count++;
      queued.shift();
    }
    if (!entries.size) { schedule(); return; }
    flight = { fields, entries, attempts: 0, accepted: false };
    transmit(flight);
  }

  function transmit(batch) {
    batch.attempts++;
    note(batch.attempts === 1 ? "lookup_sent" : "retry");
    if (batch.attempts === 1) note("records_sent", batch.entries.size);
    send(batch.fields);
    batch.timer = setTimeout(() => {
      if (flight !== batch || checkContext()) return;
      if (batch.attempts === 1) { transmit(batch); return; }
      flight = undefined;
      note(batch.accepted ? "reply_timeout" : "ack_timeout");
      for (const { occurrences } of batch.entries.values()) {
        note("unknown", occurrences.length);
        note("loss_transport", occurrences.length);
      }
      pump();
      schedule();
    }, 2000);
  }

  function finishNack(message) {
    const batch = flight;
    if (!batch || message.requestId !== batch.fields.requestId) return;
    clearTimeout(batch.timer);
    flight = undefined;
    if (message.reason === "OVERSIZE" && batch.entries.size > 1 && !batch.split && batch.attempts === 1) {
      const entries = [...batch.entries];
      const half = Math.ceil(entries.length / 2);
      for (const group of [entries.slice(0, half), entries.slice(half)]) {
        splitBatches.push({ entries: new Map(group), attempts: 0, split: true, accepted: false,
          fields: { op: "LOOKUP", requestId: token(), records: group.map(([, entry]) => entry.record) } });
      }
      note("oversize_split");
    } else {
      note("lookup_nack");
      for (const { occurrences } of batch.entries.values()) note("loss_transport", occurrences.length);
    }
    pump();
    schedule();
  }

  function finishLookup(message) {
    const batch = flight;
    if (!batch || message.requestId !== batch.fields.requestId) { note("stale_reply"); return; }
    const known = knownRevision(message.dbRevision);
    if (!known && message.dbRevision !== UNKNOWN_REVISION) return;
    clearTimeout(batch.timer);
    flight = undefined;
    if (known && storageRevision !== null && message.dbRevision < storageRevision) {
      note("stale_reply");
      refresh();
      return;
    }
    if (known) storageRevision = message.dbRevision;
    note("reply_received");
    const records = new Map();
    if (Array.isArray(message.records)) {
      for (const record of message.records) {
        if (record && Number.isInteger(record.id) && ["MARKED", "UNMARKED", "UNKNOWN", "REJECTED"].includes(record.state)) {
          records.set(record.id, record);
        }
      }
    }
    const missing = new Map();
    for (const [signature, entry] of batch.entries) {
      const result = records.get(entry.record.id);
      if (!result && batch.attempts === 1) {
        missing.set(signature, entry);
        continue;
      }
      const value = known || result?.state === "REJECTED" ? result?.state || "UNKNOWN" : "UNKNOWN";
      if (value === "MARKED" || value === "UNMARKED") {
        note("identified", entry.occurrences.length);
        cache.set(signature, value);
        if (cache.size > 512) cache.delete(cache.keys().next().value);
      } else {
        note(value === "REJECTED" ? "rejected" : "unknown", entry.occurrences.length);
        const failure = !result || ["DB_ERROR", "NATIVE_TIMEOUT", "NATIVE_BACKPRESSURE", "RESOLVER_ERROR"].includes(result.reason) ?
          "loss_lookup" : "loss_identity";
        note(failure, entry.occurrences.length);
        continue;
      }
      for (const occurrence of entry.occurrences) {
        try { apply(occurrence, value); } catch (_) { note("element_error"); }
      }
    }
    if (missing.size) {
      flight = { entries: missing, attempts: 1, split: batch.split, accepted: false,
        fields: { op: "LOOKUP", requestId: token(), records: [...missing.values()].map(entry => entry.record) } };
      transmit(flight);
      return;
    }
    pump();
    schedule();
  }

  function resetWork() {
    revision++;
    bindings = new WeakMap();
    retriedNodes = new WeakSet();
    deferredNodes = new WeakSet();
    deferred.clear();
    deferredOverflow = recoverRender = false;
    cache.clear();
    if (flight) clearTimeout(flight.timer);
    flight = undefined;
    splitBatches.length = 0;
    queued.length = 0;
    roots.length = 0;
    walker = walkingRoot = undefined;
    hit = undefined;
  }

  function refresh() {
    resetWork();
    clearMarks();
    if (!observer) return;
    enqueue(fixture || document.documentElement);
    schedule();
  }

  function stopWork() {
    observer?.disconnect();
    observer = undefined;
    if (waitingForBody) document.removeEventListener("DOMContentLoaded", waitingForBody);
    waitingForBody = undefined;
    clearTimeout(timer);
    clearTimeout(dirtyTimer);
    timer = dirtyTimer = undefined;
    dirty = false;
    resetWork();
    clearMarks();
    fixture?.remove();
    fixture = fixtureLink = undefined;
  }

  function makeFixture() {
    const box = document.createElement("aside");
    const link = document.createElement("a");
    // A private target association exercises the shared extractor without a navigable href.
    fixtureLink = link;
    link.setAttribute("itemprop", "url");
    for (const type of ["click", "auxclick", "dragstart", "keydown"]) {
      box.addEventListener(type, event => {
        if (type !== "keydown" || event.key === "Enter" || event.key === " ") event.preventDefault();
      }, true);
    }
    const img = document.createElement("img");
    img.width = 160;
    img.height = 90;
    img.alt = "BrowserG — TestLab";
    img.src = "data:image/svg+xml," + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" id="browserg-marker-fixture-v1" width="160" height="90"><rect width="160" height="90" fill="#24343d"/><path d="M68 27v36l32-18z" fill="white"/></svg>');
    link.append(img);
    box.setAttribute("itemscope", "");
    box.setAttribute("itemtype", "https://schema.org/VideoObject");
    box.append(link);
    document.body.prepend(box);
    return box;
  }

  function startWork(message) {
    stopWork();
    if (message.fixture === true && !document.body) {
      waitingForBody = () => {
        waitingForBody = undefined;
        if (scope?.challenge === message.challenge && scope.docEpoch === message.docEpoch && !hidden) startWork(message);
      };
      document.addEventListener("DOMContentLoaded", waitingForBody, { once: true });
      return;
    }
    if (message.fixture === true) fixture = makeFixture();
    observer = new MutationObserver(onMutations);
    observer.observe(document, {
      subtree: true, childList: true, attributes: true,
      attributeFilter: ["href", "src", "srcset", "poster", "data-src", "data-video-id", "itemscope", "itemtype", "itemprop", "role"]
    });
    confirmReady();
  }

  function confirmReady() {
    if (!observer || !send({ op: "READY_ACK" })) return;
    if (!ready) {
      ready = true;
      refresh();
    }
  }

  function checkContext() {
    if (!scope) return true;
    if (route === location.href && base === document.baseURI) return false;
    const p = connection;
    if (diagnostics) reportDiagnostics("LAB_COUNTS", diagnostics.runId);
    stopWork();
    send({ op: "CONTEXT_CHANGED" }, p);
    scope = undefined;
    return true;
  }

  function flushMutations() {
    const pending = observer?.takeRecords?.();
    if (pending?.length) onMutations(pending);
  }

  function captureHit(event, target) {
    if (!observer || !ready || !scope || checkContext() || !event.isTrusted) return "";
    flushMutations();
    let stack;
    try { stack = document.elementsFromPoint(event.clientX, event.clientY); } catch (_) { return ""; }
    const node = target?.matches?.(mediaSelector) ? target :
      stack.slice(0, 12).find(item => item.matches(mediaSelector) &&
        (target?.contains?.(item) || ancestor(item, "a[href]", 16)?.contains(target)));
    if (!node || !stack.includes(node)) return "";
    let result;
    try { result = extract(node); } catch (_) { return ""; }
    if (!result.record) return "";
    hit = { node: new WeakRef(node), id: token(), signature: result.signature, revision,
      link: result.link && new WeakRef(result.link), tile: result.tile && new WeakRef(result.tile),
      resource: result.resourceEvidence.current || result.resourceEvidence.source, at: performance.now() };
    return hit.id;
  }

  function proof(message) {
    flushMutations();
    if (!hit || hit.revision !== revision || hit.id !== message.hitId || performance.now() - hit.at > 30000 || checkContext()) return;
    try {
      const node = hit.node.deref();
      if (!node) return;
      const result = extract(node);
      if (result.signature !== hit.signature ||
          (result.link ? result.link !== hit.link?.deref() : !!hit.link) ||
          (result.tile ? result.tile !== hit.tile?.deref() : !!hit.tile)) return;
      const image = result.resourceEvidence.current || result.resourceEvidence.source;
      if (hit.resource !== image) return;
      send({ op: "HIT_RESULT", requestId: message.requestId, hitId: hit.id, record: result.record,
        image: !result.link && image.length <= 2048 ? image : "",
        hasAnchor: !!result.link, fixture: result.synthetic });
    } catch (_) { note("element_error"); }
  }

  function reportDiagnostics(op, runId) {
    const lab = diagnostics;
    if (lab?.runId !== runId) return;
    try {
      const fields = { op, runId, counts: lab.counts };
      if (op === "LAB_FINAL") fields.pending = {
        roots: roots.length, walker: !!walker, dirty: dirty || !!dirtyTimer, queued: queued.length,
        inFlight: flight?.entries.size || 0, splitBatches: splitBatches.length, retry: !!flight && flight.attempts > 1,
        deferred: deferred.size, deferredOverflow, waitingForBody: !!waitingForBody,
        telemetryLoss: lab.failed === true, observing: !!observer
      };
      if (!send(fields)) lab.failed = true;
    } catch (_) {
      lab.failed = true;
    }
  }

  function stopDiagnostics() {
    const lab = diagnostics;
    diagnostics = undefined;
    if (lab?.timer) {
      try { clearTimeout(lab.timer); } catch (_) { /* A stale callback also checks lab identity. */ }
    }
  }

  function message(message, p) {
    if (!message || message.nativeApp !== "clint" || message.schemaVersion !== 1 || p !== connection) return;
    const matchesScope = scope && ["challenge", "contextRevision", "docEpoch"].every(key => message[key] === scope[key]);
    if (message.op === "PROBE") {
      if (hidden || !/^https?:$/.test(location.protocol) || !Number.isSafeInteger(message.contextRevision)) return;
      if (message.contextRevision <= lastProbeRevision) {
        if (matchesScope && !checkContext()) send({ op: "HELLO", route });
        return;
      }
      stopWork();
      stopDiagnostics();
      ready = false;
      route = location.href;
      base = document.baseURI;
      lastProbeRevision = message.contextRevision;
      scope = { challenge: message.challenge, contextRevision: message.contextRevision, docEpoch: message.docEpoch };
      send({ op: "HELLO", route });
      return;
    }
    if (!matchesScope) return;
    if (message.op === "SUSPEND") { stopWork(); stopDiagnostics(); scope = undefined; ready = false; return; }
    if (checkContext() || !ready && message.op !== "READY") return;
    switch (message.op) {
      case "READY":
        if (message.documentInstance !== documentInstance ||
            (!knownRevision(message.dbRevision) && message.dbRevision !== UNKNOWN_REVISION)) return;
        if (observer) confirmReady();
        else if (!waitingForBody) {
          storageRevision = knownRevision(message.dbRevision) ? message.dbRevision : null;
          startWork(message);
        }
        break;
      case "ACK":
        if (flight?.fields.requestId !== message.requestId) break;
        if (message.accepted === true) flight.accepted = true;
        else if (message.accepted === false) finishNack(message);
        break;
      case "LOOKUP_RESULT":
        flushMutations();
        finishLookup(message);
        break;
      case "INVALIDATE":
      case "MARK_COMMITTED":
        if (knownRevision(message.dbRevision) && (storageRevision === null || message.dbRevision >= storageRevision)) {
          storageRevision = message.dbRevision;
          refresh();
        } else if (message.op === "INVALIDATE" && message.dbRevision === UNKNOWN_REVISION) {
          refresh();
        }
        break;
      case "CHECK_HIT":
        proof(message);
        break;
      case "LAB_START":
        if (diagnostics?.runId !== message.runId) {
          stopDiagnostics();
          diagnostics = { runId: message.runId, counts: Object.create(null) };
          if (observer) refresh();
        }
        break;
      case "LAB_SAMPLE":
        reportDiagnostics("LAB_COUNTS", message.runId);
        break;
      case "LAB_STOP":
        if (diagnostics?.runId !== message.runId) break;
        flushMutations();
        reportDiagnostics("LAB_FINAL", message.runId);
        stopDiagnostics();
        if (fixture) {
          stopWork();
          ready = false;
          scope = undefined;
        }
        break;
    }
  }

  function routeSignal() {
    if (scope) checkContext();
  }

  window.addEventListener("popstate", routeSignal);
  window.addEventListener("hashchange", routeSignal);
  window.addEventListener("pagehide", () => {
    hidden = true;
    if (diagnostics) reportDiagnostics("LAB_COUNTS", diagnostics.runId);
    if (scope) send({ op: "HIDDEN" });
    stopWork();
    scope = undefined;
    stopDiagnostics();
  });
  window.addEventListener("pageshow", event => {
    hidden = false;
    if (event.persisted && connection) send({ op: "AVAILABLE", signal: "BFCACHE_PAGESHOW" });
  });

  return {
    captureHit,
    message,
    connected(p) {
      if (connection !== p) {
        stopWork();
        stopDiagnostics();
        scope = undefined;
        ready = false;
        lastProbeRevision = 0;
      }
      connection = p;
      send({ op: "AVAILABLE" });
    },
    disconnected(p) {
      if (connection !== p) return;
      stopWork();
      stopDiagnostics();
      scope = connection = undefined;
    }
  };
}
