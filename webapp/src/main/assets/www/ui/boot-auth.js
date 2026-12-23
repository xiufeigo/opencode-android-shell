// Explicit token storage (`sessionStorage` + opt-in `localStorage`, zero cookies), compare-before-
// delete credential revocation, Tier-0 prefetches (`credentials: 'omit'`), `/api/info` probing,
// unified `#connect` form + pairing effect runner, runtime 401/403 hook, and sign-out hook.

import {
  authOf,
  hostOf,
  isBlockedHttp,
  isRetryableHttpStatus,
  isRetryableReason,
  isRootServerKey,
  isSameOrigin,
  normalizeBase,
  originOf,
  parsePairingInput,
  parseUrl,
  readBoundedBody,
  redeemPairingCode,
  serverKey,
  stepConnect,
  tidy,
} from './boot-pairing.js?v=f81ad3e8773d';

export const SERVER_KEY = 'opencode-rune.server';
export const NOTICE_KEY = 'opencode-rune.notice-seen';
export const SIGNIN_KEY = 'opencode-rune.signin';
export const SESSION_TOKEN_KEY = 'opencode-rune.session-token';
export const PENDING_TOKEN_KEY = 'opencode-rune.pending-token';
export const DECLINED_KEY = 'opencode-rune.signin-declined';
const AUTH_HINT_KEY = 'opencode-rune.auth-origins';
const MAX_AUTH_HINTS = 32;
const KNOCK_TIMEOUT_MS = 4000;
const AUTH_DIAG_TIMEOUT_MS = 500;
const AUTH_DIAG_MAX_BYTES = 8192;
const folder = typeof location !== 'undefined' ? location.pathname.replace(/[^/]*$/, '') : '/';
const credentials = typeof window !== 'undefined' && 'PasswordCredential' in window && !!navigator.credentials;

export const readJson = (key, fallback) => { try { return JSON.parse(localStorage.getItem(key) ?? 'null') ?? fallback; } catch { return fallback; } };
export const writeJson = (key, value) => { try { localStorage.setItem(key, JSON.stringify(value)); } catch {} };

export function readSessionTokens() {
  try {
    const parsed = JSON.parse(sessionStorage.getItem(SESSION_TOKEN_KEY) ?? 'null');
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : {};
  } catch { return {}; }
}
export function writeSessionTokens(map) {
  try {
    if (Object.keys(map).length) sessionStorage.setItem(SESSION_TOKEN_KEY, JSON.stringify(map));
    else sessionStorage.removeItem(SESSION_TOKEN_KEY);
  } catch {}
}
export function readSessionToken(at) {
  const key = serverKey(at);
  if (!key) return null;
  const tok = readSessionTokens()[key];
  return typeof tok === 'string' && tok.trim() ? tok.trim() : null;
}
export function storeSessionToken(at, tok) {
  const key = serverKey(at);
  if (!key) return;
  const value = tok?.trim() || '';
  const map = readSessionTokens();
  if (value) map[key] = value;
  else delete map[key];
  writeSessionTokens(map);
}
export function clearSessionToken(at) { storeSessionToken(at, null); }

// Unverified candidate credentials (redeemed pairing tokens or explicit URL credentials) live in
// a separate `sessionStorage` slot keyed by canonical server base URL so they never clobber an
// already-verified session token and are promoted only after `/api/info` succeeds.
export function readPendingStore() {
  try {
    const parsed = JSON.parse(sessionStorage.getItem(PENDING_TOKEN_KEY) ?? 'null');
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
      const byServer = parsed.byServer && typeof parsed.byServer === 'object' && !Array.isArray(parsed.byServer) ? parsed.byServer : {};
      const active = typeof parsed.active === 'string' && parsed.active.trim() ? serverKey(parsed.active) : null;
      return { active, byServer };
    }
  } catch {}
  return { active: null, byServer: {} };
}
export function writePendingStore(store) {
  try {
    const byServer = store?.byServer && typeof store.byServer === 'object' ? store.byServer : {};
    const keys = Object.keys(byServer);
    const active = store?.active && byServer[store.active] ? store.active : null;
    if (keys.length) sessionStorage.setItem(PENDING_TOKEN_KEY, JSON.stringify({ active, byServer }));
    else sessionStorage.removeItem(PENDING_TOKEN_KEY);
  } catch {}
}
function normalizeCandidateEntry(key, entry) {
  if (!entry || typeof entry !== 'object') return null;
  const token = typeof entry.token === 'string' && entry.token.trim() ? entry.token.trim() : null;
  if (!token) return null;
  const code = typeof entry.code === 'string' && entry.code.trim() ? entry.code.trim() : null;
  const candidateKind = entry.candidateKind === 'url' ? 'url' : 'pair';
  return { server: key, token, code, candidateKind };
}
export function readPendingCandidate(at) {
  const key = serverKey(at);
  if (!key) return null;
  return normalizeCandidateEntry(key, readPendingStore().byServer[key]);
}
export function readActivePendingCandidate(preferredServer = null) {
  const store = readPendingStore();
  const preferred = typeof preferredServer === 'string' ? preferredServer.trim() : '';
  if (preferred) {
    const key = serverKey(preferred);
    if (!key) return null;
    return normalizeCandidateEntry(key, store.byServer[key]);
  }
  if (!store.active) return null;
  return normalizeCandidateEntry(store.active, store.byServer[store.active]);
}
export function findPendingCandidateByCode(urls, code) {
  const cleanCode = typeof code === 'string' ? code.trim() : '';
  if (!cleanCode || !Array.isArray(urls)) return null;
  const { byServer } = readPendingStore();
  for (const url of urls) {
    const key = serverKey(url);
    const entry = key ? normalizeCandidateEntry(key, byServer[key]) : null;
    if (entry && entry.code === cleanCode) return entry;
  }
  return null;
}
export function storePendingCandidate(at, tok, code = null, candidateKind = 'pair') {
  const key = serverKey(at);
  if (!key) return;
  const value = tok?.trim() || '';
  const store = readPendingStore();
  if (value) {
    store.byServer[key] = { token: value, code: code?.trim() || null, candidateKind: candidateKind === 'url' ? 'url' : 'pair' };
    store.active = key;
  } else {
    delete store.byServer[key];
    if (store.active === key) store.active = null;
  }
  writePendingStore(store);
}
export function clearActivePendingTarget(at = null) {
  const store = readPendingStore();
  if (!store.active) return;
  if (!at || store.active === serverKey(at)) {
    store.active = null;
    writePendingStore(store);
  }
}
export function clearPendingCandidate(at, expectedAuth = null) {
  const key = serverKey(at);
  if (!key) return false;
  const store = readPendingStore();
  const entry = normalizeCandidateEntry(key, store.byServer[key]);
  if (!entry) {
    if (expectedAuth === null && (key in store.byServer || store.active === key)) {
      delete store.byServer[key];
      if (store.active === key) store.active = null;
      writePendingStore(store);
    }
    return false;
  }
  if (expectedAuth !== null && authOf(entry.token) !== expectedAuth) return false;
  delete store.byServer[key];
  if (store.active === key) store.active = null;
  writePendingStore(store);
  return true;
}
export function revokePendingCandidate(at, rejectedAuth) {
  const expected = typeof rejectedAuth === 'string' ? rejectedAuth : '';
  const removed = expected ? clearPendingCandidate(at, expected) : false;
  clearLegacyCookies();
  return removed;
}
export function promoteVerifiedToken(at, tok) {
  const value = tok?.trim() || '';
  if (!value) return;
  storeSessionToken(at, value);
  setAuthHint(at, true);
  clearPendingCandidate(at);
}

export function clearLegacyCookies() {
  const secure = location.protocol === 'https:' ? '; Secure' : '';
  const paths = new Set([folder, '/']);
  for (const name of ['opencode-rune-signin', 'opencode-rune-server']) {
    for (const path of paths) {
      document.cookie = `${name}=; Path=${path}; Max-Age=0; SameSite=Strict${secure}`;
    }
  }
}

function readHintList(getStore) {
  try {
    const list = JSON.parse(getStore().getItem(AUTH_HINT_KEY) ?? 'null');
    return Array.isArray(list) ? list.filter(v => typeof v === 'string' && v.length > 0) : [];
  } catch { return []; }
}
function writeHintList(getStore, list) {
  try {
    const store = getStore();
    if (list.length) store.setItem(AUTH_HINT_KEY, JSON.stringify(list.slice(-MAX_AUTH_HINTS)));
    else store.removeItem(AUTH_HINT_KEY);
  } catch {}
}
export function authHinted(at) {
  const key = serverKey(at);
  if (!key) return false;
  return readHintList(() => sessionStorage).includes(key) || readHintList(() => localStorage).includes(key);
}
export function setAuthHint(at, required) {
  const key = serverKey(at);
  if (!key) return;
  for (const getStore of [() => sessionStorage, () => localStorage]) {
    const list = readHintList(getStore).filter(v => v !== key);
    if (required) list.push(key);
    writeHintList(getStore, list);
  }
}

// Restrict legacy origin-only fallback strictly to a root server so mounted paths (/one, /two)
// never read or revoke each other's or the root server's credentials.
function localSignInKeys(at) {
  const key = serverKey(at);
  const raw = typeof at === 'string' ? at.trim() : '';
  const trimmed = normalizeBase(at);
  const keys = new Set([key, raw, trimmed].filter(Boolean));
  if (key && isRootServerKey(key)) {
    const origin = originOf(at);
    if (origin) {
      keys.add(origin);
      keys.add(`${origin}/`);
    }
  }
  return [...keys];
}
export function readLocalKept(at) {
  const page = readJson(SIGNIN_KEY, {});
  for (const key of localSignInKeys(at)) {
    const value = typeof page[key] === 'string' ? page[key].trim() : '';
    if (value) return value;
  }
  return null;
}
function removeAllLocalKept(at) {
  const page = readJson(SIGNIN_KEY, {});
  let changed = false;
  for (const key of localSignInKeys(at)) {
    if (Object.prototype.hasOwnProperty.call(page, key)) {
      delete page[key];
      changed = true;
    }
  }
  if (changed) writeJson(SIGNIN_KEY, page);
}
export function readKeptSync(at) { return readSessionToken(at) ?? readLocalKept(at); }
export const signInKind = (at, tok, { fromSilent = false } = {}) => (!tok ? 'none' : (fromSilent || readLocalKept(at) === tok) ? 'kept' : 'offer');

export async function keptPassword(at, { allowSilent = false } = {}) {
  const kept = readKeptSync(at);
  if (kept) return { pw: kept, fromSilent: false };
  if (!credentials || (!allowSilent && !authHinted(at))) return { pw: null, fromSilent: false };
  const key = serverKey(at);
  const found = await navigator.credentials.get({ password: true, mediation: 'silent' }).catch(() => null);
  const pw = found?.id === 'opencode' && serverKey(found.name) === key ? (found.password?.trim() || null) : null;
  return { pw, fromSilent: !!pw };
}
export async function keep(at, pw) {
  const key = serverKey(at);
  if (!key) return;
  const page = readJson(SIGNIN_KEY, {});
  for (const k of localSignInKeys(at)) {
    if (k !== key) delete page[k];
  }
  page[key] = pw;
  writeJson(SIGNIN_KEY, page);
  storeSessionToken(key, pw);
  setAuthHint(key, true);
  if (credentials) await navigator.credentials.store(new PasswordCredential({ id: 'opencode', password: pw, name: key })).catch(() => {});
}
// Compare-before-delete: removes ONLY `sessionStorage` and `localStorage` entries for `at` whose
// Basic Authorization header matches `rejectedAuth` (and always expires legacy cookies). Never
// deletes a different/newer token saved in another tab or session.
export async function revokeRejectedCredential(at, rejectedAuth) {
  const expected = typeof rejectedAuth === 'string' ? rejectedAuth : '';
  let removedVerified = false;
  let removedAny = false;
  if (expected) {
    if (clearPendingCandidate(at, expected)) removedAny = true;
    const sessTok = readSessionToken(at);
    if (sessTok && authOf(sessTok) === expected) {
      clearSessionToken(at);
      removedVerified = true;
      removedAny = true;
    }
    const page = readJson(SIGNIN_KEY, {});
    let localChanged = false;
    for (const key of localSignInKeys(at)) {
      const stored = typeof page[key] === 'string' ? page[key].trim() : '';
      if (stored && authOf(stored) === expected) {
        delete page[key];
        localChanged = true;
        removedVerified = true;
        removedAny = true;
      }
    }
    if (localChanged) writeJson(SIGNIN_KEY, page);
  }
  clearLegacyCookies();
  if (removedVerified && credentials) {
    await navigator.credentials.preventSilentAccess().catch(() => {});
  }
  return removedAny;
}
// Unconditional removal reserved strictly for explicit user sign-out (`window.opencodeSignOut`).
export async function forget(at) {
  removeAllLocalKept(at);
  clearSessionToken(at);
  clearPendingCandidate(at);
  clearLegacyCookies();
  setAuthHint(at, false);
  if (credentials) await navigator.credentials.preventSilentAccess().catch(() => {});
}
export const remembered = () => { try { return localStorage.getItem(SERVER_KEY); } catch { return null; } };
export function forgetRememberedServer(at) {
  try {
    const saved = localStorage.getItem(SERVER_KEY);
    if (saved && serverKey(saved) === serverKey(at)) localStorage.removeItem(SERVER_KEY);
  } catch {}
  clearLegacyCookies();
}

export function createAuthRuntime({ params, say, messagesReady, setStatus, stage, postDiag, getServer, setServer, getBootTarget, getPassword, setHostedByServer, isHostedByServer, onConnect, onAuthRejected, onSignOut }) {
  let firstReads = { kind: 'idle' };
  let lastKnockInfo = null;
  let lastKnock = null;
  let activeSession = null;
  let connectState = { kind: 'idle' };
  let connectSeq = 0;
  let connectAbort = null;
  let activeForm = null;

  function stashKnockInfo(map, base, auth) {
    if (!lastKnockInfo || lastKnockInfo.base !== base || lastKnockInfo.auth !== auth) return;
    const done = lastKnockInfo.done;
    map.set(`${base}/api/info`, { auth, controller: new AbortController(), promise: Promise.resolve(done), done });
  }
  function clearFirstReads() {
    if (firstReads.kind === 'active') {
      for (const controller of firstReads.controllers) controller.abort();
      firstReads = { kind: 'idle' };
    }
    delete window.opencodeStarted;
  }
  function releaseFirstReads() {
    firstReads = { kind: 'idle' };
    lastKnockInfo = null;
  }
  function startFirstReads(targetServer = getServer() ?? params.get('server'), targetPassword = getPassword()) {
    const base = serverKey(targetServer);
    if (!base || isBlockedHttp(base)) return;
    const auth = authOf(targetPassword);
    if (firstReads.kind === 'active' && firstReads.base === base && firstReads.auth === auth && window.opencodeStarted === firstReads.map) {
      stashKnockInfo(firstReads.map, base, auth);
      return;
    }
    clearFirstReads();
    const paths = ['/api/project', '/api/session?parentID=null&archived=false&order=desc&limit=500', '/api/session/active'];
    const rawSid = (params.get('session')?.trim() ?? '').replace(/^@session:/, '');
    const sessionPath = /^ses_[A-Za-z0-9_-]+$/.test(rawSid) ? `/api/session/${encodeURIComponent(rawSid)}/message?limit=12&order=desc` : null;
    if (sessionPath) paths.push(sessionPath);
    const controllers = [];
    const map = new Map();
    stashKnockInfo(map, base, auth);
    for (const path of paths) {
      const url = base + path;
      const headers = auth ? { Authorization: auth } : {};
      if (path === sessionPath) headers['X-OpenCode-Capabilities'] = 'experimental-media-uri';
      const controller = new AbortController();
      controllers.push(controller);
      const entry = { auth, controller, promise: null, done: undefined };
      entry.promise = fetch(url, { headers, credentials: 'omit', cache: 'no-store', redirect: 'manual', signal: controller.signal }).then(async (r) => {
        const isRedirect = r.type === 'opaqueredirect' || (r.status >= 300 && r.status < 400);
        if ((isRedirect || r.status === 401 || r.status === 403) && window.opencodeStarted === map) {
          map.delete(url);
          throw new Error(isRedirect ? `redirected: ${r.status || 302}` : `http status: ${r.status}`);
        }
        entry.done = await readBoundedBody(r, url);
        return entry.done;
      });
      entry.promise.catch(() => { if (window.opencodeStarted === map) map.delete(url); });
      map.set(url, entry);
    }
    firstReads = { kind: 'active', base, auth, controllers, map };
    window.opencodeStarted = map;
  }

  const problem = answer => say({
    unreachable: 'rune.web.connect.unreachable',
    retryable: 'rune.web.connect.unreachable',
    notServer: 'rune.web.connect.notServer',
    insecure: 'rune.web.connect.insecure',
  }[answer] ?? 'rune.web.connect.unreachable');
  const refused = (srv, pw) => say('rune.web.connect.refused', { host: hostOf(srv), count: String([...pw.trim()].length) });
  function pairExpiredMessage() {
    const msg = say('server.connect.link.expired');
    return msg === 'server.connect.link.expired' ? 'This pairing link expired or was already used. Run opencode pair to get a new one.' : msg;
  }
  const pairForbiddenMessage = srv => `Pairing was denied by ${hostOf(srv) || 'the server'} (HTTP 403). Check server access policy or enter the server password.`;

  async function knock(srv, pw, signal = null) {
    const base = serverKey(srv);
    lastKnock = { status: 0, challenge: false, bodyTag: '' };
    lastKnockInfo = null;
    if (isBlockedHttp(base)) return 'insecure';
    if (signal?.aborted) return 'aborted';
    const controller = new AbortController();
    const onAbort = () => controller.abort();
    if (signal) signal.addEventListener('abort', onAbort, { once: true });
    const timer = setTimeout(() => controller.abort(), KNOCK_TIMEOUT_MS);
    try {
      const infoUrl = `${base}/api/info`;
      const auth = authOf(pw);
      const response = await fetch(infoUrl, {
        headers: auth ? { Authorization: auth } : {},
        credentials: 'omit',
        cache: 'no-store',
        redirect: 'manual',
        signal: controller.signal,
      });
      if (signal?.aborted) {
        response.body?.cancel().catch(() => {});
        return 'aborted';
      }
      if (response.type === 'opaqueredirect' || (response.status >= 300 && response.status < 400)) {
        lastKnock = { status: response.status || 302, challenge: false, bodyTag: 'redirect' };
        return 'notServer';
      }
      lastKnock = { status: response.status, challenge: response.headers.has('www-authenticate'), bodyTag: '' };
      if (response.status === 401 || response.status === 403) {
        // The 401/403 status header is authoritative: bound optional diagnostic body parsing and
        // cancel the locked reader (plus fetch controller) on timeout so a stalled error body never
        // hangs or converts a definitive refusal into 'unreachable'.
        clearTimeout(timer);
        let reader = null;
        let diagTimedOut = false;
        const cancelDiag = () => {
          reader?.cancel().catch(() => {});
          controller.abort();
        };
        const diagTimer = setTimeout(() => { diagTimedOut = true; cancelDiag(); }, AUTH_DIAG_TIMEOUT_MS);
        const onSignalAbort = () => cancelDiag();
        if (signal) signal.addEventListener('abort', onSignalAbort, { once: true });
        try {
          if (response.body) {
            reader = response.body.getReader();
            const chunks = [];
            let size = 0;
            while (size < AUTH_DIAG_MAX_BYTES) {
              const { done, value } = await reader.read();
              if (done || diagTimedOut || signal?.aborted) break;
              const n = Math.min(AUTH_DIAG_MAX_BYTES - size, value.length);
              chunks.push(n === value.length ? value : value.slice(0, n));
              size += n;
            }
            if (size >= AUTH_DIAG_MAX_BYTES || diagTimedOut || signal?.aborted) {
              await reader.cancel().catch(() => {});
            }
            if (!diagTimedOut && !signal?.aborted) {
              const buf = new Uint8Array(size);
              let pos = 0;
              for (const chunk of chunks) { buf.set(chunk, pos); pos += chunk.length; }
              const body = JSON.parse(new TextDecoder().decode(buf));
              lastKnock.bodyTag = String(body?._tag ?? '');
            } else {
              lastKnock.bodyTag = signal?.aborted ? 'aborted' : 'timeout';
            }
          } else {
            lastKnock.bodyTag = 'empty';
          }
        } catch {
          lastKnock.bodyTag = signal?.aborted ? 'aborted' : diagTimedOut ? 'timeout' : 'not-json';
        } finally {
          clearTimeout(diagTimer);
          if (signal) signal.removeEventListener('abort', onSignalAbort);
          if (reader) {
            try { reader.releaseLock(); } catch {}
          }
        }
        return signal?.aborted ? 'aborted' : 'password';
      }
      if (isRetryableHttpStatus(response.status)) return 'retryable';
      if (!response.ok) return 'notServer';
      const contentType = response.headers.get('content-type') ?? '';
      if (contentType && !/\bjson\b/i.test(contentType)) return 'notServer';
      const done = await readBoundedBody(response, infoUrl);
      if (done.exceeded) return 'notServer';
      let info = null;
      try { info = JSON.parse(new TextDecoder().decode(done.body)); } catch {}
      if (!(info && typeof info === 'object' && !Array.isArray(info) && typeof info.version === 'string' && info.version.length > 0)) {
        return 'notServer';
      }
      lastKnockInfo = { base, auth, done };
      if (firstReads.kind === 'active' && firstReads.base === base && firstReads.auth === auth && window.opencodeStarted === firstReads.map) {
        stashKnockInfo(firstReads.map, base, auth);
      }
      return 'ok';
    } catch {
      return signal?.aborted ? 'aborted' : 'unreachable';
    } finally {
      clearTimeout(timer);
      if (signal) signal.removeEventListener('abort', onAbort);
    }
  }

  // Never fall back to an unauthenticated probe when an explicit credential was rejected with 401/403.
  async function knockAny(srv, pw, signal = null) {
    const first = await knock(srv, pw, signal);
    if (first !== 'password' || !pw || signal?.aborted) return { answer: first, pw };
    const cleaned = tidy(pw);
    if (cleaned && cleaned !== pw.trim()) {
      const seen = lastKnock;
      const retry = await knock(srv, cleaned, signal);
      if (retry === 'aborted') return { answer: 'aborted', pw };
      if (retry === 'ok') return { answer: 'ok', pw: cleaned };
      lastKnock = seen;
    }
    return { answer: first, pw };
  }

  // Reads ONLY verified stored credentials (sessionStorage, localStorage, or silent PasswordCredential).
  // Unverified pairing and explicit URL candidates are handled exclusively through `stepConnect`.
  async function knockWithStoredAuth(at, { recoverOnUnreachable = false, signal = null } = {}) {
    const triedSilent = credentials && authHinted(at);
    const stored = await keptPassword(at);
    let kept = stored.pw;
    let fromSilent = stored.fromSilent;
    let given = kept;
    const knockPromise = knockAny(at, given, signal);
    try { startFirstReads(at, given); } catch {}
    let result = await knockPromise;
    if (signal?.aborted || result.answer === 'aborted') {
      clearFirstReads();
      return { result: { answer: 'aborted', pw: given }, given, kept, fromSilent, nextPassword: given?.trim() || null };
    }
    if (result.answer === 'password' && !given) {
      setAuthHint(at, true);
      if (credentials && !triedSilent) {
        clearFirstReads();
        const silent = await keptPassword(at, { allowSilent: true });
        if (signal?.aborted) {
          clearFirstReads();
          return { result: { answer: 'aborted', pw: given }, given, kept, fromSilent, nextPassword: given?.trim() || null };
        }
        if (silent.pw) {
          kept = silent.pw;
          fromSilent = silent.fromSilent;
          given = silent.pw;
          const retryKnock = knockAny(at, given, signal);
          try { startFirstReads(at, given); } catch {}
          result = await retryKnock;
        }
      }
    } else if (result.answer === 'password') {
      setAuthHint(at, true);
    } else if (result.answer === 'ok' && !result.pw?.trim()) {
      setAuthHint(at, false);
    } else if (recoverOnUnreachable && isRetryableReason(result.answer) && !given && credentials && !triedSilent) {
      const silent = await keptPassword(at, { allowSilent: true });
      if (silent.pw) { kept = silent.pw; fromSilent = silent.fromSilent; result = { answer: result.answer, pw: silent.pw }; }
    }
    const nextPassword = result.pw?.trim() || null;
    if (result.answer !== 'ok' || authOf(nextPassword) !== authOf(given)) clearFirstReads();
    return { result, given, kept, fromSilent, nextPassword };
  }

  async function report(stageName, srv, pw, source) {
    if (isHostedByServer()) return;
    const seen = lastKnock ?? {};
    postDiag({ stage: stageName, source, host: hostOf(srv), status: seen.status ?? 0, bodyTag: seen.bodyTag ?? '', challenge: !!seen.challenge, length: [...(pw ?? '').trim()].length, tidied: !!pw && tidy(pw) !== pw.trim(), bare: '', ua: navigator.userAgent, standalone: matchMedia('(display-mode: standalone)').matches || navigator.standalone === true });
  }

  const pairState = { mode: 'desktop', method: 'link', connecting: false, stream: null, scanTimer: 0, pendingServer: null, pendingHeaders: null };
  const pairEl = id => document.querySelector(id);
  const pairError = text => { const el = pairEl('#manual-error'); el.textContent = text || ''; };
  const homeError = text => { const el = pairEl('#connect-error'); el.textContent = text || ''; };
  const scanError = text => { const el = pairEl('#scan-error'); el.textContent = text || ''; };
  const HEADERS_KEY = 'opencode-rune.headers';
  const HEADER_NAME = /^[!#$%&'*+\-.^_`|~0-9A-Za-z]+$/;
  const HEADER_NEWLINES = /[\n\r\u000b\f\u0085\u2028\u2029]/;
  const HEADER_PROTECTED = /^(authorization|proxy-authorization|cookie|host|content-length|transfer-encoding|connection|proxy-connection|x-opencode-)/i;
  function validHeader({ name, value }) { return HEADER_NAME.test(name) && !HEADER_NEWLINES.test(value); }
  function usableHeaders(rows) {
    return rows.filter(row => row.name.trim()).map(row => ({ name: row.name.trim(), value: row.value.trim() }))
      .filter(row => validHeader(row) && !HEADER_PROTECTED.test(row.name));
  }
  function collectHeaders() {
    const rows = [...document.querySelectorAll('.header-row')].map(row => ({ name: row.querySelector('.header-name').value, value: row.querySelector('.header-value').value }));
    const named = rows.filter(row => row.name.trim());
    if (named.some(row => !validHeader({ name: row.name.trim(), value: row.value }))) throw new Error('invalidHeader');
    return usableHeaders(rows);
  }
  function storedHeadersFor(base) {
    const rows = readJson(HEADERS_KEY, {})[base];
    return Array.isArray(rows) ? rows.filter(row => row && typeof row.name === 'string' && typeof row.value === 'string') : [];
  }
  function storeHeadersFor(base, rows) {
    const map = readJson(HEADERS_KEY, {});
    if (rows.length) map[base] = rows; else delete map[base];
    writeJson(HEADERS_KEY, map);
  }
  function registerServer(base, name) {
    const key = 'opencode.global.dat:server';
    const doc = readJson(key, {});
    const list = Array.isArray(doc.list) ? doc.list.filter(entry => entry?.http?.url !== base) : [];
    const http = { url: base };
    // Authentication stays in the upstream credential store.
    const entry = { type: 'http', http };
    if (name) entry.displayName = name;
    list.push(entry);
    writeJson(key, { ...doc, list });
  }
  function addHeaderRow(name = '', value = '') {
    const row = document.createElement('div');
    row.className = 'header-row';
    const nameInput = document.createElement('input');
    nameInput.className = 'header-name';
    nameInput.autocomplete = 'off';
    nameInput.placeholder = say('rune.web.pair.headerName');
    nameInput.value = name;
    const valueInput = document.createElement('input');
    valueInput.className = 'header-value';
    valueInput.autocomplete = 'off';
    valueInput.placeholder = say('rune.web.pair.headerValue');
    valueInput.value = value;
    const remove = document.createElement('button');
    remove.type = 'button';
    remove.className = 'header-remove';
    remove.textContent = '⊖';
    remove.setAttribute('aria-label', say('rune.web.pair.removeHeader'));
    remove.onclick = () => {
      row.remove();
      if (!pairEl('#header-rows').children.length) pairEl('#headers-group').classList.remove('has-rows');
    };
    const divider = document.createElement('div');
    divider.className = 'header-divider';
    row.append(nameInput, divider, valueInput, remove);
    pairEl('#header-rows').append(row);
    pairEl('#headers-group').classList.add('has-rows');
    return row;
  }
  function replaceHeaderRows(rows) {
    pairEl('#header-rows').textContent = '';
    pairEl('#headers-group').classList.toggle('has-rows', rows.length > 0);
    for (const row of rows) addHeaderRow(row.name, row.value);
  }
  function headersForTarget(target) {
    const base = pairState.pendingServer ?? getServer();
    if (!base) return [];
    try {
      const serverUrl = new URL(base);
      const targetUrl = new URL(target, location.href);
      if (serverUrl.origin !== targetUrl.origin) return [];
      const basePath = serverUrl.pathname.replace(/\/+$/, '');
      if (basePath && targetUrl.pathname !== basePath && !targetUrl.pathname.startsWith(`${basePath}/`)) return [];
      const rows = pairState.pendingHeaders ?? storedHeadersFor(base);
      return usableHeaders(rows);
    } catch { return []; }
  }
  const USERS_KEY = 'opencode-rune.users';
  function storedUserFor(base) { return readJson(USERS_KEY, {})[base] || 'opencode'; }
  function storeUserFor(base, user) {
    const map = readJson(USERS_KEY, {});
    if (user && user !== 'opencode') map[base] = user; else delete map[base];
    writeJson(USERS_KEY, map);
  }
  const nativeFetch = window.fetch.bind(window);
  window.fetch = (input, init) => {
    const target = input instanceof Request ? input.url : String(input);
    const rows = headersForTarget(target);
    const base = pairState.pendingServer ?? getServer();
    const user = pairState.pendingServer ? pairState.user : storedUserFor(base);
    const scoped = base && (target === base || target.startsWith(base + '/'));
    if (!rows.length && !(scoped && user && user !== 'opencode')) return nativeFetch(input, init);
    const headers = new Headers(init?.headers ?? (input instanceof Request ? input.headers : undefined));
    const auth = headers.get('Authorization');
    if (scoped && user && user !== 'opencode' && auth?.startsWith('Basic ')) {
      const raw = atob(auth.slice(6));
      if (raw.startsWith('opencode:')) headers.set('Authorization', 'Basic ' + btoa(String.fromCharCode(...new TextEncoder().encode(user)) + raw.slice(8)));
    }
    for (const row of rows) if (!headers.has(row.name)) headers.set(row.name, row.value);
    if (input instanceof Request) return nativeFetch(new Request(input, { ...init, redirect: "error", headers }));
    return nativeFetch(input, { ...init, redirect: "error", headers });
  };
  function normalizeServerAddress(raw) {
    const text = (raw ?? '').trim();
    if (!text || /[\s"'<>]/.test(text)) throw new Error('invalid');
    const withScheme = /^https?:\/\//i.test(text) ? text : `http://${text}`;
    let url;
    try { url = new URL(withScheme); } catch { throw new Error('invalid'); }
    if (!/^https?:$/.test(url.protocol) || !url.hostname || url.username || url.password || url.search || url.hash) throw new Error('invalid');
    return url.href.replace(/\/+$/, '');
  }
  function showHome() {
    stopScanner();
    pairEl('#scan-view').hidden = true;
    pairEl('#manual-view').hidden = true;
    pairEl('#pair-home').hidden = false;
    stage('pairing.presented');
  }
  function setPairMode(mode) {
    pairState.mode = mode;
    pairEl('#mode-desktop').setAttribute('aria-pressed', String(mode === 'desktop'));
    pairEl('#mode-cli').setAttribute('aria-pressed', String(mode === 'cli'));
    pairEl('#desktop-steps').hidden = mode !== 'desktop';
    pairEl('#cli-steps').hidden = mode !== 'cli';
  }
  function setPairMethod(method) {
    pairState.method = method;
    pairEl('#link-group').hidden = method !== 'link';
    pairEl('#address-group').hidden = method !== 'address';
    pairEl('#username-group').hidden = method !== 'address';
    pairEl('#password-group').hidden = method !== 'address';
    pairEl('#headers-group').hidden = method !== 'address';
    pairEl('#method-hint').textContent = say(method === 'link' ? 'rune.web.pair.noPairingLink' : 'rune.web.pair.havePairingLink');
    pairEl('#method-switch').textContent = say(method === 'link' ? 'rune.web.pair.useAddress' : 'rune.web.pair.useLink');
    pairEl('#manual-connect').textContent = say('common.connect');
  }
  function showManual(method = pairState.method) {
    stopScanner();
    homeError('');
    pairError('');
    pairEl('#scan-view').hidden = true;
    pairEl('#pair-home').hidden = false;
    pairEl('#manual-view').hidden = false;
    setPairMethod(method);
    (method === 'link' ? pairEl('#pair-link') : pairEl('#server')).focus();
  }
  function stopScanner() {
    if (pairState.scanTimer) cancelAnimationFrame(pairState.scanTimer);
    pairState.scanTimer = 0;
    if (pairState.stream) for (const track of pairState.stream.getTracks()) track.stop();
    pairState.stream = null;
    const video = pairEl('#scan-video');
    if (video) video.srcObject = null;
  }
  async function completeScannedText(text) {
    const link = parsePairingInput(text);
    showManual('link');
    if (!link) {
      pairError(say('rune.web.pair.invalidQr'));
      return;
    }
    pairEl('#pair-link').value = text.trim();
    pairEl('#connect').requestSubmit();
  }
  async function scanLoop(video, detector) {
    if (!pairState.stream) return;
    try {
      const codes = await detector.detect(video);
      const value = codes.find(code => validPairCandidate(code.rawValue))?.rawValue ?? codes[0]?.rawValue;
      if (value) { stopScanner(); await completeScannedText(value); return; }
    } catch {}
    pairState.scanTimer = requestAnimationFrame(() => scanLoop(video, detector));
  }
  function validPairCandidate(value) { return !!parsePairingInput(value ?? ''); }
  async function startScanner() {
    homeError(''); scanError('');
    pairEl('#pair-home').hidden = true;
    pairEl('#manual-view').hidden = true;
    pairEl('#scan-view').hidden = false;
    if (!navigator.mediaDevices?.getUserMedia || typeof BarcodeDetector !== 'function') {
      scanError(say(typeof BarcodeDetector === 'function' ? 'rune.web.pair.cameraUnavailable' : 'rune.web.pair.unsupportedScanner'));
      return;
    }
    try {
      const formats = typeof BarcodeDetector.getSupportedFormats === 'function' ? await BarcodeDetector.getSupportedFormats().catch(() => ['qr_code']) : ['qr_code'];
      if (formats && !formats.includes('qr_code')) { scanError(say('rune.web.pair.unsupportedScanner')); return; }
      const detector = new BarcodeDetector({ formats: ['qr_code'] });
      pairState.stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false });
      const video = pairEl('#scan-video');
      video.srcObject = pairState.stream;
      await video.play();
      scanLoop(video, detector);
    } catch (error) {
      scanError(say(error?.name === 'NotAllowedError' || error?.name === 'SecurityError' ? 'rune.web.pair.cameraDenied' : 'rune.web.pair.cameraUnavailable'));
    }
  }
  function wirePairing(form) {
    if (form.dataset.wired) return;
    form.dataset.wired = '1';
    pairEl('#mode-desktop').onclick = () => setPairMode('desktop');
    pairEl('#mode-cli').onclick = () => setPairMode('cli');
    pairEl('#copy-command').onclick = () => navigator.clipboard?.writeText('opencode pair --remote').catch(() => {});
    pairEl('#scan-code').onclick = () => startScanner();
    pairEl('#scan-cancel').onclick = () => showHome();
    pairEl('#add-manually').onclick = () => showManual('link');
    pairEl('#manual-cancel').onclick = () => showHome();
    pairEl('#method-switch').onclick = () => setPairMethod(pairState.method === 'link' ? 'address' : 'link');
    pairEl('#scan-paste').onclick = async () => {
      try { await completeScannedText(await navigator.clipboard.readText()); }
      catch { scanError(say('rune.web.pair.noClipboard')); }
    };
    pairEl('#paste-link').onclick = async () => {
      try {
        const text = await navigator.clipboard.readText();
        if (text) {
          pairEl('#pair-link').value = text.trim();
          const button = pairEl('#paste-link');
          button.textContent = say('rune.web.pair.pasted');
          setTimeout(() => { if (document.querySelector('#paste-link')) button.textContent = say('rune.web.pair.paste'); }, 1400);
        }
      } catch { pairError(say('rune.web.pair.noClipboard')); }
    };
    pairEl('#toggle-password').onclick = () => {
      const input = pairEl('#password');
      input.type = input.type === 'password' ? 'text' : 'password';
    };
    pairEl('#add-header').onclick = () => addHeaderRow().querySelector('.header-name').focus();
    pairEl('#server').addEventListener('change', () => {
      try { replaceHeaderRows(storedHeadersFor(normalizeServerAddress(pairEl('#server').value))); } catch {}
    });
    form.addEventListener('click', event => {
      if (pairEl('#manual-view').hidden || event.target.closest('#manual-view') || event.target.closest('#add-manually')) return;
      showHome();
    });
  }
  function syncFormBusy() {
    if (!activeForm?.submitBtn) return;
    pairEl('#manual-cancel').disabled = pairEl('#method-switch').disabled = activeForm.submitBtn.disabled = connectState.kind === 'redeeming'
      || connectState.kind === 'verifyingCandidate'
      || connectState.kind === 'verifyingPassword'
      || connectState.kind === 'signedOut';
  }

  function formatConnectError(effect) {
    if (effect.reason === 'expired') return () => pairExpiredMessage();
    if (effect.reason === 'forbidden') return () => pairForbiddenMessage(effect.server);
    if (effect.reason === 'password') {
      return effect.token ? () => refused(effect.server, effect.token) : () => say('rune.web.connect.needsPassword');
    }
    return () => problem(effect.reason);
  }

  function showConnectError(effect) {
    const errorFn = formatConnectError(effect);
    const why = effect.isPairing
      ? (effect.reason === 'expired' ? 'pairing link expired' : `pairing ${effect.reason}`)
      : `refused: ${effect.reason}${effect.token ? `, ${effect.token.length} characters` : ''}`;
    if (activeForm) {
      if (effect.keepToken && effect.server) {
        activeForm.url.value = effect.server;
        activeForm.field.value = '';
      }
      stage('form', effect.isPairing ? `pairing refused: ${effect.reason}` : why);
      activeForm.message.textContent = errorFn();
      pairState.pendingServer = pairState.pendingHeaders = null;
      activeForm.offerOrigin(effect.server);
      (pairState.method === 'link' ? pairEl('#pair-link') : effect.reason === 'password' ? activeForm.field : activeForm.url).focus();
    } else {
      ask(effect.server || null, errorFn, why);
    }
  }

  function abortConnectProbe() {
    if (connectAbort) {
      connectAbort.abort();
      connectAbort = null;
    }
  }

  function syncServerTarget(target) {
    const canonical = serverKey(target);
    if (!canonical) return;
    setServer?.(canonical);
    if (params && typeof params.set === 'function') params.set('server', canonical);
    if (typeof location === 'undefined' || typeof history === 'undefined' || typeof history.replaceState !== 'function') return;
    const nextParams = params && typeof params.set === 'function' ? params : new URLSearchParams(location.search);
    if (nextParams !== params) nextParams.set('server', canonical);
    const query = nextParams.toString();
    const nextUrl = `${location.pathname}${query ? `?${query}` : ''}${location.hash}`;
    if (`${location.pathname}${location.search}${location.hash}` !== nextUrl) {
      try { history.replaceState(null, '', nextUrl); } catch {}
    }
  }

  function resolveSignOutTarget() {
    const inFlightConnect = connectState.kind === 'verifyingCandidate'
      || connectState.kind === 'retryableCandidate'
      || connectState.kind === 'verifyingPassword'
      || connectState.kind === 'connected'
      ? connectState.server
      : connectState.kind === 'redeeming'
        ? connectState.targetBase
        : null;
    const inFlightBoot = getBootTarget?.() ?? null;
    return serverKey(inFlightConnect ?? inFlightBoot ?? activeSession?.server ?? getServer() ?? params.get('server')) || null;
  }

  function dispatchConnect(event) {
    const { state, effects } = stepConnect(connectState, event);
    connectState = state;
    syncFormBusy();
    for (const effect of effects) {
      if (effect.type === 'abortConnect') {
        abortConnectProbe();
      } else if (effect.type === 'storeCandidate') {
        storePendingCandidate(effect.server, effect.token, effect.code, effect.candidateKind);
        syncServerTarget(effect.server);
      } else if (effect.type === 'promoteToken') {
        promoteVerifiedToken(effect.server, effect.token);
      } else if (effect.type === 'retireCandidate') {
        clearPendingCandidate(effect.server);
      } else if (effect.type === 'setAuthHint') {
        setAuthHint(effect.server, effect.required);
      } else if (effect.type === 'clearFirstReads') {
        clearFirstReads();
      } else if (effect.type === 'revokeCandidate') {
        revokePendingCandidate(effect.server, effect.rejectedAuth);
      } else if (effect.type === 'revokeRejectedToken') {
        revokeRejectedCredential(effect.server, effect.rejectedAuth);
      } else if (effect.type === 'reportRefused') {
        report(effect.stageName ?? 'form', effect.server, effect.typed, effect.diagSource ?? 'form');
      } else if (effect.type === 'showError') {
        if (isSameOrigin(effect.server) && (effect.reason === 'expired' || effect.reason === 'forbidden' || effect.reason === 'password')) {
          setHostedByServer(true);
        }
        showConnectError(effect);
      } else if (effect.type === 'redeemAttempt') {
        abortConnectProbe();
        const controller = new AbortController();
        connectAbort = controller;
        redeemPairingCode(effect.base, effect.code, controller.signal).then(res => {
          if (connectAbort === controller) connectAbort = null;
          if (res.kind === 'ok') {
            dispatchConnect({ type: 'redeemSucceeded', reqId: effect.reqId, urlIndex: effect.urlIndex, server: res.server, token: res.token });
          } else {
            dispatchConnect({ type: 'redeemFailed', reqId: effect.reqId, urlIndex: effect.urlIndex, reason: res.kind });
          }
        });
      } else if (effect.type === 'verifyCandidate') {
        syncServerTarget(effect.server);
        abortConnectProbe();
        const controller = new AbortController();
        connectAbort = controller;
        const knockPromise = effect.candidateKind === 'url'
          ? knockAny(effect.server, effect.token, controller.signal)
          : knock(effect.server, effect.token, controller.signal).then(answer => ({ answer, pw: effect.token }));
        try { startFirstReads(effect.server, effect.token); } catch {}
        knockPromise.then(result => {
          if (connectAbort === controller) connectAbort = null;
          if (isSameOrigin(effect.server) && (result.answer === 'ok' || result.answer === 'password')) setHostedByServer(true);
          if (result.answer === 'ok') {
            dispatchConnect({ type: 'candidateVerifySucceeded', reqId: effect.reqId, token: result.pw?.trim() || effect.token });
          } else {
            dispatchConnect({ type: 'candidateVerifyFailed', reqId: effect.reqId, reason: result.answer });
          }
        });
      } else if (effect.type === 'verifyPassword') {
        abortConnectProbe();
        const controller = new AbortController();
        connectAbort = controller;
        const knockPromise = knockAny(effect.server, effect.typed, controller.signal);
        try { startFirstReads(effect.server, effect.typed); } catch {}
        knockPromise.then(result => {
          if (connectAbort === controller) connectAbort = null;
          if (isSameOrigin(effect.server) && (result.answer === 'ok' || result.answer === 'password')) setHostedByServer(true);
          if (result.answer === 'ok') {
            dispatchConnect({ type: 'passwordVerifySucceeded', reqId: effect.reqId, token: result.pw?.trim() || null });
          } else {
            dispatchConnect({ type: 'passwordVerifyFailed', reqId: effect.reqId, reason: result.answer });
          }
        });
      } else if (effect.type === 'connect') {
        if (activeForm) {
          if (pairState.pendingServer === effect.server) storeHeadersFor(effect.server, pairState.pendingHeaders);
          storeUserFor(effect.server, pairState.pendingServer === effect.server ? pairState.user : 'opencode');
          registerServer(effect.server, pairEl('#server-name').value.trim());
          pairState.pendingServer = pairState.pendingHeaders = null;
          stopScanner();
          activeForm.form.remove();
          activeForm = null;
          delete document.documentElement.dataset.connect;
          window.scrollTo(0, 0);
        }
        onConnect(effect.server, effect.token, signInKind(effect.server, effect.token), true);
      }
    }
  }

  function redeemHashPair(targetBase, code) {
    if (!targetBase) {
      ask(null, params.get('server') ? () => problem('notServer') : null, 'pairing link missing server');
      return;
    }
    const link = { urls: [targetBase], code };
    const cachedCandidate = findPendingCandidateByCode(link.urls, link.code);
    dispatchConnect({ type: 'submitLink', source: 'hash', link, cachedCandidate, reqId: ++connectSeq });
  }

  function verifyUrlCandidate(targetBase, token) {
    const key = serverKey(targetBase);
    if (!key) {
      ask(null, params.get('server') ? () => problem('notServer') : null, 'credential link missing server');
      return;
    }
    dispatchConnect({ type: 'submitUrlCandidate', server: key, token, reqId: ++connectSeq });
  }

  function resumePendingCandidate(preferredServer = null) {
    const candidate = readActivePendingCandidate(preferredServer);
    if (!candidate) return false;
    dispatchConnect({
      type: 'resumeCandidate',
      server: candidate.server,
      token: candidate.token,
      code: candidate.code,
      candidateKind: candidate.candidateKind,
      reqId: ++connectSeq,
    });
    return true;
  }

  async function ask(at, error, why) {
    await messagesReady;
    setStatus({ kind: 'idle' });
    document.documentElement.dataset.connect = '1';
    const form = document.querySelector('#connect');
    const url = document.querySelector('#server');
    const field = document.querySelector('#password');
    wirePairing(form);
    setPairMode('desktop');
    showHome();
    if (at) showManual('address');
    const message = document.querySelector('#manual-error');
    const submitBtn = form.querySelector('button[type="submit"]');
    const local = ['localhost', '127.0.0.1', '[::1]'].includes(location.hostname);
    url.value = at ?? (local ? '' : location.origin);
    const useOrigin = document.querySelector('#use-origin');
    useOrigin.onclick = () => {
      url.value = location.origin;
      useOrigin.hidden = true;
      form.requestSubmit();
    };
    const offerOrigin = address => {
      const same = location.protocol === 'https:' && /^http:\/\//i.test(address ?? '') && parseUrl(address)?.hostname === location.hostname;
      useOrigin.hidden = !same;
      if (same) useOrigin.textContent = say('rune.web.connect.useOrigin', { origin: location.origin });
    };
    offerOrigin(at);
    if (at) {
      pairEl('#username').value = storedUserFor(at);
      replaceHeaderRows(storedHeadersFor(at));
      pairError(error ? error() : '');
    } else homeError(error ? error() : '');
    form.style.display = 'block';
    activeForm = { form, url, field, message, submitBtn, offerOrigin };
    syncFormBusy();
    stage('form', why);
    if (at) field.focus();
    form.onsubmit = event => {
      event.preventDefault();
      if (connectState.kind === 'redeeming' || connectState.kind === 'verifyingCandidate' || connectState.kind === 'verifyingPassword' || connectState.kind === 'connected' || connectState.kind === 'signedOut') {
        return;
      }
      pairError('');
      let rawUrl = url.value.trim();
      pairState.pendingServer = pairState.pendingHeaders = null;
      if (pairState.method === 'link') {
        rawUrl = pairEl('#pair-link').value.trim();
        if (!parsePairingInput(rawUrl)) return pairError(say('rune.web.pair.invalidLink'));
      } else {
        try { rawUrl = normalizeServerAddress(rawUrl); }
        catch { return pairError(say('rune.web.pair.invalidAddress')); }
        pairState.pendingServer = rawUrl;
        pairState.user = pairEl('#username').value.trim() || 'opencode';
        try { pairState.pendingHeaders = collectHeaders(); }
        catch { return pairError(say('rune.web.pair.invalidHeader')); }
      }
      const rawField = field.value.trim();
      const pairLink = parsePairingInput(rawUrl);
      if (pairLink) {
        const cachedCandidate = findPendingCandidateByCode(pairLink.urls, pairLink.code);
        dispatchConnect({ type: 'submitLink', source: 'form', link: pairLink, cachedCandidate, reqId: ++connectSeq });
        return;
      }
      const next = serverKey(rawUrl);
      if (connectState.kind === 'retryableCandidate' && next === connectState.server && !rawField) {
        dispatchConnect({ type: 'retryVerify', source: 'form', reqId: ++connectSeq });
        return;
      }
      const parsedNext = parseUrl(next);
      if (!next || !parsedNext || (parsedNext.protocol !== 'http:' && parsedNext.protocol !== 'https:') || parsedNext.username || parsedNext.password) {
        message.textContent = problem('notServer');
        message.style.display = 'block';
        url.focus();
        return;
      }
      if (connectState.kind === 'idle' && !rawField) {
        const pending = readPendingCandidate(next);
        if (pending) {
          dispatchConnect({ type: 'retryVerify', source: 'form', server: pending.server, token: pending.token, code: pending.code, candidateKind: pending.candidateKind, reqId: ++connectSeq });
          return;
        }
      }
      dispatchConnect({ type: 'submitPassword', server: next, typed: rawField || null, reqId: ++connectSeq });
    };
  }

  function setActiveSession(srv, tok) {
    activeSession = srv ? { server: serverKey(srv), authHeader: authOf(tok) } : null;
  }

  // Runtime auth refusal hook invoked by `opencode-kit` on confirmed 401 (or /api/info-confirmed
  // 403) refusals after `app.start()`. Uses compare-before-delete for the active page server only
  // and notifies the boot state machine so any outstanding verification probe is invalidated.
  window.opencodeAuthRejected = (rejectedBase, rejectedAuth) => {
    if (!activeSession) return;
    const target = serverKey(rejectedBase);
    if (!target || target !== activeSession.server) return;
    const expectedAuth = typeof rejectedAuth === 'string' ? rejectedAuth : '';
    if (expectedAuth !== activeSession.authHeader) return;
    activeSession = null;
    clearFirstReads();
    revokeRejectedCredential(target, expectedAuth);
    setAuthHint(target, true);
    document.querySelector('#stay')?.remove();
    onAuthRejected?.(target, expectedAuth);
  };

  window.opencodeSignOut = async () => {
    const srv = resolveSignOutTarget();
    // Synchronously transition connect + boot state machines to signedOut and abort any active
    // verification BEFORE awaiting storage/credential cleanup so a late /api/info completion can
    // never re-write a signed-out token or restart boot.
    activeSession = null;
    dispatchConnect({ type: 'signOut' });
    clearFirstReads();
    onSignOut?.();
    if (srv) await forget(srv);
    else clearLegacyCookies();
    const target = new URL(folder, window.location.origin);
    const next = new URLSearchParams(window.location.search);
    next.delete('password');
    next.delete('auth_token');
    next.delete('settings');
    if (srv) next.set('server', srv);
    else next.delete('server');
    target.search = next.toString();
    window.location.replace(target.href);
  };

  return {
    startFirstReads,
    clearFirstReads,
    releaseFirstReads,
    knock,
    knockAny,
    knockWithStoredAuth,
    report,
    problem,
    refused,
    ask,
    redeemHashPair,
    verifyUrlCandidate,
    resumePendingCandidate,
    setActiveSession,
  };
}