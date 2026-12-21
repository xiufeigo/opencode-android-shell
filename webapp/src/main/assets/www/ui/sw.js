// The page's own files, kept on the device: a second open takes the shell and the module from
// here instead of the network, and an open with no network still starts the app, which then says
// it can't reach the server. Only this build's files under the page's folder are answered; the
// server's API (on the same origin when the page is mounted beside it) always goes to the network.
// `scripts/web-page.mjs` writes the build's id, shell list, and SHA-256 digests below.
const BUILD = "383c37a1345d";
// Fetched when the worker installs: what the first frame needs.
const SHELL = ["","boot.js","boot-ui.js","boot-sw.js","boot-pairing.js","boot-auth.js","warm.js","app.js","manifest.webmanifest","chunk-loader.js","split-manifest.json","snippets/opencode-desktop-ad7dd083478b0aa3/inline0.js","snippets/opencode-desktop-ad7dd083478b0aa3/inline1.js","snippets/opencode-i18n-7af88877ef4885d3/inline0.js","snippets/opencode-kit-1381225e0224fb36/inline0.js","snippets/opencode-storage-379e7731394b2659/inline0.js","snippets/opencode-web-394183289b1a235e/inline0.js","snippets/opencode-web-394183289b1a235e/inline1.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/bridge.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/cpu_canvas.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/cpu_canvas_gl.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/health.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/islands/js_bridge.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/native_surfaces.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/pipelines.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/platform.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/service_worker.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/wasm_worker.js","snippets/rune-gpu-4303e599f0048915/src/webgpu/hot.js","snippets/rune-highlights-131a16d28ed8fb0b/src/web.js","snippets/rune-i18n-4faa529be8ef1b2e/inline0.js","snippets/rune-image-290a1f3643548f35/src/from_url.js","snippets/rune-image-290a1f3643548f35/src/persistent/idb.js","snippets/rune-image-290a1f3643548f35/src/transform/web.js","snippets/rune-mermaid-7c17b9aac6b8729d/src/web.js","snippets/rune-spell-b55301a9d71ab36f/src/web.js","snippets/rune-text-3b942e9dab7e9790/src/segmenter/web.js","snippets/rune-text-fonts-c55f22749241df22/src/fonts/collate/web.js","snippets/rune-text-fonts-c55f22749241df22/src/fonts/platform_text.js","snippets/rune-text-raster-d0ea3afe13fe1fbc/src/raster/browser_platform.js","snippets/rune-window-24441365a5c360a3/inline0.js","snippets/session-view-73efff891aeb808e/inline0.js","snippets/ureq-web-698f7f84f95eb6d9/src/body.js"];
// Exact SHA-256 hex digests for every build-coupled JS and Wasm file (`boot.js`, `warm.js`,
// `app.js`, `snippets/*.js`, and `app_bg.wasm`). `index.html` is verified via its embedded
// `"build":"<BUILD>"` marker and `?v=<BUILD>` shell references so reverse proxies/CDNs that
// inject beacons or minify HTML never break SW install.
const DIGESTS = {"boot.js":"96a401e78013fd1f53dc1576d43d1a60105e6b6f33b127b96aa11ecd3f85a39e","boot-ui.js":"869094599816a87e3023930bce0dd3407bd22ef8edb0782f1009718deb14d2ba","boot-sw.js":"38a23982ec49a66ea1f4b9376f17bbecd261c3ed7cfefae1337a140e756456e7","boot-pairing.js":"8d56a20275802ed9760994401148bedc00522191b51aa2263bf7f1af61b35124","boot-auth.js":"6e6639ab6427c45ccec416ae513a48d9ec0c9acafc2e66b8348f2be8123c07ec","warm.js":"05bc74dd9d6f010b823045ca5220b25b69c28b5a7b82185cf87aef4d8cc985f3","app.js":"3fefa34080a5579382500a0734bc2259ab261206e1ac40201f3e1d10a924f76b","app_bg.wasm":"2dfff54ca2aeea2a77f7554897bbbdee04c08ad7034b54c5d630eaed7e794ac1","terminal.wasm":"cdd2dba269a7d4f63e66207b99fa3d36ce1f64b491c897e9f5461b78e4ca7ece","snippets/opencode-desktop-ad7dd083478b0aa3/inline0.js":"f8af5831fce297f4eb7a8d518e0a8d000c3f0dfae193993a11b6e1d08491ab7b","snippets/opencode-desktop-ad7dd083478b0aa3/inline1.js":"9e1a69218b183c63a63f58ab906b8b31d7951eb18970756e93f8c33010857674","snippets/opencode-i18n-7af88877ef4885d3/inline0.js":"b97f8ae82903dec62335a806d154debae1dd0b209e40be110f4ddd667880b94c","snippets/opencode-kit-1381225e0224fb36/inline0.js":"a89d8183bb26aa0450e2a5a8492115804b6c82ed4a46c37c1139159df9e7adfa","snippets/opencode-storage-379e7731394b2659/inline0.js":"94d0f4e8e78dc1e927ccc84e76bb6d532bec5fba2ab175dce004a6775cbd4d2a","snippets/opencode-web-394183289b1a235e/inline0.js":"12bea513266b9a6e71549f642455c8e56e2a2f2d08171b028c829604c0c97c9b","snippets/opencode-web-394183289b1a235e/inline1.js":"82457af18dc27aec6827ded254c177852d05092c71f335bf6f109a718ccdc1fc","snippets/rune-bcdf3621eaa7cec8/src/platform/web/bridge.js":"80d2cfde1703143a06abfde2c766dcf37baf9997e2792ee8c4adeffb8230eb95","snippets/rune-bcdf3621eaa7cec8/src/platform/web/cpu_canvas.js":"c10391b933d8edf4530d032f1396087ec720658d849dc7b35dcb4606fa0f3ec3","snippets/rune-bcdf3621eaa7cec8/src/platform/web/cpu_canvas_gl.js":"703771062bae43de01928df0dab83a10c8e41ff062e9bfcfb36d3be3c0d4e738","snippets/rune-bcdf3621eaa7cec8/src/platform/web/health.js":"dd30341f2c3e253b0c33a09076ea38d8f4f30d391f63bd0715b65a0783cca5e1","snippets/rune-bcdf3621eaa7cec8/src/platform/web/islands/js_bridge.js":"556c9bbe06a76e70ea0051cf981574b7f3a4b41276a6fc1e59b086c3a1f99341","snippets/rune-bcdf3621eaa7cec8/src/platform/web/native_surfaces.js":"11083556a6d82fb1a2b64168dfdfed7f35b4657b3f954eea0e58bf3a454d505a","snippets/rune-bcdf3621eaa7cec8/src/platform/web/pipelines.js":"e6b6d1e95a21e518702c55f4032074dbfed5261dbb630f0531e3213b3d3aa5db","snippets/rune-bcdf3621eaa7cec8/src/platform/web/platform.js":"53acf113436cd265c1bdd7a9fbd7fbb805117323d1c24666eea6b6ffbf0c37eb","snippets/rune-bcdf3621eaa7cec8/src/platform/web/service_worker.js":"cc996eb5f3fd4f7bc5d99c868745e60452e6098a8b86758c0393c1e00258f53f","snippets/rune-bcdf3621eaa7cec8/src/platform/web/wasm_worker.js":"e90de530d1ee8902ffb21e111e738656a34393132facf12050989f815f653634","snippets/rune-gpu-4303e599f0048915/src/webgpu/hot.js":"8fe393b5ac46635d8f80b0d4cbbd139264a2bf47cbb00c83a6446d2d9c260dd9","snippets/rune-highlights-131a16d28ed8fb0b/src/web.js":"565c68dcbf0d25251e59a7dcccad540ec0a1afa85bb6336a769e5e494d5b5fa0","snippets/rune-i18n-4faa529be8ef1b2e/inline0.js":"2152d4de66793f9d55bfbadfbe0aa738491a4a66ee153d3f96c3f684cef9849e","snippets/rune-image-290a1f3643548f35/src/from_url.js":"7f764d4c10c3fa0e6e3eda7c4768228c6f0e891f66bb28f011043cb3d0ef93da","snippets/rune-image-290a1f3643548f35/src/persistent/idb.js":"247d06a676fda685d91497131f9c47d614cd2dbaf8164fbed0c549d6f0bd4bda","snippets/rune-image-290a1f3643548f35/src/transform/web.js":"8503a67d3e94f88127bedb59fcc72d0d4a34a1653ef01bffca2eb190594a81e1","snippets/rune-mermaid-7c17b9aac6b8729d/src/web.js":"828c64ba2a34a4b74f1046eb7fbac95f9c74a8dd1e8d362af81eef0a312ebeb5","snippets/rune-spell-b55301a9d71ab36f/src/web.js":"325924b0acbc539bc3a8c709f181c69af69302fe61c9cc15bdace591eb5dfdbb","snippets/rune-text-3b942e9dab7e9790/src/segmenter/web.js":"3f68fdaf656f1a3f4e79cab36ba38bc3d9d78dfddf2a7fb32d2bfb03030873b4","snippets/rune-text-fonts-c55f22749241df22/src/fonts/collate/web.js":"d988322f08bcd95f0255859b62b7f7cc32cd9552d26e8bc95cd0299b3c716db4","snippets/rune-text-fonts-c55f22749241df22/src/fonts/platform_text.js":"c396511bff9301055a3ec4917d5b90c8d1ac9b4748575f5403dbb1a2b225c4b3","snippets/rune-text-raster-d0ea3afe13fe1fbc/src/raster/browser_platform.js":"09ab5fef2338b9446b014934129ec6f5aae40efc9f3d669766b97f15e0a9a6f9","snippets/rune-window-24441365a5c360a3/inline0.js":"228d96a15a35e3a2a0a4e46ff0db2caf782d507b6649f0026bd1874d4372a4e2","snippets/session-view-73efff891aeb808e/inline0.js":"6054ae252a2284df0b7b47cbe62456ac3ca221e5288ff0caa2d16458d0305ef2","snippets/ureq-web-698f7f84f95eb6d9/src/body.js":"3cb29eaa3ea40daf2b7ef16987a88242a63e22f5920a826ee780f10594a93add","plugins/btw.psbcpack":"61b04b9299351eafb04c0bddda4859c1a16464d19b6228f747ac2c4efa283705","plugins/context.psbcpack":"6d021398400e5fb47f89dd99264053f673789225f186d99a9995c326905e5805","plugins/debug.psbcpack":"b4364f4c48cc8f7dfb7aa60fee2ef43918091ce2cbc4411d0b77de18bc33c50a","plugins/details.psbcpack":"7c75ba3028dd0903232a4ba168ae2c46983dee898df3a5960a8daf7d10018d2b","plugins/file.psbcpack":"9f119bd4b4accda267d0cdde6b049491bed0b804b0c48c3e6bab6efdf97d3c81","plugins/goal.psbcpack":"d20a9f055f991f5c04b55382517d05aa0f4ea18003265cc1e54f45abc495a005","plugins/media.psbcpack":"472e74ba5f4f0f8999a61af7743b033b63c073a8d0a37d324eefd87c5e962ffa","plugins/review.psbcpack":"1cdf68cc14b33b871a30f07f31b510be1984e547626840b57e557bc0627ed539","plugins/rune-ui.psbcpack":"df6bf3a1ca9318172143ece456df84a6ee49cb5aec9cded8fb5b309db9d9ec6f","plugins/sources.psbcpack":"bcb1d9ec73f7c88eab24ca927e16d85d773a4115e265baf9b6677a4076243400","plugins/terminal.psbcpack":"2f65752433b88faade461b696228484cc585f938a161d984413f907fb9fc4940","plugins/usage.psbcpack":"9f68e42cf2c90cba7faeebc2559a5ac2bd2e4a51e699cad1ff715b3ff9fcde56","chunk-loader.js":"4010b949c274d79a6702ab117ecfa12108b52e922903a4ac9a2eb8cbd64c1c9f","split-manifest.json":"aeacbf61afac5d7d2ef0e98a6ad8b2ba2328dcd595104ff27c374b18b2c0d1da","connect.67b7c944a1a8.wasm":"aa6483d1f117b010ea2420faeb04647cfe9e26497a02ae9593c6dbd26db03698","devtools.0425e4239432.wasm":"3ed1b6ad9cf694ac206274adff652e3e5afe705f1bd47e37a0e851bb4fede8d0","psychoscript.b616bc5e65da.wasm":"a7258d076b58799e2307664fc7198b68e73b485b006e8bb83eb4f9e9766bf50d","settings.9a403c1991e7.wasm":"90486a1b6a8e3287cb9561d0adbc552bc42d4cb7a205336b962fbba016610e71","shared.f8cc00691dc0.wasm":"2ccf0d8dad7a34cecf0a3e88a0ef993b27b56237a22909a80d5b951dbdb224b7","terminal_surface.8d39b5956f39.wasm":"562279e5dfb3f2db010eff6d9c215f504d7df468c3654120c961c8f32dc780ff","workspace_code.5266a33688b8.wasm":"78e8abdab59955f9217673600de6a3aad7b14bea5bfcca0c58af734e0816ada8"};
// Content-addressed lazy split chunks emitted by `rune split` (`<name>[.<tag>].<hash12>.wasm`).
const SPLIT_CHUNK_RE = /^[a-z0-9][a-z0-9_-]*(?:\.[a-z0-9][a-z0-9_-]*)?\.[0-9a-f]{12}\.wasm$/;
// Kept the first time the page asks for one: fonts, icons, catalogs, dictionaries, sounds,
// lazy math/syntax/mermaid/themes/about assets, and Wasm.
const LATER = /^(?:(?:fonts|i18n|spell|sounds|icons|snippets)\/|plugins\/.*\.psbcpack$|math\/.*\.deflate$|assets\/anomaly-brush\.svg\.body$|themes\.json$|THIRD_PARTY_NOTICES\.md$|check\.js$|highlights\.wasm$|mermaid\.wasm$|spell\.wasm$|terminal\.wasm$|app_bg\.wasm$|[a-z0-9][a-z0-9_-]*(?:\.[a-z0-9][a-z0-9_-]*)?\.[0-9a-f]{12}\.wasm$)/;
const scope = new URL(self.registration.scope);
const INDEX_KEY = new URL('./', scope);
const WASM_KEY = new URL('app_bg.wasm', scope);
const WASM_URL = new URL(`app_bg.wasm?v=${BUILD}`, scope);
const COMPLETE_KEY = new URL('./.rune-complete', scope);
// Percent-encode the scope pathname so `:` can never appear inside it and `/` can never collide
// with sibling mounts like `/:preview/`.
const PREFIX = `rune-v2:${encodeURIComponent(scope.pathname)}:`;
const CACHE = `${PREFIX}${BUILD}`;
// Upgrades stage directly into `STAGE_CACHE` (`rune-v2-stage:...`) so active older workers never
// prune an installing or waiting build on `CLIENT_BUILD` messages. Once activated, this worker
// serves directly from `STAGE_CACHE` with zero copy overhead (keeping peak storage at 2x rather
// than 3x so offline reload cannot fail under tight storage quotas).
const STAGE_PREFIX = `rune-v2-stage:${encodeURIComponent(scope.pathname)}:`;
const STAGE_CACHE = `${STAGE_PREFIX}${BUILD}`;
// Pre-scoped legacy caches (`rune-v2-<12-hex-build>`) and prior Workbox precache caches cleaned
// up on upgrade so installed PWAs don't retain stale ~40 MiB caches indefinitely.
const LEGACY_CACHE = /^rune-v2-[0-9a-f]{12}$/;
const WORKBOX_LEGACY_CACHE = `workbox-precache-v2-${scope.href}`;
// Maximum wait on a network-first index navigation before falling back to cached HTML when offline
// or on a stalled link (skipped after `BYPASS_NEXT_NAV` during an explicit proxy re-auth reload).
const NAV_NETWORK_TIMEOUT_MS = 3000;
const BYPASS_NAV_WINDOW_MS = 10000;
let bypassNextNavUntil = 0;
// Active window client IDs -> reported build ID (`CLIENT_BUILD` message), used to prune old
// build caches once no live window clients remain on an older build.
const clientBuilds = new Map();
// Prior-build `STAGE_PREFIX` caches that already existed when this worker activated and were
// deferred because older tabs were still open; only these may be pruned on later `CLIENT_BUILD`
// messages so a newly installing future upgrade can never be deleted.
const deferredPriorStageCaches = new Set();
let servingCachePromise = null;

const isVersionedAsset = path =>
  path === 'boot.js' || path === 'boot-ui.js' || path === 'boot-sw.js' || path === 'boot-pairing.js' || path === 'boot-auth.js' || path === 'warm.js' || path === 'app.js' || path === 'app_bg.wasm' || path === 'terminal.wasm' || path === 'chunk-loader.js' || path === 'split-manifest.json' || path.startsWith('snippets/') || path.startsWith('plugins/');

const assetFetchUrl = (path, bust) => {
  if (path === '') return new URL(bust ? `./?v=${BUILD}` : './', scope);
  return new URL(bust || isVersionedAsset(path) ? `${path}?v=${BUILD}` : path, scope);
};

const isLegacyCacheName = name =>
  LEGACY_CACHE.test(name) || name === WORKBOX_LEGACY_CACHE || name.startsWith(`${WORKBOX_LEGACY_CACHE}-`);

async function sha256Hex(buffer) {
  const hash = await crypto.subtle.digest('SHA-256', buffer);
  const bytes = new Uint8Array(hash);
  let hex = '';
  for (let i = 0; i < bytes.length; i++) hex += bytes[i].toString(16).padStart(2, '0');
  return hex;
}

const MAX_TERMINAL_WASM_BYTES = 8 * 1024 * 1024;
const MAX_PLUGIN_PACK_BYTES = 4 * 1024 * 1024;
const MAX_SPLIT_CHUNK_BYTES = 16 * 1024 * 1024;
const MAX_SPLIT_MANIFEST_BYTES = 256 * 1024;
const maxBytesFor = path => {
  if (path === 'terminal.wasm') return MAX_TERMINAL_WASM_BYTES;
  if (path.startsWith('plugins/') && path.endsWith('.psbcpack')) return MAX_PLUGIN_PACK_BYTES;
  if (path === 'split-manifest.json') return MAX_SPLIT_MANIFEST_BYTES;
  if (SPLIT_CHUNK_RE.test(path)) return MAX_SPLIT_CHUNK_BYTES;
  return null;
};

async function readBoundedBuffer(response, maxBytes, label) {
  if (maxBytes === null) return response.arrayBuffer();
  const rawCl = response.headers.get('content-length');
  if (rawCl !== null && rawCl.split(',').some(part => {
    const n = Number(part.trim());
    return Number.isFinite(n) && n > maxBytes;
  })) {
    await response.body?.cancel().catch(() => {});
    throw new Error(`${label}: content-length exceeds ${maxBytes} bytes`);
  }
  if (!response.body) {
    const buffer = await response.arrayBuffer();
    if (buffer.byteLength > maxBytes) {
      throw new Error(`${label}: body exceeds ${maxBytes} bytes`);
    }
    return buffer;
  }
  const reader = response.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      if (!value || value.byteLength === 0) continue;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel().catch(() => {});
        throw new Error(`${label}: body exceeds ${maxBytes} bytes`);
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }
  const out = new Uint8Array(total);
  let at = 0;
  for (const chunk of chunks) {
    out.set(chunk, at);
    at += chunk.byteLength;
  }
  return out.buffer;
}

// Never cache redirected, non-basic, or unexpected HTML responses (e.g. a forward-auth
// 200 OK login page) into non-digested asset slots.
function isCacheableNonHtmlAsset(response) {
  if (!response?.ok || response.type !== 'basic' || response.redirected) return false;
  const ct = (response.headers.get('content-type') || '').toLowerCase();
  return !ct.includes('text/html');
}

async function verifyAndWrapResponse(digestPath, response) {
  const expected = DIGESTS[digestPath];
  if (!expected) {
    if (!isCacheableNonHtmlAsset(response)) {
      throw new Error(`unexpected non-digested asset response for ${digestPath} (${response.type}, ${response.status})`);
    }
    return response;
  }
  const buffer = await readBoundedBuffer(response, maxBytesFor(digestPath), digestPath);
  const actual = await sha256Hex(buffer);
  if (actual !== expected) {
    throw new Error(`digest mismatch for ${digestPath}: expected ${expected.slice(0, 12)}, got ${actual.slice(0, 12)}`);
  }
  const headers = new Headers(response.headers);
  headers.delete('content-encoding');
  headers.set('content-length', String(buffer.byteLength));
  return new Response(buffer, { status: response.status, statusText: response.statusText, headers });
}

async function verifyAndWrapIndexResponse(response) {
  const ct = (response.headers.get('content-type') ?? '').toLowerCase();
  if (ct && !ct.includes('text/html')) {
    throw new Error(`unexpected index.html content-type: ${ct}`);
  }
  const html = await response.text();
  // Verify the embedded `"build":"<BUILD>"` page marker and matching `?v=<BUILD>` shell asset
  // references rather than an exact byte-for-byte SHA-256 hash so reverse proxies/CDNs that
  // inject analytics beacons or minify HTML do not break SW installation.
  const pinnedPaths = new Set([
    'boot.js',
    'app.js',
    'app_bg.wasm',
    ...(SHELL.includes('chunk-loader.js') ? ['chunk-loader.js'] : []),
    ...SHELL.filter(path => path.startsWith('snippets/')),
  ]);
  const seenPreloads = new Set();
  let seenBootScript = false;
  let pageJsonText = null;
  const parseAttrs = (attrSrc) => {
    const attrs = new Map();
    for (const m of attrSrc.matchAll(/([^\s"'\/>=]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>\`]+)))?/g)) {
      const name = m[1].toLowerCase();
      if (!attrs.has(name)) attrs.set(name, m[2] ?? m[3] ?? m[4] ?? '');
    }
    return attrs;
  };
  const checkTag = (tagName, attrs) => {
    const rawUrl = tagName === 'script' ? attrs.get('src') : attrs.get('href');
    if (!rawUrl) return;
    let resolved;
    try {
      resolved = new URL(rawUrl.replaceAll('&amp;', '&'), scope);
    } catch {
      return;
    }
    if (resolved.origin !== scope.origin || !resolved.pathname.startsWith(scope.pathname)) return;
    const relPath = resolved.pathname.slice(scope.pathname.length);
    if (!pinnedPaths.has(relPath)) return;
    const ver = resolved.searchParams.get('v');
    if (ver !== BUILD) {
      throw new Error(`index.html ${relPath} reference mismatch: expected ${BUILD}, got ${ver ?? 'missing'}`);
    }
    if (tagName === 'script') {
      if (relPath === 'boot.js' && (attrs.get('type') ?? '').trim().toLowerCase() === 'module') {
        seenBootScript = true;
      }
    } else {
      const relTokens = (attrs.get('rel') ?? '').toLowerCase().split(/\s+/).filter(Boolean);
      const asVal = (attrs.get('as') ?? '').trim().toLowerCase();
      if (relPath === 'app_bg.wasm') {
        if (relTokens.includes('preload') && asVal === 'fetch') seenPreloads.add(relPath);
      } else if (relTokens.includes('modulepreload')) {
        seenPreloads.add(relPath);
      }
    }
  };
  // Single pass over comment-stripped HTML: skip raw <script> bodies (supporting optional HTML
  // whitespace before `>` in `</script >`), capture the first live `<script id="page">` body,
  // and validate real `<script>` / `<link>` start tags only.
  const withoutComments = html.replace(/<!--[\s\S]*?-->/g, '');
  const tagRe = /<(script|link)(?=[\s\/>])((?:[^>"']|"[^"]*"|'[^']*')*)>/gi;
  const endScriptRe = /<\/script\s*>/gi;
  let cursor = 0;
  while (cursor < withoutComments.length) {
    tagRe.lastIndex = cursor;
    const m = tagRe.exec(withoutComments);
    if (!m) break;
    const tagName = m[1].toLowerCase();
    const attrs = parseAttrs(m[2]);
    cursor = tagRe.lastIndex;
    if (tagName === 'script') {
      endScriptRe.lastIndex = cursor;
      const end = endScriptRe.exec(withoutComments);
      const bodyEnd = end ? end.index : withoutComments.length;
      if (pageJsonText === null && attrs.get('id') === 'page') {
        pageJsonText = withoutComments.slice(cursor, bodyEnd);
      }
      cursor = end ? endScriptRe.lastIndex : withoutComments.length;
    }
    checkTag(tagName, attrs);
  }
  if (pageJsonText === null) {
    throw new Error('index.html is missing the embedded page metadata script');
  }
  let pageBuild = null;
  try {
    pageBuild = JSON.parse(pageJsonText)?.build ?? null;
  } catch {
    throw new Error('index.html has invalid embedded page JSON');
  }
  if (pageBuild !== BUILD) {
    throw new Error(`index.html build mismatch: expected ${BUILD}, got ${pageBuild ?? 'missing'}`);
  }
  if (!seenBootScript) {
    throw new Error(`index.html missing build-pinned boot.js script: boot.js?v=${BUILD}`);
  }
  for (const path of pinnedPaths) {
    if (!seenPreloads.has(path)) {
      throw new Error(`index.html missing build-pinned preload: ${path}?v=${BUILD}`);
    }
  }
  const bytes = new TextEncoder().encode(html);
  const headers = new Headers(response.headers);
  headers.delete('content-encoding');
  headers.set('content-length', String(bytes.byteLength));
  if (!headers.has('content-type')) {
    headers.set('content-type', 'text/html; charset=utf-8');
  }
  return new Response(bytes, { status: response.status, statusText: response.statusText, headers });
}

async function hasCompleteMarker(cacheName, expectedBuild = BUILD) {
  if (!(await caches.has(cacheName))) return false;
  const cache = await caches.open(cacheName);
  const marker = await cache.match(COMPLETE_KEY);
  if (!marker) return false;
  return (await marker.text()).trim() === expectedBuild;
}

function openServingCache() {
  if (!servingCachePromise) {
    servingCachePromise = (async () => {
      if (await hasCompleteMarker(CACHE, BUILD)) return caches.open(CACHE);
      if (await hasCompleteMarker(STAGE_CACHE, BUILD)) return caches.open(STAGE_CACHE);
      if (await caches.has(STAGE_CACHE)) return caches.open(STAGE_CACHE);
      return caches.open(CACHE);
    })();
  }
  return servingCachePromise;
}

function spaTargetUrl(url, path) {
  const target = new URL('./', scope);
  const nextParams = new URLSearchParams(url.search);
  const trimmed = path.replace(/^\/+|\/+$/g, '');
  const sessionMatch = trimmed.match(/(?:^|\/)session\/(ses_[A-Za-z0-9_-]+)(?:\/|$)/);
  if (sessionMatch && !nextParams.has('session')) {
    nextParams.set('session', sessionMatch[1]);
  } else if ((trimmed === 'settings' || trimmed.startsWith('settings/')) && !nextParams.has('settings')) {
    nextParams.set('settings', '');
  }
  const qs = nextParams.toString();
  target.search = qs ? `?${qs}` : '';
  target.hash = url.hash;
  return target;
}

async function fetchVerifiedIndex(isUpgrade) {
  const attempt = async (bust, cacheMode) => {
    const response = await fetch(assetFetchUrl('', bust), { cache: cacheMode, credentials: 'same-origin', redirect: 'manual' });
    if (response.type === 'opaqueredirect' || !response.ok) throw new Error(`install fetch failed (${response.status || 302}): index`);
    return verifyAndWrapIndexResponse(response);
  };
  try {
    return await attempt(isUpgrade, isUpgrade ? 'reload' : 'no-cache');
  } catch (err) {
    if (isUpgrade) throw err;
    return attempt(true, 'reload');
  }
}

async function pruneOldBuildCaches(fromActivate = false) {
  const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
  const liveIds = new Set(windows.map(w => w.id));
  for (const id of [...clientBuilds.keys()]) {
    if (!liveIds.has(id)) clientBuilds.delete(id);
  }
  const activeOtherBuilds = new Set();
  for (const [id, build] of clientBuilds) {
    if (liveIds.has(id) && build && build !== BUILD) {
      activeOtherBuilds.add(`${PREFIX}${build}`);
      activeOtherBuilds.add(`${STAGE_PREFIX}${build}`);
    }
  }
  // If multiple window clients exist and none have reported yet (during initial activate), wait
  // to prune the single most recent prior cache until tabs report their active build.
  const keepRecentPrior = windows.length > 1 && clientBuilds.size < windows.length;
  // Protect ALL other-build stage caches (both deferred prior stages and unknown stages) whenever
  // a replacement worker is installing or waiting so a multi-tab `B -> C -> B` rollback cannot
  // prune B's waiting stage cache when the last tab reports C.
  const hasPendingWorker = !!(self.registration.installing || self.registration.waiting);
  const canPruneUnknownStages = fromActivate && !hasPendingWorker;
  const priorBuilds = [];
  for (const name of await caches.keys()) {
    if (isLegacyCacheName(name)) {
      await caches.delete(name);
    } else if (name.startsWith(PREFIX) && name !== CACHE) {
      priorBuilds.push(name);
    } else if (name.startsWith(STAGE_PREFIX) && name !== STAGE_CACHE) {
      if (canPruneUnknownStages || (!hasPendingWorker && deferredPriorStageCaches.has(name))) {
        priorBuilds.push(name);
      }
    }
  }
  const latestPrior = keepRecentPrior ? priorBuilds[priorBuilds.length - 1] : null;
  for (const name of priorBuilds) {
    const isStage = name.startsWith(STAGE_PREFIX);
    if (activeOtherBuilds.has(name) || name === latestPrior) {
      if (fromActivate && isStage) deferredPriorStageCaches.add(name);
      continue;
    }
    if (isStage && (self.registration.installing || self.registration.waiting)) {
      continue;
    }
    await caches.delete(name);
    deferredPriorStageCaches.delete(name);
  }
}

self.addEventListener('install', event => {
  event.waitUntil((async () => {
    const isUpgrade = !!self.registration.active;
    // Stage upgrades directly in `STAGE_CACHE` so an active older worker can never prune them
    // when new tabs open, and serve directly from `STAGE_CACHE` after activate (zero copy);
    // write first installs directly into `CACHE`.
    const targetCacheName = isUpgrade ? STAGE_CACHE : CACHE;
    if (await hasCompleteMarker(targetCacheName, BUILD)) {
      if (!isUpgrade) await self.skipWaiting();
      return;
    }
    // Always start from a clean slate if a prior install attempt failed or was killed mid-write.
    await caches.delete(targetCacheName);
    const cache = await caches.open(targetCacheName);
    const fetchOpts = { cache: isUpgrade ? 'reload' : 'no-cache', credentials: 'same-origin', redirect: 'manual' };
    // Fetch and SHA-256 verify every build-coupled `SHELL` file AND `app_bg.wasm?v=${BUILD}`.
    // On first install, `fetch(WASM_URL)` reuses the byte-0 `<link rel="preload">` HTTP cache
    // with zero double download; on upgrades, `cache: 'reload'` guarantees fresh bytes. Wait
    // for all tasks to settle and delete `targetCacheName` if any single file fails or mismatches
    // so partial or mixed-version caches can never persist across retries.
    const tasks = [
      ...[...new Set(SHELL)].map(async path => {
        if (path === '') {
          const verified = await fetchVerifiedIndex(isUpgrade);
          await cache.put(INDEX_KEY, verified);
          return;
        }
        const key = new URL(path, scope);
        const response = await fetch(assetFetchUrl(path, isUpgrade), fetchOpts);
        if (response.type === 'opaqueredirect' || !response.ok) throw new Error(`install fetch failed (${response.status || 302}): ${path}`);
        const verified = await verifyAndWrapResponse(path, response);
        await cache.put(key, verified);
      }),
      (async () => {
        const response = isUpgrade
          ? await fetch(WASM_URL, { cache: 'reload', credentials: 'same-origin', redirect: 'manual' })
          : await fetch(WASM_URL);
        if (response.type === 'opaqueredirect' || !response.ok) throw new Error(`install fetch failed (${response.status || 302}): app_bg.wasm`);
        const verified = await verifyAndWrapResponse('app_bg.wasm', response);
        await cache.put(WASM_KEY, verified);
      })(),
    ];
    const settled = await Promise.allSettled(tasks);
    const failed = settled.find(r => r.status === 'rejected');
    if (failed) {
      await caches.delete(targetCacheName).catch(() => {});
      throw failed.reason;
    }
    // Seed the eager WOFF2 faces for offline opens from the browser's HTTP cache
    // (`only-if-cached` never touches the network, so it avoids duplicate wire downloads after Frame 1).
    // Each entry catches independently so a single miss never blocks the others.
    await Promise.all([
      'fonts/InterVariable.woff2',
      'fonts/OpenMono-Regular.woff2',
      'fonts/OpenMono-Bold.woff2',
    ].map(async path => {
      const url = new URL(path, scope);
      if (await cache.match(url)) return;
      const cached = await fetch(url, { cache: 'only-if-cached', mode: 'same-origin' }).catch(() => null);
      if (isCacheableNonHtmlAsset(cached)) await cache.put(url, cached).catch(() => {});
    }));
    // Mark the cache complete only after every verified write has succeeded.
    await cache.put(COMPLETE_KEY, new Response(BUILD, { headers: { 'content-type': 'text/plain; charset=utf-8' } }));
    // Activate immediately only on first install (no active worker controlling open tabs);
    // upgrades stay waiting until the user approves reload via `SKIP_WAITING` from the in-app
    // Update ready toast or titlebar pill so open tabs never mix old Wasm with new lazy assets.
    if (!isUpgrade) {
      await self.skipWaiting();
    }
  })());
});

self.addEventListener('message', event => {
  const type = event.data?.type;
  if (type === 'SKIP_WAITING') {
    const wait = self.skipWaiting();
    if (typeof event.waitUntil === 'function') event.waitUntil(wait);
  } else if (type === 'GET_BUILD') {
    event.ports?.[0]?.postMessage({ build: BUILD });
  } else if (type === 'BYPASS_NEXT_NAV') {
    bypassNextNavUntil = Date.now() + BYPASS_NAV_WINDOW_MS;
    event.ports?.[0]?.postMessage({ ok: true });
  } else if (type === 'CLIENT_BUILD' && event.source?.id) {
    if (typeof event.data.build === 'string' && event.data.build) {
      clientBuilds.set(event.source.id, event.data.build);
    }
    const wait = pruneOldBuildCaches(false);
    if (typeof event.waitUntil === 'function') event.waitUntil(wait);
  }
});

function normalizeNotificationServer(raw) {
  if (typeof raw !== 'string') return null;
  const trimmed = raw.trim();
  if (!trimmed || /\s/.test(trimmed)) return null;
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') return null;
    if (parsed.username || parsed.password || parsed.search || parsed.hash) return null;
    return `${parsed.origin}${parsed.pathname.replace(/\/+$/, '')}`;
  } catch {
    return null;
  }
}

function clientServerOf(clientUrl, mountBase) {
  try {
    const parsed = new URL(clientUrl);
    const rawServers = parsed.searchParams.getAll('server');
    if (rawServers.length > 0) {
      let resolved = null;
      for (const raw of rawServers) {
        const norm = normalizeNotificationServer(raw);
        if (!norm || (resolved !== null && resolved !== norm)) return null;
        resolved = norm;
      }
      return resolved;
    }
    return mountBase;
  } catch {
    return null;
  }
}

self.addEventListener('notificationclick', event => {
  event.notification.close();
  const data = event.notification.data;
  const id = typeof data?.id === 'string' ? data.id : (event.notification.tag || '');
  const info = Array.isArray(data?.info) ? data.info : [];
  const infoVal = key => info.find(pair => Array.isArray(pair) && pair[0] === key)?.[1];
  const sid = typeof data?.session === 'string' ? data.session : infoVal('session');
  const rawServer = typeof data?.server === 'string' && data.server ? data.server : infoVal('server');
  const targetServer = rawServer && rawServer !== 'sidecar' ? normalizeNotificationServer(rawServer) : null;
  const mountBase = scope.href.replace(/\/+$/, '');
  event.waitUntil((async () => {
    const list = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    const inScope = list.filter(c => typeof c.url === 'string' && c.url.startsWith(scope.href));
    const candidates = targetServer
      ? inScope.filter(c => clientServerOf(c.url, mountBase) === targetServer)
      : inScope;
    const target = candidates.find(c => c.focused) ?? candidates[0];
    if (target) {
      try { target.postMessage({ type: 'NOTIFICATION_CLICK', id, info }); } catch {}
      if (typeof target.focus === 'function') {
        try { await target.focus(); } catch {}
      }
      return;
    }
    if (typeof self.clients.openWindow === 'function') {
      const url = new URL(scope.href);
      if (url.origin !== self.location.origin) return;
      if (targetServer && targetServer !== mountBase) {
        url.searchParams.set('server', targetServer);
      }
      if (typeof sid === 'string' && /^ses_[A-Za-z0-9_-]+$/.test(sid)) {
        url.searchParams.set('session', sid);
      }
      try { await self.clients.openWindow(url.href); } catch {}
    }
  })());
});

self.addEventListener('activate', event => {
  event.waitUntil((async () => {
    servingCachePromise = null;
    await pruneOldBuildCaches(true);
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', event => {
  const request = event.request;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);
  if (url.origin !== scope.origin || !url.pathname.startsWith(scope.pathname)) return;
  const path = url.pathname.slice(scope.pathname.length);
  // The page itself, whatever its query (`?server=…&session=…`): the folder's index.
  const isIndex = (request.mode === 'navigate' && path === '') || path === 'index.html';
  const isAsset = !isIndex && (SHELL.includes(path) || LATER.test(path));
  const isSpaNavigate =
    request.mode === 'navigate' &&
    !isIndex &&
    !isAsset &&
    path !== 'api' &&
    !path.startsWith('api/') &&
    !path.startsWith('auth/') &&
    path !== 'openapi.json' &&
    path !== 'sw.js' &&
    path !== 'LICENSE' &&
    !path.startsWith('_assets/');

  if (isSpaNavigate) {
    const target = spaTargetUrl(url, path);
    event.respondWith((async () => {
      try {
        const response = await fetch(request);
        const ct = (response.headers.get('content-type') ?? '').toLowerCase();
        if (ct.includes('text/html')) {
          const html = await response.clone().text();
          if (html.includes('<script id="page"')) {
            return Response.redirect(target.href, 302);
          }
        }
        if (response.status === 404 && !/\.[a-z0-9]{1,12}$/i.test(path)) {
          return Response.redirect(target.href, 302);
        }
        return response;
      } catch {
        return Response.redirect(target.href, 302);
      }
    })());
    return;
  }

  if (!isIndex && !isAsset) return;
  // Pin every asset strictly to its verified build cache: for another build's `?v=` request,
  // serve only from that build's verified cache and never fall back to an unverified pathname
  // network fetch (which would serve the server's newer build under the older `?v=` URL).
  const key = isIndex ? INDEX_KEY : path === 'app_bg.wasm' ? WASM_KEY : new URL(path, scope);
  const requestedBuild = url.searchParams.get('v');
  if (isAsset && requestedBuild && requestedBuild !== BUILD) {
    event.respondWith((async () => {
      for (const otherName of [`${PREFIX}${requestedBuild}`, `${STAGE_PREFIX}${requestedBuild}`]) {
        if (otherName.startsWith(STAGE_PREFIX)) {
          if (!(await hasCompleteMarker(otherName, requestedBuild))) continue;
        } else if (!(await caches.has(otherName))) {
          continue;
        }
        const otherCache = await caches.open(otherName);
        const kept = await otherCache.match(key);
        if (kept) return kept;
      }
      return new Response('Requested build asset is no longer cached', {
        status: 404,
        headers: {
          'content-type': 'text/plain; charset=utf-8',
          'cache-control': 'no-store',
          'x-opencode-build-mismatch': '1',
        },
      });
    })());
    return;
  }

  const cachePromise = openServingCache();
  let writePromise = Promise.resolve();
  // Network-first for top-level index navigations (with cached fallback on offline/timeout/5xx/
  // build-mismatch) so an expired same-origin reverse-proxy session cookie surfaces its redirect
  // (`opaqueredirect` / 3xx), `401`/`403`, or HTML login wall instead of serving stale cached HTML.
  // Versioned JS/Wasm/lazy assets stay strictly cache-first below.
  if (isIndex && request.mode === 'navigate') {
    const bypass = bypassNextNavUntil > Date.now();
    if (bypass) bypassNextNavUntil = 0;
    // Start the navigation fetch before awaiting CacheStorage; pass `request` with no `init` so
    // Fetch preserves `mode: 'navigate'`, `Sec-Fetch-Mode: navigate`, `redirect: 'manual'`, and
    // the exact query string (same-origin only, enforced by the `scope.origin` check above).
    const network = fetch(request);
    network.catch(() => {});
    const navPromise = (async () => {
      const cache = await cachePromise;
      const kept = await cache.match(key);
      let timer = null;
      try {
        const response = kept && !bypass
          ? await Promise.race([
              network,
              new Promise(resolve => { timer = setTimeout(() => resolve(null), NAV_NETWORK_TIMEOUT_MS); }),
            ])
          : await network;
        if (timer !== null) { clearTimeout(timer); timer = null; }
        if (!response) {
          network.then(r => { r?.body?.cancel?.().catch(() => {}); }, () => {});
          return kept;
        }
        // Never cache or mask auth redirects, redirected responses, or `401`/`403` challenges:
        // returning `opaqueredirect` on a navigation lets the browser follow the sign-in redirect.
        if (
          response.type === 'opaqueredirect' ||
          response.redirected ||
          (response.status >= 300 && response.status < 400) ||
          response.status === 401 ||
          response.status === 403 ||
          response.type !== 'basic'
        ) {
          return response;
        }
        const fallback = () => {
          if (!kept) return response;
          response.body?.cancel?.().catch(() => {});
          return kept;
        };
        if (!response.ok) return fallback();
        const ct = (response.headers.get('content-type') ?? '').toLowerCase();
        if (ct && !ct.includes('text/html')) return fallback();
        const html = await response.clone().text();
        // A 200 OK HTML page without `<script id="page"` is a proxy/captive-portal login wall
        // rather than a newer OpenCode build: pass it through uncached.
        if (!html.includes('<script id="page"')) return response;
        try {
          const verified = await verifyAndWrapIndexResponse(response);
          writePromise = cache.put(key, verified.clone()).catch(() => {});
          return verified;
        } catch {
          // Server rolled past `BUILD`: trigger SW update and keep serving the pinned cached
          // shell when present so open tabs never mix old Wasm with new `index.html`.
          self.registration.update().catch(() => {});
          if (kept) return kept;
          return new Response('Build version mismatch; updating service worker', {
            status: 503,
            headers: {
              'content-type': 'text/plain; charset=utf-8',
              'cache-control': 'no-store',
              'x-opencode-build-mismatch': '1',
            },
          });
        }
      } catch (err) {
        if (timer !== null) clearTimeout(timer);
        if (kept) return kept;
        throw err;
      }
    })();
    event.respondWith(navPromise);
    event.waitUntil(navPromise.then(() => writePromise, () => {}));
    return;
  }
  const responsePromise = (async () => {
    const cache = await cachePromise;
    const kept = await cache.match(key);
    if (kept) return kept;
    const digestPath = isIndex ? '' : path;
    const fetchTarget = isIndex
      ? assetFetchUrl('', true)
      : path === 'app_bg.wasm'
        ? WASM_URL
        : isVersionedAsset(path)
          ? assetFetchUrl(path, true)
          : request;
    const credentials = request.credentials === 'omit' ? 'omit' : 'same-origin';
    const response = await fetch(fetchTarget, { cache: 'no-cache', credentials, redirect: 'manual' });
    if (response.type === 'opaqueredirect' || !response.ok) return response;
    if (SPLIT_CHUNK_RE.test(digestPath) && !DIGESTS[digestPath]) return response;
    if (isIndex || DIGESTS[digestPath]) {
      try {
        const verified = isIndex
          ? await verifyAndWrapIndexResponse(response)
          : await verifyAndWrapResponse(digestPath, response);
        const copy = verified.clone();
        writePromise = cache.put(key, copy).catch(() => {});
        return verified;
      } catch {
        // Server has rolled past `BUILD` while this cache entry was missing: trigger SW update
        // and return an explicit build-mismatch signal so `boot.js` routes into one-shot recovery.
        self.registration.update().catch(() => {});
        return new Response('Build version mismatch; updating service worker', {
          status: 503,
          headers: {
            'content-type': 'text/plain; charset=utf-8',
            'cache-control': 'no-store',
            'x-opencode-build-mismatch': '1',
          },
        });
      }
    }
    if (isCacheableNonHtmlAsset(response)) {
      const copy = response.clone();
      writePromise = cache.put(key, copy).catch(() => {});
    }
    return response;
  })();
  // Register both `respondWith` and `waitUntil` synchronously during dispatch (WebKit throws
  // `InvalidStateError` if `waitUntil` is invoked after an `await`).
  event.respondWith(responsePromise);
  event.waitUntil(responsePromise.then(() => writePromise, () => {}));
});
