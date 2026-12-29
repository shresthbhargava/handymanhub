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
   - Arguments: `-d Ubuntu -- /home/<you>/handymanhub/deploy/vm/scripts/backup.sh`

   Tick "Run whether user is logged on or not".

## 3. Tailscale: account, HTTPS and Funnel

1. Sign up at [tailscale.com](https://tailscale.com) with Google or GitHub. It's free, with no card.
2. In the admin console go to **DNS**:
   - turn on **MagicDNS**;
   - turn on **HTTPS Certificates**;
   - note your **tailnet name**, which looks like `tail1234.ts.net`.
3. In **Access controls**, make sure the policy has a Funnel attribute. The admin console offers to add it the first time a device asks for Funnel. If it doesn't, add it yourself:
   ```json
   "nodeAttrs": [
     { "target": ["autogroup:member"], "attr": ["funnel"] }
   ]
   ```
4. In **Settings → Keys**, **generate an auth key**: one-off, not ephemeral, "pre-approved" on if offered. You'll paste it into `.env` once.

You don't need to install the Tailscale app on the computer. The stack runs its own Tailscale container.

Your public address will be **`https://hunarsetu.<tailnet-name>`**, for example `https://hunarsetu.tail1234.ts.net`.

## 4. Fill in the settings

```bash
cd ~/handymanhub/deploy/vm && cp .env.home.example .env && chmod 600 .env && nano .env
```

- Generate each password and secret with `openssl rand -hex 32`.
- The photo storage key needs two special formats: `echo "GK$(openssl rand -hex 12)"` for `GARAGE_KEY_ID`, and `openssl rand -hex 32` for `GARAGE_SECRET_KEY`.
- `TS_AUTHKEY` is the key from step 3.
- `API_DOMAIN` is your public name without `https://`, e.g. `hunarsetu.tail1234.ts.net`.
- `MEDIA_S3_PUBLIC_ENDPOINT` is `https://` plus that same name. It must match exactly, or photo uploads are refused.
- `APP_CORS_ALLOWED_ORIGINS` is your Vercel URL.
- Set `ADMIN_EMAIL` and `ADMIN_PASSWORD` for the first start.
- **Save a copy of the finished `.env` in a password manager.** Losing `BACKUP_PASSPHRASE` makes backups unreadable. Losing `AUDIT_PSEUDONYM_KEY` or `PILOT_EXPORT_KEY` breaks the research data's continuity.

## 5. Deploy

```bash
./scripts/deploy.sh
```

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

See [Frontend on Vercel](runbook.md#frontend-on-vercel) for the rest of the Vercel settings.

## 7. Off-site backups to Google Drive (encrypted)

The computer's own disk is not a backup: if it dies or is stolen, everything on it is gone. Every night `backup.sh` does two things:
- encrypts the database dump and copies it to Google Drive;
- copies every photo there too.

Both go through an rclone **crypt** remote, so Google only ever sees scrambled names and contents. It's free with no card, using your Google account's 15 GB.

**Create the remotes once.**

1. **Get a Google Drive token** on any computer with a browser. Install rclone from [rclone.org/downloads](https://rclone.org/downloads/), run the following, sign in with Google, and copy the token it prints:
   ```bash
   rclone authorize "drive"
   ```
2. **Run the setup on the server:**
   ```bash
   cd ~/handymanhub/deploy/vm && mkdir -p rclone && docker run --rm -it -v "$PWD/rclone:/config/rclone" rclone/rclone:1 config
   ```
3. **Make `gdrive`:** choose *n* (new remote), name it **`gdrive`**, storage **`drive`**, and scope **`drive.file`**. That scope lets rclone see only the files it creates. Leave client id and secret empty. When asked about auto config, answer *n*, then paste the token from step 1.
4. **Make `hsbackup`:** choose *n* again, name it **`hsbackup`**, storage **`crypt`**, and remote **`gdrive:hunarsetu-backups`**. Choose to *generate* a strong password, and a second one (the salt). **Save both in your password manager**: without them the off-site copies can never be decrypted.
5. **Lock down the config file.** The rclone config now holds a Google token:
   ```bash
   chmod 600 rclone/rclone.conf
   ```
   It is listed in `.gitignore`.

`.env` already says `BACKUP_RCLONE_REMOTE=hsbackup:`. Now run a backup by hand:

```bash
./scripts/backup.sh
```

You should see the database copied and the photos synced. In Google Drive, a `hunarsetu-backups` folder appears with unreadable names. That's the encryption working.

**Turn on the alert.** Create a free check at [healthchecks.io](https://healthchecks.io) with a period of 1 day and a grace of 2 hours, and put its ping URL in `.env` as `BACKUP_PING_URL`. If a night's backup fails or doesn't run, you get an email.

How retention works off-site:
- **Database backups** are kept for 30 days.
- **Photos** are mirrored. A photo deleted on the server, for example after a consent withdrawal, moves to `photos-deleted/<date>/` and is removed for good after 30 days.
- **A run deletes at most 100 photos,** so a damaged photo store can't wipe the backup.

## 8. Check it before anyone relies on it

1. **Smoke test:** do the [smoke test](runbook.md#frontend-on-vercel) on a real phone on mobile data. Log in as a test worker, capture one photo, see it reach `SUBMITTED`, and see the mentor open the photo.
2. **Separate rate limits per phone:** do [the two-network check](runbook.md#backend-deployment-checklist), using your public address. Tailscale passes each phone's real IP and replaces any value the phone sends, so each phone gets its own login limit.
3. **Restore drill:** `./scripts/restore.sh db/<a backup file name> restore_drill` downloads from Google Drive, decrypts, checks and restores into a scratch database, then prints row counts. Drop the scratch database with the command it prints. Write down the date.
4. **Photo restore, so you know it works:** `./scripts/restore-photos.sh` copies the off-site photos back into Garage. Files already there are skipped, and nothing is deleted. To bring back photos deleted on a given day, run `./scripts/restore-photos.sh deleted/20261229`.

## Day to day

| Task | Command (in `~/handymanhub/deploy/vm`) |
|---|---|
| Deploy the latest `main`, with security updates for MySQL, Caddy, Garage and Java | `./scripts/deploy.sh`, at least monthly |
| What's running | `docker compose ps` |
| Backend logs | `docker compose logs -f --tail=200 backend` |
| Tailscale / Funnel status | `docker compose exec tailscale tailscale funnel status` |
| Last backups | `tail backups/backup.log` |

- **After a power cut:** the computer boots by itself (step 1). On Linux the stack then starts on its own; on Windows it starts after sign-in. Check with `docker compose ps`.
- **Never run `docker compose down -v`.** The `-v` deletes the database and the photos.
- **Changing a database password** works as described in [deploy-oracle.md → Rotating a database password](deploy-oracle.md#running-it-day-to-day).

## When something goes wrong

| Symptom | Likely cause |
|---|---|
| The address doesn't open from mobile data | Funnel isn't allowed in Access controls (step 3.3), HTTPS certificates are off (step 3.2), or the computer is off. `docker compose logs tailscale` usually says which. |
| Photos stay "waiting to send" and Garage logs `SignatureDoesNotMatch` | `MEDIA_S3_PUBLIC_ENDPOINT` isn't exactly `https://` + `API_DOMAIN`. Fix it, then run `./scripts/deploy.sh --no-pull --no-build`. |
| Photos are refused with a CORS error in the browser | `APP_CORS_ALLOWED_ORIGINS` doesn't exactly match the Vercel URL. Fix it and deploy again; `garage-init.sh` updates the photo bucket's CORS too. |
| healthchecks.io says a backup is late | `tail backups/backup.log`. If Google refused, the token may have expired: run `rclone config` again and reconnect `gdrive`. |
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
