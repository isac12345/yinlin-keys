#!/system/bin/sh
# One-command phone test for Yinlin Keys. Run as root, screen on and unlocked:
#   su -c "sh retest.sh [path-to-apk]"
# Do not touch the screen until "DENGARKAN" appears. Results: /sdcard/laporan/yinlin/retest/
# Settings, shortcuts, clipboard history, photo and the previous keyboard are put back at the end.

P=com.yinlin.keys
IME=$P/.YinlinIME
D=/data/data/$P
SP=$D/shared_prefs
OUT=/sdcard/laporan/yinlin/retest
T=/data/local/tmp/yk_retest

[ "$(id -u)" = 0 ] || { echo "Jalankan sebagai root"; exit 2; }
rm -rf "$OUT" "$T"; mkdir -p "$OUT" "$T"
say() { echo "$*" | tee -a "$OUT/hasil.txt"; }
ok() { say "LULUS  $*"; }
bad() { say "GAGAL  $*"; }
shot() { screencap -p "$OUT/$1.png"; }

logcat -c
APK=$1
[ -n "$APK" ] || APK=$(ls -t /sdcard/Download/yk3*/*.apk 2>/dev/null | head -n 1)
if [ -n "$APK" ]; then
    cp "$APK" "$T/app.apk"
    pm install -r "$T/app.apk" >"$T/install.txt" 2>&1 || { bad "pasang APK: $(cat "$T/install.txt")"; exit 1; }
    ok "APK terpasang: $APK"
fi
ver=$(dumpsys package $P | grep -m1 versionName | tr -d ' ')
code=$(dumpsys package $P | grep -m1 -o 'versionCode=[0-9]*')
[ "$ver $code" = "versionName=3.0 versionCode=5" ] && ok "versi $ver $code" || bad "versi $ver $code (harus 3.0 / 5)"

OLD_IME=$(settings get secure default_input_method)
use_ime() { ime enable $IME >/dev/null 2>&1; ime set $IME >/dev/null 2>&1; }
open_app() { am force-stop $P; use_ime; am start -n $P/.SettingsActivity >/dev/null 2>&1; sleep 3; }

am start -n $P/.SettingsActivity >/dev/null 2>&1; sleep 3; am force-stop $P
OWNER=$(stat -c %u:%g "$D")
mkdir -p "$SP" "$D/files"; chown $OWNER "$SP" "$D/files"
for f in yk.xml yinlin_keys.xml; do [ -f "$SP/$f" ] && cp "$SP/$f" "$T/$f.bak"; done
[ -f "$D/files/bg.jpg" ] && cp "$D/files/bg.jpg" "$T/bg.bak"

restore() {
    am force-stop $P
    for f in yk.xml yinlin_keys.xml; do
        if [ -f "$T/$f.bak" ]; then cat "$T/$f.bak" > "$SP/$f"; else rm -f "$SP/$f"; fi
    done
    if [ -f "$T/bg.bak" ]; then cat "$T/bg.bak" > "$D/files/bg.jpg"; else rm -f "$D/files/bg.jpg"; fi
    case "$OLD_IME" in */*) ime set "$OLD_IME" >/dev/null 2>&1 ;; esac
}
trap restore EXIT
trap 'exit 1' INT TERM

own() { chown $OWNER "$1"; chmod 660 "$1"; restorecon "$1" >/dev/null 2>&1; }
prefs() { # $1 = background mode
    {
        echo '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>'
        echo '<map>'
        echo '<int name="theme" value="3" />'
        echo '<boolean name="theme_v2" value="true" />'
        echo "<int name=\"bgm\" value=\"$1\" />"
        echo '<boolean name="cap" value="false" />'
        echo '<int name="lp" value="700" />'
        echo '</map>'
    } > "$SP/yk.xml"
    own "$SP/yk.xml"
}
prefs 0
{
    echo '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>'
    echo '<map>'
    printf '<string name="shortcuts">brb\tbe right back\n</string>\n'
    echo '</map>'
} > "$SP/yinlin_keys.xml"
own "$SP/yinlin_keys.xml"

set -- $(wm size | tail -n 1 | sed 's/.*: //; s/x/ /')
W=$1; H=$2

dump() {
    for i in 1 2 3; do
        rm -f "$T/ui.xml"
        uiautomator dump "$T/ui.xml" >/dev/null 2>&1
        [ -s "$T/ui.xml" ] && { tr '>' '\n' < "$T/ui.xml" > "$T/nodes.txt"; return 0; }
        sleep 1
    done
    : > "$T/nodes.txt"; return 1
}
# centre "x y" of the last node in the last dump matching the extended regex
at() {
    grep -E "$1" "$T/nodes.txt" | tail -n 1 |
        sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' |
        { read -r a b c d && echo "$(((a + c) / 2)) $(((b + d) / 2))"; }
}
tap_node() { p=$(at "$1"); [ -n "$p" ] || return 1; input tap $p; sleep 1; }
tap_text() { dump; tap_node "text=\"($1)\""; }
scroll_down() { input swipe $((W / 2)) $((H * 6 / 10)) $((W / 2)) $((H * 15 / 100)) 300; sleep 1; }
key() { tap_keypos=$(at "content-desc=\"$1\""); [ -n "$tap_keypos" ] && input tap $tap_keypos; }
keys() { for k in "$@"; do key "$k" || return 1; done; }
field() { dump; grep 'android.widget.EditText' "$T/nodes.txt" | head -n 1 | sed -n 's/.* text="\([^"]*\)".*/\1/p'; }
# fresh app with the keyboard of the Home tab on screen, key positions read into nodes.txt
fresh() { open_app; scroll_down; scroll_down; dump; }

# ---- 1. five tabs ----
open_app
shot 1-home
for t in Look Layout Typing More Home; do
    if tap_text "$t"; then shot "1-tab-$t"; else bad "tab $t tidak ketemu"; fi
done
ok "tab dibuka; cek 1-*.png: kepala di banner utuh, tidak ada yang terpotong"

# ---- 2. typing on the preview keyboard ----
fresh
if keys y a m g Space; then
    r=$(field); case "$r" in "yang "*) ok "koreksi otomatis: yamg -> $r" ;; *) bad "koreksi otomatis: hasil '$r' (harus 'yang ')" ;; esac
else bad "tombol keyboard pratinjau tidak terbaca (lihat 2-keyboard.png)"; shot 2-keyboard; fi

fresh
keys b r b Space
r=$(field); case "$r" in "be right back"*) ok "singkatan: brb -> $r" ;; *) bad "singkatan: hasil '$r'" ;; esac

fresh
a=$(at 'content-desc="t"'); b=$(at 'content-desc="o"')
if [ -n "$a" ] && [ -n "$b" ]; then
    input swipe $a $b 250; sleep 1
    r=$(field); case "$r" in ??*) ok "ketik geser t->o: '$r'" ;; *) bad "ketik geser: hasil '$r'" ;; esac
else bad "ketik geser: tombol t/o tidak terbaca"; fi

# ---- 3. clipboard history (system copy, recorded by the running keyboard) ----
fresh
keys u j i s a l i n
dump
p=$(at 'class="android.widget.EditText"')
if [ -n "$p" ]; then
    input swipe $p $p 900; sleep 1
    tap_text "Select all|Pilih semua|SELECT ALL|PILIH SEMUA"; tap_text "Copy|Salin|COPY|SALIN"; sleep 2
    if grep -q 'name="clips".*ujisalin' "$SP/yinlin_keys.xml"; then ok "riwayat salin mencatat teks"
    else bad "riwayat salin tidak mencatat (menu salin tidak muncul atau IME tidak merekam)"; shot 3-salin; fi
else bad "kolom ketik tidak terbaca"; fi

# ---- 4. emoji panel ----
fresh
if key Emoji; then
    sleep 1; shot 4-emoji; dump
    grep -q 'content-desc="Popular, selected"' "$T/nodes.txt" && ok "panel emoji terbuka (cek 4-emoji.png: baris utuh, rapi)" ||
        bad "panel emoji tidak terbuka"
else bad "tombol emoji tidak terbaca"; fi

# ---- 5. photo background (the gallery picker itself is not tested) ----
am force-stop $P
cp "$OUT/1-home.png" "$D/files/bg.jpg"; own "$D/files/bg.jpg"
prefs 3
fresh; sleep 2; shot 5-latar-foto
ok "latar foto dipasang; cek 5-latar-foto.png"
am force-stop $P; prefs 0

# ---- 6. the real keyboard ----
open_app
tap_text More
for i in 1 2 3 4; do dump; [ -n "$(at 'text="Add shortcut"')" ] && break; scroll_down; done
if tap_node 'text="Add shortcut"'; then
    dump; tap_node 'class="android.widget.EditText"'; sleep 2
    if dumpsys input_method | grep -q 'mInputShown=true' && dumpsys input_method | grep -q "mCurId=$P/"; then
        ok "keyboard Yinlin tampil di kolom teks"
    else bad "keyboard tidak tampil (lihat 6-ime.png)"; fi
    shot 6-ime
    input keyevent BACK; sleep 1; input keyevent BACK
else bad "tombol Add shortcut tidak ketemu"; fi

logcat -d | grep -E -A3 "FATAL EXCEPTION|Fatal signal|ANR in $P" | grep -B3 -A3 "yinlin" > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && bad "ada crash/ANR, lihat crash.txt" || ok "tidak ada crash/ANR di logcat"

# ---- 7. voice: the user listens ----
open_app
say ""
say ">>> DENGARKAN: 6 ketukan tab. Ponsel tidak senyap, volume media terdengar."
for t in Look Layout Typing More Home Look; do tap_text "$t"; sleep 2; done
say ">>> Catat: apakah suaranya berganti-ganti dan ada yang janggal?"
say ""
say "Selesai. Lulus=$(grep -c '^LULUS' "$OUT/hasil.txt")  Gagal=$(grep -c '^GAGAL' "$OUT/hasil.txt")  Folder: $OUT"
