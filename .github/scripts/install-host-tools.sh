#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
. /etc/os-release
[[ "$ID" == ubuntu && "$VERSION_CODENAME" == noble ]]
packages=(libssl-dev jose gcc pkg-config gawk acl)
opts=(-o Acquire::Retries=1 -o Acquire::http::Timeout=15 -o Acquire::https::Timeout=15 -o APT::Update::Error-Mode=any)
if sudo apt-get "${opts[@]}" update &&
   sudo apt-get "${opts[@]}" install --no-install-recommends -y "${packages[@]}"; then
    exit 0
fi

# Use a separate signed Ubuntu archive configuration only on the disposable CI runner.
# Keep all update/security pockets; never accept unsigned packages, disable date checks,
# or permit a package downgrade. Do not edit the runner's system sources.
echo "::warning::Default Ubuntu mirror failed; trying the Linux Kernel Archives Ubuntu mirror"
work="$(mktemp -d)"
trap 'sudo rm -rf "$work"' EXIT
chmod 755 "$work"
mkdir "$work/lists"
cat > "$work/ubuntu.list" <<'EOF'
deb [arch=amd64 signed-by=/usr/share/keyrings/ubuntu-archive-keyring.gpg] https://mirrors.edge.kernel.org/ubuntu/ noble main universe restricted multiverse
deb [arch=amd64 signed-by=/usr/share/keyrings/ubuntu-archive-keyring.gpg] https://mirrors.edge.kernel.org/ubuntu/ noble-updates main universe restricted multiverse
deb [arch=amd64 signed-by=/usr/share/keyrings/ubuntu-archive-keyring.gpg] https://mirrors.edge.kernel.org/ubuntu/ noble-security main universe restricted multiverse
EOF
fallback=(-o "Dir::Etc::sourcelist=$work/ubuntu.list" -o Dir::Etc::sourceparts=- -o "Dir::State::lists=$work/lists")
sudo apt-get "${opts[@]}" "${fallback[@]}" update
sudo apt-get "${opts[@]}" "${fallback[@]}" install --no-install-recommends -y "${packages[@]}"
