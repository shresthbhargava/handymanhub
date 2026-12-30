# Deploying the backend on Oracle Cloud (Always Free)

This puts the HunarSetu backend, its MySQL database and HTTPS on one free Oracle Cloud VM. The frontend stays on Vercel and photos stay on Cloudflare R2.

```
Phone ──HTTPS──▶ Vercel (the app's files)
  │
  ├──HTTPS──▶ Oracle VM ── Caddy (HTTPS, port 443)
  │                          └─▶ Spring Boot backend ─▶ MySQL 8.4
  │                                                       └─ nightly encrypted backup ─▶ R2 (backups bucket)
  └──HTTPS──▶ Cloudflare R2 (photos, uploaded straight from the phone)
```

Everything for the VM is in [`deploy/vm/`](../deploy/vm/): a Docker Compose file, the Caddy config, and scripts for set-up, deploys, grants, backups and restores. The same files work on any Ubuntu VM, so a paid VPS needs no changes if you ever move: start at step 6.

**What it costs:** ₹0 within Oracle's Always Free limits, the R2 free tier (10 GB) and Vercel's free plan. Oracle needs a card at sign-up, for identity checks.

**What you are taking on:** you run this server yourself. That means keeping an eye on it, reading logs when something breaks, and doing restore drills. The scripts make each of those a single command.

Time needed: about 1–2 hours the first time.

---

## 1. Oracle account

1. Sign up at [cloud.oracle.com](https://cloud.oracle.com).
2. **Choose the home region carefully: India South (Hyderabad) or India West (Mumbai).** Always Free compute only runs in your home region, and **the home region can't be changed later**. An Indian region keeps the pilot's data in India and close to the phones.
3. **Upgrade the account to Pay As You Go** (Billing → Upgrade). Within the Always Free limits it still costs nothing. But Oracle reclaims *idle* VMs on free-only accounts, where idle means CPU under 20% for 7 days, and a small pilot will look idle.
4. **Set a budget alert:** Billing → Budgets, a budget of ₹100 with an alert at 1%. If anything ever starts to cost money, you hear about it the same day.

## 2. Create the VM

Go to Compute → Instances → **Create instance**:

| Setting | Value |
|---|---|
| Image | **Canonical Ubuntu 24.04** (the `aarch64` build, which is chosen automatically for the Ampere shape) |
| Shape | **VM.Standard.A1.Flex** (Ampere), **2 OCPU, 12 GB memory**. Since mid-2026 that is the whole Always Free Ampere allowance. |
| Networking | Create a new VCN with a public subnet; **assign a public IPv4 address** |
| SSH keys | Upload your public key (`~/.ssh/id_ed25519.pub`; make one with `ssh-keygen -t ed25519` if you don't have one) |
| Boot volume | 50 GB (the default is fine; Always Free includes 200 GB in total) |

If you get **"Out of capacity"**, try another availability domain in the same region, try again later, or start with 1 OCPU and 6 GB and resize afterwards. Don't use the tiny AMD "E2.1.Micro" shape: its 1 GB of memory can't run MySQL and Java together.

Write down the **public IP address** once it is running.

## 3. Open ports 80 and 443 in Oracle's firewall

Oracle has a firewall in front of the VM (the security list) as well as one inside it. Step 6 opens the inside one.

Go to Networking → Virtual Cloud Networks → your VCN → Security → the subnet's **Default Security List** → **Add Ingress Rules**:

| Source CIDR | Protocol | Destination port |
|---|---|---|
| `0.0.0.0/0` | TCP | `80` |
| `0.0.0.0/0` | TCP | `443` |
| `0.0.0.0/0` | UDP | `443` |

Port 80 is needed even though the API is HTTPS-only. Let's Encrypt checks it to issue the certificate, and Caddy redirects everything on it to HTTPS. Leave SSH (22) as it is, and never open MySQL (3306).

## 4. A domain name for the API

HTTPS needs a name, not a bare IP. The Vercel app is HTTPS, and browsers block it from calling a plain-HTTP API.

- **Free:** at [duckdns.org](https://www.duckdns.org), sign in, create a subdomain such as `hunarsetu-api`, and set its IP to the VM's public IP. Your API is then `hunarsetu-api.duckdns.org`.
- **Own domain:** add an `A` record, for example `api.yourdomain.in`, pointing to the VM's public IP.

Check it from your laptop: `nslookup hunarsetu-api.duckdns.org` must print the VM's IP.

## 5. Cloudflare R2: two buckets

1. **`hunarsetu-evidence`**, for photos. Follow [Photo storage](runbook.md#photo-storage-cloudflare-r2) in the runbook: private bucket, CORS rule for the Vercel URL, and an API token with *Object Read & Write* on this bucket only.
2. **`hunarsetu-backups`**, for database backups. Keep it private, create a second API token with *Object Read & Write* on **this bucket only**, and add a lifecycle rule that deletes objects after 30 days.

Backups go to their own bucket so a lifecycle rule there can never delete photos. See the warning about `evidence/` in the runbook.

## 6. Prepare the server

```bash
ssh ubuntu@<vm-public-ip>
```

```bash
git clone https://github.com/shresthbhargava/handymanhub.git
```

```bash
cd handymanhub && sudo ./deploy/vm/scripts/setup-host.sh
```

`setup-host.sh` does the following:
- installs Docker;
- opens ports 80/443 in the VM's own firewall (Oracle's Ubuntu images block them by default);
- turns on automatic security updates;
- schedules the nightly backup for 02:30 IST.

It's safe to run again.

**Log out and SSH back in**, so your user can run `docker`.

If the repository is private, clone it with a GitHub [deploy key](https://docs.github.com/en/authentication/connecting-to-github-with-ssh/managing-deploy-keys) (read-only, this repository only) rather than your personal password or token.

## 7. Fill in the settings

```bash
cd ~/handymanhub/deploy/vm && cp .env.example .env && chmod 600 .env && nano .env
```

Generate every password and secret with `openssl rand -hex 32`, run once per value. The scripts read `.env` with bash, so a value you type by hand should use only letters, digits and `- _ . : / @ +`, or be wrapped in single quotes. `.env.example` explains each line. Then **save a copy of the finished `.env` in a password manager**:

| Lose this | And this happens |
|---|---|
| `BACKUP_PASSPHRASE` | the backups can't be decrypted |
| `AUDIT_PSEUDONYM_KEY` | the audit log can't be linked to old rows |
| `PILOT_EXPORT_KEY` | the research pseudonyms change mid-study |
| `PASSPORT_SIGNING_KEY` (with `PASSPORT_PUBLIC_KEY`), once passports are on | no new passport can be signed with it: generate a new pair, and every passport already shown shows "can't check" once its old public key is no longer published (see [Passport keys](runbook.md#passport-keys)) |

`.env` is listed in `.gitignore`. Never commit it, and never paste it into a chat or an issue.

For the first start, set `ADMIN_EMAIL` and `ADMIN_PASSWORD` (a long generated password). That creates the first admin account on the empty database.

## 8. Deploy

```bash
./scripts/deploy.sh
```

The backend runs with `SPRING_PROFILES_ACTIVE=vm,pilot` (set in `docker-compose.yml`): `vm` for this host, `pilot` because real participants are onboarded here, which closes the marketplace and self-registration and keeps the demo data out. Never remove `pilot`, and don't override the variable in `.env`. Only a deployment with the `pilot` profile may hold real participants ([runbook](runbook.md#real-participants-only-on-a-pilot-deployment)).

The first run builds the backend image, which takes several minutes. It then:

1. starts MySQL;
2. starts the backend, which applies the database migrations as the migration user;
3. gives the application user table grants, with `SELECT`/`INSERT` only on `audit_events`, so SQL sent over the app's own connection can't change or delete the audit log (a bug or SQL injection can't rewrite it; someone who takes over the whole backend process still could, since it also holds the migration password for Flyway);
4. waits until the backend is healthy;
5. starts Caddy, which fetches the HTTPS certificate.

Check from your laptop:

```bash
curl https://hunarsetu-api.duckdns.org/actuator/health
```

It must answer `{"status":"UP"}`. Then delete the `ADMIN_EMAIL` and `ADMIN_PASSWORD` lines from `.env` and run `./scripts/deploy.sh --no-pull --no-build`, so the running container forgets them too. They are only used while the database is empty.

## 9. Connect the frontend

1. In Vercel, set `NEXT_PUBLIC_API_BASE_URL=https://hunarsetu-api.duckdns.org`, `NEXT_PUBLIC_MEDIA_ORIGIN=https://<account-id>.r2.cloudflarestorage.com` and `NEXT_PUBLIC_VERIFY_ORIGIN=<the production app's origin>`, for Production and Preview. Then redeploy. See [Frontend on Vercel](runbook.md#frontend-on-vercel).
2. Put the Vercel production URL in `.env` as `APP_CORS_ALLOWED_ORIGINS`, and the same URL in the R2 evidence bucket's CORS rule. **`NEXT_PUBLIC_VERIFY_ORIGIN` must be listed in `APP_CORS_ALLOWED_ORIGINS` too**, or every passport scan shows "can't check yet": `/verify/` on that origin asks the backend for the keys and the status. It is normally the production app's URL, already listed; if it is another origin, add it, comma-separated.
3. Apply the new `.env`: `./scripts/deploy.sh --no-pull --no-build`.

## 10. Check it works before anyone relies on it

1. **Smoke test:** do the [post-deploy smoke test](runbook.md#frontend-on-vercel). Log in as a test worker on a real phone, capture one photo, and see it reach `SUBMITTED` and the mentor's queue.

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
2. **Client IPs:** do [the two-network rate-limit check](runbook.md#backend-deployment-checklist). With Caddy on the same VM it should pass as is, because Caddy forwards from the Docker network, which the backend trusts.
3. **A backup:** run `./scripts/backup.sh` by hand and check that the file appears in the `hunarsetu-backups` bucket.
4. **A restore drill:** `./scripts/restore.sh db/<that file name> restore_drill`. It downloads, decrypts and checks the backup is complete, restores it into a scratch database, then prints row counts to compare with the live ones. Drop the scratch database afterwards with the command it prints. Write down the date and how long it took.
5. **Alerts, so problems find you instead of the other way round** (both free):
   - **Backups:** create a check at [healthchecks.io](https://healthchecks.io) with a period of 1 day and a grace of 2 hours, and put its ping URL in `.env` as `BACKUP_PING_URL`. Every successful backup pings it; if a night's backup fails or doesn't run, you get an email. Without this, backups could stop unnoticed while the bucket's 30-day rule quietly deletes the old ones.
   - **The API itself:** add an HTTPS monitor for `https://<API_DOMAIN>/actuator/health` at an uptime service such as UptimeRobot, with certificate-expiry alerts turned on. Let's Encrypt no longer emails before a certificate expires, so this is how you hear about a failed renewal.

---

## Running it day to day

| Task | Command (in `~/handymanhub/deploy/vm`) |
|---|---|
| Deploy the latest `main` | `./scripts/deploy.sh` |
| After every deploy | the [pilot switches check](runbook.md#pilot-switches-check-after-every-deploy) |
| See what's running | `docker compose ps` |
| Backend logs | `docker compose logs -f --tail=200 backend` |
| Last backups | `tail backups/backup.log` |
| Back up before something risky | `./scripts/backup.sh` |
| Disk space | `df -h /` and `docker system df` |
| Free old Docker images | `docker image prune -f` |
| Reboot the VM | `sudo reboot`: every container starts again by itself (`restart: unless-stopped`) |

- **Certificates** renew themselves. Let's Encrypt no longer sends expiry emails, so the uptime monitor from step 10 is what warns you if a renewal fails.
- **Security updates** for Ubuntu and the Docker packages install themselves. When `/var/run/reboot-required` exists, reboot at a quiet time. MySQL, Caddy and the Java base image are updated by every `./scripts/deploy.sh` (without `--no-build`), so run it at least monthly even when there is no new code.
- When an automatic update installs a new Docker version, Docker restarts and the whole stack is down for under a minute (around 06:00 UTC, early morning in India). Phones keep their unsent work and send it once the API is back.
- **Never run `docker compose down -v`.** The `-v` deletes the database volume. `docker compose down` (without `-v`) and `docker compose restart` are safe.
- **Leave the VM's timezone at UTC.** The backup runs at 21:00 UTC, which is 02:30 IST.
- **Rotating a secret:** follow [Rotating secrets](runbook.md#rotating-secrets), change it in `.env`, then run `./scripts/deploy.sh --no-pull --no-build`.
- **Rotating a database password** is different: MySQL only reads the `MYSQL_*` passwords when the database is first created, so changing `.env` alone locks the app out. Change it in MySQL first, then in `.env`:
  ```bash
  NEW=$(openssl rand -hex 32)
  docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot' <<< "ALTER USER 'hs_app'@'%' IDENTIFIED BY '$NEW';"
  ```
  Put `$NEW` in `.env` as `MYSQL_APP_PASSWORD` (or the migration user and `MYSQL_MIGRATION_PASSWORD`), then run `./scripts/deploy.sh --no-pull --no-build`. For the root password, use `'root'@'%'` and `'root'@'localhost'`, and recreate the container (`docker compose up -d --force-recreate mysql`) so its healthcheck and scripts see the new value.
- **Restoring the live database:** see the comments in `scripts/restore.sh` and [Backup and restore](runbook.md#backup-and-restore). It means stopping the backend, restoring with `--into-live` (which first checks the backup is complete and saves the current database to `backups/`), granting, then starting it again. Then repeat any consent withdrawals made since that backup.

## When something goes wrong

| Symptom | Likely cause |
|---|---|
| `curl` to the domain times out | Port 443 is closed in one of the two firewalls (step 3, or re-run `setup-host.sh`), or the domain doesn't point at the VM (step 4). |
| Caddy logs a certificate error | Port 80 is closed, or DNS isn't pointing at the VM yet. Fix it and run `docker compose restart caddy`. |
| `deploy.sh` says a migration failed | Read `docker compose logs backend`. Don't run the app until it's fixed: the schema must match the migrations. |
| Backend not healthy | Usually a missing or wrong value in `.env`. The first error in `docker compose logs backend` names it. |
| The app says "check your connection", but the API is up | `APP_CORS_ALLOWED_ORIGINS` doesn't exactly match the Vercel URL (scheme, no trailing slash). |
| Photos stay "waiting to send" | The R2 CORS rule or `NEXT_PUBLIC_MEDIA_ORIGIN` is wrong. See the runbook. |
| Email from Oracle about reclaiming an idle instance | The account isn't on Pay As You Go yet (step 1.3). |
| healthchecks.io says a backup is late | `tail backups/backup.log` shows why. Fix it, then run `./scripts/backup.sh` by hand. |
| Every phone shares one rate limit after you added IPv6 | Docker's proxy hides the client address of IPv6 connections. Keep the domain IPv4-only (an `A` record, no `AAAA`). |

**If Oracle ever changes its terms or closes the account:** the database is in last night's backup in R2, and the photos are in R2 too. Create any Ubuntu VM elsewhere, then follow steps 6–9 with the same `.env`. Then restore the latest backup into the live database (stop the backend, `restore.sh ... --into-live`, grant, start).
