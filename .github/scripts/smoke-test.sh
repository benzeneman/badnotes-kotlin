#!/usr/bin/env bash
# Installs the APK on the CI emulator and drives it: launch → new notebook → write → zoom → back.
# Fails (and prints the crash stack trace) if the app process dies at any step.
set -u
APK="$1"
PKG=com.badnotes.app
OUT=smoke
mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
check() {
  sleep "${2:-3}"
  if ! adb shell pidof "$PKG" >/dev/null 2>&1; then
    echo "::error::App crashed during: $1"
    echo "===== crash buffer ====="
    adb logcat -d -b crash | tee "$OUT/crash.txt"
    adb logcat -d > "$OUT/logcat.txt"
    shot "crash-$1"
    exit 1
  fi
  echo "OK: $1"
  shot "$1"
}
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local b
  b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep "text=\"$1\"" | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
  if [ -z "$b" ]; then echo "::warning::'$1' not found on screen"; return 1; fi
  set -- $b
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

adb install -r "$APK" || { echo "::error::install failed"; exit 1; }
adb logcat -c
adb shell am start -W -n "$PKG/com.badnotes.ink.MainActivity"  # the class keeps its com.badnotes.ink package
check launch 6

W=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | cut -dx -f1)
H=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | cut -dx -f2)

DPI=$(adb shell wm density | grep -oE '[0-9]+' | tail -1)
dp() { echo $(( $1 * DPI / 160 )); }
echo "Screen ${W}x${H} @ ${DPI}dpi"

# "New notebook" FAB: by text, else by its position (bottom-right, in dp so phone and tablet match).
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-home.xml"
tap_text "New notebook" || adb shell input tap $(( W - $(dp 101) )) $(( H - $(dp 80) ))
check open-notebook 6
if adb shell dumpsys activity top | grep -q "No notes yet"; then echo "::warning::still on home screen"; fi
for i in 1 2 3 4 5; do
  y=$(( H / 4 + i * H / 16 ))
  adb shell input swipe $(( W / 6 )) $y $(( W * 5 / 6 )) $(( y + 30 )) 250
done
check write
# A committed stroke enables Undo. If Undo is still disabled, ink never reached the document.
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
adb shell cat /sdcard/ui.xml > "$OUT/ui-after-write.xml"
undo=$(tr '>' '\n' < "$OUT/ui-after-write.xml" | grep 'content-desc="Undo"' | head -1)
echo "Undo node: ${undo:-<not found>}"
if echo "$undo" | grep -q 'enabled="false"'; then
  echo "::error::Strokes were not committed (Undo still disabled after writing)"
  adb logcat -d > "$OUT/logcat.txt"
  exit 1
fi
adb shell input tap $(( W / 2 )) $(( H / 2 )); adb shell input tap $(( W / 2 )) $(( H / 2 ))
check double-tap-zoom 2
adb shell input keyevent KEYCODE_BACK
check back-home 5
# Re-open the note (loads the saved ink from disk) and leave again.
adb shell input tap $(dp 96) $(dp 204)
check reopen-note 6
adb shell input keyevent KEYCODE_BACK
check back-home-2 4

adb logcat -d > "$OUT/logcat.txt"
echo "Smoke test passed"
