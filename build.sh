#!/usr/bin/env bash
set -euo pipefail
umask 077
sdk=${ANDROID_HOME:-/workspace/android-sdk}
bt=$sdk/build-tools/35.0.0
jarfile=$sdk/platforms/android-35/android.jar
src=app/src/main
java_src=$src/java/dev/riichistyle/manager
mkdir -p build
out=$(mktemp -d build/run-XXXXXX)
mkdir -p "$out"/{classes,dex,gen,tests}
javac -encoding UTF-8 -d "$out/tests" "$java_src/BackupStore.java" tests/BackupTest.java
java -cp "$out/tests" dev.riichistyle.manager.BackupTest "$out/tests"
luaj=libs/luaj-jse-3.0.1.jar
printf '%s  %s\n' 9b1f0a3e8f68427c6d74c2bf00ae0e6dbfce35994d3001fed4cef6ecda50be55 "$luaj" | sha256sum -c -
java -cp "$luaj" lua -e 'local ok,err=pcall(dofile,"tests/offline_test.lua"); if not ok then print(err); os.exit(1) end'
# Package only the Lua core and source compiler. No desktop, scripting or reflection libraries.
python3 - "$luaj" "$out/core.jar" <<'PY'
import zipfile,sys,re
with zipfile.ZipFile(sys.argv[1]) as src,zipfile.ZipFile(sys.argv[2],'x',zipfile.ZIP_DEFLATED) as dst:
 for path in src.namelist():
  if re.fullmatch(r'org/luaj/vm2/(?:compiler/|lib/)?[^/]+\.class',path):dst.writestr(path,src.read(path))
PY
core="$out/core.jar"
javac -encoding UTF-8 -cp "$core" -d "$out/tests" "$java_src/Wardrobe.java" "$java_src/LuaStyle.java" tests/WardrobeTest.java tests/LuaTest.java tests/StudioTest.java
for suite in WardrobeTest LuaTest StudioTest; do
 java -cp "$out/tests:$core" "dev.riichistyle.manager.$suite" "$src/assets/catalog.tsv" "$src/assets/wardrobe.lua"
done
aapt=("$bt/aapt2")
if [[ -x "$bt/aapt2.real" && $(uname -m) == aarch64 ]]; then aapt=(qemu-x86_64 "$bt/aapt2.real"); fi
"${aapt[@]}" compile --dir "$src/res" -o "$out/res.zip"
"${aapt[@]}" link -I "$jarfile" --manifest "$src/AndroidManifest.xml" --java "$out/gen" -o "$out/resources.apk" -A "$src/assets" "$out/res.zip"
javac -encoding UTF-8 --release 8 -classpath "$jarfile:$core" -d "$out/classes" "$java_src"/*.java "$out/gen/dev/riichistyle/manager/R.java"
jar cf "$out/code.jar" -C "$out/classes" .
java -XX:ActiveProcessorCount=2 -Xmx768m -cp "$bt/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib "$jarfile" --output "$out/dex" "$out/code.jar" "$core"
python3 - "$out" <<'PY'
import zipfile,sys,pathlib
p=pathlib.Path(sys.argv[1])
with zipfile.ZipFile(p/'resources.apk','a') as z:z.write(p/'dex/classes.dex','classes.dex',compress_type=zipfile.ZIP_DEFLATED)
PY
align=$bt/zipalign
if command -v zipalign >/dev/null; then align=zipalign; fi
"$align" -p 4 "$out/resources.apk" "$out/aligned.apk"
if [[ ! -f build/local.p12 ]]; then
 keytool -genkeypair -keystore build/local.p12 -storepass android -keypass android -alias local -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=RiichiStyle Android Local Build' -storetype PKCS12
fi
apk="$out/RiichiCityStyle-0.1.3-android.4.apk"
java -jar "$bt/lib/apksigner.jar" sign --ks build/local.p12 --ks-pass pass:android --out "$apk" "$out/aligned.apk"
java -jar "$bt/lib/apksigner.jar" verify --verbose "$apk"
"$align" -c -p 4 "$apk"
"${aapt[@]}" dump badging "$apk"
sha256sum "$apk"
