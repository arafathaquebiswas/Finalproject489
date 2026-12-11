#!/usr/bin/env bash
# Creates the SafeStitch Business Android upload key. Run it yourself, in your own Terminal:
#
#     scripts/create-upload-key.sh
#
# - You choose the password; macOS `security` asks for it (twice) and stores it in your
#   login Keychain. It is never shown, written to a file, or passed on a command line.
# - The keystore and signing.properties go to ~/.android-keystores/safestitch-business/,
#   outside this project, so they can never be committed.
# - It refuses to overwrite an existing key. Back the keystore and password up somewhere
#   safe (for example a password manager): a lost upload key has to be reset through Google Play.
set -euo pipefail

SERVICE="SafeStitch-Business-upload-keystore"
ACCOUNT="safestitch-business-upload"
ALIAS="upload"
DIR="${HOME}/.android-keystores/safestitch-business"
STORE="${DIR}/upload-keystore.p12"
PROPS="${DIR}/signing.properties"

die() { echo "Stopped: $*" >&2; exit 1; }

[[ "$(uname)" == "Darwin" ]] || die "this script uses the macOS Keychain. On other systems see docs/RELEASE.md."
[[ -t 0 && -t 1 ]] || die "run this in your own Terminal window, so that you can type the password privately."

JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || true)}"
KEYTOOL="${JAVA_HOME:+${JAVA_HOME}/bin/}keytool"
command -v "$KEYTOOL" >/dev/null 2>&1 || die "keytool was not found. Install JDK 17 (for example Temurin 17) first."

[[ -e "$STORE" ]] && die "$STORE already exists. This script never replaces a key."
if security find-generic-password -s "$SERVICE" -a "$ACCOUNT" >/dev/null 2>&1; then
  die "a Keychain item \"$SERVICE\" already exists. Remove it in Keychain Access first if you really mean to start again."
fi

echo "SafeStitch Business: new Android upload key"
echo
read -r -p "Organisation name to put in the certificate [SafeStitch]: " ORG
ORG="${ORG:-SafeStitch}"
ORG="${ORG//,/ }"   # commas would break the certificate name

echo
echo "Choose the upload-key password (at least 12 characters). Typing stays hidden."
security add-generic-password -s "$SERVICE" -a "$ACCOUNT" -l "SafeStitch Business upload keystore" -w

SAFESTITCH_BUSINESS_KEYSTORE_PASSWORD="$(security find-generic-password -s "$SERVICE" -a "$ACCOUNT" -w)"
export SAFESTITCH_BUSINESS_KEYSTORE_PASSWORD
if (( ${#SAFESTITCH_BUSINESS_KEYSTORE_PASSWORD} < 12 )); then
  security delete-generic-password -s "$SERVICE" -a "$ACCOUNT" >/dev/null
  die "the password is shorter than 12 characters, so it was removed again. Run the script once more."
fi

umask 077
mkdir -p "$DIR"
chmod 700 "$DIR"

"$KEYTOOL" -genkeypair -storetype PKCS12 -keystore "$STORE" -alias "$ALIAS" \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass:env SAFESTITCH_BUSINESS_KEYSTORE_PASSWORD \
  -keypass:env SAFESTITCH_BUSINESS_KEYSTORE_PASSWORD \
  -dname "CN=SafeStitch Business upload key, O=${ORG}, C=BD" >/dev/null
chmod 600 "$STORE"

cat > "$PROPS" <<EOF
# SafeStitch Business release signing (read by android/app/build.gradle.kts).
# No password here: it is in the macOS Keychain item below.
storeFile=${STORE}
keyAlias=${ALIAS}
keychainService=${SERVICE}
keychainAccount=${ACCOUNT}
EOF
chmod 600 "$PROPS"

FINGERPRINT="$("$KEYTOOL" -list -v -keystore "$STORE" -alias "$ALIAS" \
  -storepass:env SAFESTITCH_BUSINESS_KEYSTORE_PASSWORD | awk -F': ' '/SHA256:/ {print $2; exit}')"
unset SAFESTITCH_BUSINESS_KEYSTORE_PASSWORD

echo
echo "Done."
echo "  Keystore:         $STORE"
echo "  Settings:         $PROPS"
echo "  Password:         macOS Keychain, item \"$SERVICE\""
echo "  SHA-256 (public): $FINGERPRINT"
echo
echo "Next:"
echo "  1. Back up the keystore file and the password together, somewhere safe and private."
echo "  2. Build the release (see docs/RELEASE.md):"
echo "       cd android && ./gradlew :app:bundleRelease :app:assembleRelease -Psafestitch.apiUrl=https://YOUR-SERVER"
echo "     macOS may ask once whether \"security\" may read the Keychain item: choose Allow."
