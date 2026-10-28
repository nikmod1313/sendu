import type { FastifyInstance, FastifyReply, FastifyRequest } from 'fastify';
import type { Deps } from '../app.ts';
import { blobKeys, ITEM_ID, MEMORY_ID, newMemoryId } from './ids.ts';

interface MemoryRow {
  id: string;
  owner_id: string;
  status: 'live' | 'ended' | 'deleted';
  item_count: number;
  manifest_version: number;
  created_at: Date;
  ended_at: Date | null;
}

interface ItemRow {
  id: string;
  status: 'uploading' | 'ready' | 'deleted';
  ciphertext_size: string | number;
  thumb_ciphertext_size: string | number;
}

declare module 'fastify' {
  interface FastifyRequest {
    userId: string;
  }
}

const idParams = {
  type: 'object',
  required: ['id'],
  properties: { id: { type: 'string', pattern: MEMORY_ID } },
} as const;

const itemParams = {
  type: 'object',
  required: ['id', 'itemId'],
  properties: { id: { type: 'string', pattern: MEMORY_ID }, itemId: { type: 'string', pattern: ITEM_ID } },
} as const;

const notFound = (reply: FastifyReply) => reply.code(404).send({ error: 'not_found' });

export function memoryRoutes({ db, store, auth, config }: Deps) {
  const { limits, ttl } = config;

  return async function (app: FastifyInstance) {
    app.decorateRequest('userId', '');

    app.addHook('onRequest', app.rateLimit({ max: limits.authedPerMinute, timeWindow: '1 minute' }));
    app.addHook('preHandler', async (request: FastifyRequest, reply: FastifyReply) => {
      const m = /^Bearer (.+)$/.exec(request.headers.authorization ?? '');
      const identity = m ? await auth.verify(m[1]!) : null;
      if (!identity) return reply.code(401).send({ error: 'unauthorized' });
      const { rows } = await db.query<{ id: string }>(
        `INSERT INTO users (firebase_uid, phone) VALUES ($1, $2)
         ON CONFLICT (firebase_uid) DO UPDATE SET phone = COALESCE(EXCLUDED.phone, users.phone)
         RETURNING id`,
        [identity.uid, identity.phone ?? null],
      );
      request.userId = rows[0]!.id;
    });

    /** Owned, non-deleted memory or null. Unknown, deleted and other people's memories all look the same. */
    async function ownedMemory(request: FastifyRequest, id: string): Promise<MemoryRow | null> {
      const { rows } = await db.query<MemoryRow>(
        `SELECT * FROM memories WHERE id = $1 AND owner_id = $2 AND status <> 'deleted'`,
        [id, request.userId],
      );
      return rows[0] ?? null;
    }

    async function recount(memoryId: string) {
      await db.query(
        `UPDATE memories SET item_count = (SELECT count(*) FROM memory_items WHERE memory_id = $1 AND status = 'ready') WHERE id = $1`,
        [memoryId],
      );
    }

    app.get('/memories', async (request) => {
      const { rows } = await db.query<MemoryRow>(
        `SELECT * FROM memories WHERE owner_id = $1 AND status <> 'deleted' ORDER BY created_at DESC LIMIT 200`,
        [request.userId],
      );
      return {
        memories: rows.map((m) => ({
          memoryId: m.id, status: m.status, itemCount: m.item_count, manifestVersion: m.manifest_version,
          createdAt: m.created_at, endedAt: m.ended_at,
        })),
      };
    });

    app.post('/memories', async (request, reply) => {
      const id = newMemoryId();
      await db.query(`INSERT INTO memories (id, owner_id, status) VALUES ($1, $2, 'live')`, [id, request.userId]);
      return reply.code(201).send({ memoryId: id });
    });

    app.post<{ Params: { id: string }; Body: { itemId: string; kind: 'photo' | 'video'; ciphertextSize: number; thumbCiphertextSize: number } }>(
      '/memories/:id/items',
      {
        schema: {
          params: idParams,
          body: {
            type: 'object',
            additionalProperties: false,
            required: ['itemId', 'kind', 'ciphertextSize', 'thumbCiphertextSize'],
            properties: {
              itemId: { type: 'string', pattern: ITEM_ID },
              kind: { type: 'string', enum: ['photo', 'video'] },
              ciphertextSize: { type: 'integer', minimum: 41, maximum: limits.maxBytesPerMemory },
              thumbCiphertextSize: { type: 'integer', minimum: 41, maximum: limits.maxThumbBytes },
            },
          },
        },
      },
      async (request, reply) => {
        const { id } = request.params;
        const { itemId, kind, ciphertextSize, thumbCiphertextSize } = request.body;
        const memory = await ownedMemory(request, id);
        if (!memory) return notFound(reply);

        const existing = (await db.query<ItemRow & { memory_id: string }>(`SELECT * FROM memory_items WHERE id = $1`, [itemId])).rows[0];
        if (existing && existing.memory_id !== id) return reply.code(409).send({ error: 'item_id_taken' });
        if (existing?.status === 'ready') return { itemId, alreadyComplete: true };
        if (existing?.status === 'deleted') return reply.code(409).send({ error: 'item_deleted' });

        if (!existing) {
          const { rows } = await db.query<{ n: string; bytes: string | null }>(
            `SELECT count(*) AS n, sum(ciphertext_size + thumb_ciphertext_size) AS bytes
             FROM memory_items WHERE memory_id = $1 AND status <> 'deleted'`,
            [id],
          );
          const n = Number(rows[0]!.n);
          const bytes = Number(rows[0]!.bytes ?? 0);
          if (n >= limits.maxItemsPerMemory) return reply.code(413).send({ error: 'too_many_items' });
          if (bytes + ciphertextSize + thumbCiphertextSize > limits.maxBytesPerMemory) {
            return reply.code(413).send({ error: 'memory_too_large' });
          }
          await db.query(
            `INSERT INTO memory_items (id, memory_id, kind, original_r2_key, thumb_r2_key, ciphertext_size, thumb_ciphertext_size, status)
             VALUES ($1, $2, $3, $4, $5, $6, $7, 'uploading')`,
            [itemId, id, kind, blobKeys.original(id, itemId), blobKeys.thumb(id, itemId), ciphertextSize, thumbCiphertextSize],
          );
        } else if (Number(existing.ciphertext_size) !== ciphertextSize || Number(existing.thumb_ciphertext_size) !== thumbCiphertextSize) {
          return reply.code(409).send({ error: 'size_changed' });
        }

        return {
          itemId,
          alreadyComplete: false,
          originalUpload: await store.presignPut(blobKeys.original(id, itemId), ciphertextSize, ttl.putSeconds),
          thumbUpload: await store.presignPut(blobKeys.thumb(id, itemId), thumbCiphertextSize, ttl.putSeconds),
        };
      },
    );

    app.post<{ Params: { id: string; itemId: string } }>(
      '/memories/:id/items/:itemId/complete',
      { schema: { params: itemParams } },
      async (request, reply) => {
        const { id, itemId } = request.params;
        if (!(await ownedMemory(request, id))) return notFound(reply);
        const item = (await db.query<ItemRow>(`SELECT * FROM memory_items WHERE id = $1 AND memory_id = $2 AND status <> 'deleted'`, [itemId, id])).rows[0];
        if (!item) return notFound(reply);
        if (item.status === 'ready') return { status: 'ready' };
        const [o, t] = await Promise.all([store.size(blobKeys.original(id, itemId)), store.size(blobKeys.thumb(id, itemId))]);
        if (o !== Number(item.ciphertext_size) || t !== Number(item.thumb_ciphertext_size)) {
          return reply.code(409).send({ error: 'upload_incomplete' });
        }
        await db.query(`UPDATE memory_items SET status = 'ready' WHERE id = $1`, [itemId]);
        await recount(id);
        return { status: 'ready' };
      },
    );

    app.post<{ Params: { id: string }; Body: { ciphertextSize: number } }>(
      '/memories/:id/manifest',
      {
        schema: {
          params: idParams,
          body: {
            type: 'object',
            additionalProperties: false,
            required: ['ciphertextSize'],
            properties: { ciphertextSize: { type: 'integer', minimum: 41, maximum: 8 * 1024 * 1024 } },
          },
        },
      },
      async (request, reply) => {
        const memory = await ownedMemory(request, request.params.id);
        if (!memory) return notFound(reply);
        const version = memory.manifest_version + 1;
        return {
          version,
          upload: await store.presignPut(blobKeys.manifest(memory.id, version), request.body.ciphertextSize, ttl.putSeconds),
        };
      },
    );

    app.post<{ Params: { id: string; version: number } }>(
      '/memories/:id/manifest/:version/complete',
      {
        schema: {
          params: {
            type: 'object',
            required: ['id', 'version'],
            properties: { id: { type: 'string', pattern: MEMORY_ID }, version: { type: 'integer', minimum: 1 } },
          },
        },
      },
      async (request, reply) => {
        const { id, version } = request.params;
        const memory = await ownedMemory(request, id);
        if (!memory) return notFound(reply);
        const key = blobKeys.manifest(id, version);
        if ((await store.size(key)) === null) return reply.code(409).send({ error: 'upload_incomplete' });
        // Never move backwards: a late retry of an older version must not hide newer items.
        await db.query(
          `UPDATE memories SET manifest_version = $2, manifest_r2_key = $3 WHERE id = $1 AND manifest_version < $2`,
          [id, version, key],
        );
        return { manifestVersion: Math.max(version, memory.manifest_version) };
      },
    );

    app.post<{ Params: { id: string } }>('/memories/:id/end', { schema: { params: idParams } }, async (request, reply) => {
      const memory = await ownedMemory(request, request.params.id);
      if (!memory) return notFound(reply);
      await db.query(`UPDATE memories SET status = 'ended', ended_at = COALESCE(ended_at, now()) WHERE id = $1`, [memory.id]);
      return { status: 'ended' };
    });

    app.delete<{ Params: { id: string } }>('/memories/:id', { schema: { params: idParams } }, async (request, reply) => {
      const memory = await ownedMemory(request, request.params.id);
      if (!memory) return notFound(reply);
      await store.deletePrefix(blobKeys.memoryPrefix(memory.id));
      await db.query(`UPDATE memory_items SET status = 'deleted' WHERE memory_id = $1`, [memory.id]);
      await db.query(
        `UPDATE memories SET status = 'deleted', item_count = 0, manifest_r2_key = NULL WHERE id = $1`,
        [memory.id],
      );
      return reply.code(204).send();
    });

    app.delete<{ Params: { id: string; itemId: string } }>(
      '/memories/:id/items/:itemId',
      { schema: { params: itemParams } },
      async (request, reply) => {
        const { id, itemId } = request.params;
        if (!(await ownedMemory(request, id))) return notFound(reply);
        const { rows } = await db.query(
          `UPDATE memory_items SET status = 'deleted' WHERE id = $1 AND memory_id = $2 AND status <> 'deleted' RETURNING id`,
          [itemId, id],
        );
        if (!rows.length) return notFound(reply);
        await store.deletePrefix(blobKeys.itemPrefix(id, itemId));
        await recount(id);
        return reply.code(204).send();
      },
    );

    app.delete('/account', async (request, reply) => {
      const { rows } = await db.query<{ id: string }>(`SELECT id FROM memories WHERE owner_id = $1`, [request.userId]);
      for (const m of rows) await store.deletePrefix(blobKeys.memoryPrefix(m.id));
      await db.query(`DELETE FROM users WHERE id = $1`, [request.userId]);
      return reply.code(204).send();
    });
  };
}
