#!/usr/bin/env bash
# Build and sign the Google Play app bundle (AAB) of Vectura Garage for a pushed tag.
#
#   scripts/build-play-bundle.sh v1.7.1
#
# Run it after scripts/build-release.sh for the same tag (see docs/PLAY_RELEASE.md). It never
# touches the F-Droid/GitHub APK: it builds the Play variant (-Pdistribution=play: no donation
# prompt, Buy Me a Coffee links or affiliate store) from its own fresh clone of the tag, signs the
# bundle with the same release key (jarsigner: Play wants a JAR-signed bundle) and checks the
# certificate.
#
# Output: dist/<tag>/vectura-garage-<version>-play.aab. Upload that file in Play Console.
#
# Secrets: the same ~/.config/garage-release/release.env as build-release.sh
# (KEYSTORE, KS_PASS, optional KEY_PASS and KEY_ALIAS). Passwords reach keytool/jarsigner only
# through environment variables, never on the command line.
#
# Overrides (for testing): REPO_URL, DIST_DIR, RELEASE_ENV, EXPECTED_CERT, KEEP_WORK=1,
# JAVA_HOME, ANDROID_HOME.
set -euo pipefail

die()  { echo "error: $*" >&2; exit 1; }
warn() { echo "warning: $*" >&2; }

TAG=${1:-}
[[ $TAG =~ ^v([0-9]+\.[0-9]+\.[0-9]+)$ ]] || die "usage: $0 vX.Y.Z"
VERSION=${BASH_REMATCH[1]}

# The release certificate (AllowedAPKSigningKeys in fdroiddata). With Play App Signing set up
# with this same key (docs/PLAY_RELEASE.md), it is also the key Play signs its APKs with.
EXPECTED_CERT=${EXPECTED_CERT:-4171af965565fe07585f8fd7d2f936f5724d8d9fabe70f1d9a6c7cee8a8a327b}
REPO_URL=${REPO_URL:-https://github.com/fearmikey/Vectura-Garage.git}
ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
DIST_DIR=${DIST_DIR:-$ROOT/dist/$TAG}
RELEASE_ENV=${RELEASE_ENV:-$HOME/.config/garage-release/release.env}

export JAVA_HOME=${JAVA_HOME:-$HOME/android-studio/jbr}
export ANDROID_HOME=${ANDROID_HOME:-$HOME/Android/Sdk}
export PATH="$JAVA_HOME/bin:$PATH"
[[ -x $JAVA_HOME/bin/java ]] || die "no java at JAVA_HOME=$JAVA_HOME"
command -v jarsigner >/dev/null || die "jarsigner not found in $JAVA_HOME/bin"
command -v python3 >/dev/null || die "python3 is needed for the bundle checks"

# --- Secrets ---------------------------------------------------------------
if [[ -f $RELEASE_ENV ]]; then
  perms=$(stat -c %a "$RELEASE_ENV")
  [[ $perms =~ ^[4-7]00$ ]] || warn "$RELEASE_ENV is readable by others (mode $perms); run: chmod 600 '$RELEASE_ENV'"
  set -a
  # shellcheck disable=SC1090
  source "$RELEASE_ENV"
  set +a
else
  warn "$RELEASE_ENV not found; prompting for secrets"
fi
KEYSTORE=${KEYSTORE:-$HOME/Documents/Keystores/Garage-Release.jks}
[[ -f $KEYSTORE ]] || die "keystore not found: $KEYSTORE"
if [[ -z ${KS_PASS:-} ]]; then
  read -rsp "Keystore password: " KS_PASS; echo >&2
fi
export KS_PASS

# Fail on a wrong password now, not after a several-minute build.
keytool -list -keystore "$KEYSTORE" -storepass:env KS_PASS >/dev/null 2>&1 \
  || die "cannot open $KEYSTORE (wrong KS_PASS?)"
# jarsigner needs the alias; apksigner (build-release.sh) picks the only key by itself.
if [[ -z ${KEY_ALIAS:-} ]]; then
  mapfile -t ALIASES < <(keytool -list -v -keystore "$KEYSTORE" -storepass:env KS_PASS 2>/dev/null \
    | awk -F': ' '/^Alias name:/ {a=$2} /^Entry type: PrivateKeyEntry/ {print a}')
  [[ ${#ALIASES[@]} -eq 1 ]] || die "keystore has ${#ALIASES[@]} private keys; set KEY_ALIAS in $RELEASE_ENV"
  KEY_ALIAS=${ALIASES[0]}
fi
SIGN_ARGS=(-keystore "$KEYSTORE" -storepass:env KS_PASS)
if [[ -n ${KEY_PASS:-} ]]; then export KEY_PASS; SIGN_ARGS+=(-keypass:env KEY_PASS); fi

# --- Build from a fresh clone of the tag ------------------------------------
WORK=$(mktemp -d "${TMPDIR:-/tmp}/garage-play.XXXXXX")
cleanup() { if [[ ${KEEP_WORK:-0} == 1 ]]; then echo "work dir kept: $WORK"; else rm -rf "$WORK"; fi; }
trap cleanup EXIT

echo "==> Cloning $REPO_URL at $TAG"
git clone --quiet "$REPO_URL" "$WORK/src"
cd "$WORK/src"
git -c advice.detachedHead=false checkout --quiet "refs/tags/$TAG"
COMMIT=$(git rev-parse HEAD)
git reset --quiet --hard
git clean -dffx --quiet
grep -q "versionName = \"$VERSION\"" app/build.gradle.kts \
  || die "app/build.gradle.kts at $TAG does not have versionName \"$VERSION\""
grep -q 'gradleProperty("distribution")' app/build.gradle.kts \
  || die "$TAG predates the Play build switch (-Pdistribution=play)"

echo "==> Building the Play bundle for $TAG ($COMMIT)"
./gradlew --no-daemon -Pdistribution=play bundleRelease
UNSIGNED=app/build/outputs/bundle/release/app-release.aab
[[ -f $UNSIGNED ]] || die "build produced no $UNSIGNED"

# The bundle must be the Play variant (no donation link anywhere in its code) and carry the
# tag's version. A plain bundleRelease would still contain the Buy Me a Coffee link.
python3 - "$UNSIGNED" "$VERSION" <<'PY' || die "bundle check failed (see above)"
import re, sys, zipfile
aab, version = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(aab) as z:
    dex = [n for n in z.namelist() if re.match(r"base/dex/classes\d*\.dex$", n)]
    if not dex:
        sys.exit("no base/dex/classes*.dex in the bundle")
    if any(b"buymeacoffee.com" in z.read(n) for n in dex):
        sys.exit("the bundle still contains the Buy Me a Coffee link: not built with -Pdistribution=play")
    if version.encode() not in z.read("base/manifest/AndroidManifest.xml"):
        sys.exit("versionName " + version + " not found in the bundle manifest")
print("Bundle check: Play variant, versionName " + version)
PY

# --- Sign -------------------------------------------------------------------
mkdir -p "$DIST_DIR"
OUT=$DIST_DIR/vectura-garage-$VERSION-play.aab
rm -f "$OUT"
echo "==> Signing with alias $KEY_ALIAS"
jarsigner "${SIGN_ARGS[@]}" -signedjar "$OUT" "$UNSIGNED" "$KEY_ALIAS" >/dev/null
jarsigner -verify "$OUT" >/dev/null || { rm -f "$OUT"; die "jarsigner could not verify $OUT"; }
CERT=$(keytool -printcert -jarfile "$OUT" | sed -n 's/^[[:space:]]*SHA256: //p' | head -1 | tr -d ':' | tr 'A-F' 'a-f')

echo
echo "Tag:     $TAG"
echo "Commit:  $COMMIT"
echo "Bundle:  $OUT"
echo "SHA-256 (file): $(sha256sum "$OUT" | cut -d' ' -f1)"
echo "Certificate SHA-256: $CERT"
if [[ $CERT != "$EXPECTED_CERT" ]]; then
  rm -f "$OUT"
  die "certificate does not match the expected $EXPECTED_CERT; bundle deleted"
fi
echo "Certificate matches the release key. Upload the bundle in Play Console."
