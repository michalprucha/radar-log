mkdir -p shots
P=cz.prucha.radaralert
adb install -g /tmp/new.apk
adb emu geo fix 14.42 50.08 250 8
adb shell am start -n $P/.MainActivity; sleep 10
adb shell am start --activity-single-top -n $P/.MainActivity --es route 1 >/dev/null; sleep 8
adb shell input tap 675 2240; sleep 115
adb exec-out screencap -p > shots/r1.png
adb logcat -d | grep -E -A25 "UITEST|FATAL" > shots/log.txt
true
