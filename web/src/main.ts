import { Zip, ZipPassThrough } from 'fflate';
import { adFor, DecryptError, decryptManifest, parseFragment, sodium, type Manifest, type ManifestItem, type Sodium } from '@sendu/crypto';
import {
  ExpiredUrlError, fetchBytes, fetchDecrypt, fetchDecryptBlob, fetchPublic, NotFoundError,
  type PublicItem, type PublicMemory,
} from './api.ts';
import { fileNameFor, formatBytes, formatDuration, safeZipName, saveBlob } from './files.ts';

const POLL_MS = 15_000;
const THUMB_CONCURRENCY = 4;

interface Entry {
  m: ManifestItem;
  thumbObjectUrl?: string;
  fileName: string;
}

const app = document.getElementById('app')!;

// ---- tiny DOM helper ----

type Attrs = Record<string, string | number | boolean | ((e: Event) => void) | undefined>;
function h<K extends keyof HTMLElementTagNameMap>(tag: K, attrs: Attrs = {}, ...children: (Node | string | null | undefined)[]) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v === undefined || v === false) continue;
    if (typeof v === 'function') el.addEventListener(k.replace(/^on/, '').toLowerCase(), v);
    else if (k === 'class') el.className = String(v);
    else el.setAttribute(k, v === true ? '' : String(v));
  }
  for (const c of children) if (c != null) el.append(c);
  return el;
}

function message(title: string, body: string, action?: { label: string; run: () => void }) {
  app.replaceChildren(
    h('section', { class: 'message' },
      h('h1', {}, title),
      h('p', {}, body),
      action ? h('button', { class: 'btn', onclick: action.run }, action.label) : null,
    ),
    footer(),
  );
}

function footer() {
  return h('footer', { class: 'footer' }, 'Shared privately with Sendu · ', h('a', { href: '/' }, 'Get the app to share back'));
}

// ---- state ----

let s: Sodium;
let memoryId = '';
let key: Uint8Array;
let pub: PublicMemory;
let pubFetchedAt = 0;
let manifest: Manifest | null = null;
let loadedVersion = 0; // server manifestVersion we last decrypted
let entries: Entry[] = [];
let pendingEntries: Entry[] | null = null;
let usedNames = new Set<string>();

async function refreshPublic(): Promise<PublicMemory> {
  pub = await fetchPublic(memoryId);
  pubFetchedAt = Date.now();
  return pub;
}

/** Presigned URLs expire; refresh the listing shortly before they do. */
async function urlsFor(itemId: string, force = false): Promise<PublicItem> {
  const stale = Date.now() - pubFetchedAt > (pub.urlsExpireInSec - 120) * 1000;
  if (force || stale) await refreshPublic();
  const p = pub.items.find((i) => i.itemId === itemId);
  if (!p) throw new NotFoundError();
  return p;
}

/** Runs fn with fresh URLs, retrying once if the URL expired mid-session. */
async function withUrls<T>(itemId: string, fn: (p: PublicItem) => Promise<T>): Promise<T> {
  try {
    return await fn(await urlsFor(itemId));
  } catch (e) {
    if (!(e instanceof ExpiredUrlError)) throw e;
    return fn(await urlsFor(itemId, true));
  }
}

async function loadManifest(): Promise<Manifest | null> {
  if (!pub.manifestUrl) return null;
  loadedVersion = pub.manifestVersion;
  let bytes: Uint8Array;
  try {
    bytes = await fetchBytes(pub.manifestUrl);
  } catch (e) {
    if (!(e instanceof ExpiredUrlError)) throw e;
    await refreshPublic();
    bytes = await fetchBytes(pub.manifestUrl!);
  }
  return decryptManifest(s, key, bytes);
}

/** Items present in both the manifest and the server's ready list, oldest first. */
function buildEntries(m: Manifest, p: PublicMemory, previous: Entry[]): Entry[] {
  const ready = new Set(p.items.map((i) => i.itemId));
  const prev = new Map(previous.map((e) => [e.m.itemId, e]));
  return m.items
    .filter((i) => ready.has(i.itemId))
    .sort((a, b) => a.takenAt.localeCompare(b.takenAt))
    .map((i) => prev.get(i.itemId) ?? { m: i, fileName: fileNameFor(i, usedNames) });
}

// ---- boot ----

async function boot() {
  const match = /^\/m\/([A-Za-z0-9_-]{22})\/?$/.exec(location.pathname);
  if (!match) {
    message('Sendu', 'Share full-quality photo albums to WhatsApp. Nothing to install for the people you share with.');
    return;
  }
  memoryId = match[1]!;
  const frag = parseFragment(location.hash);
  if (!frag) {
    message('This link is incomplete', 'Ask the sender to share it again.');
    return;
  }
  key = frag.key;
  message('Opening…', 'Decrypting on your device.');
  s = await sodium();
  await load();
}

async function load() {
  try {
    await refreshPublic();
    manifest = await loadManifest();
  } catch (e) {
    if (e instanceof NotFoundError) return message("This memory isn't available", 'The sender may have deleted it.');
    if (e instanceof DecryptError) {
      return message("This link doesn't open this memory", 'The key may be damaged. Ask the sender to share it again.');
    }
    return message("Couldn't load", 'Check your connection and try again.', { label: 'Try again', run: () => void load() });
  }
  if (!manifest) {
    message('Photos are on their way', 'The sender is still uploading. This page will update on its own.');
  } else {
    entries = buildEntries(manifest, pub, []);
    render();
  }
  if (pub.status === 'live' || !manifest) schedulePoll();
}

// ---- grid ----

let thumbObserver: IntersectionObserver | null = null;
const thumbQueue: { entry: Entry; img: HTMLImageElement }[] = [];
let thumbActive = 0;

function pumpThumbs() {
  while (thumbActive < THUMB_CONCURRENCY && thumbQueue.length) {
    const { entry, img } = thumbQueue.shift()!;
    thumbActive++;
    withUrls(entry.m.itemId, (p) => fetchDecryptBlob(s, p.thumbUrl, key, adFor.thumb(entry.m.itemId), 'image/jpeg'))
      .then((blob) => {
        entry.thumbObjectUrl = URL.createObjectURL(blob);
        img.src = entry.thumbObjectUrl;
      })
      .catch(() => img.closest('.tile')?.classList.add('failed'))
      .finally(() => {
        thumbActive--;
        pumpThumbs();
      });
  }
}

function tile(entry: Entry, index: number) {
  const img = h('img', { alt: '', decoding: 'async' });
  if (entry.thumbObjectUrl) img.src = entry.thumbObjectUrl;
  const isVideo = entry.m.type === 'video';
  const btn = h('button', {
    class: 'tile',
    'aria-label': `${isVideo ? 'Video' : 'Photo'} ${index + 1} of ${entries.length}`,
    onclick: () => openViewer(index),
  }, img, isVideo ? h('span', { class: 'badge' }, entry.m.durationSec ? formatDuration(entry.m.durationSec) : 'Video') : null);
  (btn as HTMLElement & { _entry?: Entry })._entry = entry;
  return btn;
}

function render() {
  if (!manifest) return;
  thumbObserver?.disconnect();
  thumbQueue.length = 0;
  const photos = entries.filter((e) => e.m.type === 'photo').length;
  const videos = entries.length - photos;
  const parts = [photos && `${photos} photo${photos === 1 ? '' : 's'}`, videos && `${videos} video${videos === 1 ? '' : 's'}`].filter(Boolean);
  const date = new Date(manifest.createdAt).toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: 'numeric' });

  const grid = h('div', { class: 'grid' }, ...entries.map(tile));
  const header = h('header', { class: 'top' },
    h('div', {},
      h('h1', {}, manifest.memoryName),
      h('p', { class: 'meta' }, `${parts.join(' · ') || 'No photos yet'} · ${date}`),
    ),
    entries.length ? h('button', { class: 'btn', id: 'dl-all', onclick: () => void downloadAll() }, 'Download all') : null,
  );
  app.replaceChildren(header, h('div', { id: 'progress' }), grid, h('div', { id: 'chip-slot' }), footer());

  thumbObserver = new IntersectionObserver(
    (seen) => {
      for (const e of seen) {
        if (!e.isIntersecting) continue;
        thumbObserver!.unobserve(e.target);
        const entry = (e.target as HTMLElement & { _entry?: Entry })._entry!;
        if (!entry.thumbObjectUrl) thumbQueue.push({ entry, img: e.target.querySelector('img')! });
      }
      pumpThumbs();
    },
    { rootMargin: '400px 0px' },
  );
  grid.querySelectorAll('.tile').forEach((t) => thumbObserver!.observe(t));
}

// ---- live updates ----

let pollTimer: number | undefined;

function schedulePoll() {
  clearTimeout(pollTimer);
  pollTimer = window.setTimeout(() => void poll(), POLL_MS);
}

async function poll() {
  try {
    await refreshPublic();
    if (pub.manifestVersion !== loadedVersion || !manifest) {
      const m = await loadManifest();
      if (m) {
        const firstLoad = !manifest;
        manifest = m;
        const next = buildEntries(m, pub, entries);
        if (firstLoad) {
          entries = next;
          render();
        } else {
          offerNew(next);
        }
      }
    }
  } catch (e) {
    if (e instanceof NotFoundError) return message("This memory isn't available", 'The sender deleted it.');
    // Transient network errors: keep quiet and try again next tick.
  }
  if (pub.status === 'live') schedulePoll();
}

function offerNew(next: Entry[]) {
  const known = new Set(entries.map((e) => e.m.itemId));
  const added = next.filter((e) => !known.has(e.m.itemId)).length;
  const removed = entries.some((e) => !next.find((n) => n.m.itemId === e.m.itemId));
  if (removed && !viewerOpen()) {
    // Removals apply right away so the grid never shows something the sender took back.
    entries = next;
    render();
    return;
  }
  pendingEntries = next;
  const slot = document.getElementById('chip-slot');
  if (!slot || added === 0) return;
  const label = `${added} new ${added === 1 ? 'photo' : 'photos'}`;
  slot.replaceChildren(h('button', {
    class: 'chip',
    onclick: () => {
      if (!pendingEntries) return;
      entries = pendingEntries;
      pendingEntries = null;
      render();
      window.scrollTo({ top: document.body.scrollHeight, behavior: 'smooth' });
    },
  }, label));
}

// ---- full-screen viewer ----

let viewer: HTMLElement | null = null;
let current = 0;
let viewAbort: AbortController | null = null;
const originalCache = new Map<string, string>(); // itemId -> object URL (small LRU)

function viewerOpen() {
  return viewer !== null;
}

function cacheOriginal(itemId: string, url: string) {
  originalCache.set(itemId, url);
  while (originalCache.size > 4) {
    const [oldest, u] = originalCache.entries().next().value as [string, string];
    URL.revokeObjectURL(u);
    originalCache.delete(oldest);
  }
}

async function originalObjectUrl(entry: Entry, onProgress?: (frac: number) => void, signal?: AbortSignal): Promise<string> {
  const cached = originalCache.get(entry.m.itemId);
  if (cached) return cached;
  const blob = await withUrls(entry.m.itemId, (p) =>
    fetchDecryptBlob(s, p.originalUrl, key, adFor.original(entry.m.itemId), entry.m.mime,
      (n) => onProgress?.(n / p.ciphertextSize), signal),
  );
  const url = URL.createObjectURL(blob);
  cacheOriginal(entry.m.itemId, url);
  return url;
}

function openViewer(index: number) {
  current = index;
  viewer = h('div', { class: 'viewer', role: 'dialog', 'aria-modal': 'true', 'aria-label': 'Photo viewer' });
  document.body.append(viewer);
  document.body.classList.add('noscroll');
  document.addEventListener('keydown', onKey);
  attachSwipe(viewer);
  showCurrent();
}

function closeViewer() {
  viewAbort?.abort();
  viewer?.remove();
  viewer = null;
  document.body.classList.remove('noscroll');
  document.removeEventListener('keydown', onKey);
  if (pendingEntries && pendingEntries.length < entries.length) {
    entries = pendingEntries;
    pendingEntries = null;
    render();
  }
}

function step(d: number) {
  const n = current + d;
  if (n < 0 || n >= entries.length) return;
  current = n;
  showCurrent();
}

function onKey(e: KeyboardEvent) {
  if (e.key === 'Escape') closeViewer();
  else if (e.key === 'ArrowRight') step(1);
  else if (e.key === 'ArrowLeft') step(-1);
}

function attachSwipe(el: HTMLElement) {
  let x0: number | null = null;
  let y0 = 0;
  el.addEventListener('pointerdown', (e) => {
    if ((e.target as HTMLElement).closest('button, video')) return;
    x0 = e.clientX;
    y0 = e.clientY;
  });
  el.addEventListener('pointerup', (e) => {
    if (x0 === null) return;
    const dx = e.clientX - x0;
    const dy = e.clientY - y0;
    x0 = null;
    if (Math.abs(dx) > 50 && Math.abs(dx) > Math.abs(dy)) step(dx < 0 ? 1 : -1);
    else if (dy > 90 && Math.abs(dy) > Math.abs(dx)) closeViewer();
  });
}

function showCurrent() {
  if (!viewer) return;
  viewAbort?.abort();
  viewAbort = new AbortController();
  const signal = viewAbort.signal;
  const entry = entries[current]!;
  const isVideo = entry.m.type === 'video';

  const stage = h('div', { class: 'stage' });
  if (entry.thumbObjectUrl) stage.append(h('img', { class: 'preview', src: entry.thumbObjectUrl, alt: '' }));
  const status = h('div', { class: 'loading' }, 'Decrypting…');
  stage.append(status);

  const dl = h('button', { class: 'btn light', disabled: true, onclick: () => void downloadOne(entry) }, `Download original · ${formatBytes(entry.m.originalSize)}`);
  viewer.replaceChildren(
    h('div', { class: 'bar' },
      h('span', { class: 'count' }, `${current + 1} / ${entries.length}`),
      h('button', { class: 'icon', 'aria-label': 'Close', onclick: closeViewer }, '✕'),
    ),
    stage,
    h('button', { class: 'nav prev', 'aria-label': 'Previous', onclick: () => step(-1), disabled: current === 0 }, '‹'),
    h('button', { class: 'nav next', 'aria-label': 'Next', onclick: () => step(1), disabled: current === entries.length - 1 }, '›'),
    h('div', { class: 'bottom' }, dl),
  );

  originalObjectUrl(entry, (f) => (status.textContent = `Decrypting… ${Math.round(f * 100)}%`), signal)
    .then((url) => {
      if (signal.aborted) return;
      const media = isVideo
        ? h('video', { src: url, controls: true, playsinline: true, autoplay: true })
        : h('img', { src: url, alt: `Photo ${current + 1}` });
      stage.replaceChildren(media);
      dl.removeAttribute('disabled');
      // Warm the next photo so swiping feels instant.
      const next = entries[current + 1];
      if (next && next.m.type === 'photo') void originalObjectUrl(next).catch(() => {});
    })
    .catch((e) => {
      if (signal.aborted) return;
      status.textContent = e instanceof DecryptError ? 'This file failed verification.' : "Couldn't load this one.";
    });
}

async function downloadOne(entry: Entry) {
  const url = await originalObjectUrl(entry);
  const blob = await (await fetch(url)).blob();
  saveBlob(blob, entry.fileName);
}

// ---- download all ----

let zipping = false;

async function downloadAll() {
  if (zipping || !manifest) return;
  zipping = true;
  const btn = document.getElementById('dl-all') as HTMLButtonElement | null;
  btn?.setAttribute('disabled', '');
  const bar = h('div', { class: 'bar-fill' });
  const label = h('span', {}, 'Preparing…');
  document.getElementById('progress')?.replaceChildren(h('div', { class: 'progress' }, h('div', { class: 'track' }, bar), label));

  const items = entries.slice();
  const total = items.reduce((n, e) => n + (pub.items.find((p) => p.itemId === e.m.itemId)?.ciphertextSize ?? 0), 0);
  let doneBytes = 0;
  const out: BlobPart[] = [];
  try {
    await new Promise<void>((resolve, reject) => {
      const zip = new Zip((err, chunk, final) => {
        if (err) return reject(err);
        out.push(chunk as Uint8Array<ArrayBuffer>);
        if (final) resolve();
      });
      (async () => {
        for (const [i, e] of items.entries()) {
          label.textContent = `Decrypting ${i + 1} of ${items.length}…`;
          const file = new ZipPassThrough(e.fileName); // stored, not deflated: photos/videos are already compressed
          file.mtime = new Date(e.m.takenAt);
          zip.add(file);
          let before = doneBytes;
          await withUrls(e.m.itemId, async (p) => {
            before = doneBytes;
            await fetchDecrypt(s, p.originalUrl, key, adFor.original(e.m.itemId), (c) => file.push(c), (n) => {
              doneBytes = before + n;
              bar.style.width = `${Math.min(100, (doneBytes / total) * 100).toFixed(1)}%`;
            });
          });
          file.push(new Uint8Array(0), true);
        }
        zip.end();
      })().catch(reject);
    });
    label.textContent = 'Saving…';
    saveBlob(new Blob(out, { type: 'application/zip' }), safeZipName(manifest.memoryName));
    label.textContent = `Saved ${items.length} files`;
  } catch {
    label.textContent = "Download failed. Check your connection and try again.";
  } finally {
    zipping = false;
    btn?.removeAttribute('disabled');
  }
}

window.addEventListener('hashchange', () => location.reload());
void boot();
