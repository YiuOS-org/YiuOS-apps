#!/usr/bin/env bash
# Builds CGV's Chromium part. Needs Ubuntu 22.04 or 24.04 on a 64-bit Intel or AMD computer (WSL is fine).
# Run it again after a stop or an update: it goes on from what is there.
set -euo pipefail
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
work=${CGV_WORK:-$HOME/cgv-build}
version=$(tr -d '[:space:]' < "$here/VERSION")
say() { printf '\n== %s\n' "$*"; }
stop() { printf '\n%s\n' "$*" >&2; exit 1; }

[ "$(uname -sm)" = "Linux x86_64" ] || stop "This needs 64-bit Linux on Intel or AMD. On Windows, start build.cmd."
[[ $work != /mnt/* ]] || stop "The work folder must be inside Linux, not on a Windows drive: it would take days."
mkdir -p "$work"
if [ ! -d "$work/chromium/src/out" ]; then
  free=$(df -BG --output=avail "$work" | tail -1 | tr -dc 0-9)
  [ "$free" -ge 130 ] || stop "Only $free GB free. The first build needs 130 GB."
fi
memory=$(awk '/MemTotal/ {print int($2/1048576)}' /proc/meminfo)
[ "$memory" -ge 15 ] || stop "Linux sees only $memory GB of memory. It needs 16 GB, better 28 GB (see README.md)."

export DEPOT_TOOLS_METRICS=0 PATH="$work/depot_tools:$PATH"
if ! command -v git python3 curl lsb_release > /dev/null; then
  say "Installing git, python3 and curl"
  sudo apt-get update && sudo apt-get install -y git python3 curl lsb-release
fi

say "Checking that our patches fit Chromium $version"
python3 "$here/check.py"

[ -d "$work/depot_tools" ] || git clone https://chromium.googlesource.com/chromium/tools/depot_tools.git "$work/depot_tools"

src=$work/chromium/src
if [ "$(cat "$work/fetched" 2>/dev/null)" != "$version" ]; then
  say "Fetching Chromium $version (about 40 GB the first time)"
  mkdir -p "$work/chromium"
  cat > "$work/chromium/.gclient" <<'G'
solutions = [{
  "name": "src",
  "url": "https://chromium.googlesource.com/chromium/src.git",
  "managed": False,
  "custom_vars": {"checkout_pgo_profiles": True},
}]
target_os = ["android"]
G
  if [ -d "$src/.git" ]; then git -C "$src" reset -q --hard; git -C "$src" clean -fdq content/shell third_party/blink; fi
  (cd "$work/chromium" && gclient sync --no-history --nohooks -D --revision "src@refs/tags/$version")
  say "Installing what the build needs (asks for your Linux password)"
  python3 "$src/build/install-build-deps.py" --android --no-prompt --no-chromeos-fonts
  (cd "$work/chromium" && gclient runhooks)
  echo "$version" > "$work/fetched"
fi

# Patches again only if they changed: touching files makes the build slower.
print=$(cat "$here"/patches/*.patch "$here/VERSION" | sha256sum | cut -d' ' -f1)
if [ "$(cat "$work/patched" 2>/dev/null)" != "$print" ]; then
  say "Putting our changes in"
  rm -f "$work/patched"
  git -C "$src" reset -q --hard
  git -C "$src" clean -fdq content/shell third_party/blink
  for p in "$here"/patches/*.patch; do git -C "$src" apply --whitespace=nowarn "$p" || stop "$(basename "$p") does not fit."; done
  echo "$print" > "$work/patched"
fi
python3 "$here/switches.py" "$src/content/shell/android/shell_apk/src/org/chromium/content_shell_apk/CgvSwitches.java"

say "Building. The first time takes many hours."
mkdir -p "$src/out/CGV"
cmp -s "$here/args.gn" "$src/out/CGV/args.gn" || cp "$here/args.gn" "$src/out/CGV/args.gn"
cd "$src"
gn gen out/CGV
autoninja -C out/CGV content_shell_apk

mkdir -p "$here/out"
cp out/CGV/apks/ContentShell.apk "$here/out/CGV-trial-$version.apk"
say "Done: $here/out/CGV-trial-$version.apk"
