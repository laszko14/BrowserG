"use strict";

// Pomiary silnika do okna „Logi”. Działają tylko między start() i stop(). Nie oddają adresów, tytułów ani treści
// komunikatów: z błędu skryptu zostaje rodzaj, a dla skryptów BrowserG także plik i linia.
this.clintDiagnostics = class extends ExtensionAPI {
  onShutdown() {
    this.finish();
  }

  begin() {
    this.finish();
    this.recordings = new Map();
    this.errors = new Map();
    this.cpu = new Map();
    this.cpuAt = 0;
    this.listener = { observe: message => this.onMessage(message) };
    Services.console.registerListener(this.listener);
    this.windows().forEach(win => this.record(win));
  }

  finish() {
    if (this.listener) {
      try { Services.console.unregisterListener(this.listener); } catch (e) {}
    }
    this.listener = null;
    if (this.recordings) this.recordings.forEach((index, win) => this.take(win, index));
    this.recordings = null;
  }

  windows() {
    return Array.from(Services.wm.getEnumerator("navigator:geckoview")).filter(win => !win.closed && win.tab);
  }

  record(win) {
    try { this.recordings.set(win, win.windowUtils.startFrameTimeRecording()); } catch (e) { this.failure = String(e.name || "Error"); }
  }

  take(win, index) {
    try { return win.closed ? [] : Array.from(win.windowUtils.stopFrameTimeRecording(index)); } catch (e) { return []; }
  }

  onMessage(message) {
    try {
      const error = message.QueryInterface(Ci.nsIScriptError);
      if (error.flags & (Ci.nsIScriptError.warningFlag | Ci.nsIScriptError.infoFlag) || error.isFromPrivateWindow) return;
      if (!/javascript/i.test(error.category)) return;
      const type = /^(?:uncaught (?:exception: )?)?([A-Z][A-Za-z]*(?:Error|Exception))\b/i.exec(error.errorMessage);
      const own = error.sourceName.startsWith(this.extension.baseURL);
      const engine = /^(chrome|resource):/.test(error.sourceName);
      const file = own || engine ? error.sourceName.split(/[?#]/)[0].split("/").pop() + ":" + error.lineNumber : "";
      const key = [own ? "own" : engine ? "engine" : "page", type ? type[1] : "", file].join("|");
      if (this.errors.has(key) || this.errors.size < 100) this.errors.set(key, (this.errors.get(key) || 0) + 1);
    } catch (e) {}
  }

  isPrivate(win) {
    try { return !!win.browser.browsingContext.usePrivateBrowsing; } catch (e) { return true; }
  }

  // Procesy tego samego rodzaju razem: ile ich jest, pamięć w MB i procent jednego rdzenia od poprzedniego pomiaru.
  async processes() {
    const info = await ChromeUtils.requestProcInfo();
    const now = Date.now();
    const cpu = new Map();
    const groups = {};
    for (const process of [{ pid: info.pid, type: "browser", memory: info.memory, cpuTime: info.cpuTime }, ...info.children]) {
      const group = (groups[process.type] = groups[process.type] || { type: String(process.type), count: 0, mb: 0, cpu: 0 });
      group.count++;
      group.mb += (process.memory || 0) / 1048576;
      cpu.set(process.pid, process.cpuTime || 0);
      if (this.cpuAt && this.cpu.has(process.pid)) {
        group.cpu += Math.max(0, cpu.get(process.pid) - this.cpu.get(process.pid)) / 10000 / Math.max(1, now - this.cpuAt);
      }
    }
    const first = !this.cpuAt;
    this.cpu = cpu;
    this.cpuAt = now;
    return Object.values(groups).map(group => ({
      type: group.type, count: group.count, mb: Math.round(group.mb), cpu: first ? -1 : Math.round(group.cpu)
    }));
  }

  async sample(processes) {
    if (!this.recordings) return { error: "stopped" };
    const live = this.windows();
    const windows = live.map(win => {
      const index = this.recordings.get(win);
      const intervals = index === undefined ? [] : this.take(win, index);
      this.record(win);
      return { tab: win.tab.id, active: !!win.tab.active, hidden: this.isPrivate(win), intervals };
    });
    for (const win of this.recordings.keys()) {
      if (!live.includes(win)) this.recordings.delete(win);
    }
    const errors = Array.from(this.errors, ([key, count]) => {
      const [from, type, file] = key.split("|");
      return { from, type, file, count };
    });
    this.errors.clear();
    const result = { windows, errors };
    if (this.failure) result.failure = this.failure;
    if (processes) {
      try { result.processes = await this.processes(); } catch (e) { result.processes = []; }
    }
    return result;
  }

  getAPI() {
    return {
      clintDiagnostics: {
        start: async () => {
          this.failure = "";
          this.begin();
          return { failure: this.failure };
        },
        sample: async processes => this.sample(processes),
        stop: async () => this.finish()
      }
    };
  }
};
