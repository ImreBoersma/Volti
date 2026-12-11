#!/bin/sh
# How well OCR reads the scanned first pages in a folder outside the repository (#113). The folder has the PDFs and
# expected.tsv: a header, then one line for each PDF, "file<TAB>composer<TAB>arranger<TAB>title<TAB>part", as the
# page says them, without "arr." or "by".
# Without expected.tsv, the script writes one from what OCR reads now, with each file as a link that opens the PDF in
# Excel. Correct it by hand, save it as tab-delimited text with the same name, then run again.
# Usage: scripts/ocr-bench.sh <folder> [serial | --parse]. First install the app and the test APK on the device:
#   ./gradlew installMinified installMinifiedAndroidTest
# Only the musician runs it: its output has the names on the scans.
set -e
[ -n "$1" ] && [ -d "$1" ] || { echo "Usage: scripts/ocr-bench.sh <folder with scanned PDFs> [serial]"; exit 2; }
folder=$(cd "$1" && pwd -P)
repo=$(cd "$(dirname "$0")/.." && pwd -P)
case "$folder/" in "$repo"/*) echo "The folder is in the repository. Use a folder outside it: the scans are yours."; exit 2 ;; esac
# --parse: only the parser again, on the lines that the last run on a device read. Seconds, and no device.
if [ "$2" = "--parse" ]; then
    [ -f "$folder/lines.tsv" ] || { echo "No lines.tsv yet: run once on a device first."; exit 2; }
    [ -f "$folder/results.tsv" ] && mv "$folder/results.tsv" "$folder/results.prev.tsv"
    (cd "$repo" && OCR_BENCH="$folder" ./gradlew -q testMinifiedUnitTest --tests '*CreditsBench' --rerun) || exit 1
    exec python3 -I "$repo/scripts/ocr-bench.py" "$folder"
fi
serial=${2:-emulator-5570}
adb="adb -s $serial"
app=nl.imreboersma.volti.debug
remote=/sdcard/Android/data/$app/files/ocr-bench
$adb get-state >/dev/null 2>&1 || {
    echo "No device $serial. Start the emulator:"
    echo "  ~/Library/Android/sdk/emulator/emulator -avd volti-ci -read-only -port 5570 -gpu host &"
    exit 2
}
runner=$($adb shell pm list instrumentation | grep -o "$app.test/[^ ]*" | head -1)
[ -n "$runner" ] || { echo "No test APK on $serial. Run: ./gradlew installMinified installMinifiedAndroidTest"; exit 2; }
# The scans leave the device, also when the run fails or stops.
trap '$adb shell rm -rf "$remote" >/dev/null 2>&1' EXIT INT TERM
$adb shell rm -rf "$remote"
$adb shell mkdir -p "$remote"
for pdf in "$folder"/*; do
    case "$pdf" in *.[pP][dD][fF]) $adb push "$pdf" "$remote/" >/dev/null 2>&1 ;; esac
done
out=$($adb shell am instrument -w -e ocrBench true -e class nl.imreboersma.volti.render.OcrBench "$runner")
echo "$out" | grep -q "OK (1 test)" || { echo "$out" | grep -v "^\s*at " | head -20; exit 1; }
[ -f "$folder/results.tsv" ] && mv "$folder/results.tsv" "$folder/results.prev.tsv"
$adb pull "$remote/results.tsv" "$folder/results.tsv" >/dev/null 2>&1
$adb pull "$remote/lines.tsv" "$folder/lines.tsv" >/dev/null 2>&1
python3 -I "$repo/scripts/ocr-bench.py" "$folder"
