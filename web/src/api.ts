import { StreamDecryptor, type Sodium } from '@sendu/crypto';

export const API_BASE = (import.meta.env.VITE_API_BASE as string | undefined) ?? 'http://localhost:8787';

export interface PublicItem {
  itemId: string;
  kind: 'photo' | 'video';
  thumbUrl: string;
  originalUrl: string;
  ciphertextSize: number;
  thumbCiphertextSize: number;
}

export interface PublicMemory {
  status: 'live' | 'ended';
  manifestVersion: number;
  manifestUrl: string | null;
  urlsExpireInSec: number;
  items: PublicItem[];
}

export class NotFoundError extends Error {}

export async function fetchPublic(memoryId: string): Promise<PublicMemory> {
  // Note: only the memoryId is sent. The key lives in location.hash and never leaves this page.
  const r = await fetch(`${API_BASE}/v1/public/memories/${encodeURIComponent(memoryId)}`, {
    credentials: 'omit',
    referrerPolicy: 'no-referrer',
    cache: 'no-store',
  });
  if (r.status === 404 || r.status === 400) throw new NotFoundError();
  if (!r.ok) throw new Error(`api ${r.status}`);
  return (await r.json()) as PublicMemory;
}

export class ExpiredUrlError extends Error {}

/**
 * Streams ciphertext from a presigned URL and decrypts as it arrives. Calls onPlain for each
 * plaintext chunk (in order) and onProgress with ciphertext bytes received.
 */
export async function fetchDecrypt(
  s: Sodium,
  url: string,
  key: Uint8Array,
  ad: Uint8Array,
  onPlain: (chunk: Uint8Array) => void,
  onProgress?: (received: number) => void,
  signal?: AbortSignal,
): Promise<void> {
  const r = await fetch(url, { credentials: 'omit', referrerPolicy: 'no-referrer', signal });
  if (r.status === 403) throw new ExpiredUrlError();
  if (!r.ok || !r.body) throw new Error(`blob ${r.status}`);
  const d = new StreamDecryptor(s, key, ad);
  const reader = r.body.getReader();
  let received = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    received += value.length;
    onProgress?.(received);
    for (const p of d.push(value)) onPlain(p);
  }
  for (const p of d.finish()) onPlain(p);
}

/** Convenience: fetch, decrypt and return a Blob. */
export async function fetchDecryptBlob(
  s: Sodium, url: string, key: Uint8Array, ad: Uint8Array, mime: string,
  onProgress?: (received: number) => void, signal?: AbortSignal,
): Promise<Blob> {
  const parts: BlobPart[] = [];
  await fetchDecrypt(s, url, key, ad, (c) => parts.push(c as Uint8Array<ArrayBuffer>), onProgress, signal);
  return new Blob(parts, { type: mime });
}

export async function fetchBytes(url: string): Promise<Uint8Array> {
  const r = await fetch(url, { credentials: 'omit', referrerPolicy: 'no-referrer' });
  if (r.status === 403) throw new ExpiredUrlError();
  if (!r.ok) throw new Error(`blob ${r.status}`);
  return new Uint8Array(await r.arrayBuffer());
}
