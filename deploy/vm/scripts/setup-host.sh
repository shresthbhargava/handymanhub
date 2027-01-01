#!/bin/bash
# One-time set-up of a fresh Ubuntu 22.04/24.04 VM (Oracle Cloud's Ubuntu image,
# or any other). Run as the default user (ubuntu) with sudo rights:
#
#   sudo ./deploy/vm/scripts/setup-host.sh
#
# It opens ports 80/443 in the VM's own firewall, installs Docker, turns on
# automatic security updates and schedules the nightly backup. Safe to re-run.
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
# Wait for a held dpkg lock (first boot runs apt-daily and unattended-upgrades)
# and retry downloads, instead of failing at once.
apt_get() { apt-get -o DPkg::Lock::Timeout=600 -o Acquire::Retries=5 "$@"; }

if [ "$(id -u)" -ne 0 ]; then
  echo "Run with sudo." >&2; exit 1
fi
RUN_AS="${SUDO_USER:-ubuntu}"
VM_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

echo "== Firewall inside the VM"
# Oracle's Ubuntu images ship iptables rules that end INPUT with a REJECT, on top
# of the cloud firewall (the VCN security list). Accept 80/443 before that REJECT.
# (Docker forwards published ports through the FORWARD chain, so these rules
# matter for anything reaching the VM itself; the VCN security list must allow
# 80/443 as well, see docs/deploy-oracle.md step 3.)
# This runs before Docker is installed, so the saved rules don't include
# Docker's own chains, which Docker recreates at every start.
apt_get update
reject_at=$(iptables -L INPUT --line-numbers -n 2>/dev/null | awk '$2 == "REJECT" { print $1; exit }' || true)
if [ -z "$reject_at" ]; then
  # A home computer or a plain VPS: nothing blocks INPUT by default, and installing
  # iptables-persistent would remove ufw on Ubuntu Desktop. Leave the firewall alone.
  echo "No REJECT rule in INPUT: firewall left as it is."
else
apt_get install -y iptables-persistent netfilter-persistent
added=0
for rule in "-p tcp --dport 80" "-p tcp --dport 443" "-p udp --dport 443"; do
  # shellcheck disable=SC2086
  if ! iptables -C INPUT -m state --state NEW $rule -j ACCEPT 2>/dev/null; then
    if [ -n "$reject_at" ]; then
      iptables -I INPUT "$reject_at" -m state --state NEW $rule -j ACCEPT
    else
      iptables -A INPUT -m state --state NEW $rule -j ACCEPT
    fi
    added=1
  fi
done
rules=/etc/iptables/rules.v4
if ! command -v docker >/dev/null; then
  netfilter-persistent save
elif [ "$added" = 1 ] && [ -f "$rules" ]; then
  # Docker is running, so a full save would also store Docker's own chains.
  # Write just these rules into the saved file, before its first INPUT REJECT.
  for port in "tcp 80" "tcp 443" "udp 443"; do
    set -- $port
    line="-A INPUT -p $1 -m state --state NEW -m $1 --dport $2 -j ACCEPT"
    grep -qxF -- "$line" "$rules" && continue
    if grep -q '^-A INPUT .*-j REJECT' "$rules"; then
      awk -v l="$line" '!done && /^-A INPUT .*-j REJECT/ { print l; done = 1 } { print }' "$rules" > "$rules.new"
    else
      awk -v l="$line" '{ print } /^:INPUT / && !done { print l; done = 1 }' "$rules" > "$rules.new"
    fi
    mv "$rules.new" "$rules"
  done
  echo "Added 80/443 to $rules so they survive a reboot."
fi
fi

echo "== Docker"
if ! command -v docker >/dev/null; then
  apt_get install -y ca-certificates curl
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL --retry 5 https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  . /etc/os-release
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu ${VERSION_CODENAME} stable" \
    > /etc/apt/sources.list.d/docker.list
  apt_get update
  apt_get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
usermod -aG docker "$RUN_AS"
systemctl enable --now docker

echo "== Automatic security updates (Ubuntu and Docker packages)"
apt_get install -y unattended-upgrades
dpkg-reconfigure -f noninteractive unattended-upgrades
cat > /etc/apt/apt.conf.d/52hunarsetu-docker-updates <<'CONF'
// Docker comes from download.docker.com, which unattended-upgrades skips by default.
Unattended-Upgrade::Origins-Pattern {
        "origin=Docker";
};
CONF

echo "== Swap (only if the VM has under 4 GB of memory)"
mem_kb=$(awk '/MemTotal/ {print $2}' /proc/meminfo)
if [ "$mem_kb" -lt 4000000 ] && ! swapon --show | grep -q /swapfile; then
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
  grep -q '/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

echo "== Nightly backup at 02:30 IST"
# cron uses this computer's own timezone: work out what 02:30 IST is here.
# (India has no daylight saving; cron here doesn't follow this computer's DST changes either.)
at=$(date -d 'TZ="Asia/Kolkata" 02:30' +'%M %H')
cron_line="${at} * * * ${VM_DIR}/scripts/backup.sh >> ${VM_DIR}/backups/backup.log 2>&1"
mkdir -p "${VM_DIR}/backups"
chown "$RUN_AS" "${VM_DIR}/backups"
chmod 700 "${VM_DIR}/backups"
( crontab -u "$RUN_AS" -l 2>/dev/null | grep -v 'scripts/backup.sh' || true ; echo "$cron_line" ) | crontab -u "$RUN_AS" -

echo
echo "Done. Log out and back in (so '$RUN_AS' can use docker), then:"
echo "  cd ${VM_DIR} && cp .env.example .env && chmod 600 .env && nano .env && ./scripts/deploy.sh"
