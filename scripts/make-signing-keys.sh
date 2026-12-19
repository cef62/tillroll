#!/usr/bin/env bash
# Creates Tillroll's signing keys and stores them as GitHub secrets (ADR 0070, 0071). The owner runs it once.
# Needs only openssl and gh: works with stock macOS bash 3.2 and LibreSSL, no JDK.
#   scripts/make-signing-keys.sh                    keys into ~/tillroll-keys, then upload the secrets
#   scripts/make-signing-keys.sh --throwaway <dir>  CI only: a release key in <dir> to check the pipeline, no upload
set -euo pipefail
umask 077
repo=cef62/tillroll

# make_key <file> <alias> <common name>; password in $KEYPASS (env:, so it never shows in the process list).
# PBE-SHA1-3DES: LibreSSL's default (RC2) and OpenSSL 3's default (AES) differ; Java reads 3DES from both.
make_key() {
  # Never overwrite a key file, whichever mode or folder: a lost release key ends all updates.
  if [ -e "$1" ]; then echo "$1 already exists; not touching it."; exit 1; fi
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' EXIT # the unencrypted key.pem must not outlive a failed openssl step
  openssl req -x509 -newkey rsa:4096 -nodes -sha256 -days 10950 -subj "/CN=$3" \
    -keyout "$tmp/key.pem" -out "$tmp/cert.pem" 2>/dev/null
  openssl pkcs12 -export -name "$2" -inkey "$tmp/key.pem" -in "$tmp/cert.pem" -out "$1" \
    -passout env:KEYPASS -keypbe PBE-SHA1-3DES -certpbe PBE-SHA1-3DES -macalg sha1
  rm -rf "$tmp"
}

# fingerprint <file>: SHA-256 of the signing certificate, the value apksigner and the self-updater (3B) compare.
fingerprint() {
  openssl pkcs12 -in "$1" -nokeys -passin env:KEYPASS | openssl x509 -noout -fingerprint -sha256 | cut -d= -f2
}

if [ "${1:-}" = --throwaway ]; then
  dir="${2:?usage: scripts/make-signing-keys.sh --throwaway <dir>}"
  KEYPASS=throwaway make_key "$dir/release.p12" tillroll "Tillroll throwaway"
  echo "throwaway release key: $dir/release.p12 (password: throwaway)"
  exit 0
fi

for c in openssl gh; do command -v "$c" >/dev/null || { echo "needs $c on PATH"; exit 1; }; done
dir="$HOME/tillroll-keys"
# Replacing the release key would stop every installed copy from updating: refuse, never overwrite.
if [ -e "$dir/release.p12" ]; then
  echo "$dir/release.p12 already exists; not touching it. If a secret upload failed, set the missing ones by hand:"
  echo "  base64 <$dir/release.p12 | gh secret set RELEASE_KEYSTORE_BASE64 -R $repo"
  echo "  tr -d '\n' <$dir/release-password.txt | gh secret set RELEASE_KEYSTORE_PASSWORD -R $repo"
  echo "  base64 <$dir/debug.p12 | gh secret set DEBUG_KEYSTORE_BASE64 -R $repo"
  exit 1
fi
# Here-string, not a pipe: with pipefail an early grep -q exit can fail the pipe and skip this guard.
secrets=$(gh secret list -R "$repo")
if grep -q '^RELEASE_KEYSTORE_BASE64' <<<"$secrets"; then
  echo "RELEASE_KEYSTORE_BASE64 is already set on $repo; not replacing the release key."
  exit 1
fi
mkdir -p "$dir"

pass=$(openssl rand -hex 24)
KEYPASS="$pass" make_key "$dir/release.p12" tillroll "Tillroll"
printf '%s\n' "$pass" >"$dir/release-password.txt"
# AGP's standard debug key settings: the debug key is not a secret, only kept out of the public repo.
KEYPASS=android make_key "$dir/debug.p12" androiddebugkey "Android Debug"

base64 <"$dir/release.p12" | gh secret set RELEASE_KEYSTORE_BASE64 -R "$repo"
printf '%s' "$pass" | gh secret set RELEASE_KEYSTORE_PASSWORD -R "$repo"
base64 <"$dir/debug.p12" | gh secret set DEBUG_KEYSTORE_BASE64 -R "$repo"

echo
echo "Done. Secrets RELEASE_KEYSTORE_BASE64, RELEASE_KEYSTORE_PASSWORD and DEBUG_KEYSTORE_BASE64 are set on $repo."
echo "Release certificate SHA-256: $(KEYPASS="$pass" fingerprint "$dir/release.p12")"
echo
echo "Back up $dir/release.p12 and $dir/release-password.txt now, e.g. in your password manager."
echo "If the release key is lost, installed copies can never update again: users must uninstall and lose data."
