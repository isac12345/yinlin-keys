#!/usr/bin/env bash
# Menjalankan SelfTest (JVM) untuk controller, geometri view, dan CoreCursorMover.
# Sumber Java hanya ada di app/src/main/java/com/yinlin/keys; skrip ini menyalinnya ke folder sementara
# (tanpa YinlinIME dan SettingsActivity yang memakai R milik app) lalu mengompilasinya.
# Butuh: JDK 17+, android.jar (ANDROID_JAR), dan libyinlin_core.so host:
#   cargo build --release --features android      (dari folder crate)
# Stub android.graphics.Color otomatis dikompilasi dari test/stub (android.jar hanya berisi stub yang melempar error).
set -euo pipefail
: "${ANDROID_JAR:?isi ANDROID_JAR, mis. \$ANDROID_HOME/platforms/android-34/android.jar}"
HERE="$(cd "$(dirname "$0")" && pwd)"; OUT="$(mktemp -d)"
APP="$HERE/../../../app/src/main/java/com/yinlin/keys"
test -d "$APP" || { echo "tidak ada $APP" >&2; exit 1; }
mkdir -p "$OUT/src"
for f in "$APP"/*.java; do
  case "$(basename "$f")" in
    YinlinIME.java|SettingsActivity.java) ;;   # butuh R aplikasi
    *) cp "$f" "$OUT/src/" ;;
  esac
done
javac -Xlint:all -cp "$ANDROID_JAR" -d "$OUT/main" "$OUT"/src/*.java
javac -d "$OUT/stub" "$HERE/test/stub/android/graphics/Color.java"
javac -Xlint:all -cp "$OUT/main:$ANDROID_JAR" -d "$OUT/test" "$HERE/test/com/yinlin/keys/SelfTest.java"
java -Djava.library.path="$HERE/../target/release" -cp "$OUT/test:$OUT/stub:$OUT/main:$ANDROID_JAR" com.yinlin.keys.SelfTest
