#!/bin/sh
set -eu

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)

if [ -z "${KEYSTORE_BASE64:-}" ] || [ -z "${KEYSTORE_STORE_PASSWORD:-}" ]; then
    printf '%s\n' "Missing KEYSTORE_BASE64 or KEYSTORE_STORE_PASSWORD GitHub secret." >&2
    exit 1
fi

store_password="$KEYSTORE_STORE_PASSWORD"
key_password="${KEYSTORE_KEY_PASSWORD:-$store_password}"
key_alias="${KEYSTORE_KEY_ALIAS:-upload}"
keystore_file="$root/upload-keystore.jks"

printf '%s' "$KEYSTORE_BASE64" | base64 --decode > "$keystore_file"
chmod 600 "$keystore_file"

cat > "$root/keystore.properties" <<EOF
storeFile=upload-keystore.jks
storePassword=$store_password
keyAlias=$key_alias
keyPassword=$key_password
EOF
chmod 600 "$root/keystore.properties"
printf '%s\n' "Configured release signing from repository secrets."
