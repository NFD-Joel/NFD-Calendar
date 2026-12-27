#!/usr/bin/env bash
# Installiert App und Tests auf dem Emulator, führt sie aus und holt die Bildschirmfotos.
set -uo pipefail
# Hängt der Startbildschirm des Emulators, soll das keine Tests verdecken.
adb shell settings put global hide_error_dialogs 1
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# Immer gleiche Uhrzeit: Nachmittags scrollt der Tag zur Gegenwart, die Tests gehen vom Morgen aus.
adb root; sleep 3; adb wait-for-device
adb shell settings put global auto_time 0
adb shell date "$(date +%m%d)0900$(date +%Y).00"
adb logcat -c
adb shell am instrument -w com.xaytag.calendar.test/androidx.test.runner.AndroidJUnitRunner | tee result.txt | sed 's/^/RESULT /'
mkdir -p shots
adb exec-out run-as com.xaytag.calendar tar c -C files shots 2>/dev/null | tar x -C . || true
adb logcat -d -s AndroidRuntime:E NFD:E > shots/log.txt
sed "s/^/RESULT LOG /" shots/log.txt | head -60
cp result.txt shots/
# Tempo mit 500 Einträgen, nur zum Vergleichen zwischen zwei Versionen.
APP=com.xaytag.calendar
adb shell am instrument -w -e seed yes -e class com.xaytag.app.PerfSeed $APP.test/androidx.test.runner.AndroidJUnitRunner > /dev/null
{
  for i in 1 2 3 4 5 6 7; do
    adb shell am force-stop $APP; sleep 1
    adb shell am start -W -n $APP/com.xaytag.app.MainActivity | tr -d '\r' | grep TotalTime
    sleep 2
  done
  for y in 1500 900; do
    adb shell dumpsys gfxinfo $APP reset > /dev/null
    for i in 1 2 3 4 5 6 7 8; do adb shell input swipe 950 $y 150 $y 200; sleep 1; done
    adb exec-out screencap -p > shots/98-perf-$y.png
    adb shell dumpsys gfxinfo $APP | tr -d '\r' | grep -E 'Total frames|Janky frames:|50th percentile|90th percentile' | head -4
    # danach dasselbe im Jahr
    adb shell input tap 135 2110; sleep 2
  done
} | tee shots/perf.txt | sed 's/^/PERF /'
adb exec-out screencap -p > shots/99-perf.png
grep -q '^OK (' result.txt
