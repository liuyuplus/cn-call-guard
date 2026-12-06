#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KEYSTORE_DIR="$ROOT_DIR/release"
KEYSTORE_FILE="$KEYSTORE_DIR/cn-call-guard-release.jks"
PROPERTIES_FILE="$ROOT_DIR/keystore.properties"
JAVA_HOME_DEFAULT="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"

if [[ -z "${JAVA_HOME:-}" && -d "$JAVA_HOME_DEFAULT" ]]; then
  export JAVA_HOME="$JAVA_HOME_DEFAULT"
fi

if ! command -v keytool >/dev/null 2>&1; then
  echo "keytool not found. Install or select JDK 17 first." >&2
  exit 1
fi

if [[ -f "$KEYSTORE_FILE" ]]; then
  echo "Keystore already exists: $KEYSTORE_FILE" >&2
  exit 1
fi

mkdir -p "$KEYSTORE_DIR"

read -r -s -p "Store password: " STORE_PASSWORD
echo
read -r -s -p "Key password: " KEY_PASSWORD
echo

if [[ ${#STORE_PASSWORD} -lt 12 || ${#KEY_PASSWORD} -lt 12 ]]; then
  echo "Use passwords with at least 12 characters." >&2
  exit 1
fi

keytool -genkeypair \
  -v \
  -keystore "$KEYSTORE_FILE" \
  -storetype JKS \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000 \
  -alias cn-call-guard \
  -storepass "$STORE_PASSWORD" \
  -keypass "$KEY_PASSWORD" \
  -dname "CN=CN Call Guard"

cat > "$PROPERTIES_FILE" <<EOF
storeFile=release/cn-call-guard-release.jks
storePassword=$STORE_PASSWORD
keyAlias=cn-call-guard
keyPassword=$KEY_PASSWORD
EOF

chmod 600 "$PROPERTIES_FILE"

echo "Created:"
echo "  $KEYSTORE_FILE"
echo "  $PROPERTIES_FILE"
echo
echo "Back up both files somewhere private. Losing the keystore means users cannot upgrade future APKs over the old install."
