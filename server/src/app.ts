import Fastify, { type FastifyInstance } from 'fastify';
import cors from '@fastify/cors';
import rateLimit from '@fastify/rate-limit';
import type { Config } from './config.ts';
import type { Db } from './db.ts';
import type { BlobStore } from './storage.ts';
import { LocalStore } from './storage.ts';
import type { AuthVerifier } from './auth.ts';
import { memoryRoutes } from './routes/memories.ts';
import { publicRoutes } from './routes/public.ts';

export interface Deps {
  config: Config;
  db: Db;
  store: BlobStore;
  auth: AuthVerifier;
}

export async function buildApp(deps: Deps, opts: { logger?: boolean } = {}): Promise<FastifyInstance> {
  const app = Fastify({ logger: opts.logger ?? false, trustProxy: true });

  await app.register(cors, {
    origin: deps.config.webOrigins,
    methods: ['GET', 'POST', 'PUT', 'DELETE'],
    maxAge: 600,
  });
  // In-memory store for the MVP; pass `redis` here to share limits across instances.
  await app.register(rateLimit, { global: false });

  app.get('/healthz', async () => ({ ok: true }));
  await app.register(memoryRoutes(deps), { prefix: '/v1' });
  await app.register(publicRoutes(deps), { prefix: '/v1/public' });
  if (deps.store instanceof LocalStore) deps.store.register(app);

  return app;
}
