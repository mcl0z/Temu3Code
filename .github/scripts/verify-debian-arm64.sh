#!/usr/bin/env bash
set -euo pipefail

shopt -s nullglob
packages=(android/desktop/build/compose/binaries/main/deb/*.deb)
[[ ${#packages[@]} == 1 ]] || { echo "Expected one Debian installer" >&2; exit 1; }
deb=Temu3Code-debian12-arm64.deb
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
root="$work/package"
dpkg-deb --raw-extract "${packages[0]}" "$root"

# jpackage misses Skiko's native EGL dependency. Include the XDG directories
# used by its postinst even on minimal installations without a desktop menu.
grep -q '^Depends: ' "$root/DEBIAN/control"
if ! grep -Eq '^Depends:.*[ ,]libegl1([ ,]|$)' "$root/DEBIAN/control"; then
  sed -i '/^Depends: /s/$/, libegl1/' "$root/DEBIAN/control"
fi
install -d "$root/usr/share/desktop-directories" "$root/usr/share/applications"
dpkg-deb --build --root-owner-group "$root" "$deb"
dpkg-deb --info "$deb"
[[ $(dpkg-deb -f "$deb" Architecture) == arm64 ]]
apt-get install -y --no-install-recommends "./$deb"
launchers=(/opt/*/bin/Temu3Code)
[[ ${#launchers[@]} == 1 && -x ${launchers[0]} ]]
readelf -h "${launchers[0]}" | grep -E 'Machine:.*AArch64'

# Use a fresh profile and require a mapped window, not just a live JVM.
profile="$work/profile"
mkdir "$profile"
HOME="$profile" JAVA_TOOL_OPTIONS="-Duser.home=$profile" LIBGL_ALWAYS_SOFTWARE=1 \
  xvfb-run -a bash -eu -c '
    "$1" >"$HOME/startup.log" 2>&1 &
    pid=$!
    trap "kill $pid 2>/dev/null || true" EXIT
    for attempt in {1..60}; do
      kill -0 "$pid" 2>/dev/null || break
      if xwininfo -name Temu3Code 2>/dev/null | grep -q "Map State: IsViewable"; then
        echo "Temu3Code opened on Debian 12 ARM64"
        exit 0
      fi
      sleep 1
    done
    tail -80 "$HOME/startup.log" >&2
    exit 1
  ' bash "${launchers[0]}"
sha256sum "$deb" | tee "$deb.sha256"
