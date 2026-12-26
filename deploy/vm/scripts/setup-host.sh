#!/bin/bash
# One-time set-up of a fresh Ubuntu 22.04/24.04 VM (Oracle Cloud's Ubuntu image,
# or any other). Run as the default user (ubuntu) with sudo rights:
#
#   sudo ./deploy/vm/scripts/setup-host.sh
#
# It installs Docker, opens ports 80/443 in the VM's own firewall, turns on
# automatic security updates and schedules the nightly backup. Safe to re-run.
set -euo pipefail

if [ "$(id -u)" -ne 0 ]; then
  echo "Run with sudo." >&2; exit 1
fi
RUN_AS="${SUDO_USER:-ubuntu}"
VM_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

echo "== Docker"
if ! command -v docker >/dev/null; then
  apt-get update
  apt-get install -y ca-certificates curl
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  . /etc/os-release
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu ${VERSION_CODENAME} stable" \
    > /etc/apt/sources.list.d/docker.list
  apt-get update
  apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
usermod -aG docker "$RUN_AS"
systemctl enable --now docker

echo "== Firewall inside the VM"
# Oracle's Ubuntu images ship iptables rules that REJECT everything except SSH,
# on top of the cloud firewall (the VCN security list). Both must allow 80/443.
apt-get install -y iptables-persistent netfilter-persistent
for rule in "-p tcp --dport 80" "-p tcp --dport 443" "-p udp --dport 443"; do
  # shellcheck disable=SC2086
  iptables -C INPUT -m state --state NEW $rule -j ACCEPT 2>/dev/null \
    || iptables -I INPUT 5 -m state --state NEW $rule -j ACCEPT
done
netfilter-persistent save

echo "== Automatic security updates"
apt-get install -y unattended-upgrades
dpkg-reconfigure -f noninteractive unattended-upgrades

echo "== Swap (only if the VM has under 4 GB of memory)"
mem_kb=$(awk '/MemTotal/ {print $2}' /proc/meminfo)
if [ "$mem_kb" -lt 4000000 ] && ! swapon --show | grep -q /swapfile; then
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
  grep -q '/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

echo "== Nightly backup at 02:30 IST (21:00 UTC)"
cron_line="0 21 * * * ${VM_DIR}/scripts/backup.sh >> ${VM_DIR}/backups/backup.log 2>&1"
mkdir -p "${VM_DIR}/backups"
chown "$RUN_AS" "${VM_DIR}/backups"
( crontab -u "$RUN_AS" -l 2>/dev/null | grep -v 'scripts/backup.sh' ; echo "$cron_line" ) | crontab -u "$RUN_AS" -

echo
echo "Done. Log out and back in (so '$RUN_AS' can use docker), then:"
echo "  cd ${VM_DIR} && cp .env.example .env && nano .env && ./scripts/deploy.sh"
