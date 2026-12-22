#!/bin/sh
# Before every push, on this Mac: what CI does (.github/workflows/ci.yml: unit tests, lint, detekt), then the
# instrumented tests against the minified build on an API 34 tablet emulator, which CI doesn't run. Run by the pre-push
# hook (scripts/install-hooks.sh); keep the first part in step when ci.yml changes.
#
# The emulator is the host's architecture (arm64 on Apple silicon). It is started without a window and stopped again,
# unless one called volti-ci was running already.
set -e
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ADB="$SDK/platform-tools/adb"
AVD=volti-ci
PORT=5580
SERIAL="emulator-$PORT"
ABI=$([ "$(uname -m)" = arm64 ] && echo arm64-v8a || echo x86_64)
IMAGE="system-images;android-34;google_apis;$ABI"

echo "== Unit tests, lint and detekt"
./gradlew -q test lintDebug detekt

if ! "$SDK/emulator/emulator" -list-avds | grep -qx "$AVD"; then
    echo "== Creating the $AVD emulator (once)"
    yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" "$IMAGE" >/dev/null
    # As CI: a tablet with a navigation bar, 2560x1600 like the reference tablet.
    echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd -n "$AVD" -d pixel_tablet -k "$IMAGE" >/dev/null
fi

started=""
if ! "$ADB" -s "$SERIAL" get-state >/dev/null 2>&1; then
    echo "== Starting the $AVD emulator"
    # The Mac's GPU, as a device has one. With a software renderer (swiftshader, guest), the app's RenderThread
    # crashes in libhwui when the reader goes as a pen stroke lifts: 3 runs in 7, and 0 in 12 on the GPU (#98).
    "$SDK/emulator/emulator" -avd "$AVD" -port "$PORT" -no-window -no-snapshot -no-boot-anim -noaudio -memory 4096 \
        -gpu host >/dev/null 2>&1 &
    started=$!
    trap '"$ADB" -s "$SERIAL" emu kill >/dev/null 2>&1 || kill $started 2>/dev/null' EXIT
fi
"$ADB" -s "$SERIAL" wait-for-device
until [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done

# As CI: no animations, and the full-screen notice seen already (it takes the focus from key tests).
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
    "$ADB" -s "$SERIAL" shell settings put global "$scale" 0
done
"$ADB" -s "$SERIAL" shell settings put secure immersive_mode_confirmations confirmed
# As CI: no error dialogs, so a launcher that stops responding doesn't take the focus.
"$ADB" -s "$SERIAL" shell settings put global hide_error_dialogs 1

# As CI would: Volti without data from a run before. A run that stopped during a test left what that test made (#135).
# Clear, not uninstall: a new install gets a new user. The folder in Android/data, with the log, goes too: pm clear
# leaves it, and a file in it from an install before is not Volti's own.
"$ADB" -s "$SERIAL" shell pm clear nl.imreboersma.volti.debug >/dev/null 2>&1 || true
"$ADB" -s "$SERIAL" shell rm -rf /sdcard/Android/data/nl.imreboersma.volti.debug

echo "== Instrumented tests"
d=app/build/reports/androidTests/connected
w=app/build/ci-local # Not in Gradle's report folder: Gradle clears that as it starts.
mkdir -p "$d" "$w"
rm -f "$w/timed-out"
# Which test runs, written as it goes: the log's ring buffer can lose it while a test hangs.
"$ADB" -s "$SERIAL" logcat -c
"$ADB" -s "$SERIAL" logcat -s TestRunner:I > "$w/test-runner.txt" &
log=$!
# A test that hangs stops the run after 40 minutes (a build and a full run take about 15), so the push fails instead
# of waiting. Volti is stopped on the emulator, so the hung test fails by name and Gradle ends by itself.
ANDROID_SERIAL="$SERIAL" ./gradlew -q connectedMinifiedAndroidTest &
run=$!
(
    sleep 2400
    touch "$w/timed-out"
    echo "Instrumented tests still running after 40 minutes: stopped"
    "$ADB" -s "$SERIAL" shell am force-stop nl.imreboersma.volti.debug
    sleep 60
    kill $run 2>/dev/null
) &
watchdog=$!
# Ctrl-C stops the run too: in the background, Gradle doesn't get it.
trap 'kill $run $log 2>/dev/null; pkill -P $watchdog 2>/dev/null; kill $watchdog 2>/dev/null; exit 130' INT TERM
if wait $run; then passed=1; else passed=""; fi
trap - INT TERM
pkill -P $watchdog 2>/dev/null || true
kill $watchdog $log 2>/dev/null || true
if [ -z "$passed" ]; then
    # As CI: what had the focus, what the screen showed, and the log.
    "$ADB" -s "$SERIAL" shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' > "$d/focus.txt" || true
    "$ADB" -s "$SERIAL" exec-out screencap -p > "$d/screen.png" || true
    "$ADB" -s "$SERIAL" logcat -d > "$d/logcat.txt" || true
    if [ -e "$w/timed-out" ]; then
        grep -E 'TestRunner: started:' "$w/test-runner.txt" | tail -1 | sed 's/.*TestRunner: started: /The test that hung: /'
    fi
    echo "Instrumented tests failed: $d/minified/index.html (and focus.txt, screen.png, logcat.txt)"
    exit 1
fi
echo "== All passed"
