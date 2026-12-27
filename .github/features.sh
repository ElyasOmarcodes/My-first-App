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
restart() { adb shell am force-stop "$PKG"; adb shell ime set "$IME" >/dev/null; sleep 1; }

restart
open KeyboardTestActivity --ez login true;  shot f1_login_chips 7
adb logcat -d -s TestFill | tail -5
adb shell input tap 420 1490;               shot f2_login_filled 2
fields "after picking the first account"
adb shell input tap 500 360;                shot f3_password_field 3

W=$(printf 'word_%.0s' $(seq 1 150))
restart
open KeyboardTestActivity --es text "$W"; sleep 5
for ms in 300 1500 3000 5000; do
  adb shell input swipe 1040 1990 1040 1990 $ms; sleep 1
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  echo "held ${ms} ms, words left: $(adb shell cat /sdcard/u.xml | grep -oE 'text="[^"]*"[^>]*class="android.widget.EditText"' | grep -o word | wc -l)"
done
shot f4_after_delete 1

restart
open KeyboardTestActivity; sleep 5
adb shell input tap 270 1490;               shot f5_control 1.5
adb shell input tap 90 2170;                shot f6_back_to_letters 1.5
adb shell input swipe 90 2170 90 2170 900;  shot f7_after_menu 1.5
adb shell run-as "$PKG" sh -c "'sed -i \"s#</map>#<string name=\\\"one_hand\\\">right</string></map>#\" shared_prefs/${PKG}_preferences.xml'"
restart
open KeyboardTestActivity;                  shot f8_one_hand 6
echo "== crashes:"; adb logcat -d -b crash | tail -40
ls -la "$OUT"
