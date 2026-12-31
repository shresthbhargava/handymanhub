# Deploying the backend on AWS

This puts the backend on one small AWS server: MySQL, the Spring Boot backend and Caddy (HTTPS) run in Docker. Photos and database backups go to AWS S3, and the frontend stays on Vercel. Everything you need is on this page; no other cloud account is involved.

**What it costs.** These figures are approximate, so check [EC2 pricing](https://aws.amazon.com/ec2/pricing/on-demand/) for the Mumbai region before you start.

| Item | Approximate cost per month |
| --- | --- |
| t3.small server | about US$16 |
| Public IPv4 address | about US$3.60 |
| 20 GB disk | about US$2 |
| S3 storage, for a pilot's photos | a few cents |

That is about US$22 a month in total. New accounts get Free Tier credits: US$100 at sign-up, plus up to US$100 more for trying some services.

**The free plan ends.** As AWS described it in 2025, a free-plan account ends after 6 months or when the credits run out, whichever comes first. The account is then closed and its servers and buckets are deleted, unless you upgrade to the paid plan first; unused credits carry over. Real participants' data will be on this server, so **upgrade before the free plan ends**. Check the current terms on the [Free Tier page](https://aws.amazon.com/free/).

## 1. AWS account

1. **Sign up** at [aws.amazon.com](https://aws.amazon.com/free/) and pick the free plan. AWS verifies a payment method. (A community guide, not AWS itself, reports that Indian accounts can verify with Aadhaar through DigiLocker instead.)
2. **Secure the root user.** Turn on multi-factor authentication (MFA): *IAM → Security recommendations → Add MFA*.
3. **Set a budget alert before creating anything.** Go to *Billing → Budgets → Create budget → Monthly cost budget*, set US$25, and add your email. AWS then emails you if spending heads past it. Credits may hide spending from a cost budget, so under its advanced options untick *Credits* if that option is ticked. You then see real usage while the credits pay for it.
4. **Choose the region.** At the top right, pick **Asia Pacific (Mumbai) ap-south-1** and keep it for every step below.

## 2. Create the server

Go to *EC2 → Launch instance*:

| Setting | Value |
| --- | --- |
| Name | `hunarsetu` |
| Image | **Ubuntu Server 24.04 LTS**, 64-bit (x86) |
| Instance type | **t3.small** (2 vCPU, 2 GB) |
| Key pair | Create one named `hunarsetu` and download `hunarsetu.pem`. Keep it safe: it is your only way in |
| Network | Create a security group with three inbound rules: **SSH (22) from My IP**, **HTTP (80) from anywhere**, **HTTPS (443) from anywhere** |
| Storage | **20 GB gp3** |

Not every instance type is allowed on every account plan. If t3.small is refused, upgrade the account plan rather than using t3.micro: 1 GB is too little for MySQL plus the backend.

Home and mobile IP addresses in India change often. If SSH stops connecting one day, edit the security group's SSH rule to *My IP* again.

Then give the server a fixed address. Go to *EC2 → Elastic IPs → Allocate*, then *Associate* it with the `hunarsetu` instance. Without this, the address changes every time the server stops.

## 3. A domain name for the API

HTTPS needs a name, not a bare IP. The Vercel app is HTTPS, and browsers block it from calling a plain-HTTP API.

- **Free:** at [duckdns.org](https://www.duckdns.org), sign in, create a subdomain such as `hunarsetu-api`, and set its IP to the **Elastic IP**. Your API is then `hunarsetu-api.duckdns.org`.
- **Own domain:** add an `A` record, for example `api.yourdomain.in`, pointing to the Elastic IP. Add no `AAAA` (IPv6) record.

Check from your computer: `nslookup hunarsetu-api.duckdns.org` must print the Elastic IP.

## 4. S3: two buckets and two access keys

Create both buckets in **ap-south-1**. Bucket names are global, so add something of your own, for example `hunarsetu-evidence-<yourname>`.

### Photos bucket

1. *S3 → Create bucket*. Leave **Block all public access** on.
2. Under *Permissions → Cross-origin resource sharing (CORS)*, paste the rule below. Use your Vercel production URL exactly, with no trailing slash:
   ```json
   [{"AllowedOrigins":["https://<vercel-production-url>"],"AllowedMethods":["PUT","GET"],"AllowedHeaders":["content-type"],"MaxAgeSeconds":3600}]
   ```
3. **Do not add a lifecycle rule to this bucket.** See [Photo storage](runbook.md#photo-storage-cloudflare-r2) in the runbook for why: it would delete verified photos too.

### Backups bucket

1. Create the bucket, private as well.
2. Under *Management → Create lifecycle rule*, scope it to the prefix `db/`. Set *Expire current versions of objects* after **30 days**, and *Delete expired object delete markers or incomplete multipart uploads* after **1 day**: a failed large upload otherwise leaves invisible parts you pay for. Leave versioning off. If it is ever turned on, also expire noncurrent versions after 30 days, or withdrawn participants' data stays longer than promised.

### Access keys

The backend and the backups each get their own IAM user, so a leaked key reaches only its own bucket.

1. Go to *IAM → Users → Create user*: `hunarsetu-media`, with no console access.
2. On that user, choose *Add permissions → Create inline policy → JSON*:
   ```json
   {"Version":"2012-10-17","Statement":[
     {"Effect":"Allow","Action":["s3:GetObject","s3:PutObject","s3:DeleteObject"],"Resource":"arn:aws:s3:::<photos-bucket>/*"},
     {"Effect":"Allow","Action":"s3:ListBucket","Resource":"arn:aws:s3:::<photos-bucket>"}
   ]}
   ```
   **Keep `s3:ListBucket`.** Without it, AWS answers "access denied" for a photo that doesn't exist, instead of "no such key". The backend relies on "no such key" to report a missing photo.
3. Under *Security credentials → Create access key*, choose *Application running on an AWS compute service*, tick the acknowledgement, and copy both values. AWS suggests an instance role instead, but the backend reads fixed keys from `.env`, so a key is needed here.
4. Create `hunarsetu-backup` the same way, with **this** policy. It can upload and read backups but never delete them, so someone who takes over the server can't wipe the off-site copies; the lifecycle rule does the deleting:
   ```json
   {"Version":"2012-10-17","Statement":[
     {"Effect":"Allow","Action":["s3:PutObject","s3:GetObject"],"Resource":"arn:aws:s3:::<backups-bucket>/*"},
     {"Effect":"Allow","Action":"s3:ListBucket","Resource":"arn:aws:s3:::<backups-bucket>"}
   ]}
   ```

## 5. Prepare the server

From your computer, in the folder with the `.pem` file, make the key private. On macOS or Linux:

```bash
chmod 400 hunarsetu.pem
```

On Windows (PowerShell), the equivalent:

```powershell
icacls hunarsetu.pem /inheritance:r /grant:r "$($env:USERNAME):R"
```

Then connect:

```bash
ssh -i hunarsetu.pem ubuntu@<elastic-ip>
```

On the server:

```bash
git clone https://github.com/shresthbhargava/handymanhub.git
```

```bash
cd handymanhub && sudo ./deploy/vm/scripts/setup-host.sh
```

`setup-host.sh` is safe to run again. It does the following:
- installs Docker;
- creates a 2 GB swap file, because this server has less than 4 GB of memory;
- turns on automatic security updates;
- schedules the nightly backup for 02:30 IST.

It prints "firewall left as it is". That is expected: on AWS, the security group is the firewall.

**Log out and SSH back in**, so your user can run `docker`.

If the repository is private, clone it with a GitHub [deploy key](https://docs.github.com/en/authentication/connecting-to-github-with-ssh/managing-deploy-keys) (read-only, this repository only), not your personal password or token.

## 6. Fill in the settings

```bash
cd ~/handymanhub/deploy/vm && cp .env.example .env && chmod 600 .env && nano .env
```

`.env.example` explains each line.

**Secrets.** Generate every password and secret with `openssl rand -hex 32`, run once per value. The scripts read `.env` with bash, so a value you type by hand should use only letters, digits and `- _ . : / @ +`, or be wrapped in single quotes.

**Fill in:**
- `API_DOMAIN`: your domain from step 3.
- `ACME_EMAIL`: your email, for the HTTPS certificate.
- `APP_CORS_ALLOWED_ORIGINS`: your Vercel production URL. You can fill it in at step 7.
- The AWS values below.

```bash
COMPOSE_FILE=docker-compose.yml:docker-compose.aws.yml
MEDIA_S3_ENDPOINT=https://s3.ap-south-1.amazonaws.com
MEDIA_S3_REGION=ap-south-1
MEDIA_S3_BUCKET=<photos-bucket>
MEDIA_S3_ACCESS_KEY_ID=<hunarsetu-media key>
MEDIA_S3_SECRET_ACCESS_KEY=<hunarsetu-media secret>
BACKUP_S3_BUCKET=<backups-bucket>
BACKUP_S3_ACCESS_KEY_ID=<hunarsetu-backup key>
BACKUP_S3_SECRET_ACCESS_KEY=<hunarsetu-backup secret>
```

`COMPOSE_FILE` adds `docker-compose.aws.yml`, which sizes MySQL and the backend for 2 GB of memory. `MEDIA_S3_REGION` must be `ap-south-1`, not `auto`: AWS rejects requests signed for any other region. The backup and restore scripts use the same value.

**For the first start only,** set `ADMIN_EMAIL` and `ADMIN_PASSWORD` (a long generated password). They create the first admin account on the empty database.

**Save a copy of the finished `.env` in a password manager.** Losing some values can't be undone:

| Lose this | And this happens |
|---|---|
| `BACKUP_PASSPHRASE` | the backups can't be decrypted |
| `AUDIT_PSEUDONYM_KEY` | the audit log can't be linked to old rows |
| `PILOT_EXPORT_KEY` | the research pseudonyms change mid-study |

`.env` is listed in `.gitignore`. Never commit it, and never paste it into a chat or an issue.

## 7. Deploy, connect the frontend, check

### Deploy

```bash
./scripts/deploy.sh
```

The backend image is built on the server itself, which is slow on 2 GB: expect several minutes. The script then:
1. starts MySQL;
2. starts the backend, which applies the database migrations;
3. gives the app's database user its table grants. The audit log only gets `SELECT` and `INSERT`, so the app itself can't change it;
4. waits until the backend is healthy;
5. starts Caddy, which fetches the HTTPS certificate.

The backend runs with the `vm,pilot` profiles. `pilot` closes the marketplace and self-registration and keeps demo data out. **Never remove `pilot`** while real participants are on this server.

From your computer:

```bash
curl https://<API_DOMAIN>/actuator/health
```

It must answer `{"status":"UP"}`.

Then **delete the `ADMIN_EMAIL` and `ADMIN_PASSWORD` lines** from `.env`, and run `./scripts/deploy.sh --no-pull --no-build` so the running container forgets them too.

### Connect the frontend

1. In Vercel, set these for Production and Preview, then redeploy (see [Frontend on Vercel](runbook.md#frontend-on-vercel)):
   - `NEXT_PUBLIC_API_BASE_URL=https://<API_DOMAIN>`
   - `NEXT_PUBLIC_MEDIA_ORIGIN=https://s3.ap-south-1.amazonaws.com`. Photo links are path-style, so the origin has no bucket name in it.
   - `NEXT_PUBLIC_VERIFY_ORIGIN=<the production app's URL>`
2. Put the Vercel production URL in `.env` as `APP_CORS_ALLOWED_ORIGINS`, and in the photos bucket's CORS rule (step 4).
3. Apply it with `./scripts/deploy.sh --no-pull --no-build`.

### Check it works before anyone relies on it

1. **Smoke test.** Do the [post-deploy smoke test](runbook.md#frontend-on-vercel): log in as a test worker on a real phone, capture one photo, and see it reach the mentor's queue.
2. **Pilot switches.** Do the [pilot switches check](runbook.md#pilot-switches-check-after-every-deploy) after this deploy and every later one.
3. **A backup.** Run `./scripts/backup.sh` by hand, and check that the file appears under `db/` in the backups bucket in the S3 console.
4. **A restore drill.** Run `./scripts/restore.sh db/<that file name> restore_drill`. It restores into a scratch database and prints row counts. Drop the scratch database afterwards with the command it prints.
5. **Alerts** (both free):
   - At [healthchecks.io](https://healthchecks.io), create a daily check with a 2-hour grace period, and put its ping URL in `.env` as `BACKUP_PING_URL`. You then get an email if a night's backup fails.
   - At an uptime service such as UptimeRobot, add an HTTPS monitor for `https://<API_DOMAIN>/actuator/health`, with certificate-expiry alerts turned on.

The runbook's weekly photo clean-ups ([Photo storage](runbook.md#photo-storage-cloudflare-r2)) use `MEDIA_S3_REGION` from `.env`, so they sign for `ap-south-1` here, as the backups do.

## Running it, and stopping it

Run these in `~/handymanhub/deploy/vm`:

| Task | Command |
|---|---|
| Deploy the latest `main` | `./scripts/deploy.sh`, then the pilot switches check |
| See what's running | `docker compose ps` |
| Backend logs | `docker compose logs -f --tail=200 backend` |
| Last backups | `tail backups/backup.log` |
| Back up before something risky | `./scripts/backup.sh` |
| Disk space | `df -h /` and `docker system df` |
| Free old Docker images | `docker image prune -f` |

- **Never run `docker compose down -v`.** The `-v` deletes the database. `docker compose down` and `docker compose restart` are safe.
- **Run `./scripts/deploy.sh` at least monthly,** even with no new code. It picks up security updates for MySQL, Caddy and Java. Ubuntu updates itself; reboot when `/var/run/reboot-required` exists.
- **Rotating secrets, database passwords and restoring the live database:** see [Rotating secrets](runbook.md#rotating-secrets) and [Backup and restore](runbook.md#backup-and-restore) in the runbook, and the comments in `scripts/restore.sh`.
- **Memory:** if the backend restarts on its own, check whether it was killed for lack of memory: `docker inspect -f '{{.State.OOMKilled}}' $(docker compose ps -q backend)` prints `true` if so (also `sudo journalctl -k | grep -i oom`). A larger instance type, such as t3.medium (4 GB), is the fix. Change it with *Instance state → Stop*, then *Actions → Instance settings → Change instance type*, then *Start*. The Elastic IP stays the same.
- **Stopping everything at the end:**
  1. Take a last backup and download the exports you need.
  2. Terminate the instance.
  3. **Release the Elastic IP.** An unattached IP is still charged.
  4. Empty and delete both buckets.
  5. Delete the two IAM users.

  Withdrawn participants' data must already be gone from the backups by then. See [Consent withdrawal](runbook.md#consent-withdrawal).
