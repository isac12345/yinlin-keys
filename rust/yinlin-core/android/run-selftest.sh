#!/usr/bin/env bash
# Menjalankan SelfTest (JVM) untuk controller, geometri, dan CursorMover.
# Butuh: JDK 17+, android.jar (ANDROID_JAR), dan libyinlin_core.so host
# (cargo build --release --features android di rust/yinlin-core).
# Stub android.graphics.Color ikut dikompilasi dari test/stub; android.jar hanya berisi stub yang melempar error.
set -euo pipefail
: "${ANDROID_JAR:?isi ANDROID_JAR ke android.jar API 33+}"
HERE="$(cd "$(dirname "$0")" && pwd)"; OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
javac -Xlint:all -cp "$ANDROID_JAR" -d "$OUT/stub" "$HERE/test/stub/android/graphics/Color.java"
javac -Xlint:all -cp "$OUT/stub:$ANDROID_JAR" -d "$OUT/main" "$HERE"/*.java
javac -Xlint:all -cp "$OUT/stub:$OUT/main:$ANDROID_JAR" -d "$OUT/test" "$HERE/test/com/yinlin/keys/SelfTest.java"
java -Djava.library.path="$HERE/../target/release" \
    -cp "$OUT/test:$OUT/stub:$OUT/main:$ANDROID_JAR" com.yinlin.keys.SelfTest
