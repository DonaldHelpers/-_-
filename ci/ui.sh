set -x
mkdir -p shots
P=com.monoplayer
adb install app/build/outputs/apk/debug/app-debug.apk
D=/data/data/$P/files
n=0
for t in "Queen|Bohemian Rhapsody|355" "The Weeknd|Blinding Lights|200" "Кино|Группа крови|285"; do
  IFS='|' read -r a s d <<< "$t"; n=$((n+1))
  ffmpeg -loglevel error -f lavfi -i sine=frequency=220 -t $d -metadata artist="$a" -metadata title="$s" -b:a 64k t$n.mp3
  adb push t$n.mp3 /data/local/tmp/t$n.mp3
done
python3 - <<'PY'
import json
rows=[("Bohemian Rhapsody","Queen",355),("The Weeknd - Blinding Lights (muzofond.fm)","Неизвестный исполнитель",200),("Группа крови","Кино",285)]
json.dump([{"id":f"file:///data/data/com.monoplayer/files/t{i+1}.mp3","audioUrl":f"file:///data/data/com.monoplayer/files/t{i+1}.mp3","title":t,"artist":a,"durationMs":d*1000} for i,(t,a,d) in enumerate(rows)],open("library.json","w"))
PY
adb push library.json /data/local/tmp/library.json
adb shell run-as $P mkdir -p files
for f in t1.mp3 t2.mp3 t3.mp3 library.json; do adb shell run-as $P cp /data/local/tmp/$f files/$f; done
shot() { adb exec-out screencap -p > shots/$1.png; }
tap() { adb shell uiautomator dump /sdcard/u.xml; adb pull /sdcard/u.xml u.xml; c=$(python3 -c '
import re,sys
for n in re.findall(r"<node [^>]*>",open("u.xml").read()):
    if any(f"{k}=\"{sys.argv[1]}\"" in n for k in ("text","content-desc")):
        x=list(map(int,re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",n).groups()));print((x[0]+x[2])//2,(x[1]+x[3])//2);break
' "$1"); adb shell input tap $c; sleep 2; }
adb logcat -c
adb shell am start -W -n $P/.MainActivity
sleep 25; shot 1-library
tap "Bohemian Rhapsody"; sleep 12; shot 1b-library
adb shell input tap 300 2145; sleep 3; shot 2-player
tap "Текст песни"; sleep 6; shot 3-lyrics
# начало трека: отсчёт перед первой строкой
adb shell input keyevent KEYCODE_BACK; sleep 2
tap "Группа крови"; sleep 12
adb shell input tap 300 2145; sleep 2
tap "Предыдущий трек"
sleep 34
for i in $(seq -w 1 30); do shot 4-count$i; sleep 0.4; done
tap "Текст песни"; sleep 3; shot 5-lyrics
adb shell dumpsys media_session > shots/session.txt
adb logcat -d | grep -E -A15 "FATAL|AndroidRuntime|ExoPlayerImplInternal|MediaSession.*rror" > shots/logcat.txt
adb shell run-as $P cat files/library.json > shots/library.json
true
