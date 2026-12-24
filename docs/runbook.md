# HunarSetu pilot runbook

For the person operating the pilot backend. All settings are environment variables; a change takes effect on restart. Admin calls need an admin access token (`POST /api/v1/auth/login`). Generate every secret with `openssl rand -hex 32`, and keep a copy in a password manager, away from the database backups.

## Before the dry run

- Create the photo bucket, apply the database grant and pass the restore drill (below).
- Onboard **at least two mentors per trade**, then the workers. A mentor never assesses their own capture, so with one mentor some items get no assessor.
- Onboard a worker in two calls: `POST /api/v1/workers` (the listing), then `POST /api/v1/admin/workers` (login, consent, supervisor). Write down the `userId` and `workerProfileId` in the reply. The listing's name is publicly readable; its phone number is returned only to an admin. Create pilot listings **without a pincode**, which would be public.
- Logins are limited to 5 requests per 15 minutes per IP address. Phones behind one Wi-Fi or hotspot share that limit; raise `RATE_LIMIT_MAX_REQUESTS` for a group session.

## Photo storage (Cloudflare R2)

1. Create a **private** bucket (no public access).
2. Add a CORS policy so the PWA can upload, using its exact origin:
   `[{"AllowedOrigins":["https://<pwa-origin>"],"AllowedMethods":["PUT"],"AllowedHeaders":["content-type"],"MaxAgeSeconds":3600}]`
3. Create an R2 API token with *Object Read & Write* on this bucket only.
4. Set `MEDIA_S3_ENDPOINT` (`https://<account-id>.r2.cloudflarestorage.com`), `MEDIA_S3_BUCKET`, `MEDIA_S3_ACCESS_KEY_ID`, `MEDIA_S3_SECRET_ACCESS_KEY`, and run the `railway` profile (or set `MEDIA_STORE=s3`).

**Leftover uploads.** An upload URL lives 5 minutes and can be used again after the photo was submitted, recreating the original `evidence/{e}/{m}` (which may still carry GPS data). **Do not add a lifecycle expiry rule on `evidence/`**: rules match by prefix, and the verified photos (`evidence/{e}/{m}/verified`) share it, so they would be deleted too. Instead, weekly, list the originals that sit beside a verified copy:

```bash
export AWS_ACCESS_KEY_ID=$MEDIA_S3_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY=$MEDIA_S3_SECRET_ACCESS_KEY AWS_DEFAULT_REGION=auto
aws s3api list-objects-v2 --endpoint-url "$MEDIA_S3_ENDPOINT" --bucket "$MEDIA_S3_BUCKET" \
  --prefix evidence/ --query 'Contents[].[Key]' --output text > keys.txt
sed -n 's|/verified$||p' keys.txt | grep -Fx -f - keys.txt
```

Delete each key printed with `aws s3api delete-object` (same endpoint and bucket, `--key`). Never delete a key ending in `/verified`. An original with no verified copy may be a draft still waiting to be submitted.

## Database grant (production)

The audit log must be append-only for the application: `SELECT` and `INSERT` on `audit_events`, never `UPDATE` or `DELETE`. MySQL cannot subtract one table from a database-wide grant (and the database root user cannot be restricted), so use two users:

- A **migration user** with all privileges on `<db>`, set as `SPRING_FLYWAY_USER` / `SPRING_FLYWAY_PASSWORD`.
- An **application user** with table grants only (on Railway: `MYSQLUSER` / `MYSQLPASSWORD`).

Start the app once so the migrations create the tables (it fails to start if the application user has no grants yet), then run the statements this query prints:

```sql
SELECT CONCAT('GRANT SELECT, INSERT', IF(table_name = 'audit_events', '', ', UPDATE, DELETE'),
              ' ON `', table_schema, '`.`', table_name, '` TO ''<app user>''@''%'';')
FROM information_schema.tables
WHERE table_schema = '<db>' AND table_name <> 'flyway_schema_history';
```

For `audit_events` this gives `GRANT SELECT, INSERT ON <db>.audit_events TO '<app user>'`. Check with `SHOW GRANTS FOR '<app user>'@'%'`. **After a release that adds a table, run it again**, or the app will not start.

## Backup and restore

Back up MySQL at least daily (`mysqldump --single-transaction --routines --triggers <db> > backup.sql`, as the migration user with `--no-tablespaces`, or your host's backups). Photos are only in R2: a database backup does not contain them, and deleted photos cannot be restored.

To restore: stop the app; create an empty database; `mysql <db> < backup.sql`; apply the grant above; start the app. It must start cleanly (it checks the schema). Then **repeat every consent withdrawal made since the backup** — the restore brings that personal data back. Keep a list of withdrawals (date, `workerProfileId`) outside the database for this.

**Restore drill, before onboarding:** restore the latest backup into a scratch database, start an app against it with `MEDIA_STORE=memory` (so it cannot touch real photos), log in as admin, compare `SELECT COUNT(*)` for `users`, `evidence`, `assessments` and `audit_events` with the source, then drop the scratch database. Note the date and how long it took.

## Access and browser settings

| Variable | Default | What it does |
|---|---|---|
| `APP_CORS_ALLOWED_ORIGINS` | `http://localhost:3000` | Web origins that may call the API from a browser, comma-separated and exact (scheme, host and port; no path). Set it to the frontend's origin, or the browser refuses every call. To use Swagger UI behind a TLS proxy, add the API's own origin too. |
| `JWT_EXPIRATION` | `900000` | Access token lifetime in milliseconds (15 minutes). A value already set on the host overrides the default, so remove an old `86400000`. |

## Rotating secrets

| Secret | Effect |
|---|---|
| `JWT_SECRET` | All access tokens stop working at once. Refresh tokens still work, so users get new tokens or log in again. To sign everyone out, also run `UPDATE refresh_tokens SET revoked = TRUE;`. |
| `AUDIT_PSEUDONYM_KEY` | Workers get new pseudonyms in audit rows from then on; old rows keep the old ones and can no longer be linked to new ones. Rotate only if it leaked, and record the date. |
| `PILOT_EXPORT_KEY` | **Every** pseudonym in the research export changes, so earlier exports no longer join with later ones. Set it once (`openssl rand -hex 32`) and keep it for the whole study. A short or guessable key lets anyone holding a CSV work out who is who. |
| R2 keys | Create a new token, update the two variables, restart, check an upload, then delete the old token. URLs signed with the old token stop working; the phone requests new ones. |

## Reset a PIN, or a lost phone

`POST /api/v1/admin/users/{userId}/pin` with `{"pin":"<6 digits>"}`. It sets the PIN, clears a lockout (5 wrong PINs lock for 15 minutes) and revokes the user's refresh tokens. To find a `userId`: `SELECT id, role FROM users WHERE phone = '<phone>';`.

An access token already on the lost phone **keeps working until it expires** (`JWT_EXPIRATION`, 15 minutes by default). Reset the PIN at once, then treat the account as exposed for that long. The only way to cut it off sooner is to rotate `JWT_SECRET`, which affects everyone. Never reset the PIN of a withdrawn account.

## Consent withdrawal

1. Confirm the request with the participant. **It cannot be undone.**
2. `POST /api/v1/admin/workers/{workerProfileId}/consent-withdrawal` (204). To find the id: `SELECT wp.id FROM worker_profiles wp JOIN users u ON u.id = wp.user_id WHERE u.phone = '<phone>';` (do this first; the phone is erased).
3. It removes their name, phone and PIN, hides their listing, revokes refresh tokens, withdraws their evidence and deletes its photos, cancels open assignments, and blanks assessment comments, rubric scores, practical-test notes and review comments. District, decisions, ratings and test scores remain, without a name.
4. A **500 or 503 is safe to retry**: repeat the same call until it answers 204. Some photos may already be gone.
5. Their access token is refused at once.
6. After 10 minutes, repeat the call once more: it deletes any photo uploaded through a still-live upload URL.
7. Add it to the withdrawal list kept for restores. Older backups and downloaded CSV exports still hold their data.

## Assessment backlog

Check `GET /api/v1/admin/assessment-backlog` daily. To name a mentor: `SELECT u.name, u.phone FROM mentor_profiles m JOIN users u ON u.id = m.user_id WHERE m.id = <mentorProfileId>;`.

- **`open` with `overdue: true`** (due 72 hours after submission): contact that mentor. There is no automatic reminder or reassignment; they can still assess it late.
- **`unassigned`**: the trade had no eligible mentor. It is **not** assigned later. Onboard a second mentor of that trade, then ask for the task to be captured again as a new item. The old one stays in this list and never counts.
- **`singleRater`**: items with one assessor. Normal for most items; if it happens to every item of a trade, that trade needs another mentor.
