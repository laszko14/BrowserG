/* TestLab-only popup activation and lifecycle diagnostics. */
var __markersLabActive = null;

function __markersUtf8Size(value) {
  try { return new TextEncoder().encode(value).length; }
  catch (e) { return unescape(encodeURIComponent(value)).length; }
}

function __markersParseUrl(raw, base) {
  try {
    if (raw.length > 4096 || __markersUtf8Size(raw) > 4096) return { reason: "URL_TOO_LONG" };
    var value = new URL(String(raw), base || document.baseURI).href;
    if (!/^https?:/.test(value)) return { reason: "URL_SCHEME_UNSUPPORTED" };
    return __markersUtf8Size(value) <= 4096 ? { url: value } : { reason: "URL_TOO_LONG" };
  } catch (e) { return { reason: "URL_INVALID" }; }
}

// Correlate only a shared, already serialized HTTP(S) subset; keep path/query/fragment bytes.
function __markersNavigationKey(url) {
  if (!url || !/^https?:\/\/[a-z0-9-]+(?:\.[a-z0-9-]+)*(?::[1-9][0-9]{0,4})?\/[A-Za-z0-9._~!$&'()*+,;=:@/?#%-]*$/.test(url) ||
      /%(?![0-9A-Fa-f]{2})/.test(url)) return null;
  return url;
}

function __markersTargetKind(target, baseTarget) {
  var value = String(target || baseTarget || "").trim();
  var keyword = value.toLowerCase();
  if (!value || keyword === "_self") return "CURRENT";
  if (keyword === "_blank") return "NEW";
  if (keyword === "_parent" || keyword === "_top") return "CURRENT";
  return "NAMED";
}

function __markersMessage(run, kind, extra) {
  var result = { nativeApp: "clint", k: kind, runId: run.runId, generation: run.generation,
    documentToken: run.documentToken };
  Object.keys(extra || {}).forEach(function (key) { result[key] = extra[key]; });
  return result;
}

function __markersSend(run, kind, extra) {
  if (!run || run.stopping || __markersLabActive !== run || !run.port || run.port !== port) return false;
  try { run.port.postMessage(__markersMessage(run, kind, extra)); return true; }
  catch (e) { run.unknownLoss++; return false; }
}

function __markersStart(message) {
  if (!message || message.nativeApp !== "clint" || message.scope !== "ACTIVE_TAB" ||
      !/^[0-9a-f-]{36}$/.test(message.runId) || !Number.isInteger(message.generation) || !message.budgets || !port ||
      !Number.isInteger(message.remainingMs) || message.remainingMs <= 0 || message.remainingMs > 60000) return;
  if (__markersLabActive && __markersLabActive.runId === message.runId &&
      __markersLabActive.generation === message.generation && __markersLabActive.port === port &&
      !__markersLabActive.stopping) return;
  if (__markersLabActive) __markersStop(__markersLabActive, "REPLACED", false);
  var budgets = message.budgets;
  var run = {
    runId: message.runId, generation: message.generation, port: port,
    deadlineMonoMs: performance.now() + message.remainingMs,
    documentToken: message.documentToken, documentAlias: String(message.documentAlias || ""),
    frameAlias: String(message.frameAlias || ""),
    queue: [], queueBytes: 0, inFlight: null, ackTimer: null,
    nextBatchSeq: 0, sourceSeq: 0, lastSentSeq: 0, ordinaryProduced: 0,
    eventLimit: Math.max(0, Number(budgets.events) || 0),
    ordinaryLimit: Math.min(1500, Math.max(0, Number(budgets.ordinaryEvents) || 0)),
    batchesSent: 0, batchBytes: 0, queueHighRecords: 0, queueHighBytes: 0,
    dropped: 0, rejected: 0, truncated: 0, unknownLoss: 0, budgetHits: 0,
    flushTimer: null, routeTimer: null, deadlineTimer: null, stopping: false,
    routeRevision: Number(message.routeRevision) || 0, lastUrl: location.href, listeners: []
  };
  __markersLabActive = run;
  run.deadlineTimer = setTimeout(function () { __markersStop(run, "DEADLINE", true); }, message.remainingMs);
  __markersSend(run, "markersHello", {
    capabilities: { navigationDiagnostics: true, mutationObserver: true, historyApiUnpatched: true, rawUrlsExported: false },
    fixtures: [], documentAlias: run.documentAlias, frameAlias: run.frameAlias,
    isTop: isTop, routeRevision: run.routeRevision
  });
  __markersEmit(run, "FRAME_STATUS", { status: "AVAILABLE", reason: isTop ? "TOP_PORT_HELLO" : "FRAME_PORT_HELLO" }, true);
  __markersListener(run, document, "click", function (event) { __markersActivation(run, event, "POINTER"); });
  __markersListener(run, document, "auxclick", function (event) { __markersActivation(run, event, "AUXILIARY"); });
  __markersAddRouteListeners(run);
}

function __markersCurrent(run) {
  return __markersLabActive === run && run.port === port && !run.stopping && performance.now() < run.deadlineMonoMs;
}

function __markersEmit(run, type, fields, critical, sourceMonoMs) {
  if (!run || run.stopping || __markersLabActive !== run) return false;
  if (performance.now() >= run.deadlineMonoMs) { __markersStop(run, "DEADLINE", true); return false; }
  var isCritical = !!critical;
  if (run.sourceSeq >= run.eventLimit || (!isCritical && run.ordinaryProduced >= run.ordinaryLimit)) {
    run.dropped++; run.budgetHits++;
    return false;
  }
  run.sourceSeq++;
  if (isCritical) run.criticalProduced++; else run.ordinaryProduced++;
  var record = { type: type, sourceSeq: run.sourceSeq, sourceMonoMs: sourceMonoMs === undefined ? performance.now() : sourceMonoMs, routeRevision: run.routeRevision };
  Object.keys(fields || {}).forEach(function (key) {
    if (key === "type" || key === "sourceSeq" || key === "sourceMonoMs" || key === "routeRevision") return;
    record[key] = fields[key];
  });
  var text = JSON.stringify(record), byteCount = __markersUtf8Size(text);
  if (byteCount > 8 * 1024) { run.truncated++; run.dropped++; return false; }
  var queueLimitRecords = 64, queueLimitBytes = 16 * 1024;
  while (run.queue.length >= queueLimitRecords || run.queueBytes + byteCount > queueLimitBytes) {
    var evict = run.queue.findIndex(function (entry) { return !entry.critical; });
    if (isCritical && evict >= 0) {
      run.queueBytes -= run.queue[evict].bytes; run.queue.splice(evict, 1); run.dropped++;
    } else { run.dropped++; if (isCritical) run.budgetHits++; return false; }
  }
  run.queue.push({ record: record, bytes: byteCount, critical: isCritical });
  run.queueBytes += byteCount;
  run.queueHighRecords = Math.max(run.queueHighRecords, run.queue.length);
  run.queueHighBytes = Math.max(run.queueHighBytes, run.queueBytes);
  __markersFlushSoon(run);
  return true;
}

function __markersFlushSoon(run) {
  if (!run || !__markersCurrent(run) || run.flushTimer !== null) return;
  run.flushTimer = setTimeout(function () { run.flushTimer = null; __markersFlush(run); }, 16);
}

function __markersFlush(run) {
  if (!run || run.stopping || __markersLabActive !== run || run.inFlight || !run.queue.length) return;
  if (performance.now() >= run.deadlineMonoMs) { __markersStop(run, "DEADLINE", true); return; }
  var now = performance.now(), eligible = run.batchTimes || (run.batchTimes = []);
  while (eligible.length && now - eligible[0] >= 1000) eligible.shift();
  if (eligible.length >= 4) {
    run.flushTimer = setTimeout(function () { run.flushTimer = null; __markersFlush(run); }, Math.max(1, 1000 - (now - eligible[0])));
    return;
  }
  var records = [], maxRecords = 32, route = run.queue[0].record.routeRevision;
  while (run.queue.length && records.length < maxRecords) {
    var item = run.queue[0];
    if (item.record.routeRevision !== route) break;
    var candidate = records.concat([item.record]);
    var message = { nativeApp: "clint", k: "markersBatch", runId: run.runId, generation: run.generation,
      documentToken: run.documentToken, routeRevision: route, batchSeq: run.nextBatchSeq + 1,
      sourceSeq: item.record.sourceSeq, records: candidate };
    if (__markersUtf8Size(JSON.stringify(message)) > 8 * 1024 - 256) {
      if (!records.length) { run.queue.shift(); run.queueBytes -= item.bytes; run.dropped++; run.truncated++; }
      break;
    }
    records.push(item.record);
    run.queue.shift(); run.queueBytes -= item.bytes;
  }
  if (!records.length) { if (run.queue.length) __markersFlushSoon(run); return; }
  var batchSeq = ++run.nextBatchSeq, lastSeq = records[records.length - 1].sourceSeq;
  var payload = __markersMessage(run, "markersBatch", {
    routeRevision: route, batchSeq: batchSeq, sourceSeq: lastSeq, records: records,
    nodesVisitedDelta: 0, slicesDelta: 0, maxSliceMs: 0,
    queueHighWaterRecords: run.queueHighRecords, queueHighWaterBytes: run.queueHighBytes
  });
  var bytes = __markersUtf8Size(JSON.stringify(payload));
  if (bytes > 8 * 1024) {
    run.dropped += records.length; run.truncated += records.length;
    __markersFlushSoon(run); return;
  }
  run.inFlight = { batchSeq: batchSeq, recordCount: records.length, lastSeq: lastSeq, bytes: bytes,
    ordinaryAtSend: run.ordinaryProduced };
  eligible.push(now);
  try {
    run.port.postMessage(payload);
    run.lastSentSeq = lastSeq; run.lastSentBatchSeq = batchSeq;
    run.batchesSent++; run.batchBytes += bytes;
    var pending = run.inFlight;
    run.ackTimer = setTimeout(function () {
      if (run.inFlight !== pending) return;
      run.inFlight = null;
      run.ackTimer = null;
      run.unknownLoss++;
      __markersFlushSoon(run);
    }, 2000);
  } catch (e) { run.inFlight = null; run.dropped += records.length; __markersFlushSoon(run); }
}

function __markersAck(run, message) {
  if (!run || !__markersCurrent(run) || message.runId !== run.runId || message.generation !== run.generation ||
      message.documentToken !== run.documentToken || !run.inFlight || message.batchSeq !== run.inFlight.batchSeq) return;
  clearTimeout(run.ackTimer);
  run.ackTimer = null;
  if (message.budgets) {
    run.eventLimit = Math.min(run.eventLimit, run.inFlight.lastSeq + Math.max(0, Number(message.budgets.events) || 0));
    run.ordinaryLimit = Math.min(1500, run.inFlight.ordinaryAtSend + Math.max(0, Number(message.budgets.ordinaryEvents) || 0));
  }
  if (message.accepted !== true) {
    if (message.reason === "BUDGET_EXCEEDED") run.budgetHits++;
    else run.rejected++;
  }
  run.inFlight = null;
  __markersFlushSoon(run);
}

function __markersStop(run, reason, sendSummary) {
  if (!run || run.stopping) return;
  run.stopping = true;
  if (run.ackTimer !== null) clearTimeout(run.ackTimer);
  if (run.flushTimer !== null) clearTimeout(run.flushTimer);
  if (run.routeTimer !== null) clearInterval(run.routeTimer);
  if (run.deadlineTimer !== null) clearTimeout(run.deadlineTimer);
  run.listeners.forEach(function (pair) { try { pair[0].removeEventListener(pair[1], pair[2], true); } catch (e) {} });
  run.listeners.length = 0;
  var pending = run.queue.length;
  var inFlightRecords = run.inFlight ? run.inFlight.recordCount : 0;
  run.inFlight = null;
  run.dropped += pending;
  run.queue.length = 0; run.queueBytes = 0;
  if (sendSummary && run.port === port) {
    try {
      run.port.postMessage(__markersMessage(run, "markersSummary", {
        reason: String(reason || "STOP"), lastProducedSeq: run.sourceSeq, lastSentSeq: run.lastSentSeq,
        lastSentBatchSeq: run.lastSentBatchSeq || 0, inFlightRecords: inFlightRecords,
        dropped: run.dropped, rejected: run.rejected, duplicates: 0, truncated: run.truncated,
        unknownLoss: run.unknownLoss, budgetHits: run.budgetHits,
        nodesVisited: 0, slices: 0, maxSliceMs: 0,
        queueHighWaterRecords: run.queueHighRecords, queueHighWaterBytes: run.queueHighBytes,
        stopped: true, routeRevision: run.routeRevision, domReady: true
      }));
    } catch (e) { run.unknownLoss++; }
  }
  if (__markersLabActive === run) __markersLabActive = null;
}

function __markersListener(run, target, type, callback) {
  target.addEventListener(type, callback, true);
  run.listeners.push([target, type, callback]);
}

function __markersActivation(run, event, source) {
  if (!event.isTrusted || !__markersCurrent(run)) return;
  try {
    var targetElement = event.composedPath ? event.composedPath()[0] : event.target;
    var anchor = targetElement?.closest?.("a[href],area[href]");
    if (!anchor) return;
    var parsed = __markersParseUrl(anchor.getAttribute("href") || "", document.baseURI);
    var route = __markersNavigationKey(parsed.url);
    var baseTarget = document.querySelector("base[target]")?.target || "";
    __markersEmit(run, "ACTIVATION", {
      reason: route ? "POINTER_ACTIVATION" : parsed.reason || "UNKNOWN_TARGET",
      // Used only for native run-scoped aliasing. It is excluded from the report.
      navigationTarget: route,
      flags: { targetWindow: __markersTargetKind(anchor.getAttribute("target"), baseTarget), activationSource: source }
    }, true, performance.now());
  } catch (_) { run.rejected++; }
}

function __markersAddRouteListeners(run) {
  __markersListener(run, window, "popstate", function () { __markersRouteSignal(run, "POPSTATE"); });
  __markersListener(run, window, "hashchange", function () { __markersRouteSignal(run, "HASHCHANGE"); });
  __markersListener(run, window, "pagehide", function (event) {
    __markersEmit(run, "PAGEHIDE", { reason: "PAGEHIDE", flags: { persisted: !!event.persisted } }, true);
    __markersStop(run, event.persisted ? "PAGEHIDE_BFCACHE" : "PAGEHIDE", true);
  });
  __markersListener(run, window, "pageshow", function (event) {
    __markersEmit(run, "PAGESHOW", { reason: "PAGESHOW", flags: { persisted: !!event.persisted } }, true);
  });
  run.routeTimer = setInterval(function () {
    if (__markersCurrent(run) && location.href !== run.lastUrl) __markersRouteSignal(run, "URL_SAMPLE");
  }, 500);
}

function __markersRouteSignal(run, source) {
  if (!__markersCurrent(run)) return;
  var next = location.href;
  if (__markersUtf8Size(next) > 4096) {
    run.truncated++; __markersEmit(run, "URL_SAMPLE", { reason: "URL_TOO_LONG" }, false); return;
  }
  if (next === run.lastUrl) {
    __markersEmit(run, "ROUTE_CHANGE", { reason: "SAME_URL_SPA_UNOBSERVED", flags: { source: source, sameUrl: true } }, true);
    return;
  }
  run.lastUrl = next;
  run.routeRevision++;
  __markersEmit(run, "ROUTE_CHANGE", { reason: "ROUTE_REVISION", flags: { source: source } }, true);
}

function markersMessage(message, sourcePort) {
  if (!message || message.nativeApp !== "clint") return;
  if (message.k === "markersStart") { __markersStart(message); return; }
  var run = __markersLabActive;
  if (!run || sourcePort && sourcePort !== run.port || message.runId !== run.runId) return;
  if (message.k === "markersAck") { __markersAck(run, message); return; }
  if (message.k === "markersStop") {
    if (message.generation !== run.generation) return;
    if (message.documentToken && message.documentToken !== run.documentToken) return;
    __markersStop(run, message.reason || "STOP", true);
  }
}

function markersDisconnect(disconnectedPort) {
  var run = __markersLabActive;
  if (!run || run.port !== disconnectedPort) return;
  run.unknownLoss++;
  __markersStop(run, "PORT_LOST", false);
}
