#!/usr/bin/env bash
# Opens every screen of the debug build on the CI emulator, in light and in
# dark, and saves compact JPEG screenshots into .build-outputs/screens.
set -u
APK=app/build/outputs/apk/debug/app-debug.apk
PKG=$(grep -oE 'applicationId = "[^"]+"' app/build.gradle.kts | cut -d'"' -f2)
NS=com.elyas.multiling
OUT=.build-outputs/screens
mkdir -p "$OUT" && rm -f "$OUT"/*

adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 1; done'
adb install -r -g "$APK"

IM=""
command -v magick >/dev/null && IM=magick
[ -z "$IM" ] && command -v convert >/dev/null && IM=convert
# no ImageMagick on the runner: fall back to Pillow
PY=""
if [ -z "$IM" ]; then
  python3 -c "import PIL" 2>/dev/null || pip3 install -q pillow >/dev/null 2>&1
  python3 -c "import PIL" 2>/dev/null && PY=1
fi

shot() {   # shot <name> [seconds to settle]
  sleep "${2:-2.5}"
  adb exec-out screencap -p > "$OUT/$1.png"
  if [ -n "$IM" ]; then
    $IM "$OUT/$1.png" -resize 540x -quality 84 "$OUT/$1.jpg" && rm -f "$OUT/$1.png"
  elif [ -n "$PY" ]; then
    python3 -c "import sys;from PIL import Image;i=Image.open(sys.argv[1]).convert('RGB');i=i.resize((540,round(i.height*540/i.width)),Image.LANCZOS);i.save(sys.argv[2],quality=84,optimize=True)" "$OUT/$1.png" "$OUT/$1.jpg" && rm -f "$OUT/$1.png"
  fi
}
open() {   # open <Activity> [am extras...]
  local act=$1; shift
  adb shell am start -W -n "$PKG/$NS.$act" "$@" >/dev/null 2>&1
}

# [features]: only the new things, on a real Android
if git log -1 --format=%B | grep -q '\[features\]'; then
  source .github/features.sh
  exit 0
fi

# ---- first run: the language sheet, before any preference exists
adb shell cmd uimode night no
open IntroActivity
shot 00a_intro_welcome 3
adb shell input swipe 150 1300 950 1300 120;   shot 00b_intro_language 1.5
adb shell input swipe 150 1300 950 1300 120;   shot 00c_intro_features 1.5
adb shell input swipe 150 1300 950 1300 120;   shot 00d_intro_hold 9
adb shell input swipe 150 1300 950 1300 120;   shot 00e_intro_setup 1.5

# ---- from here on: language chosen (Pashto), everything else default
cat > /tmp/prefs.xml <<EOF
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="app_lang">ps</string>
    <boolean name="app_lang_chosen" value="true" />
    <boolean name="intro_done" value="true" />
    <boolean name="hold_tour_seen" value="true" />
</map>
EOF
adb shell am force-stop "$PKG"
adb push /tmp/prefs.xml /data/local/tmp/hk_prefs.xml >/dev/null
adb shell chmod 644 /data/local/tmp/hk_prefs.xml
adb shell run-as "$PKG" mkdir -p shared_prefs
adb shell run-as "$PKG" cp /data/local/tmp/hk_prefs.xml "shared_prefs/${PKG}_preferences.xml"

for mode in light dark; do
  if [ "$mode" = dark ]; then adb shell cmd uimode night yes; else adb shell cmd uimode night no; fi
  adb shell am force-stop "$PKG"
  sleep 1
  open SplashActivity;                                shot "${mode}_01_splash" 0.6
  sleep 2
  open MainActivity --es tab home;                    shot "${mode}_02_home"
  adb shell input swipe 540 1700 540 500 400;         shot "${mode}_02b_home_scrolled" 1.5
  if [ "$mode" = light ]; then
    open MainActivity --es tab home
    # the theme button sits at the far end of the header (left in RTL)
    adb shell input tap 115 250;                       shot "light_02c_after_theme_tap" 2.5
    adb shell input tap 115 250;                       shot "light_02d_after_second_tap" 2.5
  fi
  open MainActivity --es tab shortcuts;               shot "${mode}_03_shortcuts"
  open MainActivity --es tab settings;                shot "${mode}_04_settings"
  open MainActivity --es tab about;                   shot "${mode}_05_about"
  adb shell input swipe 540 1800 540 450 400;         shot "${mode}_05b_about_contact" 1.5
  adb shell input swipe 540 1800 540 450 400;         shot "${mode}_05c_about_app" 1.5
  open DesignStudioActivity --es tool themes;       shot "${mode}_06_look"
  open SettingsActivity --es open_screen typing;      shot "${mode}_07_typing"
  open DesignStudioActivity --es tool colours;     shot "${mode}_08_colors"
  open DesignStudioActivity --es tool shape;      shot "${mode}_10_sizes"
  open SettingsActivity --es open_screen feedback;    shot "${mode}_11_feedback"
  open SettingsActivity --es open_screen clipboard;   shot "${mode}_12_clipboard"
  open PrivacyActivity;                               shot "${mode}_09_privacy"
done
adb shell cmd uimode night no

# ---- the keyboard itself, portrait and landscape, next to Android's own
IME="$PKG/com.elyas.multiling.MultilingIME"
echo "== IMEs available:"; adb shell ime list -a -s
adb shell ime enable "$IME"
adb shell ime enable --user 0 "$IME" 2>/dev/null
echo "== IMEs enabled:"; adb shell ime list -s
adb shell settings put system accelerometer_rotation 0
dismiss() {  # close any "app isn't responding" dialog in the way
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1
  adb shell input keyevent KEYCODE_HOME >/dev/null 2>&1
  sleep 1
}
for rot in 0 1; do
  dismiss
  adb shell cmd window user-rotation lock $rot 2>/dev/null || adb shell settings put system user_rotation $rot
  sleep 3
  name=$([ $rot = 1 ] && echo landscape || echo portrait)
  # stop the app FIRST: stopping it after selecting the keyboard (same
  # package) makes Android fall back to the previous keyboard
  adb shell am force-stop "$PKG"
  adb shell ime set "$IME"
  sleep 1
  open KeyboardTestActivity --ez land $([ $rot = 1 ] && echo true || echo false); shot "kb_${name}_keyflux" 6
  echo "keyboard in use: $(adb shell settings get secure default_input_method)"
  echo "== IME window:"; adb shell dumpsys window windows | grep -A6 "InputMethod" | grep -i "frame\|mHasSurface\|isVisible\|mViewVisibility" | head -12
  echo "== keyboard crashes:"; adb logcat -d -b crash | tail -40
  sleep 8; shot "kb_${name}_keyflux_late" 1
  echo "== IME service:"; adb shell dumpsys activity service "$IME" | grep -iE "mWindowVisible|mInputViewStarted|mIsInputViewShown|mShowInputRequested|mDecorViewVisible|mInputFrame|mContentTop|touchable" | head -20
  echo "== IME frames:"; adb shell dumpsys window windows | grep -B2 -A30 "Window{.*InputMethod}" | grep -iE "mFrame|mAttrs|surface|mHasSurface|shown|alpha" | head -12
  P=$(adb shell pidof "$PKG" | tr -d '\r'); echo "== app log (pid $P):"
  [ -n "$P" ] && adb logcat -d --pid="$P" | grep -vE " (D|V) " | tail -60
  OTHER=$(adb shell ime list -s | tr -d '\r' | grep -v "$PKG" | head -1)
  if [ -n "$OTHER" ]; then
    dismiss
    adb shell am force-stop "$PKG"
    adb shell ime set "$OTHER" >/dev/null 2>&1
    sleep 1
    open KeyboardTestActivity --ez land $([ $rot = 1 ] && echo true || echo false); shot "kb_${name}_android" 6
  fi
done
adb shell cmd window user-rotation lock 0 2>/dev/null || adb shell settings put system user_rotation 0
# each Arabic-script layout on its own
for lg in ur fa ar; do
  dismiss
  adb shell am force-stop "$PKG"
  adb shell ime set "$IME"
  sleep 1
  open KeyboardTestActivity --ez land false --es lang $lg; shot "kb_layout_$lg" 6
done
open KeyboardTestActivity --ez land false --es lang ps; sleep 3
ls -la "$OUT"
