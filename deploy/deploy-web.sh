#!/usr/bin/env bash
# Builds the viewer for production and uploads it to Cloudflare Pages (project "sendu").
# Usage: VITE_API_BASE=https://<railway-domain> BLOB_ORIGIN=https://<account-id>.r2.cloudflarestorage.com deploy/deploy-web.sh
set -euo pipefail
: "${VITE_API_BASE:?set VITE_API_BASE to the Railway API URL}"
: "${BLOB_ORIGIN:?set BLOB_ORIGIN to https://<account-id>.r2.cloudflarestorage.com}"
cd "$(dirname "$0")/.."
npm run build -w web
grep -q "$BLOB_ORIGIN" web/dist/_headers || { echo "CSP is missing the blob origin"; exit 1; }
npx --yes wrangler@4 pages deploy web/dist --project-name sendu --branch main --commit-dirty=true
