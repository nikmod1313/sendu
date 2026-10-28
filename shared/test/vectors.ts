export interface FileVector {
  name: string;
  keyHex: string;
  ad: string; // fileId passed to fileAd()
  plaintextLength: number; // plaintext byte i = (i * 31 + 7) & 0xff
  ciphertextB64: string;
}

export function patternBytes(n: number): Uint8Array {
  const out = new Uint8Array(n);
  for (let i = 0; i < n; i++) out[i] = (i * 31 + 7) & 0xff;
  return out;
}
