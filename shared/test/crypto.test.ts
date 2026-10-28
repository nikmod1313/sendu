import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import {
  ciphertextSize, decryptBytes, decryptManifest, DecryptError, encryptBytes, fileAd, generateKey,
  parseFragment, buildLink, sodium, StreamDecryptor, CHUNK_SIZE, concat,
} from '../src/index.ts';
import { patternBytes, type FileVector } from './vectors.ts';

const vectors = JSON.parse(readFileSync(new URL('../test-vectors.json', import.meta.url), 'utf8')) as {
  files: FileVector[];
  manifest: { keyHex: string; json: unknown; ciphertextB64: string };
};
const b64 = (s: string) => new Uint8Array(Buffer.from(s, 'base64'));

describe('shared test vectors', () => {
  for (const v of vectors.files) {
    it(`decrypts ${v.name}`, async () => {
      const s = await sodium();
      const ct = b64(v.ciphertextB64);
      expect(ct.length).toBe(ciphertextSize(v.plaintextLength));
      expect(decryptBytes(s, s.from_hex(v.keyHex), fileAd(v.ad), ct)).toEqual(patternBytes(v.plaintextLength));
    });
  }
  it('decrypts the manifest vector', async () => {
    const s = await sodium();
    expect(decryptManifest(s, s.from_hex(vectors.manifest.keyHex), b64(vectors.manifest.ciphertextB64))).toEqual(vectors.manifest.json);
  });
});

describe('tamper resistance', () => {
  it('fails when any single byte is flipped', async () => {
    const s = await sodium();
    const v = vectors.files.find((f) => f.name === 'multi-chunk')!;
    const ct = b64(v.ciphertextB64);
    for (const pos of [0, 23, 24, 100, CHUNK_SIZE + 40, ct.length - 1]) {
      const bad = ct.slice();
      bad[pos]! ^= 0x01;
      expect(() => decryptBytes(s, s.from_hex(v.keyHex), fileAd(v.ad), bad)).toThrow(DecryptError);
    }
  });
  it('fails with the wrong associated data (swapped file)', async () => {
    const s = await sodium();
    const v = vectors.files.find((f) => f.name === 'one-byte')!;
    expect(() => decryptBytes(s, s.from_hex(v.keyHex), fileAd('other/thumb'), b64(v.ciphertextB64))).toThrow(DecryptError);
  });
  it('fails when the final chunk is cut off', async () => {
    const s = await sodium();
    const v = vectors.files.find((f) => f.name === 'multi-chunk')!;
    const ct = b64(v.ciphertextB64);
    const truncated = ct.subarray(0, 24 + 2 * (CHUNK_SIZE + 17));
    expect(() => decryptBytes(s, s.from_hex(v.keyHex), fileAd(v.ad), truncated)).toThrow(/truncated/);
  });
  it('fails with the wrong key', async () => {
    const s = await sodium();
    const v = vectors.files[0]!;
    expect(() => decryptBytes(s, generateKey(s), fileAd(v.ad), b64(v.ciphertextB64))).toThrow(DecryptError);
  });
});

describe('streaming', () => {
  it('round-trips when fed in odd-sized network pieces', async () => {
    const s = await sodium();
    const key = generateKey(s);
    const pt = patternBytes(300_001);
    const ct = encryptBytes(s, key, fileAd('x'), pt);
    const d = new StreamDecryptor(s, key, fileAd('x'));
    const parts: Uint8Array[] = [];
    for (let i = 0; i < ct.length; i += 7777) parts.push(...d.push(ct.subarray(i, i + 7777)));
    parts.push(...d.finish());
    expect(concat(parts)).toEqual(pt);
  });
});

describe('links', () => {
  it('round-trips the key through the fragment', async () => {
    const s = await sodium();
    const key = generateKey(s);
    const link = buildLink('https://sendu.app/', 'abc', key);
    expect(link.startsWith('https://sendu.app/m/abc#k=')).toBe(true);
    expect(parseFragment(new URL(link).hash)?.key).toEqual(key);
  });
  it('rejects missing, short or wrong-version keys', () => {
    expect(parseFragment('')).toBeNull();
    expect(parseFragment('#k=AAAA&v=1')).toBeNull();
    expect(parseFragment('#k=' + 'A'.repeat(43) + '&v=2')).toBeNull();
  });
});
