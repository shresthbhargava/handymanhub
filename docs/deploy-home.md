# Running the backend on a home computer (Tailscale Funnel)

This runs the HunarSetu backend, its MySQL database and the photo storage on a computer at home. It needs no credit card and no cloud account that charges. **Tailscale Funnel** gives it a public HTTPS address, so the phones and the Vercel app can reach it without opening anything on your home router.

```
Phone ──HTTPS──▶ Vercel (the app's files)
  │
  └──HTTPS──▶ https://hunarsetu.<your-tailnet>.ts.net   (Tailscale Funnel, free)
                 │  (the connection arrives at your computer through Tailscale)
                 ▼
             Caddy (inside Docker) ──▶ Spring Boot backend ──▶ MySQL 8.4
                     │
                     └──▶ Garage (photo storage, S3-compatible)
                           └─ nightly encrypted backup (database + photos) ──▶ Google Drive
```

It uses the same files as the [Oracle/VPS set-up](deploy-oracle.md): [`deploy/vm/`](../deploy/vm/). One extra file, `docker-compose.home.yml`, is switched on from `.env`. It adds the photo storage and Tailscale, and removes the public ports.

## Be clear about what this is

- **Your computer is the server.** If it is off, asleep, or without power or internet, the pilot's server is down.
- **Phones lose no evidence during an outage.** They keep it in the offline outbox and send it once the server is back. Logging in and mentor reviews stop until then.
- **Uploads go over your home internet's upload speed.** Each photo is under 2 MB after compression, which a normal broadband connection handles easily for 25 workers.
- **The pilot's personal data lives on your computer.** Turn on disk encryption (BitLocker on Windows, or full-disk encryption when installing Ubuntu). Don't let anyone else use that computer account.
- **Use a dedicated computer if you can,** such as an old laptop or desktop that stays plugged in. Avoid the laptop you carry to college.
- Tailscale's free Personal plan is for non-commercial use. A student research pilot fits. If HunarSetu later earns money, move to a VPS (see the end of this guide).

It's good enough for the one-week trial and a small pilot. For anything larger, a paid server is the honest answer.

---

## 1. Prepare the computer

**Linux (Ubuntu 22.04/24.04) is recommended.** Docker starts on boot without anyone logging in, so the server comes back by itself after a power cut. Windows works too (step 2b), but it needs more care.

On any computer:
- **Sleep:** set "sleep" and "hibernate" to *never* when plugged in. On a laptop, set closing the lid to *do nothing*.
- **Power:** in the BIOS/UEFI, turn on **"Restore on AC power loss"** (it may be called "AC power recovery" or "Power on after power failure"), so the computer starts again when the power comes back.
- **Backup power:** put it on an inverter or UPS if you have one, together with the Wi-Fi router.
- **Network:** a cable to the router is better than Wi-Fi.

## 2a. Linux: install Docker

```bash
git clone https://github.com/shresthbhargava/handymanhub.git
```

```bash
cd handymanhub && sudo ./deploy/vm/scripts/setup-host.sh
```

This installs Docker, turns on automatic security updates and schedules the nightly backup for 02:30 IST. Its firewall step is harmless on a home computer, since nothing is opened to the internet. Log out and back in afterwards.

## 2b. Windows: Docker Desktop with WSL 2

1. Install **WSL 2 with Ubuntu**. Open PowerShell as administrator and run `wsl --install -d Ubuntu`, then restart.
2. Install **Docker Desktop**. In its Settings:
   - turn on **"Use the WSL 2 based engine"**;
   - under *Resources → WSL integration*, enable **Ubuntu**;
   - under *General*, turn on **"Start Docker Desktop when you sign in"**.
3. Open the **Ubuntu** app and run every command in this guide inside it, starting with `git clone …` from step 2a. Skip `setup-host.sh` on Windows.
4. **Windows only starts Docker after you sign in.** To let the server come back by itself after a power cut, turn on automatic sign-in for this account, or accept that someone has to sign in after each outage.
5. **Nightly backup:** create a Task Scheduler task, *daily at 02:30*, with the action:
   - Program: `wsl.exe`
   - Arguments: `-d Ubuntu -- bash -lc '/home/<you>/handymanhub/deploy/vm/scripts/backup.sh >> /home/<you>/handymanhub/deploy/vm/backups/backup.log 2>&1'`

   Choose **"Run only when user is logged on"**: Docker Desktop only runs while you're signed in anyway.
6. **Never use Docker Desktop's "Reset to factory defaults", "Clean / Purge data" or an uninstall** on this computer. They delete the database and the photos (the Docker volumes). If you must, take a backup first and restore afterwards.

## 3. Tailscale: account, HTTPS and Funnel

1. Sign up at [tailscale.com](https://tailscale.com) with Google or GitHub. It's free, with no card.
2. In the admin console go to **DNS**:
   - turn on **MagicDNS**;
   - turn on **HTTPS Certificates**;
   - note your **tailnet name**, which looks like `tail1234.ts.net`.
3. In **Access controls**, give the server its own **tag** and allow Funnel for that tag only. Add these entries to the policy file, next to what is already there:
   ```json
   "tagOwners": {
     "tag:hunarsetu": ["autogroup:admin"]
   },
   "nodeAttrs": [
     { "target": ["tag:hunarsetu"], "attr": ["funnel"] }
   ]
   ```
   A tagged server:
   - **does not expire** (an untagged device must log in again after 180 days, which would silently take the pilot offline);
   - **can be kept away from your laptop and phone.** The default policy lets every device reach every other, including the tagged server. Replace the default rule with one that covers only your own devices:
     ```json
     "acls": [
       { "action": "accept", "src": ["autogroup:member"], "dst": ["autogroup:member:*"] }
     ]
     ```
     If your policy has a `grants` section with an allow-all entry (`"src": ["*"], "dst": ["*"]`) instead of the default `acls` rule, replace that entry with `{ "src": ["autogroup:member"], "dst": ["autogroup:member"], "ip": ["*"] }`. Then the server reaches nothing on your tailnet, and Funnel still works (public visitors don't go through these rules). Use the policy editor's **Preview / tests** before saving.
4. In **Settings → Keys**, **generate an auth key**:
   - one-off;
   - not ephemeral;
   - with the tag **`tag:hunarsetu`**;
   - "pre-approved" turned on if offered.

   You'll paste it into `.env` once.

   If the server already joined once *without* the tag, a new key changes nothing (it keeps its identity). Add the tag in the admin console instead: *Machines → hunarsetu → Edit ACL tags*.

You don't need to install the Tailscale app on the computer. The stack runs its own Tailscale container.

Your public address will be **`https://hunarsetu.<tailnet-name>`**, for example `https://hunarsetu.tail1234.ts.net`. If you ever set the stack up again from scratch, **delete the old `hunarsetu` machine in the admin console first**. Otherwise the new one becomes `hunarsetu-1`, and everything tied to the old name breaks: the Vercel API address, CORS and the photo links.

## 4. Fill in the settings

```bash
cd ~/handymanhub/deploy/vm && cp .env.home.example .env && chmod 600 .env && nano .env
```

- Generate each password and secret with `openssl rand -hex 32`.
- The two photo storage keys need special formats: `echo "GK$(openssl rand -hex 12)"` for `GARAGE_KEY_ID` and `GARAGE_BACKUP_KEY_ID`, and `openssl rand -hex 32` for the two secrets. The backend's key can read and write photos; the backup key can only read them.
- `TS_AUTHKEY` is the key from step 3.
- `API_DOMAIN` is your public name without `https://`, e.g. `hunarsetu.tail1234.ts.net`.
- `MEDIA_S3_PUBLIC_ENDPOINT` is filled in from `API_DOMAIN` automatically. Leave it as `https://${API_DOMAIN}`.
- `APP_CORS_ALLOWED_ORIGINS` is your Vercel URL.
- Set `ADMIN_EMAIL` and `ADMIN_PASSWORD` for the first start.
- **Save a copy of the finished `.env` in a password manager.** Losing `BACKUP_PASSPHRASE` makes backups unreadable. Losing `AUDIT_PSEUDONYM_KEY` or `PILOT_EXPORT_KEY` breaks the research data's continuity. Once passports are on, keep `PASSPORT_SIGNING_KEY` and `PASSPORT_PUBLIC_KEY` there too: without them no passport can be signed with that key again (see [Passport keys](runbook.md#passport-keys)).

## 5. Deploy

First check that Docker Compose is version 2.24 or newer (`docker compose version`); the home set-up needs it. Then:

```bash
./scripts/deploy.sh
```

The backend runs with `SPRING_PROFILES_ACTIVE=vm,pilot` (set in `docker-compose.yml`): `vm` for this host, `pilot` because real participants are onboarded here, which closes the marketplace and self-registration and keeps the demo data out. Never remove `pilot`, and don't override the variable in `.env`. Only a deployment with the `pilot` profile may hold real participants ([runbook](runbook.md#real-participants-only-on-a-pilot-deployment)).

The first run builds the backend image, which takes several minutes. It then does these steps:
1. **MySQL:** starts the database.
2. **Photo storage:** starts Garage, creates the private photo bucket, gives the backend a key that can read and write photos only, and allows your Vercel app to upload.
3. **Backend:** starts it; the database migrations run.
4. **Database permissions:** applies them, so the app can add to the audit log but never change it through its own connection.
5. **Front door:** starts Caddy and Tailscale.

Then, **from your phone on mobile data** (not your home Wi-Fi), open `https://<API_DOMAIN>/actuator/health`. It must show `{"status":"UP"}`. The first time, Tailscale may take a minute to get the certificate.

When it works:
- delete `ADMIN_EMAIL`/`ADMIN_PASSWORD` and `TS_AUTHKEY` from `.env`;
- run `./scripts/deploy.sh --no-pull --no-build`.

The Tailscale identity is now stored in a Docker volume, and the key is no longer needed.

## 6. Connect the frontend

In Vercel, set these for Production and Preview, then redeploy:

| Variable | Value |
|---|---|
| `NEXT_PUBLIC_API_BASE_URL` | `https://<API_DOMAIN>` |
| `NEXT_PUBLIC_MEDIA_ORIGIN` | `https://<API_DOMAIN>`. Photos are served from the same address here. |
| `NEXT_PUBLIC_VERIFY_ORIGIN` | The production app's origin, e.g. `https://<app-domain>`. Passport QR codes point here; use the production origin for Preview too. |

See [Frontend on Vercel](runbook.md#frontend-on-vercel) for the rest of the Vercel settings.

**`NEXT_PUBLIC_VERIFY_ORIGIN` must be listed in `APP_CORS_ALLOWED_ORIGINS` too**, or every passport scan shows "can't check yet": `/verify/` on that origin asks the backend for the keys and the status. It is normally the production app's URL, already listed; if it is another origin, add it, comma-separated.

## 7. Off-site backups to Google Drive (encrypted)

The computer's own disk is not a backup: if it dies or is stolen, everything on it is gone. Every night `backup.sh` does two things:
- encrypts the database dump and copies it to Google Drive;
- copies every photo there too.

Both go through an rclone **crypt** remote, so Google only ever sees scrambled names and contents. It's free with no card, using your Google account's 15 GB.

**Create the remotes once.**

1. **Start the setup on the server:**
   ```bash
   cd ~/handymanhub/deploy/vm && mkdir -p rclone && docker run --rm -it --user "$(id -u):$(id -g)" -e XDG_CACHE_HOME=/tmp -v "$PWD/rclone:/config/rclone" rclone/rclone:1 config
   ```
2. **Make `gdrive`:**
   - choose *n* (new remote), name it **`gdrive`**, storage **`drive`**;
   - leave client id and secret empty;
   - choose scope **`drive.file`**, which lets rclone see only the files it creates, never the rest of your Drive.

   When asked "Use web browser to automatically authenticate?", answer **n**. rclone then prints a command like `rclone authorize "drive" "eyJzY29wZSI6…"`.
3. **Get the token, with that scope:** on any computer with a browser, install rclone from [rclone.org/downloads](https://rclone.org/downloads/). Run **exactly the command it printed**, including the long quoted part, which carries the `drive.file` scope. Sign in with Google, then paste the token it gives back into the server's prompt. (A bare `rclone authorize "drive"` would grant access to your whole Drive.)
4. **Make `hsbackup`:** choose *n* again, name it **`hsbackup`**, storage **`crypt`**, and remote **`gdrive:hunarsetu-backups`**. Choose to *generate* a strong password, and a second one (the salt). **Save both in your password manager**: without them the off-site copies can never be decrypted.

The config file `rclone/rclone.conf` now holds a Google token. rclone keeps it private (mode 600, owned by you), and it is listed in `.gitignore`.

`.env` already says `BACKUP_RCLONE_REMOTE=hsbackup:`. Now run a backup by hand:

```bash
./scripts/backup.sh
```

You should see the database copied and the photos synced. In Google Drive, a `hunarsetu-backups` folder appears with unreadable names. That's the encryption working.

**Turn on the alert.** Create a free check at [healthchecks.io](https://healthchecks.io) with a period of 1 day and a grace of 2 hours, and put its ping URL in `.env` as `BACKUP_PING_URL`. If a night's backup fails or doesn't run, you get an email.

How retention works off-site:
- **Database backups** are kept for 30 days.
- **Photos** are mirrored. A photo deleted on the server, for example after a consent withdrawal, moves to `photos-deleted/<date>/` on the next nightly backup. That folder is removed for good 30 days later.
- **These deletions bypass Google Drive's trash.** So a deleted photo is gone from the off-site copy **at most 31 days** after it was deleted (plus any nights the backup didn't run, or refused until you accepted the deletion), and a database backup after 30 days. Use those numbers in the consent wording and the withdrawal procedure.
- **Safety brakes:**
  - if the photo store looks empty, or smaller by more than 10% and more than 5 photos, the backup **refuses to sync** and the alert fires, instead of letting the off-site copy follow it;
  - a single run deletes at most 20 photos.
- **After deleting many photos on purpose** (a consent withdrawal), the guard will refuse until you accept it once: `BACKUP_ACCEPT_DELETIONS=1 ./scripts/backup.sh`. Never use it when you don't know why photos are missing; restore them instead (step 8.4).

## 8. Check it before anyone relies on it

1. **Smoke test:** do the [smoke test](runbook.md#frontend-on-vercel) on a real phone on mobile data. Log in as a test worker, capture one photo, see it reach `SUBMITTED`, and see the mentor open the photo.

   **Pilot switches, after this and every later deploy:** the [pilot switches check](runbook.md#pilot-switches-check-after-every-deploy). In short, every line must give the answer shown, or stop and fix it before anyone is onboarded:
   ```bash
   docker compose logs backend | grep 'Pilot switches' | tail -1   # marketplace public=false, registration enabled=false, demo seed=false, passport enabled=false, booking evidence enabled=false (profiles: vm,pilot)
   API=https://<API_DOMAIN>
   curl -s -o /dev/null -w '%{http_code}\n' "$API/api/v1/workers"                                    # 401
   curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $TOKEN" "$API/api/v1/workers"  # 403, with the test worker's token (never create a test mentor in a pilot trade)
   curl -s -w '\n%{http_code}\n' -X POST -H 'Content-Type: application/json' \
     -d '{"name":"Switch Check","email":"switch-check@example.invalid","password":"not-a-real-password"}' \
     "$API/api/v1/auth/register"                                                                  # 403 "Registration is closed"
   docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N "$MYSQL_DATABASE"' <<'SQL'
   SELECT COUNT(*) FROM customers WHERE phone IN ('9811223344', '9822334455', '9833445566', '9844556677', '9855667788', '9876501234');
   SQL
   ```

   The last prints `0`. The runbook shows how to get `$TOKEN` and what to do if an answer is wrong.
2. **Separate rate limits per phone, and they can't be faked.** These two checks verify it (Tailscale is expected to pass each phone's real IP and replace any value the phone sends):
   - **Two networks:** do [the two-network check](runbook.md#backend-deployment-checklist) against your public address. The second network must start again at `4`.
   - **Spoofing:** from one network, send six wrong logins, each claiming a different address:
     ```bash
     for n in 1 2 3 4 5 6; do curl -s -o /dev/null -w '%{http_code} ' -X POST -H 'Content-Type: application/json' \
       -H "X-Forwarded-For: 203.0.113.$n" -d '{"phone":"9000000000","pin":"000000"}' https://<API_DOMAIN>/api/v1/auth/pin-login; done; echo
     ```
     The sixth must print `429`. If all six print `401`, faked addresses get through: stop and look at it before onboarding anyone.
3. **Restore drill:** `./scripts/restore.sh db/<a backup file name> restore_drill` downloads from Google Drive, decrypts, checks and restores into a scratch database, then prints row counts. Drop the scratch database with the command it prints. Write down the date.
4. **Photo restore, so you know it works:** `./scripts/restore-photos.sh` copies the off-site photos back into Garage. Files already there are skipped, and nothing is deleted. To bring back photos deleted on a given day, run `./scripts/restore-photos.sh deleted/20261229`.

## Day to day

| Task | Command (in `~/handymanhub/deploy/vm`) |
|---|---|
| Deploy the latest `main`, with security updates for MySQL, Caddy, Tailscale and Java | `./scripts/deploy.sh`, at least monthly |
| After every deploy | the [pilot switches check](runbook.md#pilot-switches-check-after-every-deploy) |
| What's running | `docker compose ps` |
| Backend logs | `docker compose logs -f --tail=200 backend` |
| Tailscale / Funnel status | `docker compose exec tailscale tailscale funnel status` |
| Last backups | `tail backups/backup.log` |

- **After a power cut:** the computer boots by itself (step 1). On Linux the stack then starts on its own; on Windows it starts after sign-in. Check with `docker compose ps`.
- **Never run `docker compose down -v`.** The `-v` deletes the database and the photos.
- **Upgrading Garage:** it is pinned to a version (`dxflrs/garage:v2.6.0` in `docker-compose.home.yml`), so a deploy never changes it by surprise. Every few months, check [Garage's releases](https://git.deuxfleurs.fr/Deuxfleurs/garage/releases) for security fixes. To upgrade:
  1. read the release notes;
  2. run `./scripts/backup.sh`;
  3. change the tag;
  4. run `./scripts/deploy.sh`;
  5. confirm `docker compose exec garage /garage status` shows the node with its role, and that a mentor can still open a photo.
- **Changing a database password** works as described in [deploy-oracle.md → Rotating a database password](deploy-oracle.md#running-it-day-to-day).

## When something goes wrong

| Symptom | Likely cause |
|---|---|
| The address doesn't open from mobile data | Funnel isn't allowed in Access controls (step 3.3), HTTPS certificates are off (step 3.2), or the computer is off. `docker compose logs tailscale` usually says which. |
| Photos stay "waiting to send" and Garage logs `SignatureDoesNotMatch` | `MEDIA_S3_PUBLIC_ENDPOINT` isn't exactly `https://` + `API_DOMAIN`. Fix it, then run `./scripts/deploy.sh --no-pull --no-build`. |
| Photos are refused with a CORS error in the browser | `APP_CORS_ALLOWED_ORIGINS` doesn't exactly match the Vercel URL. Fix it and deploy again; `garage-init.sh` updates the photo bucket's CORS too. |
| healthchecks.io says a backup is late | `tail backups/backup.log`. If it says "refusing to sync", see step 7 (accepting deliberate deletions) or restore the photos. If Google refused, reconnect `gdrive` with the exact command from step 7.1, in `deploy/vm`, as your user (not with sudo); if `rclone.conf` was ever made by root, first run `sudo chown -R "$USER" rclone` there. |
| The two-network check shares one limit (every phone counts as one) | Docker gave the stack an address range the backend doesn't trust as a proxy. Run `docker network inspect hunarsetu_default \| grep Subnet`; if it is `10.x`, add `\|10\.\d{1,3}\.\d{1,3}\.\d{1,3}` just before the closing `'` of `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` in `docker-compose.home.yml` (a value in `.env` has no effect here) and run `./scripts/deploy.sh --no-pull --no-build`. |
| Everything worked, then stopped after a Windows update | Windows restarted and nobody signed in, so Docker Desktop isn't running. |

## Moving to a VPS later

The same `deploy/vm/` files run on a VPS. You can keep the home layer, which brings Garage and Tailscale with it, or switch to the VM layer with R2.

To move:
1. Run `./scripts/backup.sh` at home.
2. Set the stack up on the VPS.
3. Restore the database with `restore.sh … --into-live`.
4. Copy the photos with `./scripts/restore-photos.sh`.
5. Point Vercel at the new address.

Phones keep anything unsent during the switch.
