#!/bin/sh
# How well OCR reads the scanned first pages in a folder outside the repository (#113). The folder has the PDFs and
# expected.tsv: one line for each PDF, "file<TAB>composer<TAB>title<TAB>part", as the page says them. Without
# expected.tsv, the script writes one from what OCR reads now; correct it by hand, then run again.
# Usage: scripts/ocr-bench.sh <folder> [serial]. Needs the minified app and test APKs installed on the device.
set -e
folder=$(cd "$1" && pwd)
serial=${2:-emulator-5570}
adb="adb -s $serial"
app=nl.imreboersma.volti.debug
remote=/sdcard/Android/data/$app/files/ocr-bench
$adb shell rm -rf "$remote"
$adb shell mkdir -p "$remote"
for pdf in "$folder"/*.pdf "$folder"/*.PDF; do [ -e "$pdf" ] && $adb push -q "$pdf" "$remote/" >/dev/null; done
runner=$($adb shell pm list instrumentation | grep -o "$app.test/[^ ]*" | head -1)
out=$($adb shell am instrument -w -e ocrBench true -e class nl.imreboersma.volti.render.OcrBench "$runner")
echo "$out" | grep -q "OK (" || { echo "$out"; exit 1; }
$adb pull -q "$remote/results.tsv" "$folder/results.tsv" >/dev/null
$adb shell rm -rf "$remote"
python3 -I "$(dirname "$0")/ocr-bench.py" "$folder"
