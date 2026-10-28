# Sendu

Share a "memory" (photos + short videos) to WhatsApp in full original quality. Recipients open a link: no install, no login.
Everything is end-to-end encrypted; the server only ever sees ciphertext.

```
shared/         crypto format (CRYPTO.md), TypeScript reference implementation, cross-platform test vectors
server/         Fastify API: memories, items, presigned uploads, public read endpoint
web/            Vite viewer at /m/:memoryId#k=...: decrypts in the browser, grid, full-screen, download all
tools/fake-sender/  CLI that behaves like the phone (encrypt → upload → manifest → link), for testing without Android
android/        Kotlin + Compose app: capture → encrypted buffer → upload → collage + WhatsApp share
```

## Run it locally (no accounts needed)

Local mode uses embedded Postgres (PGlite), a local-disk stand-in for R2 with signed, expiring URLs, and dev auth
(`Bearer dev:<uid>`). Production refuses to start in these modes.

```bash
npm install
npm run dev:server     # API on http://localhost:8787
npm run dev:web        # viewer on http://localhost:5173
```

Then, in a third terminal:

```bash
npm run send -- send --name "Sat 26 Oct" --live /abs/path/a.jpg /abs/path/b.mp4   # prints the share link
npm run send -- add    "<link>" /abs/path/c.jpg      # live viewers see a "1 new photo" chip within 15 s
npm run send -- remove "<link>" 2                    # removes item #2 everywhere
npm run send -- end    "<link>"
npm run send -- delete "<link>"                      # link now shows "isn't available"
```

To open the link on your phone, set `PUBLIC_BASE_URL=http://<mac-lan-ip>:8787` and `WEB_ORIGINS=http://<mac-lan-ip>:5173`
for the server, `VITE_API_BASE=http://<mac-lan-ip>:8787` for the viewer, and `WEB_BASE=http://<mac-lan-ip>:5173`
for the CLI.

## Android

Run the server and viewer on your Mac's LAN address so the phone (or emulator) and browsers can all reach them:

```bash
IP=$(ipconfig getifaddr en0)
PUBLIC_BASE_URL=http://$IP:8787 WEB_ORIGINS=http://$IP:5173 npm run dev:server
VITE_API_BASE=http://$IP:8787 npm run dev:web -- --host 0.0.0.0
cd android && ./gradlew :app:installDebug -Psendu.apiBase=http://$IP:8787 -Psendu.webBase=http://$IP:5173
```

Tests:

```bash
cd android
./gradlew :app:testDebugUnitTest          # crypto vs shared vectors, media filter
./gradlew :app:connectedDebugAndroidTest  # on-device libsodium + Keystore
```

Flow: Start memory → native camera → each capture is copied, stripped of device EXIF (GPS is redacted by Android
because Sendu never holds ACCESS_MEDIA_LOCATION), thumbnailed, encrypted and buffered. After the buffer delay
(Settings: 5 / 10 min / until End) WorkManager uploads ciphertext straight to blob storage and republishes the encrypted
manifest. End → everything flushes → Share builds a collage and opens WhatsApp (or the system share sheet) with the
link. Photos removed, or deleted from the gallery while still buffered, never leave the phone; removing an uploaded
photo deletes it from the server and republishes the manifest.

Camera button (`android/.../overlay`): a small green handle floats beside the phone camera's shutter (opened from
Sendu's "Open camera", its Quick Settings tile, or automatically if Usage access is granted). Swipe it up to pick
people as bubbles (contacts, saved groups, or "WhatsApp group" for WhatsApp's own picker), drag them into the tray,
and start. While live it is a pill with the count; tap it to review/remove and End. After End, a card on top of
WhatsApp opens each chosen chat in turn with the link typed in (official wa.me links). The user always taps send.

Check what a recipient would get, without a browser:

```bash
cd tools/fake-sender && npx tsx src/verify-link.ts "<link>" ./out   # decrypts manifest + originals like the viewer
```

## Tests

```bash
npm test         # crypto vectors + tamper/truncation; API ownership, caps, 404-on-delete, rate limits, signed URLs
npm run typecheck
```

## Deviations from the original spec (deliberate)

- **Item IDs are generated on the device** (UUID v4) and bound into each file's encryption, so a server can't swap files.
  The server validates and stores them.
- **Manifest upload has a confirm step** (`POST /v1/memories/:id/manifest/:version/complete`) so viewers never see a
  manifest that hasn't finished uploading. Versions never move backwards.
- **`thumbCiphertextSize`** is sent with each item so the server can verify both uploads before marking an item ready.
- Extra endpoints: `GET /v1/memories` (home screen) and `DELETE /v1/account`.
- Multipart upload for >8 MB is not built yet. Single presigned PUTs work up to 5 GB on R2; resumable multipart comes
  with the Android upload worker.
