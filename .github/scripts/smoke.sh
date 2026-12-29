#!/usr/bin/env bash
# Installs the APK on the running emulator, opens the app and the Rust screen, and keeps what logcat says.
set -u
mkdir -p smoke
shot() { adb exec-out screencap -p > "smoke/$1.png"; }
state() { echo "$1: processes [$(adb shell "ps -A -o NAME | grep youri.tono" | tr -d '\r' | tr '\n' ' ')]" >> smoke/state.txt; }

adb root > /dev/null; adb wait-for-device
echo "abis: $(adb shell getprop ro.product.cpu.abilist | tr -d '\r')" > smoke/state.txt
adb install -r -g apk/*.apk >> smoke/state.txt 2>&1
adb logcat -G 16M; adb logcat -c

adb shell am start -W -n youri.tono/com.winlator.cmod.MainActivity >> smoke/state.txt 2>&1
sleep 40; state launch; shot launch

adb shell am start -W -n youri.tono/com.winlator.cmod.youri.RustScreen >> smoke/state.txt 2>&1
sleep 30; state about; shot about

adb logcat -d -v brief > smoke/logcat.txt
