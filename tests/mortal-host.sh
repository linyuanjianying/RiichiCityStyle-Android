#!/usr/bin/env bash
# Linux host differential tests. Run from the manager root.
set -euo pipefail
: "${ORT_JVM_JAR:?set ORT_JVM_JAR to the ONNX Runtime 1.30.0 JVM jar}"
fixtures=${1:-../lsp-majsoul-unlock/hook-probe/src/androidTest/assets/model-fixtures}
printf '%s  %s\n' 57d8cedf6f0c8fd6d50ed65c17bf9939f55a4512f4a1f3e732023d258f262ac6 "$ORT_JVM_JAR" | sha256sum -c -
mkdir -p build
out=$(mktemp -d build/mortal-host-XXXXXX)
if [[ -d build/rust/cargo ]]; then
 export CARGO_HOME=${CARGO_HOME:-$PWD/build/rust/cargo} RUSTUP_HOME=${RUSTUP_HOME:-$PWD/build/rust/rustup}
 export PATH="$CARGO_HOME/bin:$PATH"
fi
export CARGO_TARGET_DIR=${HOST_TARGET_DIR:-$PWD/build/rust/test-target}
if [[ $(uname -m) == aarch64 ]]; then export RUSTFLAGS='-C target-feature=+fp16'; fi
manifest=offline-engine/Akagi/native_bot/Cargo.toml
cargo test -q --tests --locked --manifest-path "$manifest" -j 3
cargo build -q --lib --locked --manifest-path "$manifest" -j 3
jdk=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
clang -fPIC -shared -I"$jdk/include" -I"$jdk/include/linux" offline-engine/bridge.c "$CARGO_TARGET_DIR/debug/libnative_bot.a" -ldl -lpthread -lm -o "$out/libcityreview.so"
cp="$out:libs/android-json-test.jar:$ORT_JVM_JAR:${ANDROID_HOME:-/workspace/android-sdk}/platforms/android-35/android.jar"
j=app/src/main/java/dev/riichistyle/manager
javac --release 8 -encoding UTF-8 -cp "$cp" -d "$out" "$j"/{Akagi,Hand,Replay,ResponseOptions,WaitScore,ImportTrace,AuditLog,PolicyStore,MortalOnnx,CityRecord,TurnOptions,Review,Defense,ScoreCard,AgariRate,MortalReview,ModelCheck}.java tests/{Replay,Response,MortalReview,MortalOnnx,ModelCheck,LargeModel}Test.java
python3 tests/export_akagi.py "$out"
for suite in MortalOnnxTest MortalReviewTest ModelCheckTest; do
 java -Djava.library.path="$out" -cp "$cp" "dev.riichistyle.manager.$suite" "$fixtures" "$out"
done
java -Xmx48m -Djava.library.path="$out" -cp "$cp" dev.riichistyle.manager.LargeModelTest "$fixtures" "$out"
