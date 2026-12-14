#!/usr/bin/env bash
# Host-only diagnostics dependency; never packaged in the APK.
# Digest independently corroborated by Android Studio lib/MODULE.bazel,
# revision 7af791590659831aec3ced10c6a7369317f391dd, org_json-json-20240303_http.
set -euo pipefail
url='https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar'
digest='3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed'
dest="${1:?dependency file required}"
mode="${2:-fetch}"
verify() {
    [[ -f "$1" && ! -L "$1" ]] || return 1
    printf '%s  %s\n' "$digest" "$1" | sha256sum --check --status
}
if [[ "$mode" == --verify-only ]]; then
    verify "$dest" || { echo 'Dependency checksum verification failed' >&2; exit 1; }
    echo 'Verified cached dependency SHA256'
    exit 0
fi
[[ "$mode" == fetch ]] || { echo 'Unknown dependency mode' >&2; exit 2; }
if [[ -e "$dest" || -L "$dest" ]]; then
    verify "$dest" || { echo 'Cached dependency invalid; remove invalid cache explicitly' >&2; exit 1; }
    echo 'Verified cached dependency SHA256'
    exit 0
fi
mkdir -p "$(dirname "$dest")"
tmp="$(mktemp "$(dirname "$dest")/.json.XXXXXX")"
trap 'rm -f "$tmp"' EXIT
curl --proto '=https' --proto-redir '=https' --connect-timeout 10 --max-time 30 \
    --retry 4 --retry-max-time 90 --fail --silent --show-error --location "$url" -o "$tmp"
verify "$tmp" || { echo 'Downloaded dependency SHA256 mismatch' >&2; exit 1; }
mv "$tmp" "$dest"
echo 'Verified downloaded dependency SHA256'
