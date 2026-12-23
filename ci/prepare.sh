#!/bin/bash
# Makes the same source tree every time, so a later job can carry on with an earlier job's compiled files.
# Runs only on GitHub's build machines, which are thrown away afterwards.
set -euo pipefail
[ "${GITHUB_ACTIONS:-}" = true ] || { echo "This is for GitHub's build machines."; exit 1; }
export SCRIPT_DIR=$(realpath "$(dirname "$0")/..")
source $SCRIPT_DIR/versions.sh
export DEBIAN_FRONTEND=noninteractive
log() { echo "[$(date +%H:%M:%S)] $*"; df -h / /mnt 2>/dev/null | tail -n +2; }

log "Free some disk"
# On its own while the source comes in: there's room for that already.
( sudo rm -rf /usr/local/lib/android /usr/share/dotnet /opt/ghc /usr/local/.ghcup /opt/hostedtoolcache /usr/share/swift
  sudo docker image prune -af >/dev/null 2>&1 || true ) & freeing=$!
# Linking needs more memory than the machine has.
sudo fallocate -l 14G /swap-build && sudo chmod 600 /swap-build && sudo mkswap /swap-build >/dev/null && sudo swapon /swap-build
sudo apt-get update -q >/dev/null
sudo apt-get install -yq lsb-release file git curl python3 python3-pillow imagemagick librsvg2-bin zstd >/dev/null

cd "$SCRIPT_DIR"
log "Fetch the patches"
mkdir -p vanadium; git -C vanadium init -q
git -C vanadium fetch -q --depth 1 https://github.com/GrapheneOS/Vanadium $VANADIUM
git -C vanadium checkout -qf FETCH_HEAD
python3 ci/patches.py

log "Fetch the ad and tracker lists"
mkdir -p lists
for list in easylist easyprivacy; do
    curl -fsSL --retry 5 -o lists/$list.txt https://easylist.to/easylist/$list.txt
    [ $(grep -c '^||' lists/$list.txt) -gt 10000 ] || { echo "$list looks wrong"; exit 1; }
done

log "Fetch Chromium $VERSION"
git clone -q --depth 1 https://chromium.googlesource.com/chromium/tools/depot_tools.git
export PATH="$PWD/depot_tools:$PATH"
mkdir -p chromium/src; cd chromium/src
git init -q; git config user.name build; git config user.email build@localhost; git config gc.auto 0
git remote add origin https://chromium.googlesource.com/chromium/src.git
# GitHub has the same commits and is much closer to its own machines.
git fetch -q --depth 1 https://github.com/chromium/chromium.git +refs/tags/$VERSION:refs/tags/$VERSION ||
    git fetch -q --depth 1 origin +refs/tags/$VERSION:refs/tags/$VERSION
log "Unpack it"
git checkout -q $VERSION
cp $SCRIPT_DIR/.gclient ../.gclient
# The same commit ids every time: the build stamps them into the app.
git am -q --whitespace=nowarn --keep-non-patch --committer-date-is-author-date $SCRIPT_DIR/vanadium/use/*.patch

wait $freeing
log "Fetch everything Chromium depends on"
gclient sync -D --no-history --nohooks -j16 >/tmp/sync.log 2>&1 || { tail -50 /tmp/sync.log; exit 1; }
git config --global user.name build; git config --global user.email build@localhost
log "Run Chromium's own setup"
GIT_COMMITTER_DATE='2026-01-01T00:00:00Z' gclient runhooks >/tmp/hooks.log 2>&1 || { tail -50 /tmp/hooks.log; exit 1; }
./build/install-build-deps.sh --no-prompt >/tmp/deps.log 2>&1 || { tail -30 /tmp/deps.log; exit 1; }

log "Apply Titanium's changes, then Search's"
( set +eu; source $SCRIPT_DIR/titanium.sh )
bash $SCRIPT_DIR/search.sh
mkdir -p out/Default
log "Source is ready"
