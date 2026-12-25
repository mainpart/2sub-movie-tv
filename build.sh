#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ $# -gt 1 || ( $# -eq 1 && "$1" != --unsigned ) ]]; then
    echo "Usage: ./build.sh [--unsigned]" >&2
    exit 2
fi
# Keep javac output and the order of D8 inputs identical across build hosts.
export LC_ALL=C TZ=UTC
if [[ -n ${JAVA_HOME:-} ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi
if [[ "$(javac -version)" != "javac 21."* ]]; then
    echo "Select JDK 21 on PATH for a reproducible build." >&2
    exit 1
fi
source ./dependencies.sh
fetch qr.jar 8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82 \
  "$maven/com/google/zxing/core/3.5.3/core-3.5.3.jar"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-"$HOME/.cache/2sub-tv/sdk"}}
tools="$sdk/build-tools/35.0.0"
jar="$sdk/platforms/android-35/android.jar"
work=$(mktemp -d)
trap 'find "$work" -depth -delete' EXIT
"$tools/aapt2" compile --dir res -o "$work/res.zip"
"$tools/aapt2" link -I "$jar" --manifest AndroidManifest.xml -o "$work/app.apk" "$work/res.zip"
javac --release 8 -encoding UTF-8 -cp "$jar:$deps/jsoup.jar:$deps/qr.jar" -d "$work" src/*.java
"$tools/d8" --min-api 26 --lib "$jar" --output "$work" "$work"/local/twosub/cinema/*.class "$deps/jsoup.jar" "$deps/qr.jar"
mkdir -p "$work/META-INF"
unzip -p "$deps/jsoup.jar" META-INF/LICENSE > "$work/META-INF/jsoup-LICENSE"
cp licenses/ZXing.txt "$work/META-INF/zxing-LICENSE"
(
    cd "$work"
    set -- classes.dex META-INF/jsoup-LICENSE META-INF/zxing-LICENSE
    # ZIP records modes and timestamps. -X also drops host-specific UID/GID fields.
    chmod 644 "$@"
    touch -t 198001010000 "$@"
    zip -qX app.apk "$@"
)
"$tools/zipalign" 4 "$work/app.apk" "$work/aligned.apk"
"$tools/aapt2" dump badging "$work/aligned.apk" > "$work/manifest.txt"
grep -q "^leanback-launchable-activity: name='local.twosub.cinema.MainActivity'" "$work/manifest.txt"
grep -q "^application: .*banner='res/.*banner.png'" "$work/manifest.txt"
if [[ ${1:-} == --unsigned ]]; then
    mv "$work/aligned.apk" build/unsigned.apk
    exit 0
fi
key="$HOME/.android/2sub-tv.p12"
pass="$HOME/.android/2sub-tv.pass"
if [[ ! -e "$key" && ! -e "$pass" ]]; then
    key=build/development.p12
    pass=build/development.pass
fi
if [[ ! -e "$key" && ! -e "$pass" ]]; then
    (umask 077
     openssl rand -hex 32 > "$pass"
     keytool -genkeypair -keystore "$key" -storepass:file "$pass" -storetype PKCS12 \
       -alias twosub -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Android development")
fi
"$tools/apksigner" sign --ks "$key" --ks-pass "file:$pass" --alignment-preserved true --v4-signing-enabled false --out "$work/2SUB-Cinema.apk" "$work/aligned.apk"
"$tools/apksigner" verify "$work/2SUB-Cinema.apk"
mv "$work/2SUB-Cinema.apk" 2SUB-Cinema.apk
