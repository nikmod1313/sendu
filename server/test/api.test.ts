import { afterAll, beforeEach, describe, expect, it } from 'vitest';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import type { FastifyInstance } from 'fastify';
import { buildApp } from '../src/app.ts';
import { loadConfig, type Config } from '../src/config.ts';
import { openDb, type Db } from '../src/db.ts';
import { LocalStore } from '../src/storage.ts';
import { devVerifier } from '../src/auth.ts';

const dirs: string[] = [];
afterAll(() => dirs.forEach((d) => rmSync(d, { recursive: true, force: true })));

async function setup(overrides: Partial<Config['limits']> = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'sendu-test-'));
  dirs.push(dir);
  const base = loadConfig({ PUBLIC_BASE_URL: 'http://localhost' } as NodeJS.ProcessEnv);
  const config: Config = {
    ...base,
    storage: { mode: 'local', dir, publicBaseUrl: 'http://localhost', secret: 's' },
    limits: { ...base.limits, ...overrides },
  };
  const db: Db = await openDb({ pgliteDir: undefined });
  const store = new LocalStore(config.storage as { dir: string; publicBaseUrl: string; secret: string });
  const app = await buildApp({ config, db, store, auth: devVerifier });
  return { app, db };
}

const as = (uid: string) => ({ authorization: `Bearer dev:${uid}` });

async function createMemory(app: FastifyInstance, uid = 'alice'): Promise<string> {
  const r = await app.inject({ method: 'POST', url: '/v1/memories', headers: as(uid) });
  expect(r.statusCode).toBe(201);
  return r.json().memoryId;
}

/** Uploads an item through the presigned URLs exactly like a client would. */
async function uploadItem(app: FastifyInstance, memoryId: string, uid = 'alice', size = 100) {
  const itemId = randomUUID();
  const r = await app.inject({
    method: 'POST', url: `/v1/memories/${memoryId}/items`, headers: as(uid),
    payload: { itemId, kind: 'photo', ciphertextSize: size, thumbCiphertextSize: 50 },
  });
  expect(r.statusCode).toBe(200);
  const { originalUpload, thumbUpload } = r.json();
  for (const [u, n] of [[originalUpload, size], [thumbUpload, 50]] as const) {
    const url = new URL(u.url);
    const put = await app.inject({ method: 'PUT', url: url.pathname + url.search, headers: u.headers, payload: Buffer.alloc(n, 7) });
    expect(put.statusCode).toBe(200);
  }
  const c = await app.inject({ method: 'POST', url: `/v1/memories/${memoryId}/items/${itemId}/complete`, headers: as(uid) });
  expect(c.statusCode).toBe(200);
  return itemId;
}

describe('auth', () => {
  it('rejects requests without a valid token', async () => {
    const { app } = await setup();
    expect((await app.inject({ method: 'POST', url: '/v1/memories' })).statusCode).toBe(401);
    expect((await app.inject({ method: 'POST', url: '/v1/memories', headers: { authorization: 'Bearer nope' } })).statusCode).toBe(401);
  });
});

describe('ownership', () => {
  it("returns 404 for every action on someone else's memory", async () => {
    const { app } = await setup();
    const id = await createMemory(app, 'alice');
    const itemId = await uploadItem(app, id, 'alice');
    const bob = as('bob');
    const calls = [
      { method: 'POST', url: `/v1/memories/${id}/items`, payload: { itemId: randomUUID(), kind: 'photo', ciphertextSize: 100, thumbCiphertextSize: 50 } },
      { method: 'POST', url: `/v1/memories/${id}/items/${itemId}/complete` },
      { method: 'POST', url: `/v1/memories/${id}/manifest`, payload: { ciphertextSize: 100 } },
      { method: 'POST', url: `/v1/memories/${id}/end` },
      { method: 'DELETE', url: `/v1/memories/${id}/items/${itemId}` },
      { method: 'DELETE', url: `/v1/memories/${id}` },
    ] as const;
    for (const c of calls) {
      const r = await app.inject({ ...c, headers: bob });
      expect(r.statusCode, `${c.method} ${c.url}`).toBe(404);
    }
    const pub = await app.inject({ method: 'GET', url: `/v1/public/memories/${id}` });
    expect(pub.json().items).toHaveLength(1);
  });

  it("does not list other users' memories", async () => {
    const { app } = await setup();
    await createMemory(app, 'alice');
    const r = await app.inject({ method: 'GET', url: '/v1/memories', headers: as('bob') });
    expect(r.json().memories).toHaveLength(0);
  });
});

describe('upload flow', () => {
  it('refuses to complete an item whose ciphertext was not fully uploaded', async () => {
    const { app } = await setup();
    const id = await createMemory(app);
    const itemId = randomUUID();
    await app.inject({ method: 'POST', url: `/v1/memories/${id}/items`, headers: as('alice'), payload: { itemId, kind: 'photo', ciphertextSize: 100, thumbCiphertextSize: 50 } });
    const r = await app.inject({ method: 'POST', url: `/v1/memories/${id}/items/${itemId}/complete`, headers: as('alice') });
    expect(r.statusCode).toBe(409);
  });

  it('is idempotent when the client retries item creation after a crash', async () => {
    const { app } = await setup();
    const id = await createMemory(app);
    const itemId = await uploadItem(app, id);
    const r = await app.inject({ method: 'POST', url: `/v1/memories/${id}/items`, headers: as('alice'), payload: { itemId, kind: 'photo', ciphertextSize: 100, thumbCiphertextSize: 50 } });
    expect(r.json()).toEqual({ itemId, alreadyComplete: true });
    const pub = await app.inject({ method: 'GET', url: `/v1/public/memories/${id}` });
    expect(pub.json().items).toHaveLength(1);
  });

  it('rejects an upload larger than the signed size', async () => {
    const { app } = await setup();
    const id = await createMemory(app);
    const r = await app.inject({ method: 'POST', url: `/v1/memories/${id}/items`, headers: as('alice'), payload: { itemId: randomUUID(), kind: 'photo', ciphertextSize: 100, thumbCiphertextSize: 50 } });
    const u = new URL(r.json().originalUpload.url);
    const put = await app.inject({ method: 'PUT', url: u.pathname + u.search, headers: { 'content-type': 'application/octet-stream' }, payload: Buffer.alloc(101) });
    expect(put.statusCode).toBe(400);
  });

  it('publishes the manifest only after it is uploaded, and never rolls back', async () => {
    const { app } = await setup();
    const id = await createMemory(app);
    const pubBefore = await app.inject({ method: 'GET', url: `/v1/public/memories/${id}` });
    expect(pubBefore.json().manifestUrl).toBeNull();
    const versions: number[] = [];
    for (let i = 0; i < 2; i++) {
      const m = (await app.inject({ method: 'POST', url: `/v1/memories/${id}/manifest`, headers: as('alice'), payload: { ciphertextSize: 60 } })).json();
      const u = new URL(m.upload.url);
      await app.inject({ method: 'PUT', url: u.pathname + u.search, headers: m.upload.headers, payload: Buffer.alloc(60) });
      await app.inject({ method: 'POST', url: `/v1/memories/${id}/manifest/${m.version}/complete`, headers: as('alice') });
      versions.push(m.version);
    }
    expect(versions).toEqual([1, 2]);
    const late = await app.inject({ method: 'POST', url: `/v1/memories/${id}/manifest/1/complete`, headers: as('alice') });
    expect(late.json().manifestVersion).toBe(2);
    expect((await app.inject({ method: 'GET', url: `/v1/public/memories/${id}` })).json().manifestVersion).toBe(2);
  });
});

describe('caps', () => {
  it('enforces the per-memory item cap', async () => {
    const { app } = await setup({ maxItemsPerMemory: 2 });
    const id = await createMemory(app);
    await uploadItem(app, id);
    await uploadItem(app, id);
    const r = await app.inject({ method: 'POST', url: `/v1/memories/${id}/items`, headers: as('alice'), payload: { itemId: randomUUID(), kind: 'photo', ciphertextSize: 100, thumbCiphertextSize: 50 } });
    expect(r.statusCode).toBe(413);
  });

  it('enforces the per-memory byte cap', async () => {
    const { app } = await setup({ maxBytesPerMemory: 1000 });
    const id = await createMemory(app);
    await uploadItem(app, id, 'alice', 800);
    const r = await app.inject({ method: 'POST', url: `/v1/memories/${id}/items`, headers: as('alice'), payload: { itemId: randomUUID(), kind: 'photo', ciphertextSize: 200, thumbCiphertextSize: 50 } });
    expect(r.statusCode).toBe(413);
  });
});

describe('deletion', () => {
  it('returns 404 publicly and to the owner once a memory is deleted, and removes blobs', async () => {
    const { app } = await setup();
    const id = await createMemory(app);
    await uploadItem(app, id);
    const before = (await app.inject({ method: 'GET', url: `/v1/public/memories/${id}` })).json();
    const thumb = new URL(before.items[0].thumbUrl);
    expect((await app.inject({ method: 'GET', url: thumb.pathname + thumb.search })).statusCode).toBe(200);

    expect((await app.inject({ method: 'DELETE', url: `/v1/memories/${id}`, headers: as('alice') })).statusCode).toBe(204);
    expect((await app.inject({ method: 'GET', url: `/v1/public/memories/${id}` })).statusCode).toBe(404);
    expect((await app.inject({ method: 'POST', url: `/v1/memories/${id}/end`, headers: as('alice') })).statusCode).toBe(404);
    expect((await app.inject({ method: 'GET', url: thumb.pathname + thumb.search })).statusCode).toBe(404);
  });

  it('returns 404 for unknown memories', async () => {
    const { app } = await setup();
    expect((await app.inject({ method: 'GET', url: '/v1/public/memories/AAAAAAAAAAAAAAAAAAAAAA' })).statusCode).toBe(404);
    expect((await app.inject({ method: 'GET', url: '/v1/public/memories/short' })).statusCode).toBe(400);
  });

  it('hides a deleted item from the public listing', async () => {
    const { app } = await setup();
    const id = await createMemory(app);
    const a = await uploadItem(app, id);
    await uploadItem(app, id);
    await app.inject({ method: 'DELETE', url: `/v1/memories/${id}/items/${a}`, headers: as('alice') });
    const pub = (await app.inject({ method: 'GET', url: `/v1/public/memories/${id}` })).json();
    expect(pub.items.map((i: { itemId: string }) => i.itemId)).not.toContain(a);
    expect(pub.items).toHaveLength(1);
  });
});

describe('signed blob URLs', () => {
  it('rejects a tampered signature', async () => {
    const { app } = await setup();
    const id = await createMemory(app);
    await uploadItem(app, id);
    const pub = (await app.inject({ method: 'GET', url: `/v1/public/memories/${id}` })).json();
    const u = new URL(pub.items[0].originalUrl);
    u.searchParams.set('sig', 'x' + u.searchParams.get('sig')!.slice(1));
    expect((await app.inject({ method: 'GET', url: u.pathname + u.search })).statusCode).toBe(403);
  });
});

describe('rate limits', () => {
  it('limits public lookups per IP', async () => {
    const { app } = await setup({ publicPerMinute: 3 });
    const codes: number[] = [];
    for (let i = 0; i < 5; i++) codes.push((await app.inject({ method: 'GET', url: '/v1/public/memories/AAAAAAAAAAAAAAAAAAAAAA' })).statusCode);
    expect(codes).toEqual([404, 404, 404, 429, 429]);
  });
});
