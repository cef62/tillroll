#!/usr/bin/env bash
# Signs the parsing rules file with the release key (ADR 0141): writes <rules.json>.sig, a SHA256withRSA signature
# the app checks against its own signing certificate. Password in $KEYPASS. Run by .github/workflows/rules.yml.
#   KEYPASS=… scripts/sign-rules.sh <release.p12> <rules.json>
set -euo pipefail
umask 077
p12="${1:?usage: scripts/sign-rules.sh <release.p12> <rules.json>}"
rules="${2:?usage: scripts/sign-rules.sh <release.p12> <rules.json>}"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT # the unencrypted key must not outlive the script
openssl pkcs12 -in "$p12" -nocerts -nodes -passin env:KEYPASS -out "$tmp/key.pem"
openssl pkcs12 -in "$p12" -nokeys -clcerts -passin env:KEYPASS | openssl x509 -pubkey -noout >"$tmp/pub.pem"
openssl dgst -sha256 -sign "$tmp/key.pem" -out "$rules.sig" "$rules"
# Prove the signature checks against the certificate's key before anyone publishes it.
openssl dgst -sha256 -verify "$tmp/pub.pem" -signature "$rules.sig" "$rules" >/dev/null
echo "signed $rules -> $rules.sig"
