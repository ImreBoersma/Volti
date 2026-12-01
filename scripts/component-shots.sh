#!/bin/sh
# Pictures of every component, as the app draws them (light, dark, large text), for the design system: rendered on
# the emulator by ComponentShots and copied to design/components/. The code leads; the design system shows these.
set -e
cd "$(dirname "$0")/.."
SERIAL="${ANDROID_SERIAL:-emulator-5554}"
APP=nl.imreboersma.volti.debug
ANDROID_SERIAL="$SERIAL" ./gradlew -q connectedDebugAndroidTest -Pvolti.testBuildType=debug \
    -Pandroid.testInstrumentationRunnerArguments.class=nl.imreboersma.volti.ui.components.ComponentShots \
    -Pandroid.testInstrumentationRunnerArguments.writeShots=1
mkdir -p design/components
rm -f design/components/*.png
for f in $(adb -s "$SERIAL" shell run-as "$APP" ls files/component-shots | tr -d '\r'); do
    adb -s "$SERIAL" exec-out run-as "$APP" cat "files/component-shots/$f" > "design/components/$f"
done
echo "design/components: $(ls design/components | wc -l | tr -d ' ') pictures"
