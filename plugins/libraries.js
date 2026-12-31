// What plugins made for LNReader expect to find: its own small libraries, and those of others that it hands on.
// `npm run build` makes app/src/main/assets/novels.js of it. The app runs that in the sandbox before a plugin.
import * as cheerio from "cheerio";
import * as htmlparser2 from "htmlparser2";
import * as domhandler from "domhandler";
import dayjs from "dayjs";
import protobuf from "protobufjs";
import { gcm } from "@noble/ciphers/aes.js";

const g = globalThis;
const { load, store, base64, decode } = g.__kit;
delete g.__kit;

// ---- What a browser has and this engine doesn't

const bytes = s => { const a = new Uint8Array(s.length); for (let i = 0; i < s.length; i++) a[i] = s.charCodeAt(i); return a; };
const chars = a => { let s = ""; for (let i = 0; i < a.length; i += 8192) s += String.fromCharCode.apply(null, a.subarray(i, i + 8192)); return s; };
const view = x => x instanceof Uint8Array ? x : ArrayBuffer.isView(x) ? new Uint8Array(x.buffer, x.byteOffset, x.byteLength) : new Uint8Array(x || 0);

g.TextEncoder = class { get encoding() { return "utf-8"; } encode(s) { return bytes(unescape(encodeURIComponent(s === undefined ? "" : String(s)))); } };
g.TextDecoder = class { constructor(name) { this.encoding = String(name || "utf-8").toLowerCase(); } decode(x) { return x === undefined ? "" : decode(base64(chars(view(x)), true), this.encoding); } };

class Headers {
  constructor(from) {
    this._h = new Map();
    if (from instanceof Headers) from.forEach((v, k) => this.append(k, v));
    else if (Array.isArray(from)) for (const [k, v] of from) this.append(k, v);
    else if (from) for (const k of Object.keys(from)) if (from[k] !== undefined && from[k] !== null) this.append(k, from[k]);
  }
  append(k, v) { const n = String(k).toLowerCase(), had = this._h.get(n); this._h.set(n, had === undefined ? String(v) : had + ", " + v); }
  set(k, v) { this._h.set(String(k).toLowerCase(), String(v)); }
  get(k) { const v = this._h.get(String(k).toLowerCase()); return v === undefined ? null : v; }
  has(k) { return this._h.has(String(k).toLowerCase()); }
  delete(k) { this._h.delete(String(k).toLowerCase()); }
  forEach(f) { this._h.forEach((v, k) => f(v, k, this)); }
  entries() { return this._h.entries(); }
  keys() { return this._h.keys(); }
  values() { return this._h.values(); }
  [Symbol.iterator]() { return this._h.entries(); }
}
class FormData {
  constructor() { this._p = []; }
  append(k, v) { this._p.push([String(k), String(v)]); }
  set(k, v) { this.delete(k); this.append(k, v); }
  get(k) { const x = this._p.find(x => x[0] === k); return x ? x[1] : null; }
  getAll(k) { return this._p.filter(x => x[0] === k).map(x => x[1]); }
  has(k) { return this._p.some(x => x[0] === k); }
  delete(k) { this._p = this._p.filter(x => x[0] !== k); }
  forEach(f) { for (const [k, v] of this._p) f(v, k, this); }
  entries() { return this._p[Symbol.iterator](); }
  [Symbol.iterator]() { return this._p[Symbol.iterator](); }
}
class Response {
  constructor(r) { this._r = r; this.ok = r.status >= 200 && r.status < 300; this.status = r.status; this.statusText = ""; this.url = r.url; this.redirected = r.redirected; this.headers = new Headers(r.headers); }
  clone() { return new Response(this._r); }
  async text() { const c = /charset=["']?([^\s;"']+)/i.exec(this.headers.get("content-type") || ""); return decode(this._r.data, c ? c[1] : "utf-8"); }
  async json() { return JSON.parse(await this.text()); }
  async arrayBuffer() { return bytes(base64(this._r.data, false)).buffer; }
  async bytes() { return new Uint8Array(await this.arrayBuffer()); }
  async blob() { const r = this; return { size: base64(r._r.data, false).length, type: r.headers.get("content-type") || "", text: () => r.text(), arrayBuffer: () => r.arrayBuffer() }; }
}
Object.assign(g, { Headers, FormData, Response });

g.fetch = async (address, init) => {
  const o = init || {}, headers = {}; let body = o.body;
  new Headers(o.headers).forEach((v, k) => { headers[k] = v; });
  const out = { method: o.method, redirect: o.redirect, headers, signal: o.signal };
  if (body instanceof FormData) {
    const line = "----MBBooks" + Math.random().toString(36).slice(2);
    headers["content-type"] = "multipart/form-data; boundary=" + line;
    body = body._p.map(([k, v]) => `--${line}\r\nContent-Disposition: form-data; name="${k.replace(/"/g, "%22")}"\r\n\r\n${v}\r\n`).join("") + `--${line}--\r\n`;
  } else if (body instanceof URLSearchParams) {
    if (!headers["content-type"]) headers["content-type"] = "application/x-www-form-urlencoded;charset=UTF-8"; body = body.toString();
  } else if (body instanceof ArrayBuffer || ArrayBuffer.isView(body)) { out.bodyEncoding = "base64"; body = base64(chars(view(body)), true); }
  else if (body !== undefined && body !== null) { body = String(body); if (!headers["content-type"]) headers["content-type"] = "text/plain;charset=UTF-8"; }
  if (body !== undefined && body !== null) out.body = body;
  const url = typeof address === "string" ? address : address.href || address.url;
  const r = await load(url, out, true); r.redirected = r.url !== url;
  return new Response(r);
};
g.Buffer = { isBuffer: () => false, from: (x, kind) => { const s = kind === "base64" ? base64(String(x), false) : typeof x === "string" ? chars(new TextEncoder().encode(x)) : chars(view(x)); return { toString: k => k === "base64" ? base64(s, true) : decode(base64(s, true), "utf-8") }; } };

// Only asked for the time zone, which is nobody's business.
g.Intl = { DateTimeFormat: () => ({ resolvedOptions: () => ({ timeZone: "UTC", locale: "en" }), format: d => new Date(d === undefined ? Date.now() : d).toISOString().slice(0, 10) }) };

// ---- LNReader's own

const get = async (url, init) => { const h = new Headers(init && init.headers); if (!h.has("accept")) h.set("accept", "*/*"); if (!h.has("accept-language")) h.set("accept-language", "*"); return fetch(url, { ...init, headers: h }); };
const orNothing = async f => { try { return await f(); } catch (e) { return ""; } };
const fetching = {
  fetchApi: get,
  fetchText: (url, init, kind) => orNothing(async () => { const r = await get(url, init); return r.ok ? decode(r._r.data, kind || "utf-8") : ""; }),
  fetchFile: (url, init) => orNothing(async () => { const r = await get(url, init); return r.ok ? r._r.data : ""; }),
  fetchViaWebview: async () => ({ ok: false, html: "" }),
  async fetchProto(kind, url, init) {
    const root = protobuf.parse(kind.proto).root, asks = root.lookupType(kind.requestType), data = kind.requestData || {};
    if (asks.verify(data)) throw new Error("Invalid Proto");
    const m = asks.encode(data).finish(), body = new Uint8Array(m.length + 5); new DataView(body.buffer).setUint32(1, m.length); body.set(m, 5);
    const got = await (await get(url, { method: "POST", ...init, body })).bytes(), n = new DataView(got.buffer).getUint32(1);
    return root.lookupType(kind.responseType).decode(got.slice(5, 5 + n));
  },
};
const box = {
  set(key, value, expires) { store("set", "k:" + key, JSON.stringify({ created: Date.now(), value, expires: expires instanceof Date ? expires.getTime() : expires })); },
  get(key, raw) {
    const s = store("get", "k:" + key); if (s === null) return undefined; const x = JSON.parse(s);
    if (x.expires && Date.now() > x.expires) { this.delete(key); return undefined; }
    return raw ? { ...x, created: new Date(x.created) } : x.value;
  },
  getAllKeys: () => JSON.parse(store("keys", "k:")).map(k => k.slice(2)),
  delete(key) { store("delete", "k:" + key); },
  clearAll() { for (const k of this.getAllKeys()) this.delete(k); },
};
const PluginError = {
  Captcha: "Captcha error, please open in webview", Cloudflare: "Cloudflare is blocking requests. Try again later.", RateLimited: "Too many requests (429). Please try again later.",
  NotFound: "Content not found (404), it may have been removed from this source.", NovelNotFound: "Novel not found (404), it may have been removed from this source.", ChapterNotFound: "Chapter not found (404), it may have been removed from this source.",
  AuthRequired: "Authentication required. Please log in via WebView.", EmptyContent: "No readable content was found.", InvalidResponse: "Invalid response from source.", NetworkError: "Could not reach site, please try to open in webview.",
};
const kinds = { 401: PluginError.AuthRequired, 403: PluginError.Cloudflare, 404: PluginError.NotFound, 429: PluginError.RateLimited, 503: PluginError.Cloudflare };
const problem = (code, o = {}) => { const e = new Error(o.message || code); e.name = "PluginError"; e.code = code; if (o.status !== undefined) e.status = o.status; if (o.url) e.url = o.url; return e; };
const httpError = (status, message, url) => { const code = kinds[status] || PluginError.NetworkError; return problem(code, { status, message: message || (code === PluginError.NetworkError && status ? `The site answered with an error (${status})` : code), url }); };
const store_ = /^https?:\/\/(?:play\.google\.com|apps\.apple\.com)(?:[/?#]|$)/i;
const site = u => { const m = /^https?:\/\/([^/?#]+)/i.exec(u), p = (m ? m[1] : "").toLowerCase().replace(/^www\./, "").split("."); if (p.length > 1) p.pop(); return p.join("."); };
const checks = ["bot verification", "you are being redirected...", "un instant...", "one moment...", "just a moment...", "redirecting...", "attention required! | cloudflare"];
const isChallengeHtml = (html, asked, got) => {
  if (got && store_.test(got)) return false;
  if (asked && got && site(asked) && site(got) && site(asked) !== site(got)) return true;
  const m = /<title[^>]*>([^<]*)<\/title>/i.exec(html), t = m ? m[1].trim().toLowerCase() : "";
  return !!t && (checks.includes(t) || /\bcloudflare\b/.test(t));
};
const errors = {
  PluginError, createPluginError: problem, httpError, isChallengeHtml,
  checkResponse(r, o = {}) { if (r.ok || o.search && r.status === 404) return r; if (r.status === 404 && o.notFoundCode) throw problem(o.notFoundCode, { status: 404, message: o.message, url: r.url }); throw httpError(r.status, o.message, r.url); },
  assertNoChallenge(html, asked, got, message) {
    if (got && store_.test(got)) throw problem(PluginError.InvalidResponse, { message: message || "The site only shows this in its own app", url: got });
    if (isChallengeHtml(html, asked, got)) throw problem(PluginError.Captcha, { status: 403, message, url: got || asked });
  },
  isPluginError: e => e instanceof Error && Object.values(PluginError).includes(e.code),
};
const isUrlAbsolute = u => /^(?:[a-z][a-z\d+.-]*:)?\/\/[^/]*\./i.test(u || "");
const all = {
  cheerio, htmlparser2, domhandler, dayjs, protobufjs: protobuf,
  urlencode: { encode: encodeURIComponent, decode: decodeURIComponent },
  "@libs/fetch": fetching, "@libs/storage": { storage: box, localStorage: { get: () => ({}) }, sessionStorage: { get: () => ({}) } }, "@libs/pluginError": errors, "@libs/aes": { gcm }, "@libs/isAbsoluteUrl": { isUrlAbsolute },
  "@libs/novelStatus": { NovelStatus: { Unknown: "Unknown", Ongoing: "Ongoing", Completed: "Completed", Licensed: "Licensed", PublishingFinished: "Publishing Finished", Cancelled: "Cancelled", OnHiatus: "On Hiatus", STUB: "STUB", Inactive: "Inactive" } },
  "@libs/filterInputs": { FilterTypes: { TextInput: "Text", Picker: "Picker", CheckboxGroup: "Checkbox", Switch: "Switch", ExcludableCheckboxGroup: "XCheckbox", MultiText: "MultiText" } },
  "@libs/defaultCover": { defaultCover: "" },
};
all["@/types/constants"] = { ...all["@libs/novelStatus"], defaultCover: "" };
g.require = name => { const m = all[name] || all[String(name).replace(/^@\/lib\//, "@libs/")]; if (!m) throw new Error(`This plugin needs ${name}, which MB Books doesn't have`); return m; };

// ---- What the app asks a plugin

/** Several at a time, in the order they were asked for. */
const each = async (list, many, f) => { const out = new Array(list.length); let next = 0; await Promise.all(Array.from({ length: Math.min(many, list.length) }, async () => { while (next < list.length) { const i = next++; out[i] = await f(list[i]); } })); return out; };
const told = c => ({ name: String(c.name || ""), path: String(c.path || ""), number: typeof c.chapterNumber === "number" && isFinite(c.chapterNumber) ? c.chapterNumber : null, out: c.releaseTime ? String(c.releaseTime) : null, part: c.page === undefined || c.page === null ? null : String(c.page), by: Array.isArray(c.scanlator) ? c.scanlator.join(", ") : c.scanlator || null });
const address = (p, path, novel) => { try { if (typeof p.resolveUrl === "function") return String(p.resolveUrl(path, novel)); } catch (e) { } try { return new URL(path, p.site).href; } catch (e) { return String(p.site || ""); } };
const headers = p => { const h = {}; if (p.imageRequestInit && p.imageRequestInit.headers) new Headers(p.imageRequestInit.headers).forEach((v, k) => { h[k] = v; }); return h; };

g.__wrap = p => {
  if (!p || typeof p.searchNovels !== "function" || typeof p.parseNovel !== "function" || typeof p.parseChapter !== "function") return null;
  return {
    info: () => ({ id: String(p.id || ""), name: String(p.name || ""), site: String(p.site || ""), version: String(p.version || ""), settings: p.pluginSettings || {} }),
    async search(term) { return { headers: headers(p), novels: ((await p.searchNovels(term, 1)) || []).filter(n => n && n.path !== undefined && n.name).slice(0, 30).map(n => ({ name: String(n.name), path: String(n.path), cover: n.cover ? address({ site: p.site }, n.cover) : null })) }; },
    async chapters(path) {
      const n = (await p.parseNovel(path)) || {}, list = (n.chapters || []).slice(), pages = Number(n.totalPages) || 0;
      if (pages > 0 && typeof p.parsePage === "function") {
        const left = []; for (let i = list.length ? 2 : 1; i <= Math.min(pages, 500); i++) left.push(String(i));
        for (const x of await each(left, 5, i => p.parsePage(path, i))) list.push(...((x && x.chapters) || []));
      }
      return { paged: pages > 0, chapters: list.filter(Boolean).map(told) };
    },
    async read(path) { const html = await p.parseChapter(path); return { html: String(html || ""), url: address(p, path, false), headers: headers(p) }; },
    page: path => address(p, path, true),
  };
};
