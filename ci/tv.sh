set -x
mkdir -p shots
python3 ci/fake.py >/dev/null 2>&1 &
adb shell wm size 1920x1080
adb shell wm density 320
adb shell settings put system accelerometer_rotation 0
adb install -t tv/build/outputs/apk/debug/tv-debug.apk
adb shell am start -W -n com.monoplayer.tv/.MainActivity
sleep 12
shot() { adb exec-out screencap -p > shots/$1.png; }
key() { adb shell input keyevent $1; sleep 2; }
shot 1_pair
TOKEN=$(adb shell run-as com.monoplayer.tv cat shared_prefs/tv.xml | grep 'name="token"' | sed 's/.*>\(.*\)<.*/\1/')
adb forward tcp:18765 tcp:8765
curl -s -X POST http://127.0.0.1:18765/pair -d "{\"token\":\"$TOKEN\",\"ip\":\"10.0.2.2\",\"port\":8766,\"name\":\"RMX3710\"}"
sleep 6
key 20
key 20
shot 2_songs
key 23
sleep 9
shot 3_player
key 22
key 22
shot 4_player_next
adb shell input tap 588 144
sleep 5
shot 5_lyrics
key 4
shot 6_back
adb logcat -d | grep -E "AndroidRuntime|FATAL|monoplayer" | tail -80 > shots/logcat.txt
