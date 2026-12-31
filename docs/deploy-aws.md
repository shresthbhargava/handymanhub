# Deploying the backend on AWS

This runs the same setup as the [Oracle guide](deploy-oracle.md) on one small AWS server: MySQL, the Spring Boot backend and Caddy (HTTPS) in Docker. Photos and database backups go to AWS S3. The frontend stays on Vercel.

Only the AWS-specific steps are written out here. Where a step is identical, this guide links to the Oracle guide.

**What it costs.** These figures are approximate, so check [EC2 pricing](https://aws.amazon.com/ec2/pricing/on-demand/) for the Mumbai region before you start.

| Item | Approximate cost per month |
| --- | --- |
| t3.small server | about US$16 |
| Public IPv4 address | about US$3.60 |
| 20 GB disk | about US$2 |
| S3 storage, for a pilot's photos | a few cents |

That is about US$22 a month in total. New accounts get Free Tier credits: US$100 at sign-up, plus up to US$100 more for trying some services. Read the [Free Tier page](https://aws.amazon.com/free/) for how long they last and what happens when they run out.

## 1. AWS account

1. **Sign up** at [aws.amazon.com](https://aws.amazon.com/free/) and pick the free plan. AWS verifies a card, or in India possibly Aadhaar through DigiLocker; the second route is from a community guide, not official AWS documentation.
2. **Secure the root user.** Turn on multi-factor authentication (MFA): *IAM → Security recommendations → Add MFA*.
3. **Set a budget alert before creating anything.** Go to *Billing → Budgets → Create budget → Monthly cost budget*, set US$25, and add your email. AWS then emails you if spending heads past it.
4. **Choose the region.** At the top right, pick **Asia Pacific (Mumbai) ap-south-1** and keep it for every step below.

## 2. Create the server

Go to *EC2 → Launch instance*:

| Setting | Value |
| --- | --- |
| Name | `hunarsetu` |
| Image | **Ubuntu Server 24.04 LTS**, 64-bit (x86) |
| Instance type | **t3.small** (2 vCPU, 2 GB) |
| Key pair | Create one and download the `.pem` file. Keep it safe: it is your only way in |
| Network | Create a security group with three inbound rules: **SSH (22) from My IP**, **HTTP (80) from anywhere**, **HTTPS (443) from anywhere** |
| Storage | **20 GB gp3** |

Not every instance type is allowed on every account plan. If t3.small is refused, upgrade the account plan rather than using t3.micro: 1 GB is too little for MySQL plus the backend.

Then give the server a fixed address. Go to *EC2 → Elastic IPs → Allocate*, then *Associate* it with the `hunarsetu` instance. Without this, the address changes every time the server stops.

## 3. A domain name for the API

Same as [Oracle step 4](deploy-oracle.md#4-a-domain-name-for-the-api). Point the name, for example `hunarsetu-api.duckdns.org`, at the **Elastic IP**.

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
2. Under *Management → Create lifecycle rule*, scope it to the prefix `db/` and set *Expire current versions of objects* after **30 days**.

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
3. Under *Security credentials → Create access key*, choose *Application running outside AWS* and copy both values.
4. Repeat for `hunarsetu-backup`, with the same policy on the backups bucket.

## 5. Prepare the server

From your computer, in the folder with the `.pem` file:

```bash
chmod 400 hunarsetu.pem
```

```bash
ssh -i hunarsetu.pem ubuntu@<elastic-ip>
```

On the server, add a 2 GB swap file. It is a safety margin for the small memory, used only under pressure:

```bash
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
```

```bash
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

Then do [Oracle step 6](deploy-oracle.md#6-prepare-the-server) from the `git clone` onwards. `setup-host.sh` works on AWS's Ubuntu image as well. Log out and back in afterwards.

## 6. Fill in the settings

Do [Oracle step 7](deploy-oracle.md#7-fill-in-the-settings), with these values for AWS:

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

## 7. Deploy, connect the frontend, check

1. **Deploy:** follow [Oracle step 8](deploy-oracle.md#8-deploy) exactly.
2. **Connect the frontend:** follow [Oracle step 9](deploy-oracle.md#9-connect-the-frontend), but set `NEXT_PUBLIC_MEDIA_ORIGIN=https://s3.ap-south-1.amazonaws.com`. Photo links are path-style, so the origin has no bucket name in it.
3. **Check:** follow [Oracle step 10](deploy-oracle.md#10-check-it-works-before-anyone-relies-on-it) in full: the smoke test, the pilot switches, a backup, a restore drill and the alerts. Check the backup by looking for the file in the backups bucket in the S3 console.

## Running it, and stopping it

- **Day to day:** the same as [the Oracle guide](deploy-oracle.md#running-it-day-to-day).
- **Memory:** if the backend restarts on its own, check for out-of-memory with `free -m` and `docker compose ps`. A larger instance type, such as t3.medium (4 GB), is the fix. Change it with *Instance state → Stop*, then *Actions → Instance settings → Change instance type*, then *Start*. The Elastic IP stays the same.
- **Stopping everything at the end:**
  1. Take a last backup and download the exports you need.
  2. Terminate the instance.
  3. **Release the Elastic IP.** An unattached IP is still charged.
  4. Empty and delete both buckets.
  5. Delete the two IAM users.

  Withdrawn participants' data must already be gone from the backups by then. See [Consent withdrawal](runbook.md#consent-withdrawal).
