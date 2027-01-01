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

## 2. Create everything with one template

The file [`deploy/aws/hunarsetu.yaml`](../deploy/aws/hunarsetu.yaml) is a CloudFormation template. Uploading it once creates all of these:
- the server: t3.small, Ubuntu 24.04, a 20 GB encrypted disk;
- a fixed public IP;
- a firewall that opens only HTTP and HTTPS;
- the photos bucket, with its upload rule for your Vercel URL;
- the backups bucket, which deletes backups after about 31 days;
- one access user for each bucket, with only the permissions it needs.

On its first boot, the server also installs Docker, a 2 GB swap file, automatic security updates and the nightly backup.

1. Download the template from GitHub: open the file, then *Download raw file*.
2. In the console, check the region is **Mumbai**. Then go to *CloudFormation → Create stack → With new resources*, choose *Upload a template file*, and pick `hunarsetu.yaml`.
3. **Get the Ubuntu image ID.** Click the **CloudShell** icon (`>_`) in the console's top bar, wait for the prompt, and paste:
   ```bash
   aws ssm get-parameter --region ap-south-1 --name /aws/service/canonical/ubuntu/server/24.04/stable/current/amd64/hvm/ebs-gp3/ami-id --query Parameter.Value --output text
   ```
   It prints an ID like `ami-0abc123…`. Copy it. The template takes a fixed ID on purpose: a live lookup would replace the server with an empty one the next time the stack is updated.
4. **Stack name:** `hunarsetu`. **Parameters:**
   - **VercelOrigin:** your Vercel production URL, exactly, with no trailing slash, for example `https://handymanhub-frontend.vercel.app`.
   - **BucketSuffix:** something of your own, such as your name in lowercase. Bucket names must be unique across all of AWS.
   - **UbuntuAmi:** the ID from CloudShell.
   - Leave the rest as they are.
5. Tick *I acknowledge that AWS CloudFormation might create IAM resources* (on the last page or on *Configure stack options*), and create the stack.
6. Wait for **CREATE_COMPLETE**, which takes about 5 minutes. Then open the stack's **Outputs** tab: every value below comes from there.

If the stack fails, the *Events* tab names the resource and the reason. Two common causes:
- **A bucket name is taken:** delete the stack and choose another `BucketSuffix`.
- **After any failed attempt,** the buckets stay behind, because they are kept on purpose. Before retrying with the same `BucketSuffix`, delete the empty `hunarsetu-evidence-<suffix>` and `hunarsetu-backups-<suffix>` buckets in S3, or use a new suffix.
- **No default VPC:** some older accounts deleted theirs. Create one with *VPC → Your VPCs → Actions → Create default VPC*.

**Deleting the stack keeps both buckets and the server's disk on purpose,** so a wrong click can't destroy participants' data. See "Stopping everything" at the end for how to remove them.

## 3. A domain name for the API

HTTPS needs a name, not a bare IP. The Vercel app is HTTPS, and browsers block it from calling a plain-HTTP API.

- **Free:** at [duckdns.org](https://www.duckdns.org), sign in, create a subdomain such as `hunarsetu-api`, and set its IP to the stack's **ServerPublicIp**. Your API is then `hunarsetu-api.duckdns.org`.
- **Own domain:** add an `A` record, for example `api.yourdomain.in`, pointing to that address. Add no `AAAA` (IPv6) record.

Check from your computer: `nslookup hunarsetu-api.duckdns.org` must print that address.

## 4. Access keys for the two users

AWS can't put access keys' secrets in the template without showing them in the console, so you create these two by hand:

1. Go to *IAM → Users*. Open the user named in the Outputs as **MediaUserName**. It starts with `hunarsetu-MediaUser`.
2. Under *Security credentials → Create access key*, choose *Application running on an AWS compute service* and tick the acknowledgement. AWS suggests an instance role, but the backend reads fixed keys from `.env`. Copy both values into a password manager straight away; the secret is shown only once.
3. Repeat for **BackupUserName**.

## 5. Open a shell on the server

No SSH key is needed. Open the **ConnectToServer** link from the Outputs, choose the **Session Manager** tab, and click *Connect*. A terminal opens in the browser. Switch to the normal user first:

```bash
sudo su - ubuntu
```

Then check that the first-boot set-up has finished:

```bash
ls ~/SETUP_DONE
```

If the file isn't there yet, wait a minute and try again. The progress is in `sudo tail /var/log/hunarsetu-setup.log`.
- **If that log ends in an error,** run the set-up again; it is safe to re-run:
  ```bash
  sudo SUDO_USER=ubuntu ~/handymanhub/deploy/vm/scripts/setup-host.sh && touch ~/SETUP_DONE
  ```
- **Once `SETUP_DONE` exists,** type `exit`, then `sudo su - ubuntu` again, so your shell can use Docker.

The repository is already in `~/handymanhub`.

Session Manager needs no port open, so the firewall has no SSH rule at all.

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
MEDIA_S3_BUCKET=<PhotosBucketName from the Outputs>
MEDIA_S3_ACCESS_KEY_ID=<hunarsetu-media key>
MEDIA_S3_SECRET_ACCESS_KEY=<hunarsetu-media secret>
BACKUP_S3_BUCKET=<BackupsBucketName from the Outputs>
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
2. Put the Vercel production URL in `.env` as `APP_CORS_ALLOWED_ORIGINS`, and in the template's **VercelOrigin** (if it changed, update the stack with the new value).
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
- **Memory:** if the backend restarts on its own, check whether it was killed for lack of memory: `docker inspect -f '{{.State.OOMKilled}}' $(docker compose ps -q backend)` prints `true` if so (also `sudo journalctl -k | grep -i oom`). A larger instance type, such as t3.medium (4 GB), is the fix. t3.medium needs the paid plan first. Then choose *Update stack → Make a direct update*, but **preview it as a change set** and go ahead only if the `Server` row says **Replacement: False**. Changing only **InstanceType** restarts the server and keeps its IP and data. **Never change UbuntuAmi:** that replaces the server with an empty one.
- **Stopping everything at the end:**
  1. Take a last backup and download the exports you need.
  2. Delete both users' access keys: *IAM → Users →* each `hunarsetu-` user *→ Security credentials → Access keys → Actions → Deactivate*, then *Delete*. Until then, the stack can't delete those users.
  3. Point the DuckDNS name (or `A` record) away, and take down the Vercel app or change its API address. Otherwise the name points at an IP that AWS may give to someone else, who would then receive logins.
  4. Delete the `hunarsetu` stack in CloudFormation. This removes the server, the IP, the firewall and the two users. The buckets and the disk are kept on purpose.
  5. Delete every kept disk (*EC2 → Volumes*, any 20 GB one that is *available*). It holds `.env` with every secret.
  6. Empty and delete both buckets.

  Withdrawn participants' data must already be gone from the backups by then. See [Consent withdrawal](runbook.md#consent-withdrawal).
