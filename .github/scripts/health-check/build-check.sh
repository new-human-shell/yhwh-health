#!/bin/bash
set -euo pipefail
cd .github/scripts/health-check
tools="$ANDROID_HOME/build-tools/35.0.0"
android="$ANDROID_HOME/platforms/android-35/android.jar"
keytool -genkeypair -alias test -keystore "$RUNNER_TEMP/health-test.p12" -storepass android -keypass android -dname 'CN=Disposable Health Instrumentation' -keyalg RSA -keysize 2048 -validity 1
sign() {
  "$tools/apksigner" sign --ks "$RUNNER_TEMP/health-test.p12" --ks-pass pass:android --out "$2" "$1"
}
for variant in old new; do
  sign "$RUNNER_TEMP/$variant/health-unsigned.apk" "$RUNNER_TEMP/$variant.apk"
done
cat > Manifest.xml <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="check.health">
  <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="35" />
  <application android:debuggable="true" android:hasCode="true" android:label="Health QA" />
  <instrumentation android:name="check.health.QuietProbe" android:targetPackage="com.thedynamiclinker.yhwh.health.mobile" />
</manifest>
XML
mkdir -p classes dex
javac --release 8 -cp "$android" -d classes QuietProbe.java
"$tools/d8" --lib "$android" --min-api 29 --output dex classes/check/health/*.class
"$tools/aapt2" link -I "$android" --manifest Manifest.xml -o unsigned.apk
zip -qj unsigned.apk dex/classes.dex
"$tools/zipalign" -f 4 unsigned.apk aligned.apk
sign aligned.apk "$RUNNER_TEMP/probe.apk"
echo "TEST_SIGNER=$(keytool -exportcert -alias test -keystore "$RUNNER_TEMP/health-test.p12" -storepass android | sha256sum | cut -d' ' -f1)" >> "$GITHUB_ENV"
echo "HEALTH_SHA256=$(sha256sum "$RUNNER_TEMP/new.apk" | cut -d' ' -f1)" >> "$GITHUB_ENV"
