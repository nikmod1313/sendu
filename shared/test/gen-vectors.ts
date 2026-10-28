// Regenerates ../test-vectors.json. Only run when the format changes on purpose.
import { writeFileSync } from 'node:fs';
import { encryptBytes, fileAd, sodium, encryptManifest, type Manifest } from '../src/index.ts';
import { patternBytes, type FileVector } from './vectors.ts';

const s = await sodium();
const key = s.from_hex('000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f');
const cases: [string, string, number][] = [
  ['empty', '00000000-0000-4000-8000-000000000001/original', 0],
  ['one-byte', '00000000-0000-4000-8000-000000000001/thumb', 1],
  ['chunk-minus-one', '00000000-0000-4000-8000-000000000002/original', 65535],
  ['exact-chunk', '00000000-0000-4000-8000-000000000003/original', 65536],
  ['chunk-plus-one', '00000000-0000-4000-8000-000000000004/original', 65537],
  ['multi-chunk', '00000000-0000-4000-8000-000000000005/original', 140000],
];
const files: FileVector[] = cases.map(([name, ad, n]) => ({
  name,
  keyHex: s.to_hex(key),
  ad,
  plaintextLength: n,
  ciphertextB64: Buffer.from(encryptBytes(s, key, fileAd(ad), patternBytes(n))).toString('base64'),
}));
const manifest: Manifest = {
  version: 1,
  memoryName: 'Sat 26 Oct',
  createdAt: '2026-10-26T10:00:00.000Z',
  items: [{ itemId: '00000000-0000-4000-8000-000000000005', type: 'photo', takenAt: '2026-10-26T10:01:00.000Z', width: 4000, height: 3000, originalSize: 140000, mime: 'image/jpeg' }],
};
const out = {
  format: 'sendu-secretstream-v1',
  note: 'Decrypt-only vectors: secretstream headers are random, so encryption is not deterministic. Plaintext byte i = (i*31+7) & 0xff.',
  files,
  manifest: { keyHex: s.to_hex(key), json: manifest, ciphertextB64: Buffer.from(encryptManifest(s, key, manifest)).toString('base64') },
};
writeFileSync(new URL('../test-vectors.json', import.meta.url), JSON.stringify(out, null, 1) + '\n');
console.log('wrote test-vectors.json');
