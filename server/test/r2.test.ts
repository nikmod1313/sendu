import { describe, expect, it } from 'vitest';
import { R2Store } from '../src/storage.ts';

// Presigning is local (no network), so the URL shape can be checked without an R2 account.
describe('R2 presigned URLs', () => {
  const store = new R2Store({ accountId: 'acc123', accessKeyId: 'AKIDEXAMPLE', secretAccessKey: 'secret', bucket: 'sendu-media' });

  it('uses one path-style host and no checksum requirements on uploads', async () => {
    const put = new URL((await store.presignPut('m/abc/i/x/o', 1234, 600)).url);
    expect(put.host).toBe('acc123.r2.cloudflarestorage.com');
    expect(put.pathname).toBe('/sendu-media/m/abc/i/x/o');
    expect(put.searchParams.get('X-Amz-Expires')).toBe('600');
    expect([...put.searchParams.keys()].some((k) => k.toLowerCase().includes('checksum'))).toBe(false);
    expect(put.searchParams.get('X-Amz-SignedHeaders')).toContain('content-length');
  });

  it('signs short-lived downloads on the same host', async () => {
    const get = new URL(await store.presignGet('m/abc/manifest/1', 900));
    expect(get.host).toBe('acc123.r2.cloudflarestorage.com');
    expect(get.searchParams.get('X-Amz-Expires')).toBe('900');
  });
});
