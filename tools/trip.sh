#!/usr/bin/env bash
# Trasferta (29 Dec 2026), end to end: a diary with a match in a followed calendar and a dinner behind it,
# Fold Widgets' Partenza reading it, Riserva reading Partenza, and the notice. Only the drive is made up
# (TomTom needs a key): it is put where Partenza keeps its last answer, so everything else is the real thing.
PKG=com.cerniera.riserva; FW=com.fergusonconsultancy.foldwidgets
source tools/emu.sh
: > trip.txt
say() { echo "$1" | tee -a trip.txt; }
if [ -z "$WIDGETS_APK" ] || [ ! -s "$WIDGETS_APK" ]; then say "::warning::No Fold Widgets to try the trip with"; exit 0; fi

# Mid-afternoon wherever the clock stands, so the dinner is this evening's
h=$(adb shell date -u +%H | tr -d '\r'); n=$((15 - 10#$h)); [ $n -gt 14 ] && n=-9
zone=$([ $n -ge 0 ] && echo "Etc/GMT-$n" || echo "Etc/GMT+$((-n))"); [ $n -eq 0 ] && zone=Etc/GMT
adb shell cmd alarm set-timezone "$zone"; sleep 2; say "the clock: $(adb shell date | tr -d '\r')"

adb install -r "$WIDGETS_APK" >/dev/null
for p in READ_CALENDAR WRITE_CALENDAR ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $FW android.permission.$p 2>/dev/null; done
now=$(( $(adb shell date +%s | tr -d '\r') * 1000 )); H=3600000
S="caller_is_syncadapter=true&account_name=t&account_type=LOCAL"
cal() { # name -> id
  adb shell "content insert --uri 'content://com.android.calendar/calendars?$S' --bind account_name:s:t --bind account_type:s:LOCAL --bind name:s:$1 --bind calendar_displayName:s:$1 --bind calendar_color:i:1 --bind calendar_access_level:i:700 --bind ownerAccount:s:t --bind sync_events:i:1 --bind visible:i:1"
  adb shell "content query --uri content://com.android.calendar/calendars --projection _id:name" | tr -d '\r' | grep "name=$1" | sed 's/.*_id=\([0-9]*\).*/\1/' | tail -1
}
event() { # cal title where from to availability(0 busy, 1 free)
  adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$1 --bind title:s:$2 --bind eventLocation:s:$3 --bind dtstart:l:$4 --bind dtend:l:$5 --bind eventTimezone:s:UTC --bind availability:i:$6"
}
fix=$(cal Fixtures | tail -1); own=$(cal Diary | tail -1)
event "$fix" Match Ground $((now + 3 * H)) $((now + 5 * H)) 1
event "$own" Dinner Deansgate $((now + 4 * H)) $((now + 7 * H)) 0
say "calendars: followed $fix, own $own"

# The drive there, as if TomTom had answered an hour ago: 1 h 40
adb shell am force-stop $FW
cat > partenza.xml <<X
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="tomtom_key">test</string>
    <string name="geo_ground">53.80,-1.55</string>
    <string name="geo_deansgate">53.48,-2.25</string>
    <string name="trip">{&quot;title&quot;:&quot;Dinner&quot;,&quot;start&quot;:$((now + 4 * H)),&quot;end&quot;:$((now + 5 * H)),&quot;where&quot;:&quot;Deansgate&quot;,&quot;leaveBy&quot;:$((now + 2 * H)),&quot;driveS&quot;:6000,&quot;checkedAt&quot;:$((now - H))}</string>
</map>
X
adb push partenza.xml /data/local/tmp/partenza.xml >/dev/null
adb shell "run-as $FW mkdir -p shared_prefs; cat /data/local/tmp/partenza.xml | run-as $FW sh -c 'cat > shared_prefs/cerniera_partenza.xml'"
adb shell am start -W -n "$(adb shell cmd package resolve-activity --brief $FW | tail -1 | tr -d '\r')" >/dev/null; sleep 5
adb shell cmd jobscheduler run -f $FW 1346437121; sleep 25
adb shell run-as $FW cat files/partenza.log | tee partenza-log.txt; cat partenza-log.txt >> trip.txt
grep -q "Trasferta leaves out Match" partenza-log.txt && say "::notice::The match in the followed calendar was left out" || say "::error::The match was not left out"
grep -q "Trasferta: Dinner" partenza-log.txt && say "::notice::The dinner behind it was found, to its own end" || say "::error::The dinner was not found behind the match"

# Riserva: eight days of 6% an hour, and 50% now. It has to be short, and to say so
adb shell am force-stop $PKG
python3 - "$now" > readings.csv <<'P'
import sys
now=int(sys.argv[1]); m=60000
for d in range(4,0,-1):
    a=now-d*86400000
    for k in range(0,13*60,5): print(f"{a+k*m},cover,{round(98-k*6/60)},0,-400000,0")
print(f"{now-10*m},cover,51,0,-400000,0"); print(f"{now-5*m},cover,50,0,-400000,0")
P
adb push readings.csv /data/local/tmp/readings.csv >/dev/null
adb shell "cat /data/local/tmp/readings.csv | run-as $PKG sh -c 'cat > files/readings.csv'; run-as $PKG rm -f shared_prefs/riserva.xml"
adb shell dumpsys battery unplug; adb shell dumpsys battery set level 50
adb shell am broadcast -n $PKG/.Reading -a $PKG.READING --el t "$now" --es state cover --ei level 50 --ei charge 0 --ei current -400000 --ez charging false >/dev/null; sleep 6
adb shell dumpsys notification --noredact | grep -A60 "pkg=$PKG" | grep -E "android.(title|text)=|Not this time" | sort -u | tee trip-notice.txt; cat trip-notice.txt >> trip.txt
grep -Eq "back at|before you.re back" trip-notice.txt && say "::notice::The trip's notice: $(grep android.title trip-notice.txt | grep -i back | head -1)" || say "::error::No notice for the trip"
# Before Riserva is opened: it would read the emulator's own full battery and rightly take the notice back
adb shell cmd statusbar expand-notifications; sleep 3; shot trip-real-notice; adb shell cmd statusbar collapse
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 6; shot trip-real
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es page settings --ei down 330 >/dev/null; sleep 6; shot trip-real-settings
adb shell cmd alarm set-timezone Etc/GMT
exit 0
