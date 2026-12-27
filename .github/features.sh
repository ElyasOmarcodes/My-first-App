# Sourced by shots.sh for a commit marked [features]: passwords from a
# password manager, held delete, the control page, one-handed keyboard.
IME="$PKG/com.elyas.multiling.MultilingIME"
adb shell cmd uimode night no
cat > /tmp/prefs.xml <<EOF
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="app_lang">ps</string>
    <boolean name="app_lang_chosen" value="true" />
    <boolean name="intro_done" value="true" />
    <boolean name="hold_tour_seen" value="true" />
</map>
EOF
adb push /tmp/prefs.xml /data/local/tmp/hk_prefs.xml >/dev/null
adb shell chmod 644 /data/local/tmp/hk_prefs.xml
adb shell run-as "$PKG" mkdir -p shared_prefs
adb shell run-as "$PKG" cp /data/local/tmp/hk_prefs.xml "shared_prefs/${PKG}_preferences.xml"
# a slow emulator: let it settle, and wait until Android has seen the new
# keyboard (it scans after the install, in its own time)
adb shell settings put global hide_error_dialogs 1
for i in $(seq 1 60); do
  adb shell ime list -a -s | grep -q "$PKG" && break
  sleep 3
done
echo "== keyboard listed after about $((i * 3)) s:"; adb shell ime list -a -s
adb logcat -d | grep -iE "InputMethodManagerService|InputMethodInfo" | grep -iE "keyflux|multiling|fail|unable|warn| W | E " | tail -10
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1
adb shell ime enable "$IME"
adb shell ime set "$IME"
sleep 15
adb shell settings put secure autofill_service "$PKG/com.elyas.multiling.TestFillService"
adb shell cmd window user-rotation lock 0
fields() { # what the text fields hold
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  echo "== $1"; adb shell cat /sdcard/u.xml | grep -oE 'text="[^"]*"[^>]*class="android.widget.EditText"' | cut -c1-400
}
# stopping the app makes Android fall back to its own keyboard, a little later
use() { # use <keyboard>: until it really is the one in use
  for i in $(seq 1 15); do
    adb shell ime set "$1" >/dev/null 2>&1; sleep 1
    [ "$(adb shell settings get secure default_input_method | tr -d '\r')" = "$1" ] && return
  done
  echo "!! could not switch to $1"
}
restart() { adb shell am force-stop "$PKG"; sleep 3; adb shell ime enable "$IME" >/dev/null; use "${1:-$IME}"; }
inuse() { echo "($1 with $(adb shell settings get secure default_input_method))"; }

tap() { # tap <resource id or text>: wherever it is on the screen
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  local b; b=$(adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -E "(id/|text=\")$1\"" | head -1 | grep -oE 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' ')
  set -- $b
  [ $# -eq 4 ] && adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)) || echo "!! nothing to tap: $b"
}

# somebody who updates: the lesson about holding a key, once in the app …
adb shell run-as "$PKG" sed -i '/hold_tour_seen/d' "shared_prefs/${PKG}_preferences.xml"
restart
open SplashActivity;                        shot h1_update_ask 2.4
shot h2_update_hold 0.6
shot h3_update_card 1.5
sleep 6;                                    shot h4_update_next 0.2
tap intro_next;                             shot h5_home 3
adb shell run-as "$PKG" cat "shared_prefs/${PKG}_preferences.xml" | grep hold_tour
# … or, if the app is not opened, in the keyboard when the control page is
adb shell run-as "$PKG" sed -i '/hold_tour_seen/d' "shared_prefs/${PKG}_preferences.xml"
restart
open KeyboardTestActivity;                  sleep 6; inuse tour
adb shell input tap 270 1490;               shot i1_kb_tour 1.5
shot i2_kb_tour 0.8; shot i3_kb_tour 1.5
adb shell run-as "$PKG" cp /data/local/tmp/hk_prefs.xml "shared_prefs/${PKG}_preferences.xml"

# the control page: Select, then the arrows; the selected part is copied and
# pasted at the end, so the text itself says what had been selected
restart
open KeyboardTestActivity --es text "$(printf 'word_%.0s' $(seq 1 30))"; sleep 6
adb shell input tap 270 1490; sleep 1.5
adb shell input tap 125 1990; sleep 1              # Select
for i in 1 2 3 4; do adb shell input tap 330 1810; sleep 0.4; done   # left x4
shot g1_select_left 1
adb shell input tap 540 1625; sleep 1              # up: one line more
shot g2_select_up 1
fields "before cut"
adb shell input tap 965 1810; sleep 1              # Cut
fields "after cut"
adb shell input tap 95 2170; sleep 0.8             # back to the letters
shot g3_letters 0.5

# one hand to the other, caught on the way
adb shell run-as "$PKG" sh -c "'sed -i \"s#</map>#<string name=\\\"one_hand\\\">right</string></map>#\" shared_prefs/${PKG}_preferences.xml'"
restart
open KeyboardTestActivity;                  sleep 6; inuse one-hand

adb shell input tap 95 1923
true   # (animations are off on the CI emulator; FeatureTest checks the glide)
shot f8_other_hand 1
adb shell run-as "$PKG" cat "shared_prefs/${PKG}_preferences.xml" | grep one_hand
adb shell run-as "$PKG" cp /data/local/tmp/hk_prefs.xml "shared_prefs/${PKG}_preferences.xml"
for try in 1 2 3; do
  restart; use "$IME"; sleep 4; use "$IME"
  open KeyboardTestActivity --ez login true;  shot f1_login_chips 8
  inuse login
  adb logcat -d -s TestFill | tail -2
  adb shell input tap 420 1460;               shot f2_login_filled 2
  fields "after picking the first account"
  adb shell cat /sdcard/u.xml | grep -q 'ali.khan@example.com' && break
done

echo "== crashes:"; adb logcat -d -b crash | tail -40

# ---- the app as it ships: shrunk and renamed by R8
adb logcat -b crash -c
adb shell settings put secure autofill_service null
adb uninstall "$PKG" >/dev/null; adb install .build-outputs/Keyflux.apk
adb root >/dev/null; sleep 4; adb wait-for-device
SP=/data/data/$PKG/shared_prefs
OWN=$(adb shell stat -c %u /data/data/$PKG | tr -d '\r')
adb shell mkdir -p $SP; adb shell cp /data/local/tmp/hk_prefs.xml "$SP/${PKG}_preferences.xml"
adb shell chown -R $OWN:$OWN $SP; adb shell restorecon -R $SP
for i in $(seq 1 30); do adb shell ime list -a -s | grep -q "$PKG" && break; sleep 3; done
open SplashActivity;                        shot r01_splash 0.8
sleep 2
for t in home shortcuts settings about; do open MainActivity --es tab $t; shot "r02_$t" 2; done
for t in themes colours shape size text; do open DesignStudioActivity --es tool $t; shot "r03_$t" 2; done
for t in langs typing autotext control feedback clipboard backup; do open SettingsActivity --es open_screen $t; shot "r04_$t" 2; done
open PrivacyActivity;                       shot r05_privacy 2
# its keyboard, in an app that is not ours
restart
adb shell am start -W -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact >/dev/null 2>&1
sleep 5; tap "First name"; use "$IME"; sleep 2; inuse release
P=$(adb shell pidof "$PKG" | tr -d '\r'); echo "process $P"
for i in $(seq 1 40); do
  n=$(adb shell ls /data/data/$PKG/no_backup/lex 2>/dev/null | grep -c '\.lex'); [ "$n" -ge 1 ] && [ -z "${one:-}" ] && one=$i
  [ "$n" -ge 4 ] && break; sleep 0.5
done
echo "== dictionaries unpacked: first after ${one:-?} looks, all four after $i (half a second and a bit each)"
adb shell ls -la /data/data/$PKG/no_backup/lex
shot r06_keyboard 1
adb shell input tap 540 1660; adb shell input tap 330 1660;   shot r07_typed 1.5
adb shell input tap 270 1490;               shot r08_strip 1.5
echo "== crashes of the shipped app:"; adb logcat -d -b crash | tail -60
ls -la "$OUT"
