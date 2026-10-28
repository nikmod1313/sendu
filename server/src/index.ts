import { loadConfig } from './config.ts';
import { openDb } from './db.ts';
import { LocalStore, R2Store } from './storage.ts';
import { devVerifier, firebaseVerifier } from './auth.ts';
import { buildApp } from './app.ts';

const config = loadConfig();
const db = await openDb({ databaseUrl: config.databaseUrl, pgliteDir: config.pgliteDir });
const store = config.storage.mode === 'r2' ? new R2Store(config.storage) : new LocalStore(config.storage);
const auth = config.auth.mode === 'firebase' ? await firebaseVerifier(config.auth.projectId) : devVerifier;

const app = await buildApp({ config, db, store, auth }, { logger: true });
await app.listen({ port: config.port, host: config.host });
app.log.info(`auth=${config.auth.mode} storage=${config.storage.mode} db=${config.databaseUrl ? 'postgres' : 'pglite'}`);

for (const sig of ['SIGINT', 'SIGTERM'] as const) {
  process.on(sig, async () => {
    await app.close();
    await db.close();
    process.exit(0);
  });
}
