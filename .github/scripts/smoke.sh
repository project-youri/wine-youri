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

# rust <name> [extras]: starts a Rust screen afresh and photographs it
rust() {
    name=$1; shift
    adb shell am force-stop youri.tono
    adb shell am start -W -n youri.tono/com.winlator.cmod.youri.RustScreen --ez prepare true "$@" >> smoke/state.txt 2>&1
    sleep 25; state "$name"; shot "$name"
}
# after <name> <input command>: does it and photographs what follows
after() {
    name=$1; shift
    adb shell input "$@"
    sleep 8; state "$name"; shot "$name"
}

width=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1 | cut -dx -f1)
density=$(adb shell wm density | grep -o '[0-9]*' | tail -1)
echo "screen: ${width}px wide at ${density}dpi" >> smoke/state.txt

rust about
rust overview --es screen device --ei page 1
rust device --es screen device
# the first link of the menu, then back twice: to the menu, and out of the screen
after tap tap $((width / 2)) $((125 * density / 160))
after back keyevent 4
after closed keyevent 4
rust features --es screen device --ei page 1 --ei tab 1
after scrolled swipe 160 520 160 200 300
rust compare --es screen device --ei page 2
# drag the row of tabs to reach the ones past the edge
after tabs swipe $((280 * density / 160)) $((159 * density / 160)) $((40 * density / 160)) $((159 * density / 160)) 300

adb logcat -d -v brief > smoke/logcat.txt
