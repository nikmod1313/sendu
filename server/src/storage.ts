import { createHmac, timingSafeEqual } from 'node:crypto';
import { createReadStream, createWriteStream } from 'node:fs';
import { mkdir, rename, rm, stat } from 'node:fs/promises';
import { dirname, join, resolve } from 'node:path';
import { pipeline } from 'node:stream/promises';
import { Transform } from 'node:stream';
import type { FastifyInstance } from 'fastify';
import {
  DeleteObjectsCommand, GetObjectCommand, HeadObjectCommand, ListObjectsV2Command, PutObjectCommand, S3Client,
} from '@aws-sdk/client-s3';
import { getSignedUrl } from '@aws-sdk/s3-request-presigner';

export interface UploadTarget {
  method: 'PUT';
  url: string;
  headers: Record<string, string>;
}

/** Blob storage. Clients only ever touch blobs through short-lived presigned URLs. */
export interface BlobStore {
  presignPut(key: string, size: number, ttlSeconds: number): Promise<UploadTarget>;
  presignGet(key: string, ttlSeconds: number): Promise<string>;
  /** Byte size of a stored blob, or null if missing. */
  size(key: string): Promise<number | null>;
  deletePrefix(prefix: string): Promise<void>;
}

const OCTET = { 'content-type': 'application/octet-stream' };

export class R2Store implements BlobStore {
  private readonly s3: S3Client;
  constructor(private readonly cfg: { accountId: string; accessKeyId: string; secretAccessKey: string; bucket: string }) {
    this.s3 = new S3Client({
      region: 'auto',
      endpoint: `https://${cfg.accountId}.r2.cloudflarestorage.com`,
      credentials: { accessKeyId: cfg.accessKeyId, secretAccessKey: cfg.secretAccessKey },
      // One fixed host (<account>.r2.cloudflarestorage.com) so the viewer's CSP can allow exactly it.
      forcePathStyle: true,
      // Newer SDKs add checksum headers to presigned PUTs by default, which clients can't satisfy.
      requestChecksumCalculation: 'WHEN_REQUIRED',
      responseChecksumValidation: 'WHEN_REQUIRED',
    });
  }

  async presignPut(key: string, size: number, ttl: number): Promise<UploadTarget> {
    const cmd = new PutObjectCommand({ Bucket: this.cfg.bucket, Key: key, ContentLength: size, ContentType: OCTET['content-type'] });
    return { method: 'PUT', url: await getSignedUrl(this.s3, cmd, { expiresIn: ttl }), headers: { ...OCTET } };
  }

  presignGet(key: string, ttl: number): Promise<string> {
    return getSignedUrl(this.s3, new GetObjectCommand({ Bucket: this.cfg.bucket, Key: key }), { expiresIn: ttl });
  }

  async size(key: string): Promise<number | null> {
    try {
      const r = await this.s3.send(new HeadObjectCommand({ Bucket: this.cfg.bucket, Key: key }));
      return r.ContentLength ?? null;
    } catch (e) {
      if ((e as { name?: string }).name === 'NotFound') return null;
      throw e;
    }
  }

  async deletePrefix(prefix: string): Promise<void> {
    let token: string | undefined;
    do {
      const page = await this.s3.send(new ListObjectsV2Command({ Bucket: this.cfg.bucket, Prefix: prefix, ContinuationToken: token }));
      const keys = (page.Contents ?? []).map((o) => ({ Key: o.Key! }));
      if (keys.length) await this.s3.send(new DeleteObjectsCommand({ Bucket: this.cfg.bucket, Delete: { Objects: keys } }));
      token = page.IsTruncated ? page.NextContinuationToken : undefined;
    } while (token);
  }
}

const KEY_RE = /^[A-Za-z0-9_-]+(\/[A-Za-z0-9_-]+)*$/;

/**
 * Local-disk stand-in for R2, for development and tests only. Serves HMAC-signed URLs from this
 * same server at /dev-blob/<key>, with the same expiry semantics as R2 presigned URLs.
 */
export class LocalStore implements BlobStore {
  private readonly root: string;
  constructor(private readonly cfg: { dir: string; publicBaseUrl: string; secret: string }) {
    this.root = resolve(cfg.dir);
  }

  async presignPut(key: string, size: number, ttl: number): Promise<UploadTarget> {
    return { method: 'PUT', url: this.sign('put', key, ttl, size), headers: { ...OCTET } };
  }

  async presignGet(key: string, ttl: number): Promise<string> {
    return this.sign('get', key, ttl, 0);
  }

  async size(key: string): Promise<number | null> {
    try {
      return (await stat(this.path(key))).size;
    } catch {
      return null;
    }
  }

  async deletePrefix(prefix: string): Promise<void> {
    await rm(this.path(prefix.replace(/\/$/, '')), { recursive: true, force: true });
  }

  register(app: FastifyInstance) {
    app.register(async (scope) => {
      // Leave the body as a raw stream; the PUT handler enforces the signed size itself.
      scope.removeAllContentTypeParsers();
      scope.addContentTypeParser('*', (_req, payload, done) => done(null, payload));

      scope.put('/dev-blob/*', async (request, reply) => {
        const key = (request.params as { '*': string })['*'];
        const size = this.verify('put', key, request.query as Record<string, string>);
        if (size === null) return reply.code(403).send({ error: 'bad_signature' });
        if (Number(request.headers['content-length'] ?? -1) !== size) {
          return reply.code(400).send({ error: 'size_mismatch' });
        }
        const dest = this.path(key);
        await mkdir(dirname(dest), { recursive: true });
        const tmp = `${dest}.part-${process.pid}-${Date.now()}`;
        let written = 0;
        const counter = new Transform({
          transform(chunk: Buffer, _enc, cb) {
            written += chunk.length;
            // Drop (but keep draining) anything past the signed size; checked after the stream ends.
            cb(null, written > size ? undefined : chunk);
          },
        });
        try {
          await pipeline(request.raw, counter, createWriteStream(tmp));
        } catch {
          await rm(tmp, { force: true });
          return reply.code(400).send({ error: 'upload_failed' });
        }
        if (written !== size) {
          await rm(tmp, { force: true });
          return reply.code(400).send({ error: 'size_mismatch' });
        }
        await rename(tmp, dest);
        return reply.code(200).send();
      });

      scope.get('/dev-blob/*', async (request, reply) => {
        const key = (request.params as { '*': string })['*'];
        if (this.verify('get', key, request.query as Record<string, string>) === null) {
          return reply.code(403).send({ error: 'bad_signature' });
        }
        const n = await this.size(key);
        if (n === null) return reply.code(404).send({ error: 'not_found' });
        return reply
          .header('content-type', 'application/octet-stream')
          .header('content-length', n)
          .header('cache-control', 'private, max-age=900')
          .send(createReadStream(this.path(key)));
      });
    });
  }

  private path(key: string): string {
    if (!KEY_RE.test(key)) throw new Error('invalid blob key');
    return join(this.root, key);
  }

  private mac(op: string, key: string, exp: number, size: number): string {
    return createHmac('sha256', this.cfg.secret).update(`${op}\n${key}\n${exp}\n${size}`).digest('base64url');
  }

  private sign(op: 'put' | 'get', key: string, ttl: number, size: number): string {
    const exp = Math.floor(Date.now() / 1000) + ttl;
    const q = new URLSearchParams({ exp: String(exp), size: String(size), sig: this.mac(op, key, exp, size) });
    // An empty base gives path-only URLs ("/dev-blob/..."), which work behind any proxy or tunnel address;
    // clients resolve them against the API base they already use.
    return `${this.cfg.publicBaseUrl}/dev-blob/${key}?${q}`;
  }

  /** Returns the signed size if the signature is valid and unexpired, else null. */
  private verify(op: 'put' | 'get', key: string, q: Record<string, string>): number | null {
    if (!KEY_RE.test(key)) return null;
    const exp = Number(q.exp);
    const size = Number(q.size);
    if (!Number.isFinite(exp) || exp < Date.now() / 1000 || !Number.isInteger(size)) return null;
    const want = Buffer.from(this.mac(op, key, exp, size));
    const got = Buffer.from(q.sig ?? '');
    return want.length === got.length && timingSafeEqual(want, got) ? size : null;
  }
}
