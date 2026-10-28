import { randomBytes } from 'node:crypto';

export const MEMORY_ID = '^[A-Za-z0-9_-]{22}$';
export const ITEM_ID = '^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$';

/** 128 random bits, base64url (22 chars). */
export function newMemoryId(): string {
  return randomBytes(16).toString('base64url');
}

export const blobKeys = {
  memoryPrefix: (memoryId: string) => `m/${memoryId}/`,
  itemPrefix: (memoryId: string, itemId: string) => `m/${memoryId}/i/${itemId}/`,
  original: (memoryId: string, itemId: string) => `m/${memoryId}/i/${itemId}/o`,
  thumb: (memoryId: string, itemId: string) => `m/${memoryId}/i/${itemId}/t`,
  manifest: (memoryId: string, version: number) => `m/${memoryId}/manifest/${version}`,
};
