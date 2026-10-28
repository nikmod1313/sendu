// Sendu file encryption, format v1. See ../CRYPTO.md.
import _sodium from 'libsodium-wrappers-sumo';

export type Sodium = typeof _sodium;

export const FORMAT_VERSION = 1;
export const CHUNK_SIZE = 64 * 1024;
export const HEADER_BYTES = 24;
export const ABYTES = 17;
export const KEY_BYTES = 32;

let sodiumReady: Promise<Sodium> | null = null;

export function sodium(): Promise<Sodium> {
  sodiumReady ??= _sodium.ready.then(() => _sodium);
  return sodiumReady;
}

/** Exact ciphertext size for a plaintext of `plainLen` bytes. */
export function ciphertextSize(plainLen: number): number {
  const chunks = Math.max(1, Math.ceil(plainLen / CHUNK_SIZE));
  return HEADER_BYTES + plainLen + chunks * ABYTES;
}

/** Associated data bound to every chunk, so files cannot be swapped for one another. */
export function fileAd(fileId: string): Uint8Array {
  return new TextEncoder().encode(`sendu/v1/${fileId}`);
}

export const adFor = {
  original: (itemId: string) => fileAd(`${itemId}/original`),
  thumb: (itemId: string) => fileAd(`${itemId}/thumb`),
  manifest: () => fileAd('manifest'),
};

export function generateKey(s: Sodium): Uint8Array {
  return s.randombytes_buf(KEY_BYTES);
}

/** Streaming encryptor. Push CHUNK_SIZE pieces; the last piece (any size, may be empty) with final=true. */
export class Encryptor {
  readonly header: Uint8Array;
  private readonly state: unknown;
  private done = false;

  constructor(
    private readonly s: Sodium,
    key: Uint8Array,
    private readonly ad: Uint8Array,
  ) {
    const r = s.crypto_secretstream_xchacha20poly1305_init_push(key);
    this.state = r.state;
    this.header = r.header;
  }

  push(chunk: Uint8Array, final: boolean): Uint8Array {
    if (this.done) throw new Error('encryptor already finalized');
    if (!final && chunk.length !== CHUNK_SIZE) throw new Error('non-final chunk must be exactly CHUNK_SIZE');
    if (chunk.length > CHUNK_SIZE) throw new Error('chunk too large');
    const tag = final
      ? this.s.crypto_secretstream_xchacha20poly1305_TAG_FINAL
      : this.s.crypto_secretstream_xchacha20poly1305_TAG_MESSAGE;
    this.done = final;
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    return this.s.crypto_secretstream_xchacha20poly1305_push(this.state as any, chunk, this.ad, tag);
  }
}

export function encryptBytes(s: Sodium, key: Uint8Array, ad: Uint8Array, plaintext: Uint8Array): Uint8Array {
  const enc = new Encryptor(s, key, ad);
  const out = new Uint8Array(ciphertextSize(plaintext.length));
  out.set(enc.header, 0);
  let o = HEADER_BYTES;
  let i = 0;
  do {
    const end = Math.min(i + CHUNK_SIZE, plaintext.length);
    const final = end === plaintext.length;
    const c = enc.push(plaintext.subarray(i, end), final);
    out.set(c, o);
    o += c.length;
    i = end;
    if (final) break;
  } while (true);
  return out;
}

export class DecryptError extends Error {
  override name = 'DecryptError';
}

/**
 * Streaming decryptor: feed arbitrary-sized network pieces to push(), collect plaintext,
 * then call finish(). Throws DecryptError on any tampering or truncation.
 */
export class StreamDecryptor {
  private state: unknown = null;
  private buf = new Uint8Array(0);
  private sawFinal = false;
  private static readonly FULL = CHUNK_SIZE + ABYTES;

  constructor(
    private readonly s: Sodium,
    private readonly key: Uint8Array,
    private readonly ad: Uint8Array,
  ) {}

  push(piece: Uint8Array): Uint8Array[] {
    this.append(piece);
    const out: Uint8Array[] = [];
    if (this.state === null) {
      if (this.buf.length < HEADER_BYTES) return out;
      try {
        this.state = this.s.crypto_secretstream_xchacha20poly1305_init_pull(this.buf.subarray(0, HEADER_BYTES), this.key);
      } catch {
        throw new DecryptError('bad header');
      }
      this.buf = this.buf.slice(HEADER_BYTES);
    }
    // Full-size chunks decrypt as soon as they arrive; a shorter trailing chunk waits for finish().
    while (this.buf.length >= StreamDecryptor.FULL) {
      out.push(this.pull(this.buf.subarray(0, StreamDecryptor.FULL)));
      this.buf = this.buf.slice(StreamDecryptor.FULL);
    }
    return out;
  }

  finish(): Uint8Array[] {
    const out: Uint8Array[] = [];
    if (this.state === null) throw new DecryptError('truncated: no header');
    if (this.buf.length > 0) {
      out.push(this.pull(this.buf));
      this.buf = new Uint8Array(0);
    }
    if (!this.sawFinal) throw new DecryptError('truncated: missing final chunk');
    return out;
  }

  private pull(c: Uint8Array): Uint8Array {
    if (this.sawFinal) throw new DecryptError('data after final chunk');
    if (c.length < ABYTES) throw new DecryptError('chunk too short');
    let r: { message: Uint8Array; tag: number } | false;
    try {
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      r = this.s.crypto_secretstream_xchacha20poly1305_pull(this.state as any, c, this.ad) as typeof r;
    } catch {
      throw new DecryptError('authentication failed');
    }
    if (!r) throw new DecryptError('authentication failed');
    if (r.tag === this.s.crypto_secretstream_xchacha20poly1305_TAG_FINAL) this.sawFinal = true;
    else if (r.tag !== this.s.crypto_secretstream_xchacha20poly1305_TAG_MESSAGE) throw new DecryptError('unexpected tag');
    return r.message;
  }

  private append(piece: Uint8Array) {
    if (this.buf.length === 0) {
      this.buf = piece.slice();
      return;
    }
    const n = new Uint8Array(this.buf.length + piece.length);
    n.set(this.buf, 0);
    n.set(piece, this.buf.length);
    this.buf = n;
  }
}

export function decryptBytes(s: Sodium, key: Uint8Array, ad: Uint8Array, ciphertext: Uint8Array): Uint8Array {
  const d = new StreamDecryptor(s, key, ad);
  return concat([...d.push(ciphertext), ...d.finish()]);
}

export function concat(parts: Uint8Array[]): Uint8Array {
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let o = 0;
  for (const p of parts) {
    out.set(p, o);
    o += p.length;
  }
  return out;
}

// ---- encoding & links ----

export function toB64url(bytes: Uint8Array): string {
  let bin = '';
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function fromB64url(s: string): Uint8Array {
  if (!/^[A-Za-z0-9_-]*$/.test(s)) throw new Error('invalid base64url');
  const b64 = s.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (s.length % 4)) % 4);
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export function buildLink(webBase: string, memoryId: string, key: Uint8Array): string {
  return `${webBase.replace(/\/$/, '')}/m/${memoryId}#k=${toB64url(key)}&v=${FORMAT_VERSION}`;
}

/** Parses "#k=...&v=1". Returns null if missing or malformed. */
export function parseFragment(hash: string): { key: Uint8Array } | null {
  const params = new URLSearchParams(hash.replace(/^#/, ''));
  const k = params.get('k');
  if (!k || params.get('v') !== String(FORMAT_VERSION)) return null;
  try {
    const key = fromB64url(k);
    return key.length === KEY_BYTES ? { key } : null;
  } catch {
    return null;
  }
}

// ---- manifest ----

export interface ManifestItem {
  itemId: string;
  type: 'photo' | 'video';
  takenAt: string; // ISO 8601
  width: number;
  height: number;
  durationSec?: number;
  originalSize: number; // plaintext bytes
  mime: string;
  caption?: string;
}

export interface Manifest {
  version: number;
  memoryName: string;
  createdAt: string;
  items: ManifestItem[];
}

export function encryptManifest(s: Sodium, key: Uint8Array, m: Manifest): Uint8Array {
  return encryptBytes(s, key, adFor.manifest(), new TextEncoder().encode(JSON.stringify(m)));
}

export function decryptManifest(s: Sodium, key: Uint8Array, ciphertext: Uint8Array): Manifest {
  const m = JSON.parse(new TextDecoder().decode(decryptBytes(s, key, adFor.manifest(), ciphertext))) as Manifest;
  if (typeof m.version !== 'number' || !Array.isArray(m.items)) throw new DecryptError('bad manifest');
  return m;
}
