# Deploying Sendu

Four services, about 45 minutes the first time. You do the account steps (logins, cards, secret keys stay with you);
Claude runs the build/deploy commands once your command-line tools are logged in.

| Piece | Service | Cost to start |
|---|---|---|
| API server + Postgres | Railway | Hobby plan (small monthly fee) |
| Encrypted photo storage | Cloudflare R2 | Free tier, then per GB stored; no download fees |
| Web viewer | Cloudflare Pages | Free |
| Sender login (phone + SMS code) | Firebase Auth | Blaze (pay as you go): you pay per SMS sent |

Do the steps in order; each one ends with what to send back in chat. **Never paste secret keys into the chat.**

---

## 1. Firebase: phone login (10 min)

1. Go to <https://console.firebase.google.com> → **Create a project** → name it `sendu`.
   When asked about Google Analytics, **turn it off** (Sendu has no analytics).
2. Left menu **Build → Authentication → Get started → Sign-in method → Phone → Enable → Save**.
3. Phone sign-in sends real SMS, which needs the **Blaze** plan: bottom-left **Upgrade** → Blaze.
   Then set a budget alert (Google Cloud billing → Budgets) so a bug can't surprise you.
4. **Authentication → Settings → SMS region policy → Allow** only the countries you'll launch in. This blocks SMS abuse.
5. Free testing: **Sign-in method → Phone → Phone numbers for testing** → add e.g. `+91 99999 00001` with code `123456`.
   Test numbers never send a real SMS.
6. **Project settings** (gear) → **Your apps → Android**:
   - Package name: `app.sendu`
   - Then on the app's card, **Add fingerprint** twice (these are this Mac's debug signing key):
     - SHA-1: `35:56:25:32:B0:8F:74:F2:C0:E1:CB:28:5E:AD:AD:A5:26:7C:C6:ED`
     - SHA-256: `70:2D:A4:F8:1C:C6:E1:10:8E:7E:34:9E:1B:6F:B3:56:99:FF:52:9B:0F:39:B8:50:17:E6:47:0D:17:FE:3F:76`
7. Download **google-services.json** and put it at `Desktop/sendu/android/app/google-services.json`.
   It is git-ignored; never commit it.

**Send back:** your Firebase **Project ID** (Project settings → General). It's not secret.

## 2. Cloudflare R2: photo storage (10 min)

1. <https://dash.cloudflare.com> → **R2 Object Storage** → enable it (asks for a card; the free tier still applies).
2. **Create bucket** → name `sendu-media` → location Automatic → Create. Leave public access **off**:
   every read and write goes through short-lived signed URLs.
3. **R2 → Manage API tokens → Create API token**:
   - Permissions: **Object Read & Write**
   - Specify bucket: **sendu-media** only
   - Create, then copy **Access Key ID** and **Secret Access Key** somewhere safe (shown once). You'll paste them
     into Railway in step 3, nowhere else.
4. Note your **Account ID** (R2 overview page, right side).

**Send back:** the **Account ID** only. It's not secret, and it goes into the viewer's security policy.

## 3. Railway: API server + database (10 min)

1. Sign up at <https://railway.com> and pick the Hobby plan.
2. In Terminal:
   ```bash
   brew install railway
   railway login
   ```
   A browser opens; approve it.

**Send back:** "Railway logged in". Claude then creates the project, adds Postgres, sets the non-secret variables
(see `server/.env.production.example`), deploys, and gives you the API URL.

3. When Claude says so, open the Railway dashboard → project **sendu** → **server** service → **Variables** and add:
   - `R2_ACCESS_KEY_ID` = the Access Key ID from step 2
   - `R2_SECRET_ACCESS_KEY` = the Secret Access Key from step 2

   Railway redeploys by itself.

## 4. Cloudflare Pages: the web viewer (5 min)

1. In Terminal: `npx wrangler@4 login` and approve it in the browser.

**Send back:** "Wrangler logged in". Claude deploys the viewer and gives you its URL (e.g. `https://sendu.pages.dev`).

2. When Claude says so: Cloudflare dashboard → **R2 → sendu-media → Settings → CORS policy → Add/Edit** → paste the
   JSON Claude gives you (it's `deploy/r2-cors.json` with your viewer URL). This lets the viewer read the encrypted files.

## 5. New APK

Claude builds an APK pointing at the deployed API and viewer, with phone login switched on. Install it over the old one.

## 6. Check it works (on your phone, off Wi-Fi)

- [ ] Sign in with your test number (`+91 99999 00001` / `123456`), then once with your real number.
- [ ] Start memory → take 3 photos → remove one → End → Share → send to yourself on WhatsApp.
- [ ] Open the link on another phone **on mobile data**: grid loads, full-screen works, Download all gives a zip.
- [ ] Delete the memory in the app → the link says "This memory isn't available".
- [ ] Settings → Delete account works and returns you to the login screen.

## Later

- **Your own domain** (e.g. `sendu.app`): add it to Pages (viewer) and Railway (`api.sendu.app`), then rebuild the APK
  and update `WEB_ORIGINS`, the R2 CORS policy and `BLOB_ORIGIN`. Old `pages.dev` links keep working.
- **Release signing** (Phase 10): the Play Store build uses its own key; its SHA fingerprints must be added in Firebase too.
