#!/usr/bin/env bash
# The four shapes of the phone. The Fold's glass in dp: cover 411 x 960, main 859 x 896. The
# emulator can't go past 1920 px, so densities are lowered to keep the dp. Landscape is the same
# glass turned (user_rotation). In each shape the gauge and the Power saving action must be in view; and on
# an ordinary day, upright on the cover and either way on the main screen, the whole page (Job 56).
PKG=com.cerniera.riserva

adb shell settings put system accelerometer_rotation 0

shape() { adb shell wm density "$2"; adb shell wm size "$1"; adb shell settings put system user_rotation "$3"; sleep 3; }

check() {
  for try in 1 2 3 4 5 6; do
    json=$(adb shell run-as $PKG cat files/layout.json 2>/dev/null)
    [ -n "$json" ] && break; sleep 1
  done
  python3 - "$1" "$json" "$2" <<'PY'
import sys, json
name = sys.argv[1]
try:
    d = json.loads(sys.argv[2])
except Exception:
    print(f"::error::{name}: no layout recorded"); sys.exit(0)
vw, vh = d["view"]; il, it, ir, ib = d["insets"]; ox, oy = d["origin"]
bad, seen = [], []
# The emulator's own taskbar shortens the window and is still reported as an inset: only what the view really runs under counts
ib = max(0, oy + vh - (d.get("window", oy + vh) - ib))
whole = sys.argv[3] == "whole" and "cover-landscape" not in name
need = ["gauge", "power"] + (["words"] if "words" in d["parts"] else [])
if whole: need += ["today", "more"] + (["list"] if "words" not in d["parts"] else [])
if whole and not d["wide"] and "more" in d["parts"] and "power" in d["parts"] and d["parts"]["more"][3] > d["parts"]["power"][1]:
    bad.append("the page runs under Power saving: it needs scrolling")
for k in need:
    if k not in d["parts"]: bad.append(f"{k} not laid out"); continue
    l, t, r, b = d["parts"][k]
    l -= ox; r -= ox; t -= oy; b -= oy
    if l < 0 or t < 0 or r > vw or b > vh - ib: bad.append(f"{k} at {[l, t, r, b]} leaves the view {vw}x{vh} (bottom bar {ib})")
    else: seen.append(k)
lay = "two panes" if d["wide"] else "one column"
print(("::error::" if bad else "::notice::") + f"{name} ({lay}): " + ("; ".join(bad) if bad else ", ".join(seen) + f" in view {vw}x{vh}"))
PY
}

open_app() {
  adb shell run-as $PKG rm -f files/layout.json
  adb shell am force-stop $PKG
  adb shell am start -W -n $PKG/.MainActivity $1 >/dev/null; sleep 5
}

for s in "cover-portrait 823x1920 320 0" "cover-landscape 823x1920 320 1" "main-portrait 1503x1568 280 0" "main-landscape 1503x1568 280 1"; do
  set -- $s
  name=$1
  shape "$2" "$3" "$4"
  open_app
  want=$([ "$4" = 0 ] && echo 0 || echo 1)
  for try in 1 2 3; do
    turned=$(adb shell run-as $PKG cat files/layout.json 2>/dev/null | python3 -c "import sys,json;print(int(json.load(sys.stdin)['rotation'] % 2))" 2>/dev/null)
    [ "$turned" = "$want" ] && break
    echo "rotation not applied (try $try), asking again"
    adb shell settings put system user_rotation 0; sleep 1; adb shell settings put system user_rotation "$4"; sleep 3
    open_app
  done
  [ "$turned" = "$want" ] || echo "::error::$name: the screen never turned" | tee -a shapes.txt
  sleep 1
  adb exec-out screencap -p > "shot-shape-$name.png"
  check "Riserva, $name" | tee -a shapes.txt
  # Rifornimento (18 Dec 2026): the same shape on the charger, from a made-up charge
  for kind in filling done short; do
    open_app "--es rifornimento $kind"; sleep 1
    adb exec-out screencap -p > "shot-fill-$kind-$name.png"
    check "Riserva on the charger ($kind), $name" whole | tee -a shapes.txt
  done
  # Consumo (23 Dec 2026): the apps' hours, a row touched, and the line while it learns
  for kind in list tap learning update; do
    # On the main screen the list is on Battery use, with the tank beside it
    use=; case "$kind-$name" in tap-main*) use="--es page use";; esac
    open_app "--es consumo $kind $use"; sleep 1
    adb exec-out screencap -p > "shot-apps-$kind-$name.png"
    check "Riserva, each app ($kind), $name" $([ -z "$use" ] && echo whole) | tee -a shapes.txt
  done
  # Trasferta (29 Dec 2026): the same shape with an evening away ahead, and on the charger for it
  for kind in enough short past empty learning charging; do
    open_app "--es trasferta $kind"; sleep 1
    adb exec-out screencap -p > "shot-trip-$kind-$name.png"
    check "Riserva, a trip ($kind), $name" | tee -a shapes.txt
  done
  # Veglia (1 Jan 2027): the same shape after a stretch with the screen off that lost far too much
  for kind in named ask none night trip charging; do
    open_app "--es veglia $kind"; sleep 1
    adb exec-out screencap -p > "shot-folded-$kind-$name.png"
    check "Riserva, lost while folded ($kind), $name" | tee -a shapes.txt
  done
  # Job 56 (2 Jan 2027): Battery use and Settings, each a page of its own
  for kind in use settings; do
    open_app "--es traguardo ok --es page $kind"; sleep 1
    adb exec-out screencap -p > "shot-page-$kind-$name.png"
  done
  # Traguardo (20 Dec 2026): the same shape with the next usual charge ahead, from a made-up forecast
  for kind in ok low heavy learning; do
    open_app "--es traguardo $kind"; sleep 1
    adb exec-out screencap -p > "shot-line-$kind-$name.png"
    check "Riserva, next charge ($kind), $name" whole | tee -a shapes.txt
  done
done

# By night, on the charger: the main screen, then the cover
adb shell cmd uimode night yes
for s in "main-night 1503x1568 280" "cover-night 823x1920 320"; do
  set -- $s; shape "$2" "$3" 0; name=$1; open_app "--es rifornimento filling"; sleep 1
  adb exec-out screencap -p > "shot-fill-$name.png"
done
for s in "main-night 1503x1568 280" "cover-night 823x1920 320"; do
  set -- $s; shape "$2" "$3" 0; name=$1; open_app "--es consumo tap"; sleep 1
  adb exec-out screencap -p > "shot-line-$name.png"
done
adb shell cmd uimode night no

adb shell settings put system user_rotation 0
adb shell wm size reset; adb shell wm density reset
sleep 3
