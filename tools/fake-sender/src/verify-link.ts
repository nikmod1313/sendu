// Opens a Sendu link the way the web viewer does (public API → decrypt manifest → decrypt originals)
// and writes the decrypted originals to an output folder. Usage: tsx verify-link.ts "<link>" <outDir>
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { adFor, decryptBytes, decryptManifest, parseFragment, sodium } from '@sendu/crypto';

const [link, out] = process.argv.slice(2);
const u = new URL(link!);
const memoryId = u.pathname.split('/')[2]!;
const { key } = parseFragment(u.hash)!;
const api = process.env.API_BASE ?? 'http://localhost:8787';
const s = await sodium();
const pub = (await (await fetch(`${api}/v1/public/memories/${memoryId}`)).json()) as {
  status: string; manifestUrl: string; items: { itemId: string; originalUrl: string }[];
};
const manifest = decryptManifest(s, key, new Uint8Array(await (await fetch(new URL(pub.manifestUrl, api))).arrayBuffer()));
console.log(`status=${pub.status} name="${manifest.memoryName}" items=${manifest.items.length}`);
mkdirSync(out!, { recursive: true });
for (const item of manifest.items) {
  const p = pub.items.find((i) => i.itemId === item.itemId)!;
  const plain = decryptBytes(s, key, adFor.original(item.itemId), new Uint8Array(await (await fetch(new URL(p.originalUrl, api))).arrayBuffer()));
  console.log(`  ${item.type} ${item.width}x${item.height} ${item.mime} takenAt=${item.takenAt} size=${plain.length} (manifest says ${item.originalSize})`);
  writeFileSync(join(out!, `${item.takenAt.replace(/[:.]/g, '-')}.jpg`), plain);
}
