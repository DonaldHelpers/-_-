set -x
mkdir -p shots
P=com.monoplayer
(cd srv && python3 -m http.server 8000 >/dev/null 2>&1 &)
adb install old.apk
adb root; sleep 5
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
adb shell mkdir -p $D
U=$(adb shell stat -c %u /data/data/$P)
for f in t1.mp3 t2.mp3 t3.mp3 library.json; do adb shell cp /data/local/tmp/$f $D/$f; done
adb shell chown -R $U:$U $D; adb shell restorecon -R /data/data/$P
shot() { adb exec-out screencap -p > shots/$1.png; }
tap() { adb shell uiautomator dump /sdcard/u.xml; adb pull /sdcard/u.xml u.xml; c=$(python3 -c '
import re,sys
for n in re.findall(r"<node [^>]*>",open("u.xml").read()):
    if any(f"{k}=\"{sys.argv[1]}\"" in n for k in ("text","content-desc")):
        x=list(map(int,re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",n).groups()));print((x[0]+x[2])//2,(x[1]+x[3])//2);break
' "$1"); adb shell input tap $c; sleep 2; }
adb logcat -c
adb shell am start -W -n $P/.MainActivity
sleep 20; shot 1-banner
tap "Bohemian Rhapsody"; sleep 8; adb shell input tap 300 2145; sleep 4; shot 2-player
# перемотка нажатием и перетаскиванием по полоске
adb shell uiautomator dump /sdcard/u.xml; adb pull /sdcard/u.xml u.xml
read x1 x2 y <<< "$(python3 -c '
import re
for n in re.findall(r"<node [^>]*>",open("u.xml").read()):
    if "content-desc=\"Перемотка\"" in n:
        a,b,c,d=map(int,re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",n).groups());print(a,c,(b+d)//2)
')"
echo "bar $x1 $x2 $y" > shots/info.txt
adb shell input tap $(( x1 + (x2-x1)/2 )) $y; sleep 3; shot 3-tap-half
adb shell input swipe $(( x1 + (x2-x1)/2 )) $y $(( x1 + (x2-x1)*8/10 )) $y 600; sleep 3; shot 4-drag
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell appops set $P REQUEST_INSTALL_PACKAGES allow
tap "Скачать и установить"; sleep 12; shot 5-installer
tap "Update"; sleep 25; shot 6-after
adb shell dumpsys package $P | grep -E "versionCode|versionName" >> shots/info.txt
adb shell am start -W -n $P/.MainActivity; sleep 10; shot 7-reopened
adb logcat -d | grep -E -A15 "FATAL EXCEPTION" > shots/logcat.txt
true
