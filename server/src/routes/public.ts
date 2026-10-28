import type { FastifyInstance } from 'fastify';
import type { Deps } from '../app.ts';
import { MEMORY_ID } from './ids.ts';

/** Recipient-facing, unauthenticated. Knowing the memoryId is enough to fetch ciphertext; the key never reaches us. */
export function publicRoutes({ db, store, config }: Deps) {
  return async function (app: FastifyInstance) {
    app.addHook('onRequest', app.rateLimit({ max: config.limits.publicPerMinute, timeWindow: '1 minute' }));

    app.get<{ Params: { id: string } }>(
      '/memories/:id',
      { schema: { params: { type: 'object', required: ['id'], properties: { id: { type: 'string', pattern: MEMORY_ID } } } } },
      async (request, reply) => {
        reply.header('cache-control', 'no-store');
        const memory = (
          await db.query<{ id: string; status: string; manifest_r2_key: string | null; manifest_version: number }>(
            `SELECT id, status, manifest_r2_key, manifest_version FROM memories WHERE id = $1 AND status <> 'deleted'`,
            [request.params.id],
          )
        ).rows[0];
        if (!memory) return reply.code(404).send({ error: 'not_found' });

        const items = (
          await db.query<{ id: string; kind: string; original_r2_key: string; thumb_r2_key: string; ciphertext_size: string; thumb_ciphertext_size: string }>(
            `SELECT id, kind, original_r2_key, thumb_r2_key, ciphertext_size, thumb_ciphertext_size
             FROM memory_items WHERE memory_id = $1 AND status = 'ready' ORDER BY created_at`,
            [memory.id],
          )
        ).rows;

        const ttl = config.ttl.getSeconds;
        return {
          status: memory.status,
          manifestVersion: memory.manifest_version,
          manifestUrl: memory.manifest_r2_key ? await store.presignGet(memory.manifest_r2_key, ttl) : null,
          urlsExpireInSec: ttl,
          items: await Promise.all(
            items.map(async (i) => ({
              itemId: i.id,
              kind: i.kind,
              thumbUrl: await store.presignGet(i.thumb_r2_key, ttl),
              originalUrl: await store.presignGet(i.original_r2_key, ttl),
              ciphertextSize: Number(i.ciphertext_size),
              thumbCiphertextSize: Number(i.thumb_ciphertext_size),
            })),
          ),
        };
      },
    );
  };
}
