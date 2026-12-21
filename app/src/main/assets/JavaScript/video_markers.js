/* Shared top-level content-script core. The native bridge owns persistence. */
function createVideoMarkers() {
  const KIND = "videoMarkers";
  const ATTRIBUTE = "data-clint-video-marked-v1";
  const FRAME = "data-clint-video-marker-frame-v1";
  const FRAME_HOST = "data-clint-video-marker-frame-host-v1";
  const frameAttributes = [FRAME, "aria-hidden", "inert", "tabindex", "style"];
  const LIMIT = 8192;
  // Kolor i grubość poświaty są kodowane w wartości atrybutu ATTRIBUTE ("green-3"); reguły CSS są w background.js.
  // Kolor to numer slotu 0..N-1 (N = długość palety, 2-12); odcień slotu przychodzi w READY ("palette") i trafia do elementu jako zmienna CSS.
  const COLOR_VAR = "--clint-marker-color";
  let frameWidth = 3;
  let palette = ["#20be62", "#e5393b", "#ff8a00", "#2f80ed"];
  function markColor(slot) { return palette[Number.isInteger(slot) && slot >= 0 && slot < palette.length ? slot : 0]; }
  function paint(node, slot) {
    try { node.style.setProperty(COLOR_VAR, markColor(slot)); } catch (_) { /* ignored */ }
  }
  function unpaint(node) {
    try { node.style.removeProperty(COLOR_VAR); } catch (_) { /* ignored */ }
  }
  const FIXTURE_TARGET = "https://browserg-marker.invalid/video/fixture-1";
  const mediaSelector = "img,video";
  const visualSelector = "img,video[poster]";
  const tileSelector = 'article,li,[role="article"],[data-video-id],[itemscope]';
  const sponsorClasses = ["thumb_sponsor", "item-adv-2", "index-adv", "rtsc-sponsored-card",
    "fulltaboo-sponsored-card", "wpst-xitem", "wpst-xlink", "sponsored-card", "sponsored", "advertisement"];
  const sponsorClass = new RegExp("(?:^|\\s)(?:" + sponsorClasses.join("|") + ")(?:\\s|$)");
  const identityClasses = new Set([...sponsorClasses, "list-videos", "item", "img", "thumb", "ico-fav-0", "ico-fav-1",
    "loop-video", "thumb-block", "video-preview-item", "post-thumbnail", "post-thumbnail-container", "video-main-thumb"]);
  const numericId = /^[0-9]{1,20}$/;
  const postClass = /^post-([0-9]+)$/;
  const slug = "[A-Za-z0-9][A-Za-z0-9_-]*";
  const coverPath = new RegExp("^/video/(" + slug + ")-([0-9]{1,20})/?$");
  const favPath = new RegExp("^/video/(" + slug + ")/?$");
  const postPath = new RegExp("^/(" + slug + ")/$");
  const nonMaterialSlugs = new Set(("latest random trending featured home index categories category search tag tags " +
    "playlist playlists channel channels live redirect placeholder about watch video videos film films movie movies " +
    "clip clips episode episodes feed rss login register account privacy contact page archive archives sitemap wp-admin wp-json").split(" "));
  const youtubeHost = /(?:^|\.)(?:youtube\.com|youtu\.be|youtube-nocookie\.com)\.?$/i;
  const encoder = new TextEncoder();
  const cache = new Map();
  const rendered = new Set();
  const frames = new Map();
  const frameChanges = new WeakMap();
  const deferred = new Set();
  const roots = [];
  const queued = [];
  const splitBatches = [];
  let bindings = new WeakMap();
  let visualWitnesses = new WeakMap();
  let pictureWitnesses = new WeakMap();
  let retriedNodes = new WeakSet();
  let deferredNodes = new WeakSet();
  let deferredOverflow = false, recoverRender = false;
  let observer, timer, walker, walkingRoot, flight, connection, scope, hit, fixture, fixtureLink, dirtyTimer, waitingForBody;
  let route, base, routeOrigin, youtubeDocument, hidden = false, dirty = false;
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

  function frameOwner(node) {
    const host = frameChanges.get(node)?.host.deref();
    return host && frames.get(host) === node ? host : null;
  }

  function isMountedFrame(node) {
    if (node.localName !== "span") return false;
    const host = frameOwner(node);
    return host && node.parentElement === host && !node.hasChildNodes() &&
      node.attributes.length === 3 && node.hasAttribute(FRAME) &&
      node.getAttribute("aria-hidden") === "true" && node.hasAttribute("inert");
  }

  function elementWalker(root) {
    return document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT,
      node => isMountedFrame(node) ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_ACCEPT);
  }

  // Limit traversal even on malformed cards with thousands of siblings.
  function tileEvidence(tile) {
    const tree = elementWalker(tile);
    const targets = new Set();
    const objectUrls = new Set();
    let visuals = 0;
    let node = tile;
    for (let i = 0; i <= 120; i++, node = tree.nextNode()) {
      if (!node) return { targets, visuals, objectUrls };
      if (node.matches(visualSelector)) visuals++;
      if (node !== fixtureLink && !node.matches("a[href]")) continue;
      const target = linkTarget(node);
      targets.add(target);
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

  const hasClass = (node, name) => !!node?.classList?.contains(name);
  const sponsoredRel = value => /(?:^|\s)sponsored(?:\s|$)/i.test(value || "");
  const sponsored = node => sponsorClass.test(node.getAttribute("class") || "") ||
    (node.localName === "a" && sponsoredRel(node.getAttribute("rel")));

  function cardOwner(node) {
    let listItem = null;
    for (let item = node, depth = 0; item && depth < 16; item = item.parentElement, depth++) {
      if (item.localName === "article" && hasClass(item, "loop-video") && hasClass(item, "thumb-block") &&
          hasClass(item, "video-preview-item")) return item;
      if (!listItem && item.localName === "div" && hasClass(item, "item")) listItem = item;
      else if (listItem && hasClass(item, "list-videos")) return listItem;
    }
    return null;
  }

  function sponsoredBranch(node) {
    for (let item = node, depth = 0; item && depth < 16; item = item.parentElement, depth++) {
      if (sponsored(item)) return true;
    }
    return false;
  }

  // Only the direct thumbnail branch may carry evidence. A list card may have
  // extra links beside it. A post card has only one link.
  function cardEvidence(card, link, visual, listCard) {
    const tree = elementWalker(card);
    const controls = [null, null];
    let visuals = 0, containers = 0, primary = 0;
    for (let i = 0; i < 48; i++) {
      const item = tree.nextNode();
      if (!item) return visuals === 1 && primary === 1 && (listCard || containers === 1) ? controls : null;
      const inLink = link.contains(item);
      if (item !== link && item.matches("a[href]") && (inLink || !listCard)) return null;
      const wrapper = item.parentElement;
      const anchor = wrapper?.parentElement;
      if (listCard && item.localName === "img" && hasClass(item, "thumb") && hasClass(wrapper, "img") &&
          anchor?.parentElement === card && anchor.matches("a[href]") &&
          !sponsored(item) && !sponsored(wrapper) && !sponsored(anchor)) primary++;
      if (!inLink) continue;
      if (item.matches(visualSelector)) visuals++;
      if (!listCard && hasClass(item, "post-thumbnail")) primary++;
      if (!listCard && hasClass(item, "post-thumbnail-container")) containers++;
      if (!listCard || item.localName !== "span" || !visual.contains(item) || !item.hasAttribute("data-fav-video-id")) continue;
      const off = hasClass(item, "ico-fav-0"), on = hasClass(item, "ico-fav-1");
      if (!off && !on) continue;
      const index = off ? 0 : 1;
      const id = item.getAttribute("data-fav-video-id");
      if (off && on || controls[index] !== null || !numericId.test(id) || sponsoredBranch(item)) return null;
      controls[index] = id;
    }
    return null;
  }

  function concreteSlug(value) {
    return !!value && /[a-z]/i.test(value) && !/[-_]{2}|[-_]$/.test(value) && !nonMaterialSlugs.has(value.toLowerCase());
  }

  function unprovenCard(tile, target, conflict) {
    const evidence = tileEvidence(tile);
    return evidence?.visuals === 1 && evidence.targets.size === 1 &&
      (!target || evidence.targets.has(target)) ? null : conflict;
  }

  function structuralEvidence(node, link, target) {
    if (fixture || youtubeDocument) return null;
    const tile = cardOwner(node);
    const conflict = { reason: "CONFLICT_OR_LARGE_TILE" };
    if (sponsoredBranch(node)) return conflict;
    if (!tile) return null;
    let url;
    try { url = new URL(target); } catch (_) { /* Legacy handles the absent or invalid target. */ }
    if (youtubeHost.test(url?.hostname || "")) return null;
    const listCard = tile.localName === "div";
    let id, related, coverMatch;
    if (listCard) {
      const cover = node.getAttribute("id") || "";
      id = cover.startsWith("cover_") ? cover.slice(6) : null;
      coverMatch = coverPath.exec(url?.pathname || "");
      if (id !== null && (!numericId.test(id) || (coverMatch && coverMatch[2] !== id))) return conflict;
    } else {
      id = tile.getAttribute("data-post-id");
      if ((tile.getAttribute("class") || "").length > 2048) return conflict;
      const ids = [...tile.classList].map(name => postClass.exec(name)?.[1]).filter(Boolean);
      if ((id !== null && !numericId.test(id)) || ids.length > 1 || (id && ids.length && ids[0] !== id)) return conflict;
      related = ids[0];
    }
    if (link?.parentElement !== tile || node.localName !== "img") return unprovenCard(tile, target, conflict);
    let renderNode;
    if (listCard) {
      renderNode = node.parentElement;
      if (!hasClass(node, "thumb") || !hasClass(renderNode, "img") || renderNode.parentElement !== link) {
        return unprovenCard(tile, target, conflict);
      }
    } else {
      const picture = node.parentElement;
      const inPicture = picture.localName === "picture" && hasClass(picture, "video-main-thumb");
      const primary = inPicture ? picture : node;
      const container = primary.parentElement;
      renderNode = container?.parentElement;
      if ((!inPicture && !hasClass(node, "video-main-thumb")) || !hasClass(container, "post-thumbnail-container") ||
          !hasClass(renderNode, "post-thumbnail") || !link.contains(renderNode)) return unprovenCard(tile, target, conflict);
    }
    const controls = cardEvidence(tile, link, renderNode, listCard);
    if (!controls || rootAnchorConflict(link, target)) return conflict;
    const safeRoute = url && url.origin === routeOrigin && /^https?:$/.test(url.protocol) &&
      !url.username && !url.password && !/[?#]/.test(url.href);
    let record;
    if (listCard) {
      const [off, on] = controls;
      if (off && on && off !== on) return conflict;
      if (id && coverMatch && safeRoute && concreteSlug(coverMatch[1])) record = { target, proof: "COVER_PATH_ID", videoId: id };
      else if (off && on && safeRoute && concreteSlug(favPath.exec(url.pathname)?.[1])) {
        record = { target, proof: "FAV_CONTROL_ID", videoId: off, relatedId: on };
      }
    } else if (id && related && safeRoute && concreteSlug(postPath.exec(url.pathname)?.[1])) {
      record = { target, proof: "POST_CARD_ID", videoId: id, relatedId: related };
    }
    if (!record) return null;
    return { record, signature: JSON.stringify(record), link, tile, renderNode, structural: true, synthetic: false };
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
    const pattern = structuralEvidence(node, actualLink, target);
    if (pattern && (pattern.reason || !videoObject)) return pattern;
    if (link) {
      const evidence = tileEvidence(link);
      if (!evidence || evidence.visuals !== 1) return pattern || { reason: "NO_UNIQUE_VISUAL" };
    }
    let objectUrl = false;
    if (tile) {
      const evidence = tileEvidence(tile);
      if (!evidence || (target && evidence.targets.size && !evidence.targets.has(target))) {
        return pattern || { reason: "CONFLICT_OR_LARGE_TILE" };
      }
      // Extra text links (title, category, author) are harmless next to exactly one visual.
      if (evidence.targets.size > 1 && evidence.visuals !== 1) return pattern || { reason: "CONFLICT_OR_LARGE_TILE" };
      if (!link && evidence.visuals !== 1) return { reason: "NO_UNIQUE_VISUAL" };
      if (!target && evidence.targets.size === 1) target = evidence.targets.values().next().value;
      objectUrl = videoObject && evidence.visuals === 1 && evidence.objectUrls.size === 1 && evidence.objectUrls.has(target);
    }
    if (!target) return { reason: "NO_TARGET" };
    if (pattern && !objectUrl) return pattern;
    const videoId = objectUrl ? (tile.getAttribute("data-video-id") || "").slice(0, 129) : "";
    const resourceEvidence = node.localName === "img" ? {
      current: node.currentSrc || "",
      source: absolute(node.getAttribute("src")),
      lazy: absolute(node.getAttribute("data-src")),
      hasSrcset: !!(node.getAttribute("srcset") || node.parentElement?.localName === "picture")
    } : { current: absolute(node.getAttribute("poster")), source: "", lazy: "", hasSrcset: false };
    const record = { target, proof: objectUrl ? "VIDEO_OBJECT_URL" : node.localName === "video" ? "VIDEO_POSTER" : "EXACT_ONLY", videoId };
    if (actualLink && rootAnchorConflict(actualLink, target)) return { reason: "CONFLICT_OR_LARGE_TILE" };
    return { record, resourceEvidence, signature: JSON.stringify(record), link: actualLink, tile, renderNode: node, synthetic };
  }

  function rootAnchorConflict(link, target) {
    // The link itself is authoritative for a directly linked image. A nested
    // anchor can occur after script hydration, despite HTML parser rules.
    const parentLink = ancestor(link.parentElement, "a[href]", 16);
    return !!parentLink && absolute(parentLink.getAttribute("href")) !== target;
  }

  function canMountFrame(host) {
    if (host.localName !== "div") return false;
    try {
      return /^(relative|absolute|fixed|sticky)$/.test(getComputedStyle(host).position) &&
        host.getClientRects().length === 1 && host.clientWidth > 0 && host.clientHeight > 0;
    } catch (_) {
      return false;
    }
  }

  function mountFrame(host) {
    const frame = document.createElement("span");
    frame.setAttribute(FRAME, "");
    frame.setAttribute("aria-hidden", "true");
    frame.setAttribute("inert", "");
    frameChanges.set(frame, { host: new WeakRef(host), added: true, removed: false });
    frames.set(host, frame);
    host.append(frame);
    host.setAttribute(FRAME_HOST, "");
  }

  function removeFrame(host) {
    const frame = frames.get(host);
    if (!frame) return;
    frames.delete(host);
    host.removeAttribute(FRAME_HOST);
    if (frame.hasChildNodes()) {
      // The page can move its own content into the span. Release that content intact.
      frame.removeAttribute(FRAME);
      if (frame.getAttribute("aria-hidden") === "true") frame.removeAttribute("aria-hidden");
      frame.removeAttribute("inert");
    } else if (frame.parentNode) {
      if (frame.parentNode === host) frameChanges.get(frame).removed = true;
      frame.remove();
    }
  }

  function renderIsCurrent(host) {
    const frame = frames.get(host);
    return rendered.has(host) && (!frame || isMountedFrame(frame));
  }

  function removeMark(node) {
    if (rendered.delete(node)) {
      removeFrame(node);
      node.removeAttribute(ATTRIBUTE);
      unpaint(node);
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
    for (const node of rendered) {
      removeFrame(node);
      node.removeAttribute(ATTRIBUTE);
      unpaint(node);
    }
    rendered.clear();
  }

  function sameOccurrence(left, right) {
    return !!right && left.signature === right.signature && left.link === right.link &&
      left.tile === right.tile && left.renderNode === right.renderNode;
  }

  function visualBinding(visual) {
    const node = visualWitnesses.get(visual)?.deref();
    return node && bindings.get(node);
  }

  function forget(entry) {
    if (bindings.get(entry.node) !== entry) return;
    if (visualBinding(entry.renderNode) === entry) {
      removeMark(entry.renderNode);
      visualWitnesses.delete(entry.renderNode);
    }
    if (pictureWitnesses.get(entry.picture)?.deref() === entry.node) pictureWitnesses.delete(entry.picture);
    bindings.delete(entry.node);
  }

  function apply(entry, state) {
    const { node, renderNode } = entry;
    if (!scope || hidden || route !== location.href || base !== document.baseURI ||
        visualBinding(renderNode) !== entry || entry.revision !== revision) {
      note("loss_binding");
      return;
    }
    let current;
    try { current = extract(node); } catch (_) { note("element_error"); }
    if (!sameOccurrence(entry, current)) {
      note("loss_binding");
      forget(entry);
      enqueue(current?.tile || entry.tile || node);
      return;
    }
    note("binding_revalidated");
    if (typeof state === "string" && state.startsWith("MARKED")) {
      const value = String(frameWidth);
      const slot = Number(state.split(":")[1]);
      if (renderIsCurrent(renderNode)) {
        if (renderNode.getAttribute(ATTRIBUTE) !== value) renderNode.setAttribute(ATTRIBUTE, value);
        if (renderNode.style?.getPropertyValue(COLOR_VAR) !== markColor(slot)) paint(renderNode, slot);
        return;
      }
      if (!rendered.has(renderNode) && rendered.size >= 512) {
        note("visual_limit");
        note("loss_render");
        deferRender(node);
        return;
      }
      const decorate = entry.structural && canMountFrame(renderNode);
      removeFrame(renderNode);
      renderNode.setAttribute(ATTRIBUTE, value);
      paint(renderNode, slot);
      rendered.add(renderNode);
      if (decorate) mountFrame(renderNode);
      note("render_applied");
    } else {
      removeMark(renderNode);
      note("binding_unmarked");
    }
  }

  function enqueue(root) {
    if (!root?.isConnected || root.nodeType !== Node.ELEMENT_NODE || !insideFixture(root) || isMountedFrame(root)) return;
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
    return (!fixture && !youtubeDocument && cardOwner(node)) ||
      ancestor(node, tileSelector, 5) || ancestor(node, "a[href],picture", 16) ||
      (node.localName === "source" ? node.parentElement : node);
  }

  function identityClassKey(value, keys) {
    if (keys.has(value)) return keys.get(value);
    const key = [...new Set((value || "").split(/\s+/).filter(name => identityClasses.has(name) || postClass.test(name)))]
      .sort().join(" ");
    if (keys.size < 64) keys.set(value, key);
    return key;
  }

  function ownFrameMutation(mutation) {
    // Match a pending write to this host. A move, replacement or mixed record stays visible.
    if (mutation.type !== "childList") return false;
    const { addedNodes, removedNodes, target } = mutation;
    const key = addedNodes.length === 1 && !removedNodes.length ? "added" :
      removedNodes.length === 1 && !addedNodes.length ? "removed" : null;
    if (!key) return false;
    const frame = key === "added" ? addedNodes[0] : removedNodes[0];
    const change = frameChanges.get(frame);
    if (change?.host.deref() !== target || !change[key]) return false;
    change[key] = false;
    return true;
  }

  function cosmeticMutation(mutation, classKeys, sponsoredSources, hostGeometry) {
    if (mutation.type !== "attributes") return false;
    const { attributeName, target, oldValue } = mutation;
    if (frameOwner(target)) return false;
    if ((attributeName === "style" || attributeName === "class") && rendered.has(target) &&
        visualBinding(target)?.structural) {
      if (!hostGeometry.has(target)) hostGeometry.set(target, canMountFrame(target));
      if (frames.has(target) !== hostGeometry.get(target)) return false;
    }
    if (frameAttributes.includes(attributeName)) return true;
    if (attributeName === "class") {
      const current = target.getAttribute("class");
      return (current?.length || 0) <= 2048 && (oldValue?.length || 0) <= 2048 &&
        identityClassKey(current, classKeys) === identityClassKey(oldValue, classKeys);
    }
    if (attributeName === "rel") return sponsoredRel(oldValue) === sponsoredRel(target.getAttribute("rel"));
    if (attributeName === "id") return !oldValue?.startsWith("cover_") && !target.getAttribute("id")?.startsWith("cover_");
    if (!["src", "srcset", "data-src"].includes(attributeName)) return false;
    const picture = target.localName === "source" ? target.parentElement : null;
    const witness = picture ? pictureWitnesses.get(picture)?.deref() : target;
    if (bindings.get(witness)?.structural) return true;
    const pressed = hit?.structural && hit.node.deref();
    if (pressed && (pressed === target || picture && pressed.parentElement === picture)) return true;
    if (fixture || youtubeDocument) return false;
    if (!sponsoredSources.has(target)) sponsoredSources.set(target, sponsoredBranch(target));
    return sponsoredSources.get(target);
  }

  function onMutations(records) {
    if (trace) traceMutations(records);
    if (checkContext()) return;
    // Classification has its own cap. Cosmetic bursts must not consume the
    // 64-root recovery budget or clear a stable structural occurrence.
    let overflow = records.length > 8192;
    const changed = new Set();
    const classKeys = new Map(), sponsoredSources = new WeakMap(), hostGeometry = new WeakMap();
    let relevant = 0;
    for (let i = 0; i < records.length && !overflow; i++) {
      const mutation = records[i];
      if (ownFrameMutation(mutation) || cosmeticMutation(mutation, classKeys, sponsoredSources, hostGeometry)) continue;
      if (++relevant > 64) { overflow = true; break; }
      const root = mutationRoot(frameOwner(mutation.target) || mutation.target);
      const localChange = root && (hasClass(root, "item") || root.matches(tileSelector + ",a,picture,video"));
      if (mutation.type === "attributes" || root !== mutation.target || localChange) {
        if (root) changed.add(root);
      }
      if (mutation.type === "childList") {
        const added = mutation.addedNodes;
        overflow ||= added.length > 64 || mutation.removedNodes.length > 64;
        for (let j = 0; j < Math.min(added.length, 64) && changed.size < 64; j++) {
          if (added[j].nodeType === Node.ELEMENT_NODE) changed.add(added[j]);
        }
      }
      overflow ||= changed.size >= 64;
    }
    if (overflow) {
      clearMarks();
      resetWork();
      dirty = true;
      note("mutation_overflow");
      recoverLater();
    } else if (relevant) {
      const changedRoots = [...changed];
      const affected = node => !node.isConnected || changedRoots.some(root => root.contains(node));
      for (const node of rendered) {
        const entry = visualBinding(node);
        if (affected(node) || entry && affected(entry.node)) {
          if (entry) forget(entry);
          else removeMark(node);
        }
      }
      const discard = entry => {
        if (!affected(entry.node) && !affected(entry.renderNode)) return false;
        forget(entry);
        return true;
      };
      for (let i = queued.length - 1; i >= 0; i--) {
        if (discard(queued[i])) queued.splice(i, 1);
      }
      for (const batch of [flight, ...splitBatches]) {
        for (const entry of batch?.entries.values() || []) {
          entry.occurrences = entry.occurrences.filter(occurrence => !discard(occurrence));
        }
      }
      const pressed = hit?.node.deref();
      const pressedVisual = hit?.renderNode.deref();
      if (hit && trace && pressed && pressedVisual && (affected(pressed) || affected(pressedVisual))) {
        traceMark("hit_would_clear_old");
      }
      // proof() re-extracts and compares the signature, link, tile and render node, so a mutation in an ancestor
      // (for example a theme preview layer) must not drop the hit; only a detached node does.
      if (hit && (!pressed || !pressedVisual || !pressed.isConnected || !pressedVisual.isConnected)) {
        if (trace) traceMark("hit_cleared");
        hit = undefined;
      }
      if (walker?.root && !walker.root.isConnected) walker = walkingRoot = undefined;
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
        walker = elementWalker(walkingRoot);
      }
      const node = walkingRoot || walker.nextNode();
      walkingRoot = undefined;
      if (!node) { walker = undefined; continue; }
      note("nodes");
      try {
        if (!node.matches(mediaSelector)) continue;
        note("discovered");
        const result = extract(node);
        const previous = bindings.get(node);
        if (!result.record) {
          if (previous) forget(previous);
          note(result.reason);
          note("loss_extraction");
          continue;
        }
        note("extracted");
        if (previous && sameOccurrence(previous, result) &&
            (previous.pending || renderIsCurrent(result.renderNode))) continue;
        if (previous) forget(previous);
        const owner = visualBinding(result.renderNode);
        if (owner) forget(owner);
        const entry = { ...result, node, revision, pending: false };
        bindings.set(node, entry);
        const ref = new WeakRef(node);
        visualWitnesses.set(entry.renderNode, ref);
        if (entry.structural && node.parentElement?.localName === "picture") {
          entry.picture = node.parentElement;
          pictureWitnesses.set(entry.picture, ref);
        }
        if (cache.has(entry.signature)) {
          const state = cache.get(entry.signature);
          cache.delete(entry.signature);
          cache.set(entry.signature, state);
          note("cache_hit");
          note("identified");
          apply(entry, state);
        } else {
          entry.pending = true;
          queued.push(entry);
        }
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
          entry.pending = false;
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
        for (const entry of occurrences) entry.pending = false;
        note("unknown", occurrences.length);
        note("loss_transport", occurrences.length);
      }
      pump();
      schedule();
    }, 2000);
  }

  // The native side answers BUSY while a previous lookup is still running: retry with a short backoff
  // instead of dropping the entries until the next mutation.
  function retryBusy(batch) {
    const requeue = [];
    let used = 0;
    for (const { occurrences } of batch.entries.values()) {
      for (const entry of occurrences) {
        used = Math.max(used, entry.busyRetries || 0);
        requeue.push(entry);
      }
    }
    if (used >= 3 || !requeue.length) return false;
    for (const entry of requeue) entry.busyRetries = used + 1;
    const delay = [250, 1000, 2500][used];
    const expected = revision;
    setTimeout(() => {
      if (revision !== expected || checkContext()) return;
      queued.unshift(...requeue);
      pump();
      schedule();
    }, delay);
    return true;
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
    } else if (message.reason === "BUSY" && retryBusy(batch)) {
      note("lookup_busy_retry");
    } else {
      note("lookup_nack");
      for (const { occurrences } of batch.entries.values()) {
        for (const entry of occurrences) entry.pending = false;
        note("loss_transport", occurrences.length);
      }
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
      if (!entry.occurrences.length) continue;
      const result = records.get(entry.record.id);
      if (!result && batch.attempts === 1) {
        missing.set(signature, entry);
        continue;
      }
      for (const occurrence of entry.occurrences) occurrence.pending = false;
      let value = known || result?.state === "REJECTED" ? result?.state || "UNKNOWN" : "UNKNOWN";
      if (value === "MARKED" && Number.isInteger(result.color)) value = "MARKED:" + result.color;
      if (value.startsWith("MARKED") || value === "UNMARKED") {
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
    visualWitnesses = new WeakMap();
    pictureWitnesses = new WeakMap();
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
      subtree: true, childList: true, attributes: true, attributeOldValue: !fixture && !youtubeDocument,
      attributeFilter: ["href", "src", "srcset", "poster", "data-src", "data-video-id", "itemscope", "itemtype", "itemprop", "role",
        ...(!fixture && !youtubeDocument ? ["class", "id", "data-post-id", "data-fav-video-id", "rel", ...frameAttributes] : [])]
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

  // Why the last captureHit returned no id (no addresses or page data): read by the content script glue.
  let lastHitReason = "";

  function structuralHit(target, result) {
    return structuralReason(target, result) === "";
  }

  function structuralReason(target, result) {
    if (!target || !result.link || ancestor(target, "a[href]", 16) !== result.link) return "TARGET_OUTSIDE_LINK";
    if (ancestor(target, 'button,input,select,textarea,[role="button"],[data-fav-video-id]', 16)) return "BLOCKED_ANCESTOR";
    if (sponsoredBranch(target)) return "SPONSORED_BRANCH";
    return "";
  }

  // ---- Press trace (TestLab only): timeline, pressed stack, card shape and DOM changes, no addresses or text. ----
  const TRACE_CLASSES = new Set([...identityClasses, "hd-video", "duration", "video-preview", "video-overlay",
    "entry-header", "title", "video-datas", "hd", "time", "preview", "overlay", "play", "quality", "badge", "thumbnail",
    "fa", "video", "post", "entry", "card", "item", "thumb-block", "video-block", "wpst-trailer", "label"]);
  let trace;
  const traceLabels = new Map();

  function traceTokens(node) {
    let out = [];
    try {
      for (const name of [...(node.classList || [])].slice(0, 6)) {
        if (TRACE_CLASSES.has(name)) { out.push(name); continue; }
        if (!traceLabels.has(name) && traceLabels.size < 96) traceLabels.set(name, "c" + traceLabels.size);
        out.push(traceLabels.get(name) || "c*");
      }
    } catch (_) { /* Diagnostics must never affect marking. */ }
    return out.join(".");
  }

  function traceMark(name, info) {
    if (!trace || trace.marks.length >= 28) return;
    trace.marks.push([Math.round(performance.now() - trace.t0), name, info ? String(info).slice(0, 40) : ""]);
  }

  function traceStart(event) {
    if (!diagnostics || !event?.isTrusted || (diagnostics.traces || 0) >= 8) return;
    if (trace) clearTimeout(trace.timer);
    trace = { t0: performance.now(), marks: [], muts: [], mutMore: 0, snapshot: null, tree: null };
    trace.timer = setTimeout(traceFlush, 2600);
    traceMark("pointerdown");
  }

  function traceMutations(records) {
    if (!trace) return;
    for (const record of records) {
      if (trace.muts.length >= 40) { trace.mutMore++; continue; }
      let path = [];
      let item = record.target?.nodeType === 1 ? record.target : record.target?.parentElement;
      for (let depth = 0; item && depth < 4; item = item.parentElement, depth++) {
        path.push(item.localName + (item.classList?.length ? "." + traceTokens(item).split(".")[0] : ""));
      }
      trace.muts.push([Math.round(performance.now() - trace.t0), record.type === "attributes" ? "a:" + record.attributeName
        : "c+" + record.addedNodes.length + "-" + record.removedNodes.length, path.join("<")]);
    }
  }

  function traceBox(box, card) {
    if (!box || !card || !card.width || !card.height) return null;
    return [Math.round((box.left - card.left) * 100 / card.width), Math.round((box.top - card.top) * 100 / card.height),
      Math.round(box.width * 100 / card.width), Math.round(box.height * 100 / card.height)];
  }

  function traceSnapshot(event, target, reason) {
    if (!trace || trace.snapshot) return;
    try {
      const stack = document.elementsFromPoint(event.clientX, event.clientY).slice(0, 8);
      const start = target?.nodeType === 1 ? target : stack[0];
      const cardNode = ancestor(start, tileSelector, 12) || ancestor(start, "a[href]", 12);
      const card = cardNode?.getBoundingClientRect();
      const link = ancestor(start, "a[href]", 16);
      trace.snapshot = {
        reason: reason || "OK",
        point: card ? [Math.round((event.clientX - card.left) * 100 / (card.width || 1)),
          Math.round((event.clientY - card.top) * 100 / (card.height || 1))] : null,
        stack: stack.map(item => {
          let style = {};
          try { style = getComputedStyle(item); } catch (_) { /* ignored */ }
          return [item.localName, traceTokens(item), traceBox(item.getBoundingClientRect(), card),
            [style.position, style.zIndex, style.pointerEvents, style.display, style.visibility,
              Number(style.opacity) === 0 ? 0 : 1].join("|"), link?.contains(item) ? 1 : 0];
        })
      };
      if (cardNode) {
        const rows = [];
        const walker2 = elementWalker(cardNode);
        let anchors = 0, visuals = 0, shadow = 0;
        for (let node = cardNode, i = 0; node && i < 48; node = walker2.nextNode(), i++) {
          let depth = 0;
          for (let up = node; up && up !== cardNode && depth < 12; up = up.parentElement) depth++;
          const isA = node.matches("a[href]"), isV = node.matches(visualSelector);
          if (isA) anchors++;
          if (isV) visuals++;
          let host = false;
          try { host = !!(node.openOrClosedShadowRoot || node.shadowRoot); } catch (_) { /* ignored */ }
          if (host) shadow++;
          rows.push([depth, node.localName, traceTokens(node), (isA ? "a" : "") + (isV ? "v" : "") + (host ? "S" : "") +
            (link?.contains(node) ? "L" : ""), traceBox(node.getBoundingClientRect(), card)]);
        }
        trace.tree = { rows, anchors, visuals, shadow, tag: cardNode.localName };
      }
    } catch (_) { /* Diagnostics must never affect marking. */ }
  }

  function traceFit(fields) {
    // Keep each message under the transport limit by trimming the largest array.
    for (let guard = 0; guard < 64; guard++) {
      if (bytes(envelope(fields)) <= LIMIT - 512) return true;
      const data = fields.data;
      const key = ["rows", "stack", "muts", "marks"].find(name => Array.isArray(data[name]) && data[name].length > 1);
      if (!key) return false;
      data[key].pop();
      data.trimmed = (data.trimmed || 0) + 1;
    }
    return false;
  }

  function traceFlush() {
    const done = trace;
    trace = undefined;
    const lab = diagnostics;
    if (!done || !lab) return;
    clearTimeout(done.timer);
    lab.traces = (lab.traces || 0) + 1;
    let hosts = 0, frames = 0;
    try {
      frames = document.querySelectorAll("iframe").length;
      const all = document.createTreeWalker(document.documentElement, NodeFilter.SHOW_ELEMENT);
      for (let node = all.currentNode, i = 0; node && i < 3000; node = all.nextNode(), i++) {
        let host = false;
        try { host = !!(node.openOrClosedShadowRoot || node.shadowRoot); } catch (_) { /* ignored */ }
        if (host) hosts++;
      }
    } catch (_) { /* ignored */ }
    const parts = [
      { part: "timeline", marks: done.marks, muts: done.muts, mutMore: done.mutMore,
        hit: hit ? { structural: !!hit.structural, ageMs: Math.round(performance.now() - hit.at), rev: hit.revision === revision ? "same" : "stale" } : null,
        ready, hosts, frames, reason: done.snapshot?.reason || "" },
      done.snapshot ? { part: "stack", point: done.snapshot.point, stack: done.snapshot.stack } : null,
      done.tree ? { part: "tree", tag: done.tree.tag, anchors: done.tree.anchors, visuals: done.tree.visuals,
        shadow: done.tree.shadow, rows: done.tree.rows } : null
    ];
    for (const data of parts) {
      if (!data) continue;
      const fields = { op: "LAB_PRESS", runId: lab.runId, part: data.part, data };
      if (traceFit(fields)) send(fields);
    }
  }

  // Elements of a card link that contains exactly one visual: a press on the title resolves to that visual.
  function titleVisual(target) {
    const link = ancestor(target, "a[href]", 16);
    if (!link) return null;
    const visuals = link.querySelectorAll("img,video[poster]");
    return visuals.length === 1 ? visuals[0] : null;
  }

  function captureHit(event, target) {
    lastHitReason = "";
    const fail = reason => {
      lastHitReason = reason;
      traceMark("capture", reason);
      traceSnapshot(event, target, reason);
      return "";
    };
    if (!observer || !ready || !scope || checkContext()) return fail("NOT_READY");
    if (!event.isTrusted) return fail("NOT_TRUSTED");
    traceMark("contextmenu");
    flushMutations();
    let stack;
    try { stack = document.elementsFromPoint(event.clientX, event.clientY); } catch (_) { return fail("NO_STACK"); }
    let node = target?.matches?.(mediaSelector) ? target :
      stack.slice(0, 12).find(item => item.matches(mediaSelector) &&
        (target?.contains?.(item) || ancestor(item, "a[href]", 16)?.contains(target)));
    let viaTitle = false;
    if (!node || !stack.includes(node)) {
      // A press on the title (or any other part of the card link) uses the card's only visual, structural cards only.
      node = titleVisual(target);
      viaTitle = !!node;
      if (!node) return fail("NO_MEDIA_NODE");
    }
    let result;
    try { result = extract(node); } catch (_) { return fail("EXTRACT_ERROR"); }
    if (!result.record) return fail("NO_RECORD_" + (result.reason || "UNKNOWN"));
    if (viaTitle && !result.structural) return fail("TITLE_NOT_STRUCTURAL");
    if (result.structural) {
      const reason = structuralReason(target, result);
      if (reason) return fail(reason);
    }
    hit = { node: new WeakRef(node), id: token(), signature: result.signature, revision,
      link: result.link && new WeakRef(result.link), tile: result.tile && new WeakRef(result.tile),
      renderNode: new WeakRef(result.renderNode), structural: result.structural,
      target: result.structural ? new WeakRef(target) : null,
      resource: result.resourceEvidence?.current || result.resourceEvidence?.source, at: performance.now() };
    traceMark("capture", viaTitle ? "OK_TITLE" : "OK");
    traceSnapshot(event, target, viaTitle ? "OK_TITLE" : "OK");
    return hit.id;
  }

  // Proposed name of the marked video, read from the card (display only: it is never part of the marker identity).
  function cardTitle(result, node) {
    const clean = value => String(value || "").replace(/\s+/g, " ").trim();
    const ok = value => value.length >= 3 && value.length <= 300 && !/^[\d:.,\s]+$/.test(value);
    const pick = [];
    try {
      const link = result.link;
      const tile = result.tile || link;
      if (link) { pick.push(link.getAttribute("title"), link.getAttribute("aria-label")); }
      if (tile) {
        const heading = tile.querySelector("[itemprop=name],[class*=title i],[class*=name i],h1,h2,h3,h4,h5");
        if (heading) pick.push(heading.getAttribute("title"), heading.textContent);
      }
      pick.push(node.getAttribute && node.getAttribute("alt"), node.getAttribute && node.getAttribute("title"));
      if (link) pick.push(link.textContent);
    } catch (_) { /* The title is optional. */ }
    for (const candidate of pick) {
      const text = clean(candidate);
      if (ok(text)) return text.slice(0, 200);
    }
    return "";
  }

  function proof(message) {
    const reject = reason => {
      traceMark("proof_reject", reason);
      send({ op: "HIT_RESULT", requestId: message.requestId, hitId: message.hitId, reject: reason });
    };
    traceMark("check_hit");
    flushMutations();
    if (!hit) return reject("NO_HIT");
    if (hit.revision !== revision) return reject("STALE_REVISION");
    if (hit.id !== message.hitId) return reject("HIT_ID_MISMATCH");
    if (performance.now() - hit.at > 30000) return reject("AGE");
    if (checkContext()) return reject("CONTEXT_CHANGED");
    try {
      const node = hit.node.deref();
      if (!node) return reject("NODE_GONE");
      const result = extract(node);
      if (result.signature !== hit.signature) return reject(result.record ? "SIGNATURE_CHANGED" : "NO_RECORD_" + (result.reason || "UNKNOWN"));
      if (result.renderNode !== hit.renderNode.deref()) return reject("RENDERNODE_CHANGED");
      if (result.link ? result.link !== hit.link?.deref() : !!hit.link) return reject("LINK_CHANGED");
      if (result.tile ? result.tile !== hit.tile?.deref() : !!hit.tile) return reject("TILE_CHANGED");
      const image = result.resourceEvidence?.current || result.resourceEvidence?.source || "";
      if (result.structural ? !structuralHit(hit.target?.deref(), result) : hit.resource !== image) {
        return reject(result.structural ? "STRUCTURAL_TARGET" : "RESOURCE_CHANGED");
      }
      traceMark("proof_ok");
      send({ op: "HIT_RESULT", requestId: message.requestId, hitId: hit.id, record: result.record,
        image: !result.link && image.length <= 2048 ? image : "",
        hasAnchor: !!result.link, fixture: result.synthetic, title: cardTitle(result, node) });
    } catch (_) {
      note("element_error");
      reject("EXTRACT_ERROR");
    }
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
      const documentUrl = new URL(route);
      routeOrigin = documentUrl.origin;
      youtubeDocument = youtubeHost.test(documentUrl.hostname);
      base = document.baseURI;
      lastProbeRevision = message.contextRevision;
      scope = { challenge: message.challenge, contextRevision: message.contextRevision, docEpoch: message.docEpoch };
      send({ op: "HELLO", route });
      return;
    }
    if (!matchesScope) return;
    if (message.op === "SUSPEND") { stopWork(); stopDiagnostics(); scope = undefined; ready = false; return; }
    if (checkContext() || !ready && message.op !== "READY") {
      if (message.op === "CHECK_HIT") {
        traceMark("proof_reject", "CONTEXT_CHANGED");
        send({ op: "HIT_RESULT", requestId: message.requestId, hitId: message.hitId, reject: "CONTEXT_CHANGED" });
      }
      return;
    }
    switch (message.op) {
      case "READY":
        if (message.documentInstance !== documentInstance ||
            (!knownRevision(message.dbRevision) && message.dbRevision !== UNKNOWN_REVISION)) return;
        if (Number.isInteger(message.frameWidth)) frameWidth = Math.min(8, Math.max(2, message.frameWidth));
        if (Array.isArray(message.palette) && message.palette.length >= 2 && message.palette.length <= 12 &&
            message.palette.every(c => typeof c === "string" && /^#[0-9a-f]{6}$/i.test(c))) palette = message.palette.slice();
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
    hitReason: () => lastHitReason,
    traceStart,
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
