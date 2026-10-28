import { defineConfig, loadEnv, type Plugin } from 'vite';
import { writeFileSync } from 'node:fs';
import { resolve } from 'node:path';

/** Writes Cloudflare Pages _headers with a CSP that allows only our API and blob origins. */
function securityHeaders(apiBase: string, blobOrigin: string): Plugin {
  const connect = ["'self'", new URL(apiBase).origin, blobOrigin].filter(Boolean).join(' ');
  const csp = [
    "default-src 'none'",
    "script-src 'self' 'wasm-unsafe-eval'",
    "style-src 'self'",
    "img-src 'self' blob:",
    "media-src 'self' blob:",
    `connect-src ${connect}`,
    "manifest-src 'self'",
    "base-uri 'none'",
    "form-action 'none'",
    "frame-ancestors 'none'",
  ].join('; ');
  return {
    name: 'sendu-security-headers',
    apply: 'build',
    closeBundle() {
      writeFileSync(
        resolve(__dirname, 'dist/_headers'),
        `/*\n  Content-Security-Policy: ${csp}\n  Referrer-Policy: no-referrer\n  X-Content-Type-Options: nosniff\n  X-Frame-Options: DENY\n  Permissions-Policy: camera=(), microphone=(), geolocation=()\n`,
      );
    },
  };
}

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, __dirname, '');
  const apiBase = env.VITE_API_BASE || 'http://localhost:8787';
  return {
    plugins: [securityHeaders(apiBase, env.BLOB_ORIGIN || '')],
    server: {
      port: 5173,
      host: true,
      fs: { allow: ['..'] },
      // Single-address mode for tunnels (VITE_API_BASE=""): the dev server forwards API and blob calls to the
      // local API, so one public URL serves everything.
      proxy: { '/v1': 'http://localhost:8787', '/dev-blob': 'http://localhost:8787' },
      allowedHosts: ['.trycloudflare.com'],
    },
    build: { target: 'es2022' },
  };
});
