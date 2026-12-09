// The page's own files, kept on the device: a second open takes the shell and the module from
// here instead of the network, and an open with no network still starts the app, which then says
// it can't reach the server. Only this build's files under the page's folder are answered; the
// server's API (on the same origin when the page is mounted beside it) always goes to the network.
// `scripts/web.ps1` writes the build's id and its file list in place of the two names below.
const BUILD = "e56197861473";
// Fetched when the worker installs: what the first frame needs.
const SHELL = ["","app.js","check.js","app_bg.wasm","manifest.webmanifest","snippets/opencode-i18n-7af88877ef4885d3/inline0.js","snippets/opencode-kit-1381225e0224fb36/inline0.js","snippets/opencode-web-394183289b1a235e/inline0.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/bridge.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/cpu_canvas.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/health.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/pipelines.js","snippets/rune-bcdf3621eaa7cec8/src/platform/web/platform.js","snippets/rune-image-290a1f3643548f35/src/from_url.js","snippets/rune-spell-b55301a9d71ab36f/src/web.js","snippets/rune-text-3b942e9dab7e9790/src/fonts/collate/web.js","snippets/rune-text-3b942e9dab7e9790/src/fonts/platform_text.js","snippets/rune-text-3b942e9dab7e9790/src/raster/browser_platform.js","snippets/rune-text-3b942e9dab7e9790/src/segmenter/web.js","snippets/session-view-73efff891aeb808e/inline0.js","snippets/ureq-web-698f7f84f95eb6d9/src/body.js","icons/apple-touch-icon.png","icons/favicon-32.png","icons/favicon-96.png","icons/icon-192.png","icons/icon-512.png","icons/maskable-192.png","icons/maskable-512.png","fonts/CommitMono-400-Italic.otf","fonts/CommitMono-400-Regular.otf","fonts/CommitMono-700-Italic.otf","fonts/CommitMono-700-Regular.otf"];
// Kept the first time the page asks for one: fonts, catalogs, the dictionary and sounds.
const LATER = /^(fonts|i18n|spell|sounds|icons|snippets)\//;
const CACHE = `rune-${BUILD}`;
const scope = new URL(self.registration.scope);

self.addEventListener('install', event => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE);
    // `no-cache` revalidates with the server, so what the page just downloaded comes from the
    // browser's cache (a 304) instead of the network a second time.
    await Promise.all(SHELL.map(async path => {
      const url = new URL(path, scope);
      if (await cache.match(url)) return;
      const response = await fetch(url, { cache: 'no-cache' });
      if (response.ok) await cache.put(url, response);
    }));
    await self.skipWaiting();
  })());
});

self.addEventListener('activate', event => {
  event.waitUntil((async () => {
    for (const name of await caches.keys()) if (name.startsWith('rune-') && name !== CACHE) await caches.delete(name);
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
  const page = request.mode === 'navigate' && (path === '' || path === 'index.html');
  if (!page && !SHELL.includes(path) && !LATER.test(path)) return;
  // The module goes to the browser's own fetch while there's a network: Chrome keeps its compiled
  // code only beside the HTTP cache's copy, so one answered from here compiles again on every open
  // (11,250 functions, 290-450 ms; from the HTTP cache, about 450 and 45 ms). Offline, it's here.
  if (path === 'app_bg.wasm' && self.navigator.onLine) return;
  event.respondWith((async () => {
    const cache = await caches.open(CACHE);
    const key = page ? new URL('./', scope) : new URL(path, scope);
    const kept = await cache.match(key);
    if (kept) return kept;
    const response = await fetch(page ? key : request);
    if (response.ok && (page || SHELL.includes(path) || LATER.test(path))) await cache.put(key, response.clone());
    return response;
  })());
});
