// Drives the production core with real DOM and MutationObserver. The native port is simulated.
(async () => {
  const output = document.getElementById("evidence");
  const main = document.querySelector("main");
  document.body.append(output);
  const attr = "data-clint-video-marked-v1";
  const image = "data:image/svg+xml,%3Csvg%20xmlns='http://www.w3.org/2000/svg'%20width='48'%20height='32'/%3E";
  const wait = ms => new Promise(resolve => setTimeout(resolve, ms));
  const trace = [];
  function check(name, passed) {
    trace.push((passed ? "PASS " : "FAIL ") + name);
    output.textContent = trace.join("\n");
  }
  function el(tag, attrs, ...children) {
    const node = document.createElement(tag);
    for (const [key, value] of Object.entries(attrs)) node.setAttribute(key, value);
    node.append(...children);
    return node;
  }
  const link = (href, ...children) => el("a", {href}, ...children);
  const img = (attrs = {}) => el("img", {src: image, width: 48, height: 32, ...attrs});
  const marked = node => node.hasAttribute(attr);
  const list = (...cards) => el("div", {class: "list-videos"}, ...cards);
  function cardA(href, {cover, fav, sibling, classes = "item"} = {}) {
    const witness = img({class: "thumb", ...(cover ? {id: "cover_" + cover} : {})});
    const controls = (fav || []).map((id, i) => el("span", {class: "ico-fav-" + i, "data-fav-video-id": id}));
    const visual = el("div", {class: "img"}, witness, ...controls);
    const anchor = link(href, visual);
    return {root: el("div", {class: classes}, anchor, ...(sibling ? [sibling] : [])), anchor, visual, witness, controls};
  }
  function cardB(href, id, variant = "img", extra = {}, post = id) {
    const witness = img(variant === "picture" ? {} : {class: "video-main-thumb"});
    const thumb = variant === "picture" ? el("picture", {class: "video-main-thumb"}, el("source", {srcset: image}), witness) : witness;
    const container = el("div", {class: "post-thumbnail-container"}, thumb, el("noscript", {}, "<img>"));
    const visual = el("div", {class: "post-thumbnail"}, container);
    if (variant === "background") visual.style.backgroundImage = 'url("' + image + '")';
    const anchor = link(href, visual);
    return {root: el("article", {class: "loop-video thumb-block video-preview-item post-" + post,
      "data-post-id": id, "data-video-id": "video_1", ...extra}, anchor), anchor, visual, witness, container};
  }

  function harness(href = "https://marker.invalid/list/") {
    const base = document.querySelector("base");
    base.href = href;
    const loc = {protocol: "https:", href};
    const core = new Function("location", production + "\nreturn createVideoMarkers();")(loc);
    const messages = [];
    const port = {postMessage: message => messages.push(structuredClone(message))};
    const env = {nativeApp: "clint", schemaVersion: 1, docEpoch: "offline", challenge: "proofs", contextRevision: 1};
    const send = fields => core.message({...env, ...fields}, port);
    const lookups = () => messages.filter(message => message.op === "LOOKUP");
    const rows = () => lookups().flatMap(message => message.records);
    let cursor = 0;
    let dbRevision = 1;
    function reply(batch, state = () => "MARKED", rev = dbRevision) {
      if (!batch) return;
      send({op: "ACK", requestId: batch.requestId, accepted: true});
      send({op: "LOOKUP_RESULT", requestId: batch.requestId, dbRevision: rev,
        records: batch.records.map(row => ({id: row.id, state: state(row), reason: rev === "UNKNOWN" ? "DB_ERROR" : undefined}))});
    }
    const finish = (state, rev) => lookups().slice(cursor).forEach(batch => { cursor++; reply(batch, state, rev); });
    async function drain(state, rounds = 6, rev = dbRevision) {
      for (let i = 0; i < rounds; i++) { await wait(24); finish(state, rev); }
    }
    function hit(node, trusted = true) {
      const r = node.getBoundingClientRect();
      const point = {clientX: r.x + r.width / 2, clientY: r.y + r.height / 2};
      return core.captureHit(trusted ? {...point, isTrusted: true} : new MouseEvent("contextmenu", point), node);
    }
    function hitResult(hitId, requestId) {
      send({op: "CHECK_HIT", hitId, requestId});
      const answer = messages.find(message => message.op === "HIT_RESULT" && message.requestId === requestId);
      // A reject answer carries a reason code instead of a record: callers treat it as "no result".
      return answer && !answer.reject ? answer : undefined;
    }
    function counts() {
      send({op: "LAB_SAMPLE", runId: "offline"});
      return messages.findLast(msg => msg.op === "LAB_COUNTS")?.counts ?? {};
    }
    function ready() {
      send({op: "PROBE"});
      send({op: "READY", documentInstance: messages.findLast(msg => msg.op === "HELLO").documentInstance, dbRevision, fixture: false});
      send({op: "LAB_START", runId: "offline"});
    }
    core.connected(port);
    ready();
    return {lookups, rows, loc, base, send, drain, reply, hit, hitResult, counts, messages,
      committed() { send({op: "MARK_COMMITTED", dbRevision: ++dbRevision}); },
      resume() { env.contextRevision++; cursor = lookups().length; ready(); },
      stop() { core.disconnected(port); }};
  }

  try {
    {
      const good = cardA("/video/blue-film-123", {cover: "123", fav: ["900", "900"]});
      const bad = cardA("/video/red-film-124", {cover: "125", fav: ["901", "901"]});
      const f = harness();
      main.replaceChildren(list(good.root, bad.root));
      await f.drain();
      check("M01 A1 cover/URL with independent fav IDs and missing data-original",
        f.rows().some(r => r.proof === "COVER_PATH_ID" && r.videoId === "123" && r.target.endsWith("-123")));
      check("M01 one canonical outline", marked(good.visual) && !marked(good.witness));
      check("M01 mismatched suffix blocks legacy fallback", !f.rows().some(r => r.target.endsWith("-124")) && !marked(bad.visual) && !marked(bad.witness));
      good.witness.src = image + "#changed";
      good.witness.setAttribute("data-original", image);
      good.witness.removeAttribute("data-original");
      await f.drain();
      check("M01 source and absent data-original preserve outline", marked(good.visual) && f.rows().filter(r => r.target.endsWith("-123")).length === 1);
      f.stop();
    }
    {
      const sponsorImage = img({class: "thumb thumb_sponsor"});
      const sponsor = link("/video/promo", el("div", {class: "img"}, sponsorImage));
      const good = cardA("/video/favourite", {fav: ["901", "901"], sibling: sponsor});
      const missing = cardA("/video/one-control", {fav: ["902"]});
      const bad = cardA("/video/id-conflict", {fav: ["903", "904"]});
      const neighbor = cardA("/video/neighbor", {fav: ["905", "905"]});
      const nested = cardA("/video/nested", {fav: ["906", "906"]});
      nested.visual.append(link("/video/foreign", el("span", {}, "different link")));
      const duplicate = cardA("/video/duplicate", {fav: ["907", "907"]});
      duplicate.root.append(link("/video/other-film", el("div", {class: "img"}, img({class: "thumb"}))));
      const f = harness();
      main.replaceChildren(list(good.root, missing.root, bad.root, neighbor.root, nested.root, duplicate.root));
      await f.drain(row => row.proof === "FAV_CONTROL_ID" ? "MARKED" : "UNKNOWN");
      const byLeaf = new Map(f.rows().map(row => [row.target.split("/").at(-1), row]));
      check("M02 same-branch IDs qualify independently of sibling links/cards",
        byLeaf.get("favourite")?.proof === "FAV_CONTROL_ID" && byLeaf.get("favourite")?.relatedId === "901" &&
        byLeaf.get("neighbor")?.videoId === "905" && marked(good.visual) && marked(neighbor.visual));
      check("M02 missing evidence retains E2", byLeaf.get("one-control")?.proof === "EXACT_ONLY" && !marked(missing.witness));
      check("M02 conflicting IDs/anchors/visuals and sponsor never reach lookup",
        ["promo", "id-conflict", "foreign", "nested", "duplicate", "other-film"].every(leaf => !byLeaf.has(leaf)));
      check("M02/M09 trusted hit remains specific to the visual branch",
        Boolean(f.hit(good.witness)) && !f.hit(sponsorImage) && !f.hit(good.controls[0]) && !f.hit(good.witness, false));
      const lookups = f.lookups().length;
      for (let i = 0; i < 80; i++) sponsorImage.src = image + "#sponsor-" + i;
      await f.drain();
      check("M07 sponsor preview mutations leave the selected branch alone", marked(good.visual) && f.lookups().length === lookups);
      const hitId = f.hit(good.witness);
      const rival = link("/video/competitor", el("div", {class: "img"}, img({class: "thumb"})));
      good.root.append(rival);
      await wait(25);
      check("M08 adding a competing direct branch automatically revokes the existing outline",
        !marked(good.visual) && !f.hitResult(hitId, "direct-rival"));
      rival.remove();
      await f.drain();
      check("M08 removing the competing direct branch restores only the valid occurrence",
        marked(good.visual) && marked(neighbor.visual) && !marked(sponsorImage));
      f.stop();
    }
    {
      const cards = ["img", "picture", "background"].map((kind, i) => cardB("/film-" + kind + "/", String(40 + i), kind));
      const wrong = cardB("/wrong-post/", "51", "img", {}, "52");
      const rtsc = cardB("/ad-one/", "53"); rtsc.root.classList.add("rtsc-sponsored-card");
      const full = cardB("/ad-two/", "54"); full.root.classList.add("fulltaboo-sponsored-card"); full.root.removeAttribute("data-post-id");
      const wpst = cardB("/ad-three/", "55"); wpst.anchor.classList.add("wpst-xlink");
      const rel = cardB("/ad-four/", "56"); rel.anchor.rel = "nofollow Sponsored";
      const other = cardB("https://other.invalid/main-film/", "57");
      const logo = img({class: "site-logo"});
      const ordinary = el("article", {"data-post-id": "58", class: "post-58"}, link("/not-a-film/", img()));
      const f = harness();
      main.replaceChildren(...cards.map(card => card.root), wrong.root, rtsc.root, full.root, wpst.root, rel.root, other.root, logo, ordinary);
      await f.drain(row => row.proof === "POST_CARD_ID" ? "MARKED" : "UNKNOWN");
      check("M03 all post visual variants yield one occurrence",
        f.rows().filter(row => row.proof === "POST_CARD_ID").length === 3 &&
        cards.every(card => marked(card.visual) && !marked(card.witness)) && main.querySelectorAll("[" + attr + "]").length === 3);
      check("M04 repeated video_1 is unrelated to three distinct post IDs",
        f.rows().filter(row => row.proof === "POST_CARD_ID").map(row => row.videoId).join(",") === "40,41,42");
      check("M04 invalid post class, three ad patterns and rel never reach lookup",
        !f.rows().some(r => /wrong-post|ad-(one|two|three|four)/.test(r.target)));
      check("M04 outside origin and generic article are E2, logo has no target",
        f.rows().filter(r => r.proof === "EXACT_ONLY").map(r => r.target).sort().join(",") ===
        "https://marker.invalid/not-a-film/,https://other.invalid/main-film/" && !marked(logo));
      const picture = cards[1];
      const hitId = f.hit(picture.witness);
      picture.container.querySelector("source").srcset = image + "#new-format";
      picture.witness.classList.add("loaded");
      picture.witness.title = "Updated visual";
      check("M07 picture SOURCE and loaded class keep the post evidence",
        Boolean(f.hitResult(hitId, "picture-src")) && marked(picture.visual));
      picture.root.classList.replace("post-41", "post-51");
      check("M08 a changed numeric class cancels the existing post binding",
        !f.hitResult(hitId, "post-class") && !marked(picture.visual));
      const direct = cards[0];
      const directHit = f.hit(direct.witness);
      direct.anchor.rel = "sponsored";
      check("M08 newly sponsored relation invalidates the pressed post",
        !f.hitResult(directHit, "new-rel") && !marked(direct.visual));
      f.stop();
    }
    {
      const paths = ["/category/", "/feed/", "/some-file.mp4/", "/main-film/?part=2", "/main-film/#t=2",
        "/escaped%2Dtitle/", "/main-film", "http://marker.invalid/main-film/", "https://marker.invalid:444/main-film/"];
      const cards = paths.map((href, i) => cardB(href, String(100 + i)));
      const f = harness();
      main.replaceChildren(...cards.map(card => card.root));
      await f.drain(() => "UNKNOWN");
      check("M05 unconfirmed shapes, credentials and foreign origins get no structural proof",
        f.rows().length === paths.length && f.rows().every(row => row.proof === "EXACT_ONLY"));
      f.stop();
    }
    {
      const prior = cardB("/legacy-visual/", "130");
      prior.witness.className = "unconfirmed-thumbnail";
      const object = cardB("/video/verified-post", "131", "img",
        {itemscope: "", itemtype: "https://schema.org/VideoObject"});
      object.anchor.setAttribute("itemprop", "url");
      const conflict = cardB("/unconfirmed-conflict/", "132", "img", {}, "133");
      conflict.witness.className = "unconfirmed-thumbnail";
      const ambiguous = cardA("/video/ambiguous-134", {cover: "134", sibling: link("/video/second", el("span", {}, "another link"))});
      ambiguous.witness.className = "unconfirmed-thumbnail";
      const f = harness();
      main.replaceChildren(prior.root, object.root, conflict.root, list(ambiguous.root));
      await f.drain();
      check("M06 unconfirmed visual retains existing exact legacy mark for a unique branch",
        f.rows().some(row => row.proof === "EXACT_ONLY" && row.target.endsWith("/legacy-visual/")) && marked(prior.witness));
      check("M06 incomplete structure cannot bypass conflicts",
        !f.rows().some(row => /unconfirmed-conflict|ambiguous-134/.test(row.target)));
      check("M13 scoped VideoObject can still use the legacy visual",
        f.rows().some(row => row.proof === "VIDEO_OBJECT_URL" && row.target.endsWith("/video/verified-post")) && marked(object.witness));
      f.stop();
    }
    {
      const generic = el("article", {}, link("/films/alpha-film/", el("div", {}, img({class: "plain"})), el("span", {}, "Alpha")),
        link("/category/news/", el("span", {}, "news")));
      main.replaceChildren(generic);
      const f = harness();
      await f.drain();
      check("M16 generic card with a text-only secondary link is identified",
        f.rows().some(row => /alpha-film/.test(row.target)));
      f.stop();
    }
    {
      const t = cardA("/video/title-1", {cover: "1"});
      const title = el("span", {class: "ttl"}, "Title text");
      t.anchor.append(title);
      main.replaceChildren(list(t.root));
      const f = harness();
      await f.drain();
      const id = f.hit(title);
      check("M16 press on the title of a structural card captures the card visual", !!id);
      t.anchor.append(el("div", {class: "preview-layer"}));
      await wait(40);
      check("M16 a preview layer added during the press keeps the hit valid",
        f.hitResult(id, "layer")?.record.proof === "COVER_PATH_ID");
      f.stop();
    }
    {
      const thumbs = Array.from({length: 30}, (_, i) => cardA("/video/preview-" + (i + 1), {cover: String(i + 1)}));
      const burstList = list(...thumbs.map(card => card.root));
      burstList.classList.add("marker-burst");
      main.replaceChildren(el("style", {}, ".marker-burst .img { position:relative }"), burstList);
      const f = harness();
      await f.drain();
      const tracked = thumbs.map(card => marked(card.visual) ? card.visual : card.witness);
      const frameSelector = "span[data-clint-video-marker-frame-v1]";
      const burstFrames = thumbs.map(card => card.visual.querySelector(frameSelector));
      const before = f.counts();
      const pressed = f.hit(thumbs[0].witness);
      for (let i = 0; i < 5109; i++) {
        const {witness, visual} = thumbs[i % thumbs.length];
        if (i < 3091) witness.classList.toggle("loaded");
        else if (i < 4598) witness.setAttribute("src", image + "#" + i);
        else if (i % 2) visual.setAttribute("style", "--preview: " + i);
        else witness.setAttribute("title", "preview");
      }
      f.hitResult(pressed, "cosmetic-one");
      const immediate = tracked.filter(marked).length;
      await f.drain(undefined, 18);
      const after = f.counts();
      const burst = ["lookup_sent", "rejected", "unknown", "render_applied", "mutation_overflow", "nodes", "slices"]
        .map(key => key + "=" + (before[key] || 0) + "/" + (after[key] || 0)).join(" ");
      trace.push("BURST 5109 DOM changes, immediate=" + immediate + " " + burst);
      check("M07/M15 cosmetic burst preserves 30 outlines without rescans or lookups",
        immediate === 30 && tracked.every(marked) && ["lookup_sent", "render_applied", "mutation_overflow", "nodes", "slices"]
          .every(key => before[key] === after[key]));
      check("R29 5109 page mutations preserve mounted frame identity without a lookup",
        burstFrames.every((frame, i) => !!frame && thumbs[i].visual.querySelector(frameSelector) === frame) &&
        before.lookup_sent === after.lookup_sent);
      check("M07 second HIT allows a preview resource change",
        f.hitResult(pressed, "cosmetic-two")?.record.proof === "COVER_PATH_ID");
      thumbs[0].root.classList.add("item-adv-2");
      for (let i = 0; i < 300; i++) thumbs[1].witness.classList.toggle("loading");
      f.hitResult(pressed, "sponsored");
      check("M08/M15 mixed burst removes only affected outline and cancels hit",
        !marked(thumbs[0].visual) && !marked(thumbs[0].witness) && thumbs.slice(1).every(card => marked(card.visual)) &&
        !f.messages.some(msg => msg.requestId === "sponsored" && !msg.reject));
      for (let i = 0; i < 65; i++) thumbs[1].anchor.href = "/video/replaced-" + i;
      f.hitResult("", "flush-overflow");
      check("M09/M15 uncertain overflow clears old marks and invalidates the scope of the lookup",
        thumbs.every(card => !marked(card.visual)) && f.counts().mutation_overflow === 1);
      await f.drain(row => row.proof === "EXACT_ONLY" ? "UNMARKED" : "MARKED", 25);
      check("M09/M15 bounded overflow recovery respects changed targets",
        !marked(thumbs[0].visual) && !marked(thumbs[1].visual) && thumbs.slice(2).every(card => marked(card.visual)) &&
        f.counts().dirty_recovery === 1);
      f.stop();
    }
    {
      const a = cardA("/video/prior-310", {cover: "310"});
      const b = cardA("/video/next-320", {cover: "320"});
      a.visual.style.position = b.visual.style.position = "relative";
      const f = harness();
      main.replaceChildren(list(a.root, b.root));
      await wait(65);
      const old = f.lookups()[0];
      a.anchor.href = "/video/recycled-311";
      a.witness.id = "cover_311";
      f.reply(old);
      check("M09 stale LOOKUP_RESULT discarded before observer delivery", !marked(a.visual) && !marked(a.witness));
      await f.drain(row => row.target.endsWith("-311") ? "UNMARKED" : "MARKED");
      check("M08 new href and ID do not inherit old marked state", !marked(a.visual) && marked(b.visual));
      const frameSelector = "span[data-clint-video-marker-frame-v1]";
      check("R29 stale lookup cannot decorate a recycled occurrence",
        !a.visual.querySelector(frameSelector) && !!b.visual.querySelector(frameSelector));
      let pressed = f.hit(b.witness);
      check("M09 first native check sees exact anchor and declared proof",
        f.hitResult(pressed, "first")?.record.target === "https://marker.invalid/video/next-320");
      b.witness.id = "cover_321";
      check("M09 second native check rejects changed evidence and removes outline",
        !f.hitResult(pressed, "second") && !marked(b.visual) && !marked(b.witness));
      b.witness.id = "cover_320";
      await f.drain();
      pressed = f.hit(b.witness);
      a.visual.replaceChildren(b.witness);
      check("M08 moving the witness detaches its old mark and proof",
        !f.hitResult(pressed, "moved") && !marked(b.visual) && !marked(a.visual));
      b.witness.id = "cover_311";
      await f.drain();
      const oldRoot = a.root.parentElement;
      oldRoot.replaceWith(list(cardA("/video/new-list-500", {cover: "500"}).root));
      f.hitResult("", "flush");
      check("M08 list replacement leaves detached visual unmarked", !a.visual.isConnected && !marked(a.visual));
      await f.drain();
      f.base.href = "https://marker.invalid/changed-base/";
      await wait(27);
      check("M09 base change revokes scope before any further render",
        !main.querySelector("[" + attr + "]") && f.messages.some(message => message.op === "CONTEXT_CHANGED"));
      f.stop();
    }
    {
      const a = cardB("/repeat-video/", "600", "picture");
      const b = cardB("/repeat-video/", "600", "background");
      const f = harness();
      main.replaceChildren(a.root, b.root);
      await f.drain();
      check("M10 two cards share one record and each has one outline",
        f.rows().length === 1 && marked(a.visual) && marked(b.visual) && !marked(a.witness) && !marked(b.witness));
      f.committed();
      await f.drain(() => "UNMARKED");
      check("M10 rescan after unmark clears both occurrences", !main.querySelector("[" + attr + "]"));
      const sameOriginCards = Array.from({length: 33}, (_, i) => cardA("/video/" + "f".repeat(280) + "-" + (i + 1), {cover: String(i + 1)}));
      const utf8Cards = Array.from({length: 4}, (_, i) => link("/video/é?label=żółć&fragment=" + "a".repeat(1500) + i, img()));
      main.replaceChildren(list(...sameOriginCards.map(card => card.root)), ...utf8Cards);
      await f.drain(() => "UNKNOWN", 12, "UNKNOWN");
      const bytes = msg => new TextEncoder().encode(JSON.stringify(msg).replace(/\//g, "\\/")).length;
      check("M11 mixed envelope obeys 8192 B/32 records; DB_ERROR cannot paint",
        f.lookups().every(msg => msg.records.length <= 32 && bytes(msg) <= 8192) &&
        f.rows().filter(r => r.proof === "COVER_PATH_ID").length === 33 && !main.querySelector("[" + attr + "]"));
      f.committed();
      await wait(55);
      const pending = f.lookups().at(-1);
      f.send({op: "SUSPEND"});
      f.reply(pending);
      check("M12 suspended scope ignores prior hit/result", !f.hit(sameOriginCards[0].witness) && !main.querySelector("[" + attr + "]"));
      f.resume();
      await f.drain(() => "MARKED", 12);
      check("M12 a new active scope restores its current DB state", marked(sameOriginCards[0].visual));
      f.stop();
    }
    {
      const f = harness("https://www.youtube.com/results");
      const visual = img();
      main.replaceChildren(link("/watch?v=abcdefghijk", visual));
      await f.drain();
      check("M13 YouTube retains exact record and original witness outline",
        f.rows().length === 1 && f.rows()[0].proof === "EXACT_ONLY" && marked(visual));
      const pressed = f.hit(visual);
      visual.setAttribute("src", image + "#changed");
      check("M13 YouTube still invalidates hit following source change", !f.hitResult(pressed, "youtube-src"));
      f.stop();
    }
    {
      const a = cardA("/video/stable-42", {cover: "42"});
      const f = harness();
      main.replaceChildren(list(a.root));
      await f.drain();
      const hitId = f.hit(a.witness);
      f.loc.href = "https://marker.invalid/other-route/";
      check("M09 changed route revokes pending gesture and requests a new scope",
        !f.hitResult(hitId, "route-changed") && !marked(a.visual) &&
        f.messages.some(message => message.op === "CONTEXT_CHANGED"));
      f.stop();
    }

    {
      const frameSelector = "span[data-clint-video-marker-frame-v1]";
      const frames = node => [...node.querySelectorAll(frameSelector)];
      const currentFrame = node => frames(node)[0];
      const positioned = (card, overflow = "visible") => {
        card.visual.style.cssText = "position:relative;width:80px;height:48px;overflow:" + overflow;
        card.witness.style.cssText = "position:absolute;inset:0;width:100%;height:100%;z-index:10";
        card.visual.append(el("small", {style: "position:absolute;inset:0;z-index:20;pointer-events:none"}));
        return card;
      };
      const a = positioned(cardA("/video/frame-71", {cover: "71"}), "hidden");
      const b = positioned(cardA("/video/frame-71", {cover: "71"}));
      const neighbor = positioned(cardA("/video/neighbor-72", {cover: "72"}));
      const unsafe = cardA("/video/static-frame-73", {cover: "73"});
      const f = harness();
      const state = row => row.target.endsWith("-72") ? "UNMARKED" : "MARKED";
      main.replaceChildren(list(a.root, b.root, neighbor.root, unsafe.root));
      const before = a.visual.getBoundingClientRect();
      await f.drain(state);
      const originalA = currentFrame(a.visual);
      const originalB = currentFrame(b.visual);
      check("R29 one own frame on each marked structural duplicate",
        frames(a.visual).length === 1 && frames(b.visual).length === 1 && originalA !== originalB);
      check("R29 frames stay inside their owners and preserve geometry",
        !!originalA && !!originalB && [a, b].every(({visual}) => {
          const host = visual.getBoundingClientRect();
          const frame = currentFrame(visual).getBoundingClientRect();
          return frame.left === host.left && frame.top === host.top &&
            frame.width === host.width && frame.height === host.height &&
            host.width === before.width && host.height === before.height;
        }));
      check("R29 fallback for static host and no mark on neighbor",
        marked(unsafe.visual) && !currentFrame(unsafe.visual) && !marked(neighbor.visual) && !currentFrame(neighbor.visual));
      check("R29 frame is inert and absent from the hit stack",
        !!originalA && originalA.inert && originalA.getAttribute("aria-hidden") === "true" &&
        originalA.tabIndex === -1 && getComputedStyle(originalA).pointerEvents === "none" &&
        !document.elementsFromPoint(before.x + 2, before.y + 2).includes(originalA) &&
        !!f.hitResult(f.hit(a.witness), "frame-hit") && !!f.hitResult(f.hit(a.visual), "frame-div-hit"));
      check("R29 untrusted hit and neighboring witness are independent",
        !f.hit(a.visual, false) && f.hitResult(f.hit(neighbor.witness), "neighbor-hit")?.record.target.endsWith("-72"));
      a.visual.tabIndex = 0;
      a.visual.focus();
      check("R29 focus hides the frame", !!originalA && getComputedStyle(originalA).display === "none");
      a.visual.blur();
      check("R29 blur restores the frame", !!originalA && getComputedStyle(originalA).display !== "none" &&
        getComputedStyle(a.visual).outlineStyle === "none");
      check("R29 unsafe host keeps the original outline", getComputedStyle(unsafe.visual).outlineStyle === "solid");
      const iframe = document.createElement("iframe");
      main.append(iframe);
      const childImage = iframe.contentDocument.createElement("img");
      iframe.contentDocument.body.append(childImage);
      check("R29 top-level hit refuses an iframe witness", !f.hit(childImage));
      iframe.remove();
      await f.drain(state);
      const beforeLookups = f.lookups().length;
      originalA?.remove();
      await f.drain(state);
      const rebuilt = currentFrame(a.visual);
      check("R29 external removal repairs once using current state",
        !!rebuilt && rebuilt !== originalA && frames(a.visual).length === 1 && currentFrame(b.visual) === originalB &&
        f.lookups().length === beforeLookups);
      if (rebuilt) neighbor.visual.append(rebuilt);
      await f.drain(state);
      const returned = currentFrame(a.visual);
      check("R29 moving the owned frame cannot move the mark",
        !!returned && returned !== rebuilt && !rebuilt.isConnected && !currentFrame(neighbor.visual) && !marked(neighbor.visual));
      returned?.setAttribute("aria-hidden", "false");
      await f.drain(state);
      check("R29 a modified frame is replaced", !!currentFrame(a.visual) &&
        currentFrame(a.visual) !== returned && currentFrame(a.visual).getAttribute("aria-hidden") === "true");
      check("R29 favorite control under the same anchor cannot authorize a hit", (() => {
        const control = el("button", {style: "position:absolute;inset:0;z-index:20"}, "control");
        a.visual.append(control);
        const accepted = f.hit(control);
        control.remove();
        return !accepted;
      })());
      await f.drain(state);
      const foreign = el("button", {}, "control");
      currentFrame(a.visual)?.append(foreign);
      await f.drain(state);
      check("R29 foreign content inside an owned frame is preserved and counted",
        foreign.isConnected && !!currentFrame(a.visual) && !currentFrame(a.visual).contains(foreign));
      const old = currentFrame(a.visual);
      old?.remove();
      a.anchor.href = "/video/recycled-74";
      a.witness.id = "cover_74";
      await f.drain(row => row.target.endsWith("-71") ? "MARKED" : "UNMARKED");
      check("R29 mixed frame removal and recycling cannot restore an old mark",
        !marked(a.visual) && !currentFrame(a.visual) && !!currentFrame(b.visual));
      f.committed();
      await f.drain(() => "UNMARKED");
      check("R29 unmark removes every frame", !main.querySelector(frameSelector) && !main.querySelector("[" + attr + "]"));
      f.committed();
      await f.drain(state);
      check("R29 mark again mounts a single frame", frames(b.visual).length === 1);
      b.visual.style.position = "static";
      await f.drain(state);
      check("R29 an observed loss of containing block restores outline",
        marked(b.visual) && !currentFrame(b.visual) && getComputedStyle(b.visual).outlineStyle === "solid");
      b.visual.style.position = "relative";
      await f.drain(state);
      check("R29 restoring a containing block restores one frame", frames(b.visual).length === 1);
      f.stop();
      check("R29 disconnect removes the mounted frames", !main.querySelector(frameSelector));
    }
    {
      const first = img(), second = img();
      const group = el("div", {}, link("/video/role-first", first), link("/video/role-second", second));
      const f = harness();
      main.replaceChildren(group);
      await f.drain();
      const hadMarkers = marked(first) && marked(second);
      group.setAttribute("role", "article");
      await f.drain();
      check("R29 role changes still invalidate conflicting legacy occurrences", hadMarkers && !marked(first) && !marked(second));
      f.stop();
    }
    {
      const border = "span[data-clint-video-marker-frame-v1]";
      const exact = cardA("/video/budget-81", {cover: "81"});
      const tooLarge = cardA("/video/budget-82", {cover: "82"});
      for (const [card, count] of [[exact, 47], [tooLarge, 48]]) {
        card.visual.style.position = "relative";
        while (card.root.querySelectorAll("*").length < count) card.visual.append(el("i", {}));
      }
      const f = harness();
      main.replaceChildren(list(exact.root, tooLarge.root));
      await f.drain();
      const lookupCount = f.lookups().length;
      check("R29 decoration does not spend the forty-seventh descendant",
        !!exact.visual.querySelector(border) && !!f.hitResult(f.hit(exact.witness), "budget-hit"));
      check("R29 forty-eight page descendants still fail structural qualification",
        !tooLarge.visual.querySelector(border) && !f.rows().some(row => row.target.endsWith("-82")));
      await f.drain();
      check("R29 own mutation does not schedule another lookup", f.lookups().length === lookupCount);
      const impostor = el("span", {"data-clint-video-marker-frame-v1": "", "aria-hidden": "true", inert: ""});
      exact.visual.append(impostor);
      await f.drain();
      check("R29 a page-owned lookalike still counts toward the limit",
        impostor.isConnected && !marked(exact.visual) && exact.visual.querySelectorAll(border).length === 1);
      f.stop();
    }
    {
      const border = "span[data-clint-video-marker-frame-v1]";
      const cards = Array.from({length: 513}, () => {
        const card = cardA("/video/limit-91", {cover: "91"});
        card.visual.style.position = "relative";
        return card;
      });
      const f = harness();
      main.replaceChildren(list(...cards.map(card => card.root)));
      await f.drain(undefined, 140);
      check("R29 maximum 512 frames and one deferred", main.querySelectorAll(border).length === 512 &&
        main.querySelectorAll("[" + attr + "]").length === 512);
      const markedCard = cards.find(card => marked(card.visual));
      const deferredCard = cards.find(card => !marked(card.visual));
      markedCard?.root.remove();
      await f.drain(undefined, 20);
      check("R29 removing a marked card recovers the deferred occurrence",
        !!deferredCard?.visual.querySelector(border) && !markedCard?.visual.querySelector(border) &&
        main.querySelectorAll(border).length === 512);
      window.dispatchEvent(new PageTransitionEvent("pagehide"));
      check("R29 pagehide clears rendered frames", !main.querySelector(border));
      f.stop();
    }

  } catch (error) {
    check("uncaught: " + error.stack, false);
  }
  output.textContent = trace.join("\n") + "\nDONE\n";
})();
