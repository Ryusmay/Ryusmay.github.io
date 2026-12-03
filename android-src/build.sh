#!/bin/bash
# Buduje AgroMagazyn bez Gradle.
#   ./build.sh apk  <versionCode> <versionName>   -> AgroMagazyn.apk (strona GitHub, z podpowiedzią o nowym APK)
#   ./build.sh play <versionCode> <versionName>   -> AgroMagazyn-play.aab (Sklep Play, bez samoaktualizacji APK)
set -e
cd "$(dirname "$0")"
MODE=$1; CODE=$2; NAME=$3
[ -z "$NAME" ] && { echo "użycie: $0 apk|play <versionCode> <versionName>"; exit 1; }
BT=sdk/build-tools/35.0.0; AJ=sdk/platforms/android-36/android.jar; TARGET=36
P=$(tr -d '\n' < keystore-password.txt)
B=app/build/$MODE; rm -rf $B; mkdir -p $B/gen $B/classes $B/dex
PLAY=false; [ "$MODE" = play ] && PLAY=true
cat > $B/gen/Flavor.java <<EOF
package pl.ryusmay.agromagazyn;
final class Flavor { static final boolean PLAY = $PLAY; static final int CODE = $CODE; static final String NAME = "$NAME"; }
EOF
# zasoby
$BT/aapt2 compile --dir app/res -o $B/res.zip
LINK="-I $AJ --manifest app/AndroidManifest.xml -A app/assets --min-sdk-version 24 --target-sdk-version $TARGET --version-code $CODE --version-name $NAME --java $B/gen"
# kod
if [ "$MODE" = play ]; then $BT/aapt2 link --proto-format -o $B/proto.apk $LINK $B/res.zip; else $BT/aapt2 link -o $B/base.apk $LINK $B/res.zip; fi
javac -nowarn --release 8 -cp $AJ -d $B/classes $(find app/src $B/gen -name "*.java") 2>&1 | grep -v "Picked up\|^warning\|^Note\|^[0-9] warning" || true
$BT/d8 --release --min-api 24 --lib $AJ --output $B/dex $(find $B/classes -name "*.class") 2>&1 | grep -v "Picked up" || true
if [ "$MODE" = play ]; then
  M=$B/module; mkdir -p $M/manifest $M/dex
  (cd $M && unzip -q ../proto.apk)
  mv $M/AndroidManifest.xml $M/manifest/
  cp $B/dex/classes.dex $M/dex/
  (cd $M && zip -q -r ../base.zip manifest dex res assets resources.pb)
  java -jar /tmp/bundletool.jar build-bundle --modules=$B/base.zip --output=$B/unsigned.aab 2>&1 | grep -v "Picked up" || true
  jarsigner -sigalg SHA256withRSA -digestalg SHA-256 -keystore agromagazyn-release.jks -storepass "$P" -keypass "$P" -signedjar AgroMagazyn-play.aab $B/unsigned.aab "$(keytool -list -keystore agromagazyn-release.jks -storepass "$P" 2>/dev/null | grep PrivateKeyEntry | cut -d, -f1)" 2>&1 | grep -v "Picked up" || true
  echo "OK: AgroMagazyn-play.aab"
else
  cp $B/base.apk $B/unsigned.apk; (cd $B/dex && zip -q ../unsigned.apk classes.dex)
  $BT/zipalign -f -p 4 $B/unsigned.apk $B/aligned.apk
  $BT/apksigner sign --ks agromagazyn-release.jks --ks-pass pass:"$P" --key-pass pass:"$P" --out AgroMagazyn.apk $B/aligned.apk 2>&1 | grep -v "Picked up" || true
  echo "OK: AgroMagazyn.apk"
fi
