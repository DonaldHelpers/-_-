set -x
mkdir -p shots
P=com.monoplayer
adb install app/build/outputs/apk/debug/app-debug.apk
ffmpeg -loglevel error -f lavfi -i testsrc2=size=600x600 -frames:v 1 art.jpg
ffmpeg -loglevel error -f lavfi -i sine=frequency=220 -t 120 -b:a 64k t.mp3
python3 - <<'PY'
import json
D="file:///data/data/com.monoplayer/files/"
rows=[("Bohemian Rhapsody","Queen"),("Blinding Lights","The Weeknd"),("Группа крови","Кино")]+[("Песня %d"%i,"Тест") for i in range(9)]
json.dump([{"id":D+"t%d"%i,"audioUrl":D+"t.mp3","title":t,"artist":a,"durationMs":120000,"artworkUrl":D+"art.jpg"} for i,(t,a) in enumerate(rows)],open("library.json","w"))
PY
adb shell run-as $P mkdir -p files
for f in t.mp3 art.jpg library.json; do adb push $f /data/local/tmp/$f; adb shell run-as $P cp /data/local/tmp/$f files/$f; done
shot() { adb exec-out screencap -p > shots/$1.png; }
tap() { adb shell uiautomator dump /sdcard/u.xml; adb pull /sdcard/u.xml u.xml; c=$(python3 -c '
import re,sys
for n in re.findall(r"<node [^>]*>",open("u.xml").read()):
    if any(f"{k}=\"{sys.argv[1]}\"" in n for k in ("text","content-desc")):
        x=list(map(int,re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",n).groups()));print((x[0]+x[2])//2,(x[1]+x[3])//2);break
' "$1"); adb shell input tap $c; sleep 2; }
adb logcat -c
adb shell cmd uimode night yes
adb shell am start -W -n $P/.MainActivity
sleep 20; shot 1-library
tap "Bohemian Rhapsody"; sleep 4; shot 2-mini
adb shell input tap 350 2180; sleep 4; shot 3-player
adb shell uiautomator dump /sdcard/u.xml; adb pull /sdcard/u.xml u.xml
c=$(python3 -c '
import re
for n in re.findall(r"<node [^>]*>",open("u.xml").read()):
    if "text=\"Текст песни\"" in n:
        x=list(map(int,re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",n).groups()));print(x[0],(x[1]+x[3])//2)
')
set -- $c
adb shell input swipe $1 $2 $1 $2 5000 & sleep 2; shot 3b-press; wait; sleep 6; shot 4-lyrics
tap "Показать обложку"
adb shell cmd uimode night no; sleep 6; shot 5-light
adb shell input keyevent KEYCODE_BACK; sleep 3; shot 6-library-light
adb shell input tap 1020 200; sleep 2
tap "Эквалайзер"; sleep 4; shot 7-eq
tap "Рок"; sleep 2; shot 8-eq-on
tap "Закрыть эквалайзер"; sleep 4; shot 9-playing
adb logcat -d | grep -iE "ExoPlayerImplInternal|AudioSink|Playback error" > shots/audio.txt
adb logcat -d | grep -E -A20 "FATAL EXCEPTION" > shots/logcat.txt
true
