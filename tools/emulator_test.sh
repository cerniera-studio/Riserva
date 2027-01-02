#!/usr/bin/env bash
# Run by the emulator job: three hours of made-up readings (an hour unfolded, an hour on the cover,
# an hour asleep), then the gauge, today's line and the rates, in all four shapes. Fails on a crash.
set -x
PKG=com.cerniera.riserva
source tools/emu.sh

adb install -r Riserva.apk
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
# Off the charger (10 Dec 2026): the pace and the lamp say nothing while charging, so the walk runs on battery
adb shell dumpsys battery unplug
adb logcat -c

# The meter's readings, as Fold Taskbar sends them: every five minutes, 10%/h unfolded, 4%/h on
# the cover, 0.6%/h asleep (charge counter left at 0, so Riserva works from the percentage)
now=$(( $(adb shell date +%s | tr -d '\r') * 1000 ))
QUIET=
send() {  # minutes-ago state level [app]
  adb shell am broadcast -n $PKG/.Reading -a com.cerniera.riserva.READING \
    --el t $(( now - $1 * 60000 )) --es state "$2" --ei level "$3" --ei charge 0 --ei current -400000 --ez charging false --es app "${4:-none}" $QUIET >/dev/null
}
# Consumo (23 Dec 2026): the first half hour in Settings at 14%/h, the second in Chrome at 6%/h
for m in $(seq 0 5 30); do send $(( 180 - m )) main $(( 90 - m * 7 / 30 )) com.android.settings; done
for m in $(seq 30 5 60); do send $(( 180 - m )) main $(( 83 - (m - 30) / 10 )) com.android.chrome; done
for m in $(seq 0 5 60); do send $(( 120 - m )) cover $(( 80 - m * 4 / 60 )); done
send 60 off 76
send 1 off 76
# Andatura (10 Dec 2026): three earlier days at this time, on the cover at about 0.6%/h, so today's
# last ninety minutes (half an hour on the cover, then asleep) read as a heavy pace and the amber line shows
for d in 1 2 3; do
  for m in $(seq 0 5 100); do send $(( d * 1440 + 100 - m )) cover $(( 95 - m / 100 )); done
done
adb shell am start -n $PKG/.MainActivity
sleep 6; shot home
adb shell input swipe 540 1700 540 700 300; sleep 1; shot home-today

# Job 56 (2 Jan 2027): the page opens Battery use and Settings, Back returns from each, and a switch turned in
# Settings leaves the page where it was
: > pages.txt
on() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -qF "$1"; }
must() { on "$1" && echo "::notice::$2" | tee -a pages.txt || echo "::error::$2: not seen" | tee -a pages.txt; }
tap_said() { # a control by what it says to a screen reader
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  set -- $(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -F "content-desc=\"$1\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
  [ -n "$4" ] && adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}
# At the cover's own size, where the whole page stands without scrolling
adb shell wm size 823x1920; adb shell wm density 320; sleep 3
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es traguardo ok >/dev/null; sleep 5
tap_said "Settings"; sleep 2; must "How it works" "Settings opens, How it works at its head"; shot page-settings
adb shell input keyevent KEYCODE_BACK; sleep 2; must 'content-desc="Settings"' "Back from Settings returns to the page"
tap_text "All apps and battery use  ›"; sleep 2; must 'content-desc="Back to the gauge"' "Battery use opens"; shot page-use
tap_said "Back to the gauge"; sleep 2; must 'content-desc="Settings"' "The arrow returns to the page"
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es traguardo ok --es page settings --ei down 560 >/dev/null; sleep 8
S="Tell me when it loses too much"
where() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -F "content-desc=\"$S\"" | head -1 | grep -o 'bounds="[^"]*"'; }
was=$(where); tap_said "$S"; sleep 2; now_at=$(where); shot page-switch
[ -n "$was" ] && [ "$was" = "$now_at" ] && echo "::notice::A switch turned leaves Settings where it was" | tee -a pages.txt || echo "::error::Settings moved as a switch was turned: $was, then $now_at" | tee -a pages.txt
tap_said "$S"; sleep 1; was=$(where)
# A finger drawn up the page moves it
adb shell "input motionevent DOWN 300 1300; for y in 1250 1200 1150 1100 1050 1000; do input motionevent MOVE 300 \$y; done; input motionevent UP 300 1000"; sleep 2; now_at=$(where)
[ "$was" != "$now_at" ] && echo "::notice::Settings scrolls under a finger: $was, then $now_at" | tee -a pages.txt || echo "::error::Settings doesn't scroll: $was" | tee -a pages.txt
adb shell wm size reset; adb shell wm density reset; sleep 3

# The real page, from those readings: Settings and Chrome with their own hours, on the main screen
adb shell wm size 1503x1568; adb shell wm density 280; sleep 3
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 6; shot apps-real
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es page use --ei down 500 --ez open true >/dev/null; sleep 6; shot apps-real-each
adb shell wm size reset; adb shell wm density reset; sleep 3

# The reserve lamp: a choice of 3 h with a low tank lights it
send 0 main 22
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es page settings --ei down 2000; sleep 7
tap_text "3 h"; sleep 2; shot reserve
adb shell input keyevent KEYCODE_BACK; sleep 2; shot reserve-top

# No two of the widget's words may run into one another, at any size (24 Dec 2026)
: > words-over.txt
words() { # WHAT
  adb exec-out run-as $PKG cat files/matrix-words.txt > words-one.txt 2>/dev/null
  if grep -q "sizes, main" words-one.txt; then sed "s/^/$1: /" words-one.txt | tee -a words-over.txt; else echo "::error::$1: the size test wrote no report" | tee -a words-over.txt; fi
  adb shell run-as $PKG rm -f files/matrix-words.txt
}

# The widget at the family's size matrix and the picker's preview (22 Nov 2026)
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --ez matrix true >/dev/null; sleep 6; words real
for f in preview_riserva matrix-192x164 matrix-255x164 matrix-255x267 matrix-128x267 matrix-177x226 matrix-385x226 matrix-300x120 matrix-110x110 matrix-110x50 matrix-72x360 matrix-96x380 matrix-130x420 matrix-72x200 matrix-340x170 matrix-248x184 matrix-260x260 matrix-430x536 matrix-795x176 matrix-560x200; do
  adb exec-out run-as $PKG cat files/$f.png > "shot-$f.png" 2>/dev/null
done

# Rifornimento (18 Dec 2026): the widget at every size, filling and done, from a made-up charge
for kind in filling done short; do
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --ez matrix true --es rifornimento $kind >/dev/null; sleep 6; words $kind
  for f in matrix-192x164 matrix-255x164 matrix-255x267 matrix-128x267 matrix-177x226 matrix-385x226 matrix-300x120 matrix-110x110 matrix-110x50 matrix-72x360 matrix-96x380 matrix-130x420 matrix-72x200 matrix-340x170 matrix-248x184 matrix-260x260 matrix-430x536 matrix-795x176 matrix-560x200; do
    adb exec-out run-as $PKG cat files/$f.png > "shot-$kind-$f.png" 2>/dev/null
  done
done

# Traguardo (20 Dec 2026): the widget at every size, reaching the next usual charge and running out first
for kind in ok low heavy; do
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --ez matrix true --es traguardo $kind >/dev/null; sleep 6; words $kind
  for f in matrix-192x164 matrix-255x164 matrix-255x267 matrix-128x267 matrix-385x226 matrix-300x120 matrix-72x360 matrix-96x380 matrix-72x200 matrix-795x176; do
    adb exec-out run-as $PKG cat files/$f.png > "shot-line-$kind-$f.png" 2>/dev/null
  done
done

# Trasferta (29 Dec 2026): the widget at every size, short for a trip and running out on it
for kind in short empty enough; do
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --ez matrix true --es trasferta $kind >/dev/null; sleep 6; words "trip $kind"
  for f in matrix-192x164 matrix-255x164 matrix-255x267 matrix-128x267 matrix-385x226 matrix-300x120 matrix-72x360 matrix-96x380 matrix-72x200 matrix-795x176; do
    adb exec-out run-as $PKG cat files/$f.png > "shot-trip-$kind-$f.png" 2>/dev/null
  done
done

# Veglia (1 Jan 2027): the widget at every size, after a stretch with the screen off
for kind in named night; do
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --ez matrix true --es veglia $kind >/dev/null; sleep 6; words "folded $kind"
  for f in matrix-192x164 matrix-255x164 matrix-255x267 matrix-128x267 matrix-385x226 matrix-300x120 matrix-72x360 matrix-96x380 matrix-72x200 matrix-795x176; do
    adb exec-out run-as $PKG cat files/$f.png > "shot-folded-$kind-$f.png" 2>/dev/null
  done
done

bash tools/shapes.sh

# The settings' words, on the cover at its own size (20 Dec 2026)
adb shell wm size 823x1920; adb shell wm density 320; sleep 3
for d in 0 600 1200; do
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es traguardo ok --es page settings --ei down $d >/dev/null; sleep 5; shot words-$d
done
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es traguardo ok --es page settings --ei down 0 --ez open true >/dev/null; sleep 5; shot words-how
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es rifornimento filling --es page use >/dev/null; sleep 5; shot words-charging
# Job 45: enough to last to the next usual charge, each way it can come out
for kind in filling done low none; do
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es rifornimento $kind >/dev/null; sleep 5; shot last-$kind
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --ez matrix true --es rifornimento $kind >/dev/null; sleep 6; words "last $kind"
done
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es trasferta enough --es page settings --ei down 200 >/dev/null; sleep 6; shot last-settings
# Job 34: the trip told in order, in Settings, each way it can come out
for kind in short enough empty learning past charging; do
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es trasferta $kind --es page settings --ei down 330 >/dev/null; sleep 9; shot road-$kind
done
# Trasferta: the day's line with the hours away, and the Trips settings
for d in 0 200; do
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es trasferta short --ei down $d >/dev/null; sleep 9; shot trip-page-$d
done
# Veglia: the card, Today's amber line and the settings
for d in 0 300; do
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es veglia named --ei down $d >/dev/null; sleep 9; shot folded-page-$d
done
adb shell wm size reset; adb shell wm density reset; sleep 3

# The real thing: the plug goes in while Riserva is open, and out again
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 4
adb shell dumpsys battery set ac 1; sleep 4; shot plug-in
adb shell cmd jobscheduler run -f $PKG 31; sleep 3
adb shell run-as $PKG tail -3 files/readings.csv | tee plug.txt
grep -q ",1" plug.txt || echo "::error::No reading on the charger was kept"
adb shell dumpsys battery unplug; sleep 4; shot plug-out

# Consumo: the lamp lights during an app, and its notice names the swap. An hour of Settings unfolded at 14%/h,
# forty minutes of Chrome on the cover at 6%/h, then a quarter of an hour of Settings with 27% left
adb shell am force-stop $PKG; adb shell run-as $PKG rm -f files/readings.csv
# With nothing kept, both figures say Learning: the state Cornice found the name and a label run together in
adb shell am start -W -n $PKG/.MainActivity --ez matrix true >/dev/null; sleep 6; words learning
adb exec-out run-as $PKG cat files/matrix-795x176.png > shot-learning-795x176.png
adb shell am force-stop $PKG; adb shell run-as $PKG rm -f files/readings.csv
now=$(( $(adb shell date +%s | tr -d '\r') * 1000 ))
for m in $(seq 0 5 60); do send $(( 400 - m )) main $(( 95 - m * 14 / 60 )) com.android.settings; done
for m in $(seq 0 5 40); do send $(( 300 - m )) cover $(( 80 - m / 10 )) com.android.chrome; done
QUIET="--ez quiet true"; send 15 main 31 com.android.settings; send 10 main 30 com.android.settings; send 5 main 29 com.android.settings; QUIET=
send 0 main 27 com.android.settings; sleep 2
adb shell dumpsys notification --noredact | grep -A60 "pkg=$PKG" | grep -E "android.(title|text)=" | sort -u | tee notice.txt
grep -q "On the cover, Settings would last" notice.txt && echo "::notice::The lamp's notice: $(grep android.text notice.txt | head -1)" || echo "::error::The lamp's notice names no swap"

# Veglia, end to end: three quiet nights at 1% an hour, then 14% gone in two hours folded. From the readings alone
: > folded.txt
adb shell am force-stop $PKG; adb shell run-as $PKG rm -f files/readings.csv shared_prefs/veglia.xml
now=$(( $(adb shell date +%s | tr -d '\r') * 1000 ))
for d in 3 2 1; do send $(( d * 1440 + 5 )) cover 80; send $(( d * 1440 )) off 80; send $(( d * 1440 - 300 )) cover 75; send $(( d * 1440 - 310 )) cover 74; done
send 131 cover 72; send 127 off 72; send 2 cover 58
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 7; shot folded-real
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > folded-ui.xml
grep -q "Lost 14% while folded" folded-ui.xml && echo "::notice::Veglia: the loss is found in the readings" | tee -a folded.txt || echo "::error::Veglia: the loss was not found in the readings" | tee -a folded.txt
grep -q "See which apps kept running" folded-ui.xml && echo "::notice::Veglia: it asks for Usage access only now" | tee -a folded.txt || echo "::error::Veglia: it doesn't ask to see the apps" | tee -a folded.txt
# Allowed, the card names apps or says none was seen; cleared, it goes
adb shell appops set $PKG GET_USAGE_STATS allow
adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 6; shot folded-allowed
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > folded-ui.xml
grep -q "kept running\|No app was seen running" folded-ui.xml && ! grep -q "See which apps" folded-ui.xml && echo "::notice::Veglia: allowed, it looked" | tee -a folded.txt || echo "::error::Veglia: allowed, it still didn't look" | tee -a folded.txt
adb shell input swipe 540 1500 540 900 300; sleep 1; tap_text "Not unusual?"; sleep 3; shot folded-cleared
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > folded-ui.xml
grep -q "Not unusual?" folded-ui.xml && echo "::error::Veglia: Not unusual left it there" | tee -a folded.txt || echo "::notice::Veglia: cleared" | tee -a folded.txt
# Android's own record: a timer going off in Clock runs a service in the foreground, and Riserva reads it
adb shell am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 2 --ez android.intent.extra.alarm.SKIP_UI true; sleep 25
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --ez ran true >/dev/null; sleep 5
adb exec-out run-as $PKG cat files/ran.txt | tee -a folded.txt
grep -q "^allowed true" folded.txt || echo "::error::Veglia: Usage access wasn't read as given" | tee -a folded.txt
grep -q " s$" folded.txt && echo "::notice::Veglia: Android's record names what ran" | tee -a folded.txt || echo "::warning::Veglia: nothing in Android's record to read here" | tee -a folded.txt

# Consumo, end to end: Fold Taskbar itself names the app in front. Its newest build, of any branch
if [ -n "$TASKBAR_APK" ] && [ -f "$TASKBAR_APK" ]; then
  adb install -r "$TASKBAR_APK"
  adb shell am force-stop $PKG; adb shell run-as $PKG rm -f files/readings.csv
  adb shell settings put secure enabled_accessibility_services com.fergusonconsultancy.foldtaskbar/.TaskbarService
  adb shell settings put secure accessibility_enabled 1; sleep 15
  adb shell am start -W -a android.settings.SETTINGS >/dev/null; sleep 14
  adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 12; shot with-taskbar
  adb shell input keyevent KEYCODE_HOME; sleep 10
  adb shell run-as $PKG cat files/readings.csv | tee meter.txt
  grep -q ",com.android.settings" meter.txt && echo "::notice::Fold Taskbar named the app in front" || echo "::warning::Fold Taskbar's newest build named no app"
fi

bash tools/trip.sh

adb shell dumpsys battery reset
adb logcat -d > app-log.txt
if crashed; then echo "::error::Riserva crashed"; exit 1; fi
if grep "::error::" pages.txt; then exit 1; fi
if grep "::error::" shapes.txt; then exit 1; fi
if grep "::error::" trip.txt; then exit 1; fi
if grep "::error::" folded.txt; then exit 1; fi
if grep "OVER\|::error::" words-over.txt; then echo "::error::The widget's words run into one another: $(grep -c OVER words-over.txt)"; exit 1; fi
