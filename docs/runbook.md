# HunarSetu pilot runbook

For the person operating the pilot: the backend, the app in `frontend/` (served by Vercel) and the photo bucket. Backend settings are environment variables; a change takes effect on restart. Admin calls need an admin access token (`POST /api/v1/auth/login`). Generate every secret with `openssl rand -hex 32`, and keep a copy in a password manager, away from the database backups.

## Real participants: only on a `pilot` deployment

**Only a deployment with the `pilot` profile may hold real participants.** Every default is open: without `pilot` the marketplace reads are public, anyone can register as a customer, the demo customers and workers are seeded, and `db/pilot`'s clean-up of the demo rows never runs. The host profile (`vm`, `railway`) carries host settings only, so it does not protect anyone by itself.

- `deploy/vm/` (Oracle VM, any VPS, the home computer) runs `SPRING_PROFILES_ACTIVE=vm,pilot`, set in `deploy/vm/docker-compose.yml`. Do not override it in `.env`.
- On any other host, set the host profile **and** `pilot`, e.g. `SPRING_PROFILES_ACTIVE=railway,pilot`.
- `prod` (the public demo, an in-memory database) must never hold real participants.
- After every deploy, including every `./scripts/deploy.sh` run, do the [pilot switches check](#pilot-switches-check-after-every-deploy).

## Before the dry run

- Create the photo bucket, apply the database grant and pass the restore drill (below).
- Freeze each trade's version-1 [practical-test list](#practical-test-lists).
- Onboard **at least two mentors per trade**, then the workers. A mentor never assesses their own capture, so with one mentor some items get no assessor.
- Onboard a worker in two calls: `POST /api/v1/workers` (the listing), then `POST /api/v1/admin/workers` (login, consent, supervisor). Write down the `userId` and `workerProfileId` in the reply. On a `pilot` server the marketplace is closed, so only an admin can read any listing. The listing's name (and pincode, if it has one) is publicly readable only on a server whose marketplace is public, and there only while the listing is still pending its link (between the two calls, or after an onboarding that failed halfway); a linked listing is shown to admins only. Still create pilot listings **without a pincode**, in case a listing is left pending on such a server.
- Logins are limited to 5 requests per 15 minutes per IP address. Phones behind one Wi-Fi or hotspot share that limit; raise `RATE_LIMIT_MAX_REQUESTS` for a group session (see [Backend deployment checklist](#backend-deployment-checklist)).

## Photo storage (Cloudflare R2)

1. Create a **private** bucket (no public access).
2. Add a CORS policy so the app can upload and show photos. `AllowedOrigins` is the Vercel production URL (add any other app origin you use, such as a Preview URL), exact, with no trailing slash:
   `[{"AllowedOrigins":["https://<vercel-production-url>"],"AllowedMethods":["PUT","GET"],"AllowedHeaders":["content-type"],"MaxAgeSeconds":3600}]`
3. Create an R2 API token with *Object Read & Write* on this bucket only.
4. Set `MEDIA_S3_ENDPOINT` (`https://<account-id>.r2.cloudflarestorage.com`), `MEDIA_S3_BUCKET`, `MEDIA_S3_ACCESS_KEY_ID`, `MEDIA_S3_SECRET_ACCESS_KEY`, and run the `vm,pilot` profiles ([Oracle VM set-up](deploy-oracle.md)) or `railway,pilot` on Railway (the host profiles set `MEDIA_STORE=s3`; elsewhere set it yourself, and always add `pilot`).
5. Set the app's `NEXT_PUBLIC_MEDIA_ORIGIN` to the origin of `MEDIA_S3_ENDPOINT` (see [Frontend on Vercel](#frontend-on-vercel)). The backend signs **path-style** URLs (`https://<account-id>.r2.cloudflarestorage.com/<bucket>/evidence/...`), not bucket-subdomain ones, so the origin has no bucket name in it.

**Leftover uploads.** An upload URL lives 5 minutes and can be used again after the photo was submitted, recreating the original `evidence/{e}/{m}` (which may still carry GPS data). **Do not add a lifecycle expiry rule on `evidence/`**: rules match by prefix, and the verified photos (`evidence/{e}/{m}/verified`) share it, so they would be deleted too. Instead, weekly, list the originals that sit beside a verified copy:

```bash
export AWS_ACCESS_KEY_ID=$MEDIA_S3_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY=$MEDIA_S3_SECRET_ACCESS_KEY AWS_DEFAULT_REGION=${MEDIA_S3_REGION:-auto}
aws s3api list-objects-v2 --endpoint-url "$MEDIA_S3_ENDPOINT" --bucket "$MEDIA_S3_BUCKET" \
  --prefix evidence/ --query 'Contents[].[Key]' --output text > keys.txt
sed -n 's|/verified$||p' keys.txt | grep -Fx -f - keys.txt
```

Delete each key printed with `aws s3api delete-object` (same endpoint and bucket, `--key`). Never delete a key ending in `/verified`. An original with no verified copy may be a draft still waiting to be submitted.

**Photos of withdrawn items.** Withdrawing an item deletes its photos, but an upload URL issued before the withdrawal can still land afterwards. This happens when a draft is replaced by a newer upload for the same booking from another phone. Weekly, with the same `keys.txt`, list every key of a withdrawn item, `/verified` copies included, and delete them all:

```bash
cd ~/handymanhub/deploy/vm && docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N "$MYSQL_DATABASE"' \
  <<<"SELECT id FROM evidence WHERE status = 'WITHDRAWN';" | sed 's|^|evidence/|; s|$|/|' > withdrawn.txt
grep -F -f withdrawn.txt keys.txt
```

Every key printed belongs to a withdrawn item: delete it, `/verified` copies included. (On another host, run the `SELECT` in its MySQL console.)

## Database grant (production)

The audit log must be append-only for the application: `SELECT` and `INSERT` on `audit_events`, never `UPDATE` or `DELETE`. MySQL cannot subtract one table from a database-wide grant (and the database root user cannot be restricted), so use two users:

- A **migration user** with all privileges on `<db>`, set as `SPRING_FLYWAY_USER` / `SPRING_FLYWAY_PASSWORD`.
- An **application user** with table grants only (on Railway, deployed with `railway,pilot`: `MYSQLUSER` / `MYSQLPASSWORD`).

On the Oracle VM set-up this is automatic: `deploy/vm/` creates both users, and `scripts/deploy.sh` runs `scripts/grant-app-user.sh` after every migration, new tables included. The manual steps below are for other hosts.

Start the app once so the migrations create the tables (it fails to start if the application user has no grants yet), then run the statements this query prints:

```sql
SELECT CONCAT('GRANT SELECT, INSERT', IF(table_name = 'audit_events', '', ', UPDATE, DELETE'),
              ' ON `', table_schema, '`.`', table_name, '` TO ''<app user>''@''%'';')
FROM information_schema.tables
WHERE table_schema = '<db>' AND table_name <> 'flyway_schema_history';
```

For `audit_events` this gives `GRANT SELECT, INSERT ON <db>.audit_events TO '<app user>'`. Check with `SHOW GRANTS FOR '<app user>'@'%'`. **After a release that adds a table, run it again**, or the app will not start.

## Backup and restore

On the Oracle VM set-up, `deploy/vm/scripts/backup.sh` does this nightly (encrypted, to a separate R2 bucket) and `scripts/restore.sh` restores a backup into a scratch database for the drill, or into the live one; see [deploy-oracle.md](deploy-oracle.md). Elsewhere: back up MySQL at least daily (`mysqldump --single-transaction --routines --triggers <db> > backup.sql`, as the migration user with `--no-tablespaces`, or your host's backups). On the VM set-up photos are only in R2: a database backup does not contain them, and deleted photos cannot be restored. On the home set-up ([deploy-home.md](deploy-home.md)) the nightly backup also copies every photo off-site, and a deleted photo can be restored for 30 days.

To restore: stop the app; create an empty database; `mysql <db> < backup.sql`; apply the grant above; start the app. It must start cleanly (it checks the schema). Then **repeat every consent withdrawal made since the backup** — the restore brings that personal data back. Keep a list of withdrawals (date, `workerProfileId`) outside the database for this.

**Restore drill, before onboarding:** restore the latest backup into a scratch database, start an app against it with `MEDIA_STORE=memory` (so it cannot touch real photos), log in as admin, compare `SELECT COUNT(*)` for `users`, `evidence`, `assessments` and `audit_events` with the source, then drop the scratch database. Note the date and how long it took.

## Access and browser settings

| Variable | Default | What it does |
|---|---|---|
| `APP_CORS_ALLOWED_ORIGINS` | `http://localhost:3000` | Web origins that may call the API from a browser, comma-separated and exact (scheme, host and port; no path, no wildcards). Set it to the Vercel production URL, `APP_CORS_ALLOWED_ORIGINS=https://<vercel-production-url>`, or the browser refuses every call. Add a Preview URL after a comma if you use one against this backend. To use Swagger UI's "Try it out" behind a TLS proxy, add the API's own origin too. |
| `JWT_EXPIRATION` | `900000` | Access token lifetime in milliseconds (15 minutes). A value already set on the host overrides the default, so remove an old `86400000`. |

## Frontend on Vercel

The app is a static export: plain files, no Next.js server. Creating the Vercel project is owner work.

The build settings and headers are committed in [`frontend/vercel.json`](../frontend/vercel.json): Framework Preset Other (`"framework": null`, so Vercel publishes `out/` exactly as the build leaves it), install `npm ci`, build `npm run build`, output `out`, and the headers below. Vercel reads that file from the project's root directory, so set in the dashboard:

| Setting | Value |
|---|---|
| Root Directory | `frontend` |
| Node.js version | 22 (what CI uses) |
| Production Branch | `main` |

Leave the build, output and install fields alone: `vercel.json` overrides them.

`npm run build` is `next build` followed by `node scripts/build-sw.mjs`, which writes the service worker to `out/sw.js`. A bare `next build` gives an app without a service worker, which then cannot open offline.

**Environment variables**, set for **Production and Preview** both. They are read at build time, so a change needs a redeploy:

| Variable | Value |
|---|---|
| `NEXT_PUBLIC_API_BASE_URL` | The backend's URL, e.g. `https://<backend-host>`, with no trailing slash. |
| `NEXT_PUBLIC_MEDIA_ORIGIN` | The origin of the presigned photo URLs: the origin of `MEDIA_S3_ENDPOINT`, `https://<account-id>.r2.cloudflarestorage.com`. The backend signs path-style URLs, so the bucket name is not in the host. |
| `NEXT_PUBLIC_PASSPORT_ENABLED` | Leave unset (off) for the pilot. Only `true` shows workers the "My passport" link and page; any other value is off. **Keep it off until a consent version covers sharing a passport outside the pilot**, and turn it on together with the backend's `app.passport.enabled`. |
| `NEXT_PUBLIC_BOOKINGS_ENABLED` | Leave unset (off) for the pilot. Only `true` shows workers the "My bookings" and "Add photos from a finished job" links on their home screen; any other value is off. |
| `NEXT_PUBLIC_VERIFY_ORIGIN` | The **production** app's origin, e.g. `https://<app-domain>`, with no path and no trailing slash. Every passport QR code points at `<this>/verify/#<passport>`. Use the production origin for Preview too, never a preview URL: a printed or shared QR code must still open after the preview is gone. |
| `NEXT_PUBLIC_PASSPORT_KEYS` | Optional; leave unset for the pilot. The JSON that `GET /api/v1/passport/keys` answers, built into `/verify/` so that a phone that has never been online with the app can still check a passport's signature offline. Phones fetch and keep the keys anyway, so without it only a first, offline check shows "can't check yet". After a key rotation, update it and redeploy. A production build ignores the public RFC 8032 test key (kid `If4x36FU`) in it, as in every key list. |
| `NEXT_PUBLIC_PASSPORT_ALLOW_TEST_KEY` | **Never set it on Vercel.** Only the e2e build (`frontend/playwright.config.ts`) sets it to `true`, so that its production build trusts the e2e stack's public RFC 8032 test key. |

The build refuses to run without `NEXT_PUBLIC_MEDIA_ORIGIN` or `NEXT_PUBLIC_VERIFY_ORIGIN` when it is a production build (`VERCEL_ENV=production`) or the API is not on `localhost`. Without the media origin the page's Content-Security-Policy would block every photo upload and preview, and the phones would keep the photos waiting as if offline. Without the verify origin each passport link would point at whatever address the worker opened the app on. The build also refuses a verify origin that has a path, query or fragment, or that is plain `http:`; plain `http://localhost` or `http://127.0.0.1` is accepted only in a local build (the API on `localhost` and not `VERCEL_ENV=production`), as for the media origin.

**Headers**, from `frontend/vercel.json`:

- `/sw.js`: `Cache-Control: no-cache`. The service worker must be revalidated on every check, or phones keep an old app version.
- Every path: `Content-Security-Policy: frame-ancestors 'none'; base-uri 'self'; form-action 'self'`. `frame-ancestors` cannot be set by the `<meta>` Content-Security-Policy the pages already carry; only a header can stop the app being framed. The browser applies both policies, so this header adds to the page's policy and loosens nothing.

**Every file the service worker saves must answer 200, not a redirect.** One failure aborts its install, and the app then does not work offline. Do not turn on Vercel's `trailingSlash` or `cleanUrls` redirects: the pages are saved under `/login/`, `/worker/` and so on.

**Preview deployments.** A Preview URL can only talk to the backend and the bucket if its exact origin is in `APP_CORS_ALLOWED_ORIGINS` and in the R2 CORS rule. Each preview deployment has its own URL; use the branch's stable preview URL if you want previews against the pilot backend, or leave previews unconnected.

**Smoke test after every production deploy:**

1. Log in on a phone as a test worker (not a pilot participant).

   **Keep the test worker out of the research data.** Its captures are real evidence on the pilot server, so it would appear in `competency.csv` and `ratings.csv`, and its photos take a real mentor's time. Before the first real participant is enrolled, withdraw the test worker's consent ([Consent withdrawal](#consent-withdrawal)); for smoke tests after that, use a test worker in a trade with no participants, or skip the capture steps and keep the [pilot switches check](#pilot-switches-check-after-every-deploy).
2. Capture one task with one photo. "Sending" (भेजने की स्थिति) must reach "Nothing is waiting to be sent" (भेजने के लिए कुछ बाकी नहीं है।).
3. On the server the item is `SUBMITTED` (`SELECT id, status FROM evidence WHERE worker_profile_id = <id> ORDER BY server_received_at DESC LIMIT 1;`), and the supervising mentor's queue shows it with its photo.
4. `/sw.js` answers 200 with `Cache-Control: no-cache`, and every saved file answers 200. This prints any that do not:

```bash
APP=https://<vercel-production-url>
curl -sSI "$APP/sw.js" | grep -i -e '^HTTP' -e '^cache-control'
curl -fsS "$APP/sw.js" | sed -n 's/^self\.__PRECACHE = \(.*\);$/\1/p' |
  python3 -c 'import json, sys; print("\n".join(e["url"] for e in json.load(sys.stdin)))' |
  while read -r url; do
    code=$(curl -s -o /dev/null -w '%{http_code}' "$APP$url")
    [ "$code" = 200 ] || echo "$code $url"
  done
```

A deploy that sends the evidence calls to the wrong place must be caught here: the phone treats a 404 or 405 from those endpoints as a permanent refusal and marks the item failed, and a failed item can only be deleted.

## Backend deployment checklist

Two hosting guides use the Compose stack and scripts in [`deploy/vm/`](../deploy/vm/): a cloud VM ([deploy-oracle.md](deploy-oracle.md), Oracle Always Free or any VPS) and a home computer with Tailscale Funnel and local photo storage ([deploy-home.md](deploy-home.md), no card needed). Everything below applies there too; `deploy/vm/.env.example` lists the same variables.

- `APP_CORS_ALLOWED_ORIGINS=https://<vercel-production-url>` (comma-separated if a Preview URL is used too). See [Access and browser settings](#access-and-browser-settings).
- **Remove any `JWT_EXPIRATION` left on the host.** It overrides the 15-minute access token the app is built for.
- Secrets, each generated with `openssl rand -hex 32` and kept in a password manager:
  - `JWT_SECRET`: rotate it if it was ever shared or used by an older deployment (see [Rotating secrets](#rotating-secrets)).
  - `AUDIT_PSEUDONYM_KEY`: required; the app does not start without it.
  - `PILOT_EXPORT_KEY`: without it the export screen's downloads answer 503 "not configured"; everything else works.
  - `MEDIA_S3_ENDPOINT`, `MEDIA_S3_BUCKET`, `MEDIA_S3_ACCESS_KEY_ID`, `MEDIA_S3_SECRET_ACCESS_KEY` (see [Photo storage](#photo-storage-cloudflare-r2)).
- **Rate limits**, per IP address and per 15-minute window (`RATE_LIMIT_WINDOW_MINUTES`, default 15). Phones behind one Wi-Fi, hotspot or carrier NAT share them:
  - Login, PIN login and register share one limit, default 5: `RATE_LIMIT_MAX_REQUESTS` (property `rate-limit.max-requests`). For a pilot site where everyone logs in over one connection, raise it for the session, e.g. `RATE_LIMIT_MAX_REQUESTS=30`, and set it back afterwards. PIN login also locks an account after 5 wrong PINs, whatever this limit is.
  - Token renewal (`POST /api/v1/auth/refresh`) has its own limit, default 60: `RATE_LIMIT_REFRESH_MAX_REQUESTS` (property `rate-limit.refresh-max-requests`). The access token is kept only in memory, so a phone renews each time the app is opened or a page is reloaded, and again about every 15 minutes while in use. 60 is therefore 60 renewals per 15 minutes from one IP, not 60 phones: a group of 10 phones on one hotspot that each open the app a few times in 15 minutes can reach it. Raise it for such a session, e.g. `RATE_LIMIT_REFRESH_MAX_REQUESTS=300`. Renewals never use up the login limit.
  - Both variable names were checked against a running jar: with `RATE_LIMIT_MAX_REQUESTS=2` the third PIN login answered 429, and with `RATE_LIMIT_REFRESH_MAX_REQUESTS=3` the fourth renewal did.
- **After every backend deploy, check that clients are told apart.** The limits are per client IP, which the backend reads through its host's proxy (`server.forward-headers-strategy: native` in the `vm` and `railway` host profiles, each deployed with `,pilot`, and in the `prod` demo profile: Tomcat's `RemoteIpValve` takes the client address from `X-Forwarded-For`, but only across proxy hops it trusts). If the host's edge proxy is not trusted, every request seems to come from the proxy, and the whole pilot shares one login bucket of 5. From a laptop on one network (say Wi-Fi), then from another (say tethered to a phone's mobile data):

  ```bash
  curl -s -o /dev/null -D - -X POST -H 'Content-Type: application/json' \
    -d '{"phone":"9000000000","pin":"000000"}' https://<backend-host>/api/v1/auth/pin-login |
    grep -i '^x-ratelimit-remaining'
  ```

  Run it twice on the first network (`4`, then `3`), then once on the second. The second network must start again at `4`. If it carries on at `2`, both networks look like one client: find the address the backend sees (when it answers 429 it logs `Rate limit exceeded for IP=<address>`), and set `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` (property `server.tomcat.remoteip.internal-proxies`, a regular expression) to the default private ranges plus that proxy's address range, then redeploy and check again. The default (Spring Boot 3.3.6) trusts `10.x`, `192.168.x`, `169.254.x`, `127.x`, `100.64–127.x`, `172.16–31.x` and the IPv6 loopback. **Never set it to match everything (`.*`)**: the valve would then trust every hop, and a client could choose its own IP by sending `X-Forwarded-For`, escaping the limit. The variable name was checked against a running jar (prod profile): with `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` set to the `10.x` range only, requests from `127.0.0.1` with different `X-Forwarded-For` values shared one bucket, where by default they had one each. Each check uses one login attempt per run from that network; the phone number need not exist.

### Pilot switches check (after every deploy)

Do this after every backend deploy, every `./scripts/deploy.sh` run included (`--no-pull --no-build` too: it recreates the container from `.env`). If any step gives a different answer, the server is not protecting participants: stop onboarding and fix the profiles first (see [Real participants](#real-participants-only-on-a-pilot-deployment)).

1. **The startup line.** The backend logs the four switches once at startup:

   ```bash
   cd ~/handymanhub/deploy/vm && docker compose logs backend | grep 'Pilot switches' | tail -1
   ```

   It must read `Pilot switches: marketplace public=false, registration enabled=false, demo seed=false, passport enabled=false, booking evidence enabled=false (profiles: vm,pilot)`. (Elsewhere, search the host's log for `Pilot switches`.)

2. **The marketplace is closed to anonymous callers** (401):

   ```bash
   API=https://<API_DOMAIN>
   curl -s -o /dev/null -w '%{http_code}\n' "$API/api/v1/workers"
   ```

3. **...and to workers** (403). Log in as the **test worker** from the smoke test, or a test assessor (never a participant; this uses one of the 5 logins per 15 minutes from your IP). **Never create a test mentor in a pilot trade:** evidence goes to the least-loaded mentor of its trade, so a new test mentor would be given real participants' items first, and they would sit overdue. Steps 1 and 2 already show whether the marketplace is closed, so skip this step if you have no test worker:

   ```bash
   TOKEN=$(curl -s -X POST -H 'Content-Type: application/json' \
     -d '{"phone":"<test worker phone>","pin":"<their PIN>"}' "$API/api/v1/auth/pin-login" |
     python3 -c 'import json, sys; print(json.load(sys.stdin)["token"])')
   curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $TOKEN" "$API/api/v1/workers"
   ```

4. **Self-registration is closed** (403 with `"message":"Registration is closed"`). The body must be valid, or the answer is a 400 that proves nothing. It also uses one login attempt:

   ```bash
   curl -s -w '\n%{http_code}\n' -X POST -H 'Content-Type: application/json' \
     -d '{"name":"Switch Check","email":"switch-check@example.invalid","password":"not-a-real-password"}' \
     "$API/api/v1/auth/register"
   ```

   A `201` means registration is **open** and has just made an account: delete it (`DELETE FROM refresh_tokens WHERE user_id = (SELECT id FROM users WHERE email = 'switch-check@example.invalid'); DELETE FROM users WHERE email = 'switch-check@example.invalid'; DELETE FROM customers WHERE email = 'switch-check@example.invalid';`) once the profiles are fixed.

5. **No demo customers** (0). The five V7 seed customers, and the demo customer that the seed adds to an empty database (`9876501234`):

   ```bash
   cd ~/handymanhub/deploy/vm && docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N "$MYSQL_DATABASE"' <<'SQL'
   SELECT COUNT(*) FROM customers
   WHERE phone IN ('9811223344', '9822334455', '9833445566', '9844556677', '9855667788', '9876501234');
   SQL
   ```

   On another host, run the `SELECT` in its MySQL console. A non-zero count means `db/pilot` did not run (the `pilot` profile is missing) or the demo seed did. A real customer could, rarely, share one of these numbers: check the names before deleting anything.

6. **Passports are off** (404). Every passport endpoint answers 404 on the pilot; the keys endpoint needs no login:

   ```bash
   curl -s -o /dev/null -w '%{http_code}\n' "$API/api/v1/passport/keys"
   ```

   A `200` means `app.passport.enabled` is on: the `pilot` profile is missing or overridden. Fix it before anything else.

7. **The frontend's passport switch is off.** In Vercel, Project → Settings → Environment Variables: `NEXT_PUBLIC_PASSPORT_ENABLED` must be **unset** for Production and Preview (only `true` turns it on, but leave it unset). `NEXT_PUBLIC_PASSPORT_ALLOW_TEST_KEY` must be unset too. After any change there, redeploy: the values are built in. On a worker's phone, the home screen then has no "My passport" link.

`NEXT_PUBLIC_VERIFY_ORIGIN` must also be listed in the backend's `APP_CORS_ALLOWED_ORIGINS`, or every passport scan shows "can't check yet" once passports are on: `/verify/` calls the backend's keys and status endpoints from that origin.

## Rotating secrets

| Secret | Effect |
|---|---|
| `JWT_SECRET` | All access tokens stop working at once. Refresh tokens still work, so users get new tokens or log in again. To sign everyone out, also run `UPDATE refresh_tokens SET revoked = TRUE;`. |
| `AUDIT_PSEUDONYM_KEY` | Workers get new pseudonyms in audit rows from then on; old rows keep the old ones and can no longer be linked to new ones. Rotate only if it leaked, and record the date. |
| `PILOT_EXPORT_KEY` | **Every** pseudonym in the research export changes, so earlier exports no longer join with later ones. Set it once (`openssl rand -hex 32`) and keep it for the whole study. A short or guessable key lets anyone holding a CSV work out who is who. |
| R2 keys | Create a new token, update the two variables, restart, check an upload, then delete the old token. URLs signed with the old token stop working; the phone requests new ones. |
| `PASSPORT_SIGNING_KEY` / `PASSPORT_PUBLIC_KEY` | See [Passport keys](#passport-keys): retire the old public key with a `not-after`, so passports already shown keep verifying. |

## Passport keys

A skill passport is signed with an Ed25519 key pair; anyone checks it against the public keys at `GET /api/v1/passport/keys`. The token itself is never stored, only whether each passport is still current.

**Passports are off on the pilot server.** The `pilot` profile sets `app.passport.enabled: false`, and every passport endpoint answers 404 (the startup line says `passport enabled=false`). Turn it on there only once a consent version covers sharing a passport outside the pilot. That consent must say that the passport goes to anyone the worker shows it to, and that a shared passport cannot be recalled, only marked "not current" online. Consent v1 does not cover this: its "Who sees it" names only the pilot team, mentors and assessors. Writing that text is an owner/ethics item. The keys can be set before then; they do nothing while passports are off.

**The consent version must be listed too.** Before turning passports on, list the approved consent version in `app.passport.consent-versions` (for example `[consent-v2]`, set where `enabled` is turned on, in a release). The list ships empty, and an empty list refuses everyone: issuing answers 409 `consentDoesNotCoverPassports`, as it does for a worker whose active consent is a version not listed. A worker who consented to an earlier version stays on it, and is refused, until they agree to the listed one: see [Moving workers to a new consent version](#moving-workers-to-a-new-consent-version).

**Generating the pair.** On a trusted machine, not the server:

```bash
openssl genpkey -algorithm ed25519 -out passport-key.pem
openssl pkcs8 -topk8 -nocrypt -in passport-key.pem -outform DER | base64 -w0; echo   # PASSPORT_SIGNING_KEY
openssl pkey -in passport-key.pem -pubout -outform DER | base64 -w0; echo             # PASSPORT_PUBLIC_KEY
shred -u passport-key.pem
```

The first value is 64 characters (base64 PKCS#8), the second 60 (base64 X.509 SPKI). Both are needed: JDK 17 cannot work out the public key from the private one. Put them in `deploy/vm/.env` and redeploy (`./scripts/deploy.sh --no-pull --no-build`). Keep the signing key in the password manager; it is never logged. The startup log names the key by its `kid` (the first 8 characters of base64url(SHA-256(raw public key))): `Passport signing key kid=…`.

**What a 503 means.** At startup the backend signs and checks a fixed probe. If either variable is missing, is not a valid Ed25519 key, or the two are not one pair, the app still starts but `POST /api/v1/me/passport` answers 503 with the reason (`PASSPORT_SIGNING_KEY or PASSPORT_PUBLIC_KEY is not configured`, `... is not a valid Ed25519 key`, or `PASSPORT_SIGNING_KEY and PASSPORT_PUBLIC_KEY are not one key pair`), and the log has a `Passports cannot be issued (503)` warning (where passports are off, as on the pilot server, it only says `Passports are off`). Status and keys still answer. Fix the variables and redeploy. The same happens if the pair is the **public RFC 8032 TEST 1 pair** the tests use (kid `If4x36FU`; `PASSPORT_PUBLIC_KEY is the public RFC 8032 test key...`): its private key is published, so anyone could sign a passport with it. It is then not published at `/passport/keys` either, nor trusted as a retired key. Only the tests and `scripts/e2e-stack.sh` set `app.passport.allow-test-key=true` (`APP_PASSPORT_ALLOWTESTKEY`); never set it on a server.

**Rotation.** Passports last 90 days from 00:00 India time on the issue day: a passport carries only its issue day, never the time (`iat`, `issued_at` and `exp` are all midnight IST), so it lasts a little under 90 days. To rotate, generate a new pair and keep the **old public key** trusted, with a `not-after` at least 90 days after the switch, so passports it signed keep verifying until they expire. Everything goes in `deploy/vm/.env` (never edit the tracked `docker-compose.yml`: `deploy.sh` pulls with `git pull --ff-only`, and a local edit would stop it). The compose file passes one retired-key slot through:

```bash
# deploy/vm/.env
PASSPORT_RETIRED_PUBLIC_KEY=<the old PASSPORT_PUBLIC_KEY>
PASSPORT_RETIRED_NOT_AFTER=2027-07-01T00:00:00Z
PASSPORT_SIGNING_KEY=<new>
PASSPORT_PUBLIC_KEY=<new>
```

then `./scripts/deploy.sh --no-pull --no-build`. `GET /api/v1/passport/keys` then lists the new key and the retired one with its `notAfter`; after that instant the retired key is dropped from the list and its passports can no longer be checked (they show as "can't check", never as "not genuine"). Empty slot lines are ignored. A retired key that is not a valid key, or whose `not-after` is not an ISO-8601 instant like the one above (`2027-07-01` alone is not), does not stop the app: it is ignored, the log has a `A retired passport key ... is ignored` warning, and `/passport/keys` does not list it. Check the list after every rotation. One slot is enough as long as rotations are at least 90 days apart: by the next rotation the previous retired key's passports have all expired, so its lines are simply replaced. Two retired keys at once would need a second slot (`APP_PASSPORT_RETIREDKEYS_1_PUBLICKEY` and `_NOTAFTER`) added to the compose file in a commit on main. Phones cache the key list for a day (not at all while no current key is published), so for a day after a rotation a new passport may show "can't check" on a phone that checked one recently. **If the signing key leaked**, do not retire the old public key: drop it at once. Every passport it signed then shows "can't check"; ask workers to issue new ones.

**Status.** `POST /api/v1/passport/status` with `{"pid":"…"}` answers only `current` or `not_current`. It is public, limited to 60 requests per 15 minutes per client IP, and neither logged nor audited. A withdrawal **deletes** every passports row of the worker, so each of their passports answers `not_current`, as an unknown pid does (a verifier sees no difference). The rows are deleted rather than ended because an ended row keeps its `issued_at` (the token's `iat`) and its `ended_at` (next to the withdrawal's audit row), and joining on those times would link a passport someone was shown to the worker. The audit log records issuing and revoking (`PASSPORT_ISSUED`, `PASSPORT_REVOKED`) by the system actor, with counts only: no worker id, no pseudonym and no pid. So after a withdrawal no row names the passport together with the worker. That does not make an already-shown passport anonymous: someone with database access could still match it loosely, by its issue date and its per-trade counts, against the ratings that remain (without a name) after the withdrawal. The consent text that covers passports must say that withdrawing does not make a passport already shown anonymous.

## Practical-test lists

The tasks every worker in a trade is tested on ([analysis/README.md](../analysis/README.md#practical-test-task-selection), amendments 19 and 20). The admin's **practical-test lists** screen makes and freezes them; a trade with no frozen list cannot be tested.

1. Make one list per trade. Put every safety-critical task of the trade on it. Freezing without one only warns: if you leave one out, log it in the deviations log with the reason.
2. Freeze it before the first practical test. A frozen list never changes.
3. At the first test of each list version of each trade, copy into the deviations log: the list id, its version and `taskCodesSha256` (all on the screen).
4. Hold the next version's first test until the cohort's pinned analysis file (the first export pair after 02:00 IST on the day after its last test; [analysis/README.md](../analysis/README.md), amendment 1) **has been downloaded and logged**. The export keeps only the latest test of a worker on a task, so a later file can analyse only the newest version.
5. Before freezing version N+1, **enter every test already held under version N**: none can be entered afterwards. Then freeze it, ticking the confirmation and giving a reason.

## Workers' own bookings

A worker sees their bookings under **My bookings**: they accept or decline a new one, start it from its scheduled date (the date in India) and mark it finished. An admin can still move any booking.

This only matters once bookings exist. A pilot worker's listing is linked, so on a public server customers can't book it (404), and on the pilot server `/api/v1/bookings/**` is admin-only: every booking a pilot worker acts on was created by an admin through the API, and a worker with none sees an empty list. The end-to-end test (`frontend/e2e/bookings.spec.ts`) runs without the pilot profile.

**Photos of a finished job** (off on the pilot server: `app.booking-evidence.enabled: false`). For 30 days after a booking is completed its worker can add photos of it, once, if an admin has linked the booking's skill to a trade (**Trades and tasks**, under "Skills and their trades").

Before turning this on, list the approved consent version in `app.booking-evidence.consent-versions`, as for [passports](#passport-keys). Consent v1 does not cover photos of booked jobs: never list `consent-v1` here. The list ships empty, and an empty list refuses everyone: the list of finished jobs, and adding photos to one, answer 409 `consentDoesNotCoverBookingPhotos`, as they do for a worker whose active consent is a version not listed. Photos of other work are unaffected. The compose files in `deploy/vm/` do not pass either list through from `.env`, so setting it there alone does nothing.

The list on the worker's phone keeps a completed or cancelled job for 30 days, without its address or notes.

## Reset a PIN, or a lost phone

`POST /api/v1/admin/users/{userId}/pin` with `{"pin":"<6 digits>"}`. It sets the PIN, clears a lockout (5 wrong PINs lock for 15 minutes) and revokes the user's refresh tokens. To find a `userId`: `SELECT id, role FROM users WHERE phone = '<phone>';`.

In the app: **Workers** (कामगार) on the admin screen, the worker's row, **Reset PIN** (पिन बदलें). The new PIN is not shown again after saving; give it to the worker in person.

An access token already on the lost phone **keeps working until it expires** (`JWT_EXPIRATION`, 15 minutes by default). Reset the PIN at once, then treat the account as exposed for that long. The only way to cut it off sooner is to rotate `JWT_SECRET`, which affects everyone. Never reset the PIN of a withdrawn account.

**What is on the phone, and clearing it.** The app keeps its data in the browser's IndexedDB database `hunarsetu`:

- **Logout** deletes the session (`current`, which holds the refresh token) and every answer saved for offline use (keys starting `saved:`: a worker's skill card and work list, and on a mentor's phone the pilot worker list kept for assisted capture). When online it also revokes the refresh token on the server. The public task list (key `tasks`) stays.
- **Unsent work stays.** Items still in the outbox, and their photos, are **not** deleted by logout. They stay on that phone until the same person logs in there again (they are then sent) or a failed item is deleted with **Delete** (हटाएँ). Logout warns about this when items are waiting. Another person logging in on the same phone never sends them.
- After a PIN reset, the lost phone's refresh token is refused the next time the app goes online and tries to renew its token; the app then deletes the session and saved answers as at logout. Its unsent items and photos stay on it. Nothing can delete them remotely.

So for a lost phone: reset the PIN, tell the worker that anything not yet sent from that phone is lost to the study, and ask them to capture those tasks again on the new phone.

**Passports on a lost phone** (only where passports are on). A passport kept on the lost phone can still be shown by whoever has it. Once the worker has logged in on the new phone, they open **My passport** and tap **Make my passports not current** (`POST /api/v1/me/passport/revoke`); anyone who then checks the old passport online is told it is not current. They can then issue a new one. If the worker cannot do it themselves, an admin can: `POST /api/v1/admin/workers/{workerProfileId}/passports/revoke` (ADMIN, 204, also 204 when nothing was current; 404 where passports are off). It ends every current passport of that worker, and the audit row (`PASSPORT_REVOKED`) records the admin and a count only. To find the `workerProfileId`: `SELECT wp.id FROM worker_profiles wp JOIN users u ON u.id = wp.user_id WHERE u.phone = '<phone>';`. If the phone is found, the worker can log in on it once to send what is waiting, or clear the browser's site data for the app (Chrome: Settings → Site settings → All sites → the app → Delete data) to remove everything, sent or not.

The worker's phone keeps a queued item's `bookingId`: for a week after it is sent (`KEEP_DONE_MS`), and on a failed item until it is deleted there.

## Moving workers to a new consent version

For example, to a version whose text covers passports.

1. **Release the text.** Add `src/main/resources/consent/<version>.hi.md` and `.en.md`, and set `consent.current-version` in `src/main/resources/application.yml` to the new version. Never edit a version anyone has agreed to. New workers agree to the new version at onboarding.
2. **Change the version lists in the same release.** `app.passport.consent-versions` and `app.booking-evidence.consent-versions` are checked against the version each worker is on, not the current one. Change them in `application*.yml`, in the same release as `consent.current-version`: list the new version where its text covers the feature, and keep an old one only if its own text covers it. The compose files in `deploy/vm/` do not pass either list through from `.env`, so setting it there does nothing.
3. **Workers agree themselves.** Each worker who is behind sees **New consent to read** (पढ़ने के लिए नई सहमति) on their home screen. They read the text and press **I agree** or **Not now**. This needs internet.
4. **Or with a witness**, for a worker who can't read: on the admin screen, under Workers, press **Record new consent** (नई सहमति दर्ज करें) by their name. The button shows only for a worker who is behind. Choose the language and the witness (yourself or a mentor), read the text to the worker, and tick the box once they agree. The audit log records the witness, and the admin who recorded it (`CONSENT_RECORDED_FOR_WORKER`).

Nothing is lost if a worker doesn't agree, or hasn't yet: they stay on their old version, and can go on capturing and sending photos. Only a feature that lists just the new version stays closed to them. The old consent row is kept, marked `superseded_at`; that is not a withdrawal, and the weekly report does not count it as one. A worker can only agree to the current version. Saying no to it is not a withdrawal: for that, see [Consent withdrawal](#consent-withdrawal).

## Consent withdrawal

1. Confirm the request with the participant. **It cannot be undone.**
2. `POST /api/v1/admin/workers/{workerProfileId}/consent-withdrawal` (204). To find the id: `SELECT wp.id FROM worker_profiles wp JOIN users u ON u.id = wp.user_id WHERE u.phone = '<phone>';` (do this first; the phone is erased).
3. It removes their name, phone and PIN, hides their listing, revokes refresh tokens, withdraws their evidence and deletes its photos, cancels open assignments, deletes their passports (each then answers `not_current`), and blanks assessment comments, rubric scores, practical-test notes and review comments. District, decisions, ratings and test scores remain, without a name.
4. A **500 or 503 is safe to retry**: repeat the same call until it answers 204. Some photos may already be gone.
5. Their access token is refused at once.
6. After 10 minutes, repeat the call once more: it deletes any photo uploaded through a still-live upload URL.
7. Add it to the withdrawal list kept for restores. Older backups and downloaded CSV exports still hold their data.
8. **Home set-up only:** if the worker had more than a handful of photos, the next nightly backup may refuse to sync photos because so many disappeared at once; the backup alert fires. Run `BACKUP_ACCEPT_DELETIONS=1 ./scripts/backup.sh` once, in `deploy/vm`. The deleted photos leave the off-site copy at most 31 days later.

Withdrawal also cancels the worker's open bookings (pending, accepted or in progress). Completed ones stay, and every booking row keeps its link to the listing. The customer knows who they hired, so for anyone with database access the row links that person, through the listing and profile, to the records kept after withdrawal. A consent version that covers the marketplace must address this before customers can book participants.

## Assessment backlog

Check it daily: the admin home screen shows it (Assessment backlog, बाकी पड़े आकलन), or `GET /api/v1/admin/assessment-backlog`. To name a mentor: `SELECT u.name, u.phone FROM mentor_profiles m JOIN users u ON u.id = m.user_id WHERE m.id = <mentorProfileId>;`.

- **`open` with `overdue: true`** (due 72 hours after submission): contact that mentor. There is no automatic reminder or reassignment; they can still assess it late.
- **`unassigned`** (No mentor assigned): see [Unassigned evidence](#unassigned-evidence).
- **`singleRater`**: items with one assessor. Normal for most items; if it happens to every item of a trade, that trade needs another mentor.

## Weekly operations report

Weekly, open **Weekly report** on the admin screens (`/admin/report/`), or `GET /api/v1/admin/ops-report?days=7`. Download the CSV (`/api/v1/admin/ops-report.csv?days=7`) and keep it with the pilot records. The window is the last 7, 14 or 30 days up to the moment you open it, not calendar weeks.

- **Needs a second rater (no other mentor eligible)**: items that should have had two mentors (the supervisor was the primary rater, or the item was picked for an audit check) but had no other eligible mentor in that trade. A supervisor's judgement must never be the only one, so treat a rising number as a sign that the trade needs another mentor. Onboarding one fixes new items only: items already counted stay counted, because nothing adds a second rater later.
- **Turnaround**: hours from a mentor being assigned to their first verdict. Items still open are not included, so read it next to **Overdue**: a good median with a growing overdue count means someone has stopped assessing.
- **Drafts not submitted after 24 hours**: uploads a worker started but never submitted. A few are normal; many from one worker usually means their phone is stuck offline or the app is failing, so visit them. Failures that never reached the server are only visible on the phone.
- **Assessment records** include revisions, so they can exceed the number of items assessed.
- **Bias model**: the run in use and when it was computed (`biasModelComputedAt`, UTC in the API and CSV, local time on the page). The page warns when it is more than 25 hours older than the report: a nightly run was missed (see [Mentor bias correction](#mentor-bias-correction)). If it still says none the day after the first co-rated items exist, or the day after a deploy with such items, the nightly job is not running: check the backend log for `Bias model` and run the recompute by hand.

## Mentor bias correction

Some mentors rate more generously than others. Where two or more mentors rated the same item, the server works out how much higher or lower each mentor rates than the others on those items. It then adjusts that mentor's ratings by that amount before scoring. The adjustment is cautious: a mentor with only a few shared items is barely adjusted, while a mentor with many is adjusted almost fully. No corrected rating goes below 1 or above 5. The method is `dev-shrink-1` (spec §4.6).

- **When it runs:** every night at 01:00 India time. Each run is stored as a new model and is used from then on. Every run is recorded in the audit log as `BIAS_MODEL_RECOMPUTED`.
- **A missed night is not caught up.** If the server was off at 01:00, that night's run never happens, and scores keep using the last model until the next night. The weekly report shows when the current model was computed, and warns when it is more than 25 hours old. To run it now, call `POST /api/v1/admin/bias-model/recompute` with an admin's token. There is no button for it on the admin screens.
- **An empty run is normal early in the pilot.** Until some items have two ratings, a run finds no mentor to adjust (`mentors: []`), and no rating is corrected. Before the first run, the model is shown as `none`, and nothing is corrected either.
- **The current model:** `GET /api/v1/admin/bias-model`. It shows the run id, when it was computed, how many shared items it used, and each mentor's `leniency`, `coRatedItems` and `shrunk` (the amount subtracted from their ratings). The weekly report and the admin's competency page name the same run. On that page, a rating with a number in brackets shows the corrected value, followed by the item's rating before correction: the mean of its raters, on the same 0–1 scale (for example `0.857 (1.000)`). On an item with two raters, the bracket is not one mentor's rating. To name a mentor from a `mentorProfileId`, use the query under [Assessment backlog](#assessment-backlog).
- **Reproducing a score:** every past run stays in the database. The explanation names the run it used (`biasModel.runId`), and that run's rows are in `SELECT * FROM mentor_leniency WHERE run_id = <runId>;` (with `bias_model_runs` for the run itself). A score also depends on the time it was computed, because older items count less, and on the assessments live at that moment (a later revision or a withdrawal changes it).
- **A level can change overnight with no new work.** Each nightly run can change a mentor's `shrunk`, and every score is then worked out with the new model, so a worker's level can move although nobody captured or assessed anything. It shows most near a threshold, and most sharply at the safety cap. On a safety-critical task the task's score must be at least 0.5, or the whole trade shows **Supervised work only** (सिर्फ़ निगरानी में काम). Items rated exactly 3 give a score of exactly 0.5, which passes. If the next run gives that mentor a `shrunk` of 0.2, their 3 counts as 2.8, the score falls just below 0.5, and the trade drops to Supervised work only. The worker's work list still says "Approved — 3/5" (मंज़ूर — 3/5), because that is the mentor's rating as given.
  - **To confirm it:** on the admin's competency page, each of that task's items shows its corrected rating with the uncorrected one in brackets (here `0.450 (0.500)`). Compare that mentor's row in `GET /api/v1/admin/bias-model` with earlier runs: `SELECT run_id, leniency, co_rated_items, shrunk FROM mentor_leniency WHERE mentor_profile_id = <mentorProfileId> ORDER BY run_id DESC LIMIT 2;` (a run with no row for the mentor did not adjust them).
  - **What to tell a worker who asks why their level dropped:** "Your work and the mentor's verdict have not changed. Mentors don't all rate the same way, so every night the platform adjusts each mentor's ratings for how generously they rate compared with the other mentors. This adjustment changed for one of your mentors. A safety task has to reach the pass mark after the adjustment, and yours is now just under it. Another approved item on that task can bring it back over." Do not name the mentor or the size of the adjustment, and do not change any rating to undo it: that would defeat the correction for everyone.
  - The consent text tells workers this can happen (draft wording, [Onboarding in the app](#onboarding-in-the-app)).

**Known limitation (decided: accept and document).**

- **What a worker can see.** A worker who calls the API directly can work out the size of a mentor's correction on items that only that mentor rated. They can see the mentor's original rating with their feedback, and they can see their own corrected score.
- **Why it cannot be avoided.** Showing a corrected score next to the mentor's feedback always reveals this.
- **What to tell mentors before onboarding.** The mentor information sheet should say: "the platform adjusts for how generously each mentor rates compared with the other mentors; a worker may be able to see the size of that adjustment."
- **If a mentor objects.** Revisit this decision. Hiding the per-item ratings and weights from workers' own explanation would only partly close the gap.

### Collusion report

The admin home screen lists, behind **Ratings to look at (N)** (जाँचने लायक रेटिंग), each mentor–worker pair where that mentor's ratings for that worker were more than 1 point above the other mentors' ratings, on average, across 5 or more shared items. It is also `GET /api/v1/admin/collusion-report`, with the mentor's and the worker's names, the number of shared items and the mean excess, highest first (spec §4.6). The list is closed until tapped, so the names are not on screen while someone is being onboarded in person.

- **What a flag means.** That mentor rated that worker noticeably higher than a second rater did on the same items. That can be a friendship or a favour; it can also be a mentor who saw the work in person, or a second rater who is strict. A flag is a prompt to look, not a finding. Do not tell the mentor or the worker they have been flagged as if something were proven.
- **What it cannot catch.** The check compares ratings, and only approved items carry one. So a mentor who approves items that another mentor rejects is not caught here. For that, read the [Assessment backlog](#assessment-backlog) and the assessments themselves.
- **What the report counts.** For each rater of an item, their latest rating only (a revision replaces the one before), APPROVED only, from an assignment that is not cancelled, and only on items with at least 2 such ratings.
- **Report only.** Nothing changes automatically: no rating, score or assignment is touched. The report uses the ratings as the mentors gave them, not the bias-corrected ones, and only items still submitted, so a withdrawn worker drops out.
- **What to do.**
  1. **Check the items.** List every assessment of the worker's submitted items that the flagged mentor rated, every rater's and revisions included: `SELECT a.id, a.evidence_id, a.mentor_profile_id, a.decision, a.rating, a.comment, a.supersedes_id, a.created_at FROM assessments a JOIN evidence e ON e.id = a.evidence_id WHERE e.worker_profile_id = <workerProfileId> AND e.status = 'SUBMITTED' AND a.evidence_id IN (SELECT evidence_id FROM assessments WHERE mentor_profile_id = <mentorProfileId>) ORDER BY a.evidence_id, a.created_at;` (both ids are in the API's row). A row whose id another row's `supersedes_id` names is an older revision, which the report does not count. Compare the flagged mentor's ratings and comments with the other raters' on the same items.
  2. **Talk to the mentor** about how they judged those items, as a normal calibration conversation.
  3. **Add a second rater.** The app cannot add one to items already submitted. New items get one when another mentor of the trade is eligible: every item of a supervised worker, and about 1 in 5 of the rest. So make sure the trade has another mentor (onboard one if not). Note what you found and the date.
- **Viewing is not audited** (decided). Opening the report, which names workers, records no audit event, the same as the other admin screens that read personal data; only CSV downloads are audited. Revisit this if more than one admin is added, and then audit all admin reads of personal data together, not this one alone.
- **Expect nothing for weeks.** A pair needs 5 items rated by that mentor and at least one other, and only about 1 item in 5 gets a second rater (more for supervised workers). An empty list early in the pilot means there is not enough shared data yet, not that all is well.

## Unassigned evidence

An item is unassigned when its trade had no eligible mentor at the moment it was submitted: no mentor of that trade, or only the mentor who captured it. The admin home screen lists these under **No mentor assigned** (कोई मेंटर तय नहीं), highlighted, with a link to this section.

- It is **not** assigned later, and it never counts towards a score.
- Onboard a mentor of that trade (two, so that items get a second rater), then ask the worker or mentor to capture the task again as a new item.
- The old item stays in the list. Note its id and the date you dealt with it, so the next check does not repeat the work.

The app's link opens this file on GitHub. If the repository is private, a coordinator without read access gets a 404: give them read access, or a copy of this runbook.

## Onboarding in the app

**Add a person** (नया खाता बनाएँ) on the admin screen has tabs for a mentor, an assessor and a worker. A worker takes two calls, made one after the other by the app: the public listing (`POST /api/v1/workers`), then the account with consent and supervisor (`POST /api/v1/admin/workers`).

- **Step two fails** (for example, the phone number already has an account): the screen says why and remembers the listing it made, in this browser tab. Correct the form and submit again; the same listing is reused. To add a different person instead, press **New worker** (नया कामगार) first.
- **The answer to the first call is lost** (the connection drops while the listing is being made): the listing may exist although the screen does not know it. Submitting again with the same number is refused with "A worker listing already uses this number". Find the stray listing (`GET /api/v1/workers?size=2000&sort=id,desc` as admin; the newest are first and only an admin sees the phone), delete it (`DELETE /api/v1/workers/{id}`, 204) or correct it (`PUT /api/v1/workers/{id}`), then submit again.
- **Never retry with a different phone number to get past that refusal.** That makes a second public listing with the person's name on it.
- **An abandoned form leaves an orphan listing**: a public name with no account behind it. Tidy these up weekly. A listing with no pilot account:
  `SELECT w.id, w.name, w.phone FROM workers w LEFT JOIN worker_profiles wp ON wp.worker_id = w.id WHERE wp.id IS NULL ORDER BY w.id DESC;`
  This also lists the marketplace's own sample and customer-facing workers; delete only rows you recognise as unfinished pilot onboardings.
- **Consent text.** The consent shown on this screen, in Hindi and English, currently starts with a line saying `DRAFT — wording to be approved by the owner and the ethics committee`. The ethics-approved text must replace it before the pilot (owner work): new files `src/main/resources/consent/<version>.hi.md` and `.en.md`, and `consent.current-version` in `src/main/resources/application.yml` set to that version, in a release. Once anyone has consented to a version, never edit it in place: their consent records name it by version only (no copy or hash of the text is stored), so the file is the only record of what they agreed to. `consent-v1` is still the unapproved draft, so it was edited in place on 2026-12-29, before any participant consented, to add that mentors' ratings are adjusted and a level can change without new work (the Hindi sentence is marked for a native speaker's check).

## The offline outbox (for coordinators)

Work captured on a phone (by a worker, or by a mentor for a worker) is first saved on that phone, then sent. The worker's and mentor's home screens show **Sending** (भेजने की स्थिति):

| Shown | Meaning |
|---|---|
| Waiting to be sent: N (भेजना बाकी) | Saved on the phone, not yet on the server. Normal with no signal. |
| Sending now: N (अभी भेज रहे हैं) | Being sent at this moment. |
| Could not be sent: N (नहीं भेजे जा सके) | The server refused it for good (for example, the work was withdrawn, or a photo went missing from the phone). |
| Nothing is waiting to be sent. (भेजने के लिए कुछ बाकी नहीं है।) | Everything captured on this phone, by this person, has reached the server. |

- Sending happens only while the app is open: when it opens, when the network comes back, and every 30 seconds while something is waiting. If the try when the network comes back fails for want of network (phones often report the network before requests get through), it is tried again 1, 3, 7 and 15 seconds later. Work left on a phone with the app closed waits until it is next opened. After server errors the gap grows, up to 5 minutes.
- A failed item can only be **deleted** (हटाएँ). The refusal cannot be fixed on the phone, so capture the task again as a new item.
- Each person's items are sent only while that person is logged in on that phone (see [Reset a PIN, or a lost phone](#reset-a-pin-or-a-lost-phone)).
- Only submitted items reach the backlog. The server never learns that an item failed on a phone, so failures appear in no report: coordinators learn of them from the worker.

## When a worker reports "stuck sending"

"Waiting to be sent" or "Sending now" that does not clear while the phone has signal:

1. **Check the backend for the item.** The phone does not show the item's id (it is the evidence id), so list the worker's latest items:
   ```sql
   SELECT e.id, e.status, e.server_received_at, e.submitted_at,
          (SELECT COUNT(*) FROM evidence_media m WHERE m.evidence_id = e.id) AS photos
   FROM evidence e JOIN worker_profiles wp ON wp.id = e.worker_profile_id JOIN users u ON u.id = wp.user_id
   WHERE u.phone = '<phone>' ORDER BY e.server_received_at DESC LIMIT 10;
   ```
   - **No row for that task**: the phone has not reached the server. Ask the worker to open the app with signal and wait a minute. If it still does not clear, check the backend is up and its log for refused calls, and that `APP_CORS_ALLOWED_ORIGINS` and the R2 CORS rule hold the app's exact origin.
   - **`DRAFT`**: the item arrived but its photos or the final submit did not. Same as above; it carries on from where it stopped, and nothing is duplicated.
   - **`SUBMITTED`**: the server has it; the phone will show it sent once it next reaches the server.
2. **Then check the backlog** for that id: it should be under Waiting for assessment (आकलन का इंतज़ार), with its mentors, or under [Unassigned evidence](#unassigned-evidence).

## Owner work before the pilot

These need the owner, not code:

- Create the Vercel project ([Frontend on Vercel](#frontend-on-vercel)) and add the R2 CORS rule ([Photo storage](#photo-storage-cloudflare-r2)).
- The ethics committee's answer, and the final approved consent text in Hindi and English, replacing the `DRAFT` line.
- A native speaker's check of every Hindi string in the app (`frontend/src/i18n/messages/hi.json`), in particular the practical-test list strings (`admin.lists.*` and the assessor's list messages), `bookings.*`, `jobPhotos.*`, the two consent-version refusals (`passport.error.consent_not_covered` and `outbox.errors.BOOKING_CONSENT_NOT_COVERED`, draft translations), `verify.countsAsOf` (what a passport does not show after its issue day, rewritten 2026-12-30), and the re-consent strings (`consent.*`, `admin.recordConsent`, `admin.witness`, `admin.witnessMe`, `admin.consentSaved`, draft translations).
- A trial on the pilot's real phones, including capture with no signal and the camera. The automated tests run desktop Chromium emulating a Pixel 7.
- Recruit and onboard **at least two mentors per trade**.
- Choose each trade's tasks and freeze its version-1 [practical-test list](#practical-test-lists).
- The restore drill ([Backup and restore](#backup-and-restore)).
