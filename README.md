# Riserva

*Reserve, as in the fuel reserve lamp.* A fuel gauge for the Galaxy Z Fold's two screens: hours of battery left on the main screen and on the cover, worked out from how this phone is actually used, and a reserve lamp that says when to stay folded. A Cerniera app, built to the Bellezza Necessaria mandate on the shared Kit.

## How it learns

One UI gives a single "time left" and per-app percentages. It doesn't know that an hour unfolded costs far more than an hour on the cover. Riserva learns both rates:

- **Fold Taskbar reads the meter.** Only an always-running process can hear the screen go on and off, and Fold Taskbar already is one. At every change of screen (main, cover, off) and every five minutes while a screen is on, it hands Riserva a reading: the screen, the charge (the counter in µAh, and the percentage), and the current. Switch it off under *Riserva* in Fold Taskbar's settings.
- **The charge lost between two readings belongs to the screen that was on.** Charging is left out. Each screen's rate is the charge lost over the hours seen, from the last seven days, each day counting half as much as one three and a half days newer.
- **Hours left** = charge left ÷ that screen's rate. A rate is shown once it has seen about twenty minutes of use (two hours with the screen off).
- Readings stay on the phone (two weeks of them, in Riserva's own files). Nothing is sent anywhere, and since they name apps (Consumo) the file is left out of the Google backup; a move straight to a new phone still carries it.

## On screen

- **The gauge:** one tank, two figures. Upright on the cover the tank stands beside them; on any wider shape it lies beneath them, in a pane of its own.
- **Your usual charge (Traguardo):** "22% left by 00:00 · your usual charge". Riserva learns the times you usually charge from the last seven days: charges on at least three days, begun within two hours of each other. There can be several times (noon and midnight, say); it looks to the next. Odd nights and top-ups under 10% don't count. The forecast is the charge now less what this stretch of the day usually uses, with a heavy day's pace for the next 90 minutes. The mark on the tank is what will be left. If the battery runs out first: "Empty by 22:10 · usual charge 00:00".
- **Each app (Consumo):** under the gauge, how long the charge would last in each app on the main screen: the three that use most and the one that uses least, with a line across them at the main screen's usual. Fold Taskbar's readings name the app in front, and a stay in one app on one screen is judged whole, from its first reading to its last; stays under two minutes are left out, and an app has its own rate after 20 minutes on that screen in seven days. Touch a row and the tank runs down to where that app would leave it by the next usual charge. Background work counts towards whatever is in front. Every rate on both screens is under *Each app*. Until two apps are known, a line says how far each has got.
- **The app in use sets the forecast's pace:** once an app has had ten of the last fifteen minutes, its own rate is used for the next 90 minutes, before Andatura's.
- **Heavy days (Andatura):** when the last 90 minutes used at least a third more than usual, an amber line adds "2 h 40 at this pace · 6 h 00 usually". Usual is the median of the same 90 minutes on the last seven days (at least three of them).
- **Trips (Trasferta):** when the next event in your diary has a place, a line says when you'll be back and with how much: "Back 23:40 with about 34%". The trip comes from Partenza in Fold Widgets (Riserva reads no calendar), which leaves out calendars you only follow, such as fixtures. The forecast is what those hours usually use, with both drives at the navigation app's own rate where Consumo knows it. Back with under 10%, or under 15% after missing a usual charge, and it warns hours ahead: "Back 23:40 with about 6% · charge for 25 min before you go", one quiet notice with *Not this time*, the hours away ruled across Today, and the tank ruled up to where to fill it. A usual charge still to come before you leave is waited for. On the charger the line becomes "Enough for your trip by 15:35". The forecast for the next usual charge, and so the lamp, counts the trip as well.
- **On the charger (Rifornimento):** the main figure is the time added ("+2 h 50"), and the line beneath says when there will be enough: "Enough by 15:40 · your usual 5 h 30". Usual is the median main-screen time between charges over the last seven days, or a fixed 4, 6 or 8 h. A job that runs only while charging takes the readings Fold Taskbar can't while the screen is off. The level where the last three charges stopped (battery protection) becomes the tank's top. One quiet notice per charge.
- **Reserve lamp:** lights when you would reach your next usual charge with under 10%, and always under 10%. Without a forecast it lights when the main screen has less than 1, 2 or 3 hours left (2 by default). A quiet notification goes with it, and lights Spia in Fold Taskbar; it names the one swap that buys the most time ("On the cover, Sky Go would last 3 h 05 instead of 1 h 10"): the app you are in moved to the cover, or the app that uses least on the same screen.
- **Today:** the charge from midnight, each stretch in the colour of the screen that spent it.
- **Battery use:** each screen's rate, the last 90 minutes beside the usual, and how many cover hours one main-screen hour is worth.
- **Widget:** the gauge at the widget's own size, one picture each way round.

## Get the APK

Every build on main is published as a release with `Riserva.apk`; branch builds are pre-releases. Each build is signed with the same key, so new builds install as updates.

## Still to see on the Fold

See `FOLD_CHECKS.md`.
