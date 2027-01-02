#!/usr/bin/env bash
# Installs the APK on the running emulator, opens the app and Device Information, and keeps what logcat says.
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

# after <name> <input command>: does it and photographs what follows
after() {
    name=$1; shift
    adb shell input "$@"
    sleep 8; state "$name"; shot "$name"
}

width=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1 | cut -dx -f1)
density=$(adb shell wm density | grep -o '[0-9]*' | tail -1)
dp() { echo $(($1 * density / 160)); }
echo "screen: ${width}px wide at ${density}dpi" >> smoke/state.txt

adb shell am start -W -n youri.tono/com.winlator.cmod.ui.settings.WinlatorLabsActivity >> smoke/state.txt 2>&1
sleep 25; state menu; shot menu
after info tap $((width / 2)) $(dp 140)
after scrolled swipe $((width / 2)) $(dp 520) $((width / 2)) $(dp 150) 300
after back keyevent 4
after compare tap $((width / 2)) $(dp 220)
after closed keyevent 4

# the crash screen on its own: it is not exported, which the emulator's root may open all the same
adb shell "am start -W -n youri.tono/org.projectyouri.winehost.CrashActivity --es reason 'Unable to launch with RHI D3D12 since the project is not configured to support it.
Wine was killed (signal 11)'" >> smoke/state.txt 2>&1
sleep 20; state crash; shot crash

adb logcat -d -v brief > smoke/logcat.txt
