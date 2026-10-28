// A stand-in for the phone: encrypts files and uploads them exactly as the Android app will.
//
//   npm run send -- send [--name "Sat 26 Oct"] [--live] photo1.jpg video.mp4 ...
//   npm run send -- add    "<link>" more.jpg ...
//   npm run send -- remove "<link>" <n>          (n = 1-based position in the viewer)
//   npm run send -- end    "<link>"
//   npm run send -- delete "<link>"
//
// Env: API_BASE (default http://localhost:8787), WEB_BASE (default http://localhost:5173), SENDU_UID (default cli-user).
import { readFile, stat } from 'node:fs/promises';
import { basename, extname } from 'node:path';
import { randomUUID } from 'node:crypto';
import sharp from 'sharp';
import {
  adFor, buildLink, decryptManifest, encryptBytes, encryptManifest, generateKey, parseFragment, sodium,
  type Manifest, type ManifestItem, type Sodium,
} from '@sendu/crypto';

const API = process.env.API_BASE ?? 'http://localhost:8787';
const WEB = process.env.WEB_BASE ?? 'http://localhost:5173';
const AUTH = { authorization: `Bearer dev:${process.env.SENDU_UID ?? 'cli-user'}` };

interface UploadTarget {
  method: 'PUT';
  url: string;
  headers: Record<string, string>;
}

async function api<T>(method: string, path: string, body?: unknown): Promise<T> {
  const r = await fetch(API + path, {
    method,
    headers: { ...AUTH, ...(body ? { 'content-type': 'application/json' } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (!r.ok) throw new Error(`${method} ${path} -> ${r.status} ${await r.text()}`);
  return (r.status === 204 ? undefined : await r.json()) as T;
}

async function put(t: UploadTarget, bytes: Uint8Array) {
  const r = await fetch(new URL(t.url, API), { method: 'PUT', headers: t.headers, body: bytes as Uint8Array<ArrayBuffer> });
  if (!r.ok) throw new Error(`PUT blob -> ${r.status} ${await r.text()}`);
}

const MIME: Record<string, string> = {
  '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.png': 'image/png', '.heic': 'image/heic', '.webp': 'image/webp',
  '.mp4': 'video/mp4', '.mov': 'video/quicktime', '.3gp': 'video/3gpp', '.webm': 'video/webm',
};

async function describe(path: string): Promise<{ meta: Omit<ManifestItem, 'itemId'>; bytes: Uint8Array; thumb: Uint8Array }> {
  const mime = MIME[extname(path).toLowerCase()];
  if (!mime) throw new Error(`unsupported file type: ${path}`);
  const bytes = new Uint8Array(await readFile(path));
  const st = await stat(path);
  const type = mime.startsWith('video/') ? 'video' : 'photo';
  let width = 0;
  let height = 0;
  let thumb: Buffer;
  if (type === 'photo') {
    const img = sharp(bytes).rotate(); // honour EXIF orientation for the thumbnail only
    const m = await sharp(bytes).metadata();
    const swap = (m.orientation ?? 1) >= 5;
    width = (swap ? m.height : m.width) ?? 0;
    height = (swap ? m.width : m.height) ?? 0;
    thumb = await img.resize(480, 480, { fit: 'inside', withoutEnlargement: true }).jpeg({ quality: 78 }).toBuffer();
  } else {
    // No ffmpeg here; the phone will use a real frame. A neutral placeholder keeps the mechanics identical.
    thumb = await sharp({ create: { width: 480, height: 270, channels: 3, background: '#2a2a2a' } }).jpeg().toBuffer();
  }
  return {
    meta: { type, takenAt: st.mtime.toISOString(), width, height, originalSize: bytes.length, mime },
    bytes,
    thumb: new Uint8Array(thumb),
  };
}

async function uploadFile(s: Sodium, key: Uint8Array, memoryId: string, path: string): Promise<ManifestItem> {
  const itemId = randomUUID();
  const { meta, bytes, thumb } = await describe(path);
  const encOriginal = encryptBytes(s, key, adFor.original(itemId), bytes);
  const encThumb = encryptBytes(s, key, adFor.thumb(itemId), thumb);
  const r = await api<{ alreadyComplete: boolean; originalUpload: UploadTarget; thumbUpload: UploadTarget }>(
    'POST', `/v1/memories/${memoryId}/items`,
    { itemId, kind: meta.type, ciphertextSize: encOriginal.length, thumbCiphertextSize: encThumb.length },
  );
  if (!r.alreadyComplete) {
    await put(r.originalUpload, encOriginal);
    await put(r.thumbUpload, encThumb);
    await api('POST', `/v1/memories/${memoryId}/items/${itemId}/complete`);
  }
  console.log(`  ✓ ${basename(path)} (${(bytes.length / 1024 / 1024).toFixed(2)} MB)`);
  return { itemId, ...meta };
}

async function publishManifest(s: Sodium, key: Uint8Array, memoryId: string, m: Manifest) {
  // The version inside the manifest is informational; viewers track the server's manifestVersion.
  const next = { ...m, version: m.version + 1 };
  const ct = encryptManifest(s, key, next);
  const r = await api<{ version: number; upload: UploadTarget }>('POST', `/v1/memories/${memoryId}/manifest`, { ciphertextSize: ct.length });
  await put(r.upload, ct);
  await api('POST', `/v1/memories/${memoryId}/manifest/${r.version}/complete`);
  console.log(`  ✓ manifest v${r.version} (${next.items.length} items)`);
}

function parseLink(link: string): { memoryId: string; key: Uint8Array } {
  const u = new URL(link);
  const memoryId = /^\/m\/([A-Za-z0-9_-]{22})/.exec(u.pathname)?.[1];
  const frag = parseFragment(u.hash);
  if (!memoryId || !frag) throw new Error('not a valid Sendu link');
  return { memoryId, key: frag.key };
}

/** Reads the current manifest back through the public endpoint, the same way a recipient would. */
async function currentManifest(s: Sodium, memoryId: string, key: Uint8Array): Promise<Manifest> {
  const pub = await (await fetch(`${API}/v1/public/memories/${memoryId}`)).json() as { manifestUrl: string | null };
  if (!pub.manifestUrl) throw new Error('memory has no manifest yet');
  return decryptManifest(s, key, new Uint8Array(await (await fetch(new URL(pub.manifestUrl, API))).arrayBuffer()));
}

function defaultName(d = new Date()) {
  return d.toLocaleDateString('en-GB', { weekday: 'short', day: 'numeric', month: 'short' }).replace(',', '');
}

async function main() {
  const [cmd, ...rest] = process.argv.slice(2);
  const s = await sodium();

  if (cmd === 'send') {
    let name = defaultName();
    let live = false;
    const files: string[] = [];
    for (let i = 0; i < rest.length; i++) {
      if (rest[i] === '--name') name = rest[++i]!;
      else if (rest[i] === '--live') live = true;
      else files.push(rest[i]!);
    }
    const key = generateKey(s);
    const { memoryId } = await api<{ memoryId: string }>('POST', '/v1/memories');
    console.log(`memory ${memoryId} "${name}"`);
    const items: ManifestItem[] = [];
    for (const f of files) items.push(await uploadFile(s, key, memoryId, f));
    await publishManifest(s, key, memoryId, { version: 0, memoryName: name, createdAt: new Date().toISOString(), items });
    if (!live) await api('POST', `/v1/memories/${memoryId}/end`);
    console.log(`\n${name} — ${items.length} photos in full quality: ${buildLink(WEB, memoryId, key)}\n`);
    return;
  }

  const link = rest[0];
  if (!link) throw new Error('missing link');
  const { memoryId, key } = parseLink(link);

  if (cmd === 'add') {
    const m = await currentManifest(s, memoryId, key);
    for (const f of rest.slice(1)) m.items.push(await uploadFile(s, key, memoryId, f));
    await publishManifest(s, key, memoryId, m);
  } else if (cmd === 'remove') {
    const n = Number(rest[1]);
    const m = await currentManifest(s, memoryId, key);
    const sorted = [...m.items].sort((a, b) => a.takenAt.localeCompare(b.takenAt));
    const victim = sorted[n - 1];
    if (!victim) throw new Error(`no item #${n}`);
    await api('DELETE', `/v1/memories/${memoryId}/items/${victim.itemId}`);
    m.items = m.items.filter((i) => i.itemId !== victim.itemId);
    await publishManifest(s, key, memoryId, m);
    console.log(`  ✓ removed #${n}`);
  } else if (cmd === 'end') {
    await api('POST', `/v1/memories/${memoryId}/end`);
    console.log('  ✓ ended');
  } else if (cmd === 'delete') {
    await api('DELETE', `/v1/memories/${memoryId}`);
    console.log('  ✓ deleted');
  } else {
    throw new Error(`unknown command ${cmd}`);
  }
}

main().catch((e) => {
  console.error(e instanceof Error ? e.message : e);
  process.exit(1);
});
