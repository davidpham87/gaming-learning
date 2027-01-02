const CACHE_NAME = "gaming-learning-v8";
const SHELL_ASSETS = [
  "./",
  "./manifest.webmanifest",
  "./assets/favicon.svg",
  "./assets/app.css",
  "./assets/cljs-components/tokens.css",
  "./assets/cljs-components/semantic.css",
  "./assets/cljs-components/semantic_layout.css",
  "./assets/cljs-components/semantic_controls.css",
  "./assets/cljs-components/semantic_forms_overlays.css",
  "./assets/cljs-components/semantic_widgets.css",
  "./assets/cljs-components/semantic_data_ux.css",
  "./assets/js/worker/compute-worker.js",
  "./assets/js/sqlite/sqlite3-worker1.mjs",
  "./assets/puzzles/alphabet-board.webp",
  "./assets/puzzles/alphabet-puzzle.edn"
];

async function precacheShell() {
  const cache = await caches.open(CACHE_NAME);
  await Promise.allSettled(
    SHELL_ASSETS.map(async (url) => {
      try {
        const res = await fetch(url);
        if (res.ok) await cache.put(url, res);
      } catch (_err) {
        // Skip optional/missing assets so install never aborts completely.
      }
    })
  );
}

self.addEventListener("install", (event) => {
  event.waitUntil(precacheShell().then(() => self.skipWaiting()));
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) =>
        Promise.all(
          keys.filter((key) => key !== CACHE_NAME)
            .map((key) => caches.delete(key))
        ))
      .then(() => self.clients.claim())
  );
});

async function networkFirst(request) {
  const cache = await caches.open(CACHE_NAME);
  try {
    const response = await fetch(request);
    if (response.ok && response.type === "basic") {
      cache.put(request, response.clone());
    }
    return response;
  } catch (_err) {
    const cached = await cache.match(request);
    if (cached) return cached;
    const shell = await cache.match("./");
    if (request.mode === "navigate" && shell) return shell;
    return new Response("Offline", { status: 503, statusText: "Offline" });
  }
}

self.addEventListener("fetch", (event) => {
  const { request } = event;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;
  event.respondWith(networkFirst(request));
});
