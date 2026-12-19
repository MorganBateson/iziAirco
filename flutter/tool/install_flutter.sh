#!/usr/bin/env bash
# Installs the pinned Flutter SDK from Google's official release storage and
# verifies its SHA-256 before use (no third-party setup action).
# Usage: bash flutter/tool/install_flutter.sh <linux|macos|windows>
set -euo pipefail
os="${1:?usage: install_flutter.sh linux|macos|windows}"
here="$(cd "$(dirname "$0")" && pwd)"
version="$(tr -d '[:space:]' < "$here/../.flutter-version")"
if [ "$version" != "3.50.3" ]; then
  echo "Pinned hashes are for 3.50.3; update them together with .flutter-version" >&2
  exit 1
fi
base="https://storage.googleapis.com/flutter_infra_release/releases/stable"
case "$os-$(uname -m)" in
  linux-x86_64)  file="linux/flutter_linux_${version}-stable.tar.xz";        sha="2e33e549e2dc61593bad95296ca55da2bae072c2d84e9c010d80a982037364ce" ;;
  macos-arm64)   file="macos/flutter_macos_arm64_${version}-stable.zip";    sha="2a6c9fef5472d4edf8ca56ac32ba9b09220146c10e07ca219cd4b7d65cb981ae" ;;
  macos-x86_64)  file="macos/flutter_macos_${version}-stable.zip";          sha="f28ce50c8d1b6263bc9eba2f6e666e7d646a1d2d7e9260a8853e4c9618e38bde" ;;
  windows-*)     file="windows/flutter_windows_${version}-stable.zip";      sha="83e0f5179acbef95a2f01db609753820296834fb7b4e15907a425726fb9963b3" ;;
  *) echo "unsupported host: $os-$(uname -m)" >&2; exit 1 ;;
esac
dest="${RUNNER_TEMP:-/tmp}/flutter-sdk"
mkdir -p "$dest"
archive="$dest/$(basename "$file")"
curl --fail --silent --show-error --location --retry 4 --retry-delay 5 -o "$archive" "$base/$file"
# Hash via stdin: Git Bash on Windows prefixes escaped paths with a backslash.
if command -v sha256sum >/dev/null; then actual="$(sha256sum < "$archive" | cut -d' ' -f1)"; else actual="$(shasum -a 256 < "$archive" | cut -d' ' -f1)"; fi
if [ "$actual" != "$sha" ]; then echo "SHA-256 mismatch for $file: $actual" >&2; exit 1; fi
echo "Verified $file ($sha)"
case "$archive" in
  *.tar.xz) tar -xJf "$archive" -C "$dest" ;;
  *.zip) if [ "$os" = windows ]; then 7z x -y -o"$dest" "$archive" >/dev/null; else unzip -q "$archive" -d "$dest"; fi ;;
esac
rm -f "$archive"
bin="$dest/flutter/bin"
if [ "$os" = windows ]; then bin="$(cygpath -w "$bin")"; fi
if [ -n "${GITHUB_PATH:-}" ]; then echo "$bin" >> "$GITHUB_PATH"; else echo "export PATH=\"$bin:\$PATH\""; fi
