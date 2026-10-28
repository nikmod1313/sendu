export interface Config {
  port: number;
  host: string;
  production: boolean;
  databaseUrl: string | undefined;
  pgliteDir: string | undefined; // undefined = in-memory (tests)
  webOrigins: string[];
  auth: { mode: 'firebase'; projectId: string } | { mode: 'dev' };
  storage:
    | { mode: 'r2'; accountId: string; accessKeyId: string; secretAccessKey: string; bucket: string }
    | { mode: 'local'; dir: string; publicBaseUrl: string; secret: string };
  limits: {
    maxItemsPerMemory: number;
    maxBytesPerMemory: number;
    maxThumbBytes: number;
    publicPerMinute: number;
    authedPerMinute: number;
  };
  ttl: { putSeconds: number; getSeconds: number };
}

const GiB = 1024 ** 3;

function req(env: NodeJS.ProcessEnv, name: string): string {
  const v = env[name];
  if (!v) throw new Error(`missing env ${name}`);
  return v;
}

export function loadConfig(env: NodeJS.ProcessEnv = process.env): Config {
  const production = env.NODE_ENV === 'production';
  const port = Number(env.PORT ?? 8787);
  const authMode = env.AUTH_MODE ?? (production ? 'firebase' : 'dev');
  const storageMode = env.STORAGE ?? (production ? 'r2' : 'local');
  if (production && (authMode === 'dev' || storageMode === 'local')) {
    throw new Error('AUTH_MODE=dev and STORAGE=local are not allowed in production');
  }
  return {
    port,
    host: env.HOST ?? '0.0.0.0',
    production,
    databaseUrl: env.DATABASE_URL || undefined,
    pgliteDir: env.PGLITE_DIR ?? '.data/pglite',
    webOrigins: (env.WEB_ORIGINS ?? 'http://localhost:5173').split(',').map((s) => s.trim()).filter(Boolean),
    auth: authMode === 'firebase' ? { mode: 'firebase', projectId: req(env, 'FIREBASE_PROJECT_ID') } : { mode: 'dev' },
    storage:
      storageMode === 'r2'
        ? {
            mode: 'r2',
            accountId: req(env, 'R2_ACCOUNT_ID'),
            accessKeyId: req(env, 'R2_ACCESS_KEY_ID'),
            secretAccessKey: req(env, 'R2_SECRET_ACCESS_KEY'),
            bucket: req(env, 'R2_BUCKET'),
          }
        : {
            mode: 'local',
            dir: env.LOCAL_BLOB_DIR ?? '.data/blobs',
            publicBaseUrl: (env.PUBLIC_BASE_URL ?? `http://localhost:${port}`).replace(/\/$/, ''),
            secret: env.LOCAL_BLOB_SECRET ?? 'dev-only-secret',
          },
    limits: {
      maxItemsPerMemory: 500,
      maxBytesPerMemory: 2 * GiB,
      maxThumbBytes: 2 * 1024 * 1024,
      publicPerMinute: Number(env.PUBLIC_RATE_PER_MIN ?? 120),
      authedPerMinute: Number(env.AUTHED_RATE_PER_MIN ?? 600),
    },
    ttl: { putSeconds: 600, getSeconds: 900 },
  };
}
