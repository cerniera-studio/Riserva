# Riserva

*Reserve, as in the fuel reserve lamp.* A fuel gauge for the Galaxy Z Fold's two screens: hours of battery left on the main screen and on the cover, worked out from how this phone is actually used, and a reserve lamp that says when to stay folded. A Cerniera app, built to the Bellezza Necessaria mandate on the shared Kit.

## How it learns

One UI gives a single "time left" and per-app percentages. It doesn't know that an hour unfolded costs far more than an hour on the cover. Riserva learns both rates:

- **Fold Taskbar reads the meter.** Only an always-running process can hear the screen go on and off, and Fold Taskbar already is one. At every change of screen (main, cover, off) and every five minutes while a screen is on, it hands Riserva a reading: the screen, the charge (the counter in µAh, and the percentage), and the current. Switch it off under *Riserva* in Fold Taskbar's settings.
- **The charge lost between two readings belongs to the screen that was on.** Charging is left out. Each screen's rate is the charge lost over the hours seen, from the last seven days, each day counting half as much as one three and a half days newer.
- **Hours left** = charge left ÷ that screen's rate. A rate is shown once it has seen about twenty minutes of use (two hours with the screen off).
- Readings stay on the phone (two weeks of them, in Riserva's own files). Nothing is sent anywhere.

## On screen

- **The gauge:** one tank, two figures. Upright on the cover the tank stands beside them; on any wider shape it lies beneath them, in a pane of its own.
- **The pace (Andatura):** on a heavy day, when the tank has fallen at least a third faster than usual over the last ninety minutes, an amber line under the figures reads "2 h 40 at this pace · 6 h 00 usually". Usual is the median of the same ninety minutes of the clock on the last seven days (at least three of them), every screen together. Most days it says nothing.
- **On the charger (Rifornimento):** the main figure becomes the hours put back ("+2 h 50", "unfolded since 14:05") and the line beneath the time there will be enough: "Enough by 15:40 · your usual 5 h 30". The usual day is the median of main-screen hours used between unplugging and the next charge over the last seven days (at least three of them), or a fixed 4, 6 or 8 h. The time comes from this charge's own speed, or Android's estimate in the first minutes. The level where the last three charges stopped (battery protection) becomes the tank's top. A quiet notice, once, when there's enough. Today and the rates fold away until you unplug. A job that runs only while charging takes the readings Fold Taskbar can't while the screen is off.
- **Reserve lamp:** lights rosso when the main screen has less than 1, 2 or 3 hours left (2 by default), or on a heavy day when that much is left at the pace being kept, so it lights in time, with Power saving one tap away. A quiet notification goes with it, so Fold Taskbar's Spia shows a champagne lamp.
- **Today:** the charge from midnight, each stretch in the colour of the screen that spent it.
- **What each screen costs:** the rates, today's pace beside the usual one, and how many cover hours one unfolded hour is worth.
- **Widget:** the gauge at the widget's own size, one picture each way round.

## Get the APK

Every build on main is published as a release with `Riserva.apk`; branch builds are pre-releases. Each build is signed with the same key, so new builds install as updates.

## Still to see on the Fold

See `FOLD_CHECKS.md`.
