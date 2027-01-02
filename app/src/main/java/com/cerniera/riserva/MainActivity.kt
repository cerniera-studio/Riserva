package com.cerniera.riserva

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import com.cerniera.kit.Tier
import com.cerniera.kit.Card
import com.cerniera.kit.Crash
import com.cerniera.kit.Kit
import com.cerniera.kit.Row
import com.cerniera.kit.Screen
import com.cerniera.kit.Segmented
import com.cerniera.kit.Sheet
import com.cerniera.kit.Toggle
import com.cerniera.kit.endValue
import com.cerniera.kit.primary
import com.cerniera.kit.pressable
import com.cerniera.kit.px
import com.cerniera.kit.text

/**
 * Riserva (16 Nov 2026): a fuel gauge for the Fold's two screens. Hours left on the main screen
 * and on the cover, at this phone's own rates, learned from Fold Taskbar's meter; today's charge
 * drawn screen by screen; and a reserve lamp that says when to stay folded.
 */
class MainActivity : Activity() {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var gauge: GaugeView? = null
    /** On the main screen: the words, across the crease from the tank. */
    private var words: GaugeView? = null
    private var filling = false
    /** Whether the page shows a stretch lost (Veglia), so it goes on time. */
    private var losing = false
    private val plug = object : android.content.BroadcastReceiver() {
        // The plug going in or out while Riserva is open changes the gauge there and then
        override fun onReceive(c: android.content.Context, i: Intent) { if (demo == null && line == null && Sample.plugged(this@MainActivity) != filling) read() }
    }
    /** Test only: a made-up charge, so every shape can be photographed (`--es rifornimento filling|done|short`). */
    private var demo: String? = null
    /** Test only: a made-up forecast off the charger (`--es traguardo ok|low|heavy|learning|due`). */
    private var line: String? = null
    /** Test only: made-up apps (`--es consumo list|learning|update|tap`), with the forecast above. */
    private var trip: String? = null
    /** Test only: a made-up trip on the forecast above (`--es trasferta enough|short|past|empty|learning|charging`). */
    private var outing: String? = null
    /** Test only: a made-up stretch with the screen off (`--es veglia named|ask|none|night|trip|charging`). */
    private var vigil: String? = null
    /** Consumo (23 Dec 2026): the apps' own hours, under the gauge. */
    private var apps: AppList? = null
    /** The app whose row is touched, until it is touched again or a few seconds pass. */
    private var touched: String? = null
    /** The page, Battery use, or Settings (Job 56, 2 Jan 2027). */
    private enum class Page { GAUGE, USE, SETTINGS }
    private var page = Page.GAUGE
    private var drawn: Page? = null
    private var screen: Screen? = null
    private val folds = LinkedHashMap<String, com.cerniera.kit.Fold>()
    /** What the page shows this minute, for the parts that follow the charge. */
    private var shown: Estimate? = null
    private var added: android.widget.TextView? = null
    private var today: TimelineView? = null
    private val letGo = Runnable { touch(null) }
    /** The sentence settles in once, as Riserva opens, not each time the page is drawn again. */
    private var settled = false
    private val tick = object : Runnable {
        // Each minute the figures follow the charge; nothing else moves, so nothing scrolls away
        override fun run() {
            val e = look()
            if ((e.fill != null) != filling || (e.lost != null) != losing) read() else {
                shown = e; gauge?.estimate = e; words?.estimate = e; apps?.show(e)
                e.fill?.let { added?.text = it.added(::clock) }; today?.samples = Model.today(this@MainActivity)
            }
            main.postDelayed(this, 60_000)
        }
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (Crash.show(this, "Riserva")) return
        Kit.follow(this)
        GaugeWidget.measured(this, intent)
        saved?.getString("page")?.let { k -> page = Page.entries.firstOrNull { it.name == k } ?: Page.GAUGE }
        if (debuggable()) { intent?.getStringExtra("page")?.let { k -> page = Page.entries.firstOrNull { it.name.equals(k, true) } ?: page };  demo = intent?.getStringExtra("rifornimento"); line = intent?.getStringExtra("traguardo"); trip = intent?.getStringExtra("consumo"); if (trip != null && line == null) line = "ok"
            outing = intent?.getStringExtra("trasferta"); if (outing == "charging") demo = "filling" else if (outing != null && line == null) line = "ok"
            vigil = intent?.getStringExtra("veglia"); if (vigil == "trip") outing = "enough"; if (vigil == "charging") demo = "filling" else if (vigil != null && line == null) line = "ok"
            // Test only: what Android's record says ran in the last ten minutes, as a file
            if (intent?.getBooleanExtra("ran", false) == true) { val t = System.currentTimeMillis()
                java.io.File(filesDir, "ran.txt").writeText("allowed ${Vigil.allowed(this)}\n" + Veglia.ran(Vigil.beats(this, t - Store.DAY, t), t - 600_000L, t).entries.joinToString("") { "${it.key} ${it.value / 1000} s\n" }) } }
        // Test only (22 Nov 2026): the widget at the family's size matrix and the picker's preview, as files
        if (intent?.getBooleanExtra("matrix", false) == true && debuggable()) {
            val e = look()
            fun save(b: android.graphics.Bitmap, n: String) = java.io.File(filesDir, n).outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            save(GaugeWidget.preview(this, e), "preview_riserva.png")
            val over = ArrayList<String>(); var drawn = 0
            for (sz in listOf("192x164", "255x164", "255x267", "128x267", "177x226", "385x226", "300x120", "110x110", "110x50",
                // One column: the cover on its side (24 Dec 2026), and the sizes the standard is checked at
                "72x360", "96x380", "130x420", "72x200", "340x170", "248x184", "260x260", "430x536",
                // The main screen from edge to edge, two rows (24 Dec 2026, found by Cornice)
                "795x176", "560x200")) {
                val (w, h) = sz.split("x").map { it.toFloat() }
                val d = 2.625f
                val b = android.graphics.Bitmap.createBitmap(Math.round(w * d), Math.round(h * d), android.graphics.Bitmap.Config.ARGB_8888)
                // Noting its words, so the test finds any that run into one another (24 Dec 2026)
                val cv = com.cerniera.kit.Cornice.canvas(b).apply { scale(d, d) }
                val s = com.cerniera.kit.Surface(com.cerniera.kit.Finish.VETRO, com.cerniera.kit.Ground.flat(0xFF1B211E.toInt()), w, h, 24f, 1.1f / d)
                s.paint(cv); Gauge.widget(this, cv, s, e)
                save(b, "matrix-$sz.png")
                val said = com.cerniera.kit.Cornice.words(b); drawn++
                for ((i, a) in said.withIndex()) for (o in said.drop(i + 1)) {
                    val x = minOf(a.r, o.r) - maxOf(a.l, o.l); val y = minOf(a.b, o.b) - maxOf(a.t, o.t)
                    if (x > 1.5f * d && y > 1.5f * d) over += "$sz: ${a.text} and ${o.text}"
                }
            }
            java.io.File(filesDir, "matrix-words.txt").writeText("$drawn sizes, main ${hm(e.hoursMain)}, cover ${hm(e.hoursCover)}\n" + over.joinToString("") { "OVER $it\n" })
        }
        render()
    }

    // One Riserva, however it is opened (launcher, widget or notice): a second tap brings this one forward
    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        page = Page.GAUGE
        GaugeWidget.measured(this, i)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("page", page.name) }

    // Back from Battery use or Settings returns to the page
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (page != Page.GAUGE) go(Page.GAUGE) else super.onBackPressed() }

    /** To another page: it comes in from the side it lies on. */
    private fun go(to: Page) {
        page = to
        render()
        val v = screen?.root ?: return
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return
        v.alpha = 0f; v.translationX = px(if (to == Page.GAUGE) -28 else 28).toFloat()
        v.animate().alpha(1f).translationX(0f).setDuration(240).setInterpolator(Kit.ease).start()
    }

    private var resumed = false

    override fun onResume() {
        super.onResume()
        resumed = true
        // A reading of its own on opening, so the figures start from this minute
        read()
        registerReceiver(plug, android.content.IntentFilter().apply { addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED); addAction(Intent.ACTION_BATTERY_CHANGED) })
        main.removeCallbacks(tick); main.postDelayed(tick, 60_000)
        // The first time it is open on the charger: leave to say when there's enough (asked once, ever)
        if (filling && demo == null && Build.VERSION.SDK_INT >= 33 && Prefs.tellEnough(this) && !Prefs.asked(this) && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Prefs.setAsked(this)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
        // Or the first time a trip is ahead (Trasferta): its warning is the point of it
        else if (outing == null && shown?.away != null && Build.VERSION.SDK_INT >= 33 && Prefs.tellTrips(this) && !Prefs.asked(this) && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Prefs.setAsked(this)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
        }
    }

    override fun onPause() { super.onPause(); resumed = false; settled = false; main.removeCallbacks(tick); main.removeCallbacks(letGo); touched = null; runCatching { unregisterReceiver(plug) } }

    /** Takes a reading, brings the widget and the notices up to date, and draws the page again. */
    private fun read() {
        val now = Sample.now(this, seat(), packageName)
        if (now.level in 0..100) { Store.add(this, now); Reading.refresh(this, now) }
        render()
    }

    private fun debuggable() = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /** A row touched: the tank runs down to where that app would leave it, and the gauge says so. Null lets it back. */
    private fun touch(u: AppUse?) {
        main.removeCallbacks(letGo)
        val e = shown
        val d = if (u == null || e == null || e.fill != null) null else Consumo.drain(u, e.level, System.currentTimeMillis(),
            // Test only: two hours on, so the photographs show a tank part run down
            if (trip == "tap") System.currentTimeMillis() + 2 * 3600_000L else e.finish?.next?.takeIf { !e.finish.due }, ::clock)
        touched = if (d == null) null else u!!.app
        apps?.choose(touched); gauge?.run(d); words?.run(d)
        // On Battery use the sentence isn't beside the list, so the list gives the answer itself
        if (page == Page.USE && gauge?.part != Gauge.Part.ALL) apps?.answer = d?.words?.replace(" · ", ", ")
        if (d != null && trip != "tap") main.postDelayed(letGo, 6_000)
    }

    /** Made-up apps for the photographs. */
    private fun madeUp(): List<AppUse> {
        fun u(n: String, m: Float?, h: Float, cover: Float? = null) = listOfNotNull(AppUse(n, n, Seat.MAIN, h, m), cover?.let { AppUse(n, n, Seat.COVER, h / 2, it) })
        return if (trip == "learning") u("Sky Go", null, 0.24f) + u("Dorso", null, 0.1f)
            else if (trip == "update") emptyList() else u("Sky Go", 21f, 3.2f, 9f) + u("YouTube", 16.5f, 2.4f, 7f) + u("Chrome", 12f, 5.1f, 4.5f) + u("Dorso", 8f, 2.8f, 3.1f) + u("Medium", 9f, 1.1f) + u("Maps", null, 0.2f)
    }

    /** A made-up evening in Manchester for the photographs, today, whatever the hour. */
    private fun evening(k: String): Pair<Away, Arrival?> {
        val zone = java.time.ZoneId.systemDefault(); val day = java.time.LocalDate.now()
        fun at(h: Int, m: Int) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        val late = k == "past"
        val t = com.cerniera.kit.Trip("Dinner", at(19, 0), if (late) at(23, 0) else at(22, 0), "Deansgate, Manchester", at(17, 10), 6000, at(15, 5))
        val left = when (k) { "enough" -> 34f; "past" -> 12f; "empty" -> 0f; else -> 6f }
        val dry = if (k == "empty") at(21, 50) else null
        val now = if (k == "enough") 91f else if (k == "charging") 47f else if (k == "empty") 45f else 64f
        val fix = when (k) { "enough", "learning" -> null; "empty" -> TopUp(96, 45, false, false); "charging" -> TopUp(70, 25, false, false); "past" -> TopUp(72, 10, false, false); else -> TopUp(78, 15, false, false) }
        val a = Away(t, if (k == "learning") null else left, dry, late, fix != null, fix, if (k == "charging") at(15, 35) else null,
            course = if (k == "learning") listOf(at(15, 5) to now) else listOf(at(15, 5) to now, at(17, 10) to now * 0.82f, at(18, 50) to now * 0.6f, (dry ?: t.end) to if (dry != null) 0f else maxOf(left + 14f, 0f), t.back to left))
        return a to if (k == "learning") null else Arrival((left - 2f).coerceAtLeast(0f), dry, null)
    }

    /** A made-up stretch for the photographs, ending half an hour ago. */
    private fun stretch(k: String): Lost {
        val end = System.currentTimeMillis() - 30 * 60_000L; val mins = if (k == "night") 445 else 125
        val much = if (k == "night") 31f else 14f
        return Lost(Stretch(end - mins * 60_000L, end, mins / 60f, 66f + much, 66f, much, k != "night"), if (k == "night") 6f else 4f,
            when (k) { "ask" -> null; "none" -> emptyList(); else -> listOf(Kept("a", "Bose Music", mins * 60_000L, false), Kept("b", "Google Maps", 52 * 60_000L, false), Kept("c", "Samsung Health", mins * 60_000L, true)) })
    }

    private fun look(): Estimate {
        val e = made().let { m -> vigil?.let { m.copy(lost = stretch(it)) } ?: m }
        val (a, arrival) = outing?.let(::evening) ?: return e
        return e.copy(away = a, level = if (e.fill != null) e.level else a.course.first().second, finish = e.finish?.let { f -> f.copy(arrival = arrival) })
    }

    private fun made(): Estimate {
        val e = Model.estimate(this, Sample.now(this, seat()))
        val now = System.currentTimeMillis()
        line?.let { k ->
            val at = java.time.LocalDate.now().plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val level = when (k) { "low" -> 45f; "due" -> 31f; else -> 64f }
            val arrival = when (k) { "ok" -> Arrival(22f, null, 40f); "heavy" -> Arrival(14f, null, 30f); "low" -> Arrival(0f, at - 110 * 60_000L, 18f); else -> null }
            return e.copy(apps = madeUp(), swap = null, level = level, charging = false, main = Rate(11f, 20f), cover = Rate(4f, 20f), fill = null,
                pace = if (k == "heavy") Pace(21f, 9f, level) else null, wasLit = false,
                finish = if (k == "learning") Finish(emptyList(), null, null, false, true) else Finish(listOf(0, 720), at, arrival, k == "due", false))
        }
        val kind = demo ?: return e
        trip = "list"
        val rate = Rate(11f, 20f); val need = 5.5f
        val level = when (kind) { "done" -> 68f; "short", "low" -> 62f; else -> 47f }
        val to = java.time.LocalDate.now().plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val f = Fill(now - 40 * 60_000L, 24f, level, rate.perHour, if (kind == "short") 8f else null, kind == "short", if (kind == "short") 80f else 100f,
            if (kind == "filling") now + 25 * 60_000L else null, now + 70 * 60_000L,
            until = to.takeIf { kind != "short" && kind != "none" }, goal = when (kind) { "short", "none" -> null; "low" -> 108f; else -> need * rate.perHour }, left = if (kind == "low") 4f else null)
        return e.copy(apps = madeUp(), level = level, charging = true, main = rate, cover = Rate(4f, 20f), fill = f, pace = null)
    }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); Kit.follow(this); render() }

    private fun seat() = if (resources.configuration.smallestScreenWidthDp >= 600) Seat.MAIN else Seat.COVER

    /** The screen in the hand, for what follows it. Half the main screen in split screen is still the main screen. */
    private fun held() = if (com.cerniera.kit.Hinge.unfolded(this)) Seat.MAIN else Seat.COVER

    private fun render() {
        window.statusBarColor = Kit.GROUND; window.navigationBarColor = Kit.GROUND
        // The clock and the battery in dark on the light ground: white, they vanished into it
        val bars = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.decorView.windowInsetsController?.setSystemBarsAppearance(if (android.graphics.Color.luminance(Kit.GROUND) > 0.5f) bars else 0, bars)
        // Drawn again in place (a switch turned, the plug going in), a page keeps its scroll and its open rows
        val same = drawn == page
        val down = if (same) screen?.root?.scrollY ?: 0 else 0
        val open = if (same) folds.filterValues { it.body.visibility == View.VISIBLE }.keys.toList() else emptyList()
        folds.clear(); drawn = page
        val est = look(); shown = est
        val plugged = (est.fill != null) != filling
        filling = est.fill != null; losing = est.lost != null
        val screen = Screen(this, when (page) { Page.GAUGE -> "Riserva"; Page.USE -> "Battery use"; Page.SETTINGS -> "Settings" }, "")
        this.screen = screen
        val panes = Panes(this, screen)
        head(screen)

        // ---- The gauge: first in every shape. The main screen gives the tank one side of the crease and the
        // words the other; the tank stays there beside Battery use and Settings too
        val apart = panes.wide && seat() == Seat.MAIN
        val settle = resumed && !settled; if (resumed) settled = true
        main.removeCallbacks(letGo); touched = null
        val leads = panes.wide || page == Page.GAUGE
        val gauge = if (leads) GaugeView(this, if (apart) Gauge.Part.TANK else Gauge.Part.ALL, settle, settle || plugged).apply { estimate = est; column = !panes.wide } else null
        this.gauge = gauge
        words = if (apart && page == Page.GAUGE) GaugeView(this, Gauge.Part.WORDS, settle).apply { estimate = est } else null
        val power = if (!leads) null else primary(if (est.reserve) "Power saving  ›" else "Power saving", filled = est.reserve) {
            runCatching { startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
        }
        if (panes.wide) {
            panes.lead.addView(gauge, LinearLayout.LayoutParams(-1, 0, 1f))
            panes.lead.addView(power, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14) })
        }
        apps = null; added = null; today = null
        val parts = LinkedHashMap<String, View?>()
        if (gauge != null) { parts["gauge"] = gauge; parts["power"] = power }
        when (page) {
            Page.GAUGE -> gaugePage(screen, panes, est, settle, parts)
            Page.USE -> usePage(screen, est, settle)
            Page.SETTINGS -> settingsPage(screen, est)
        }
        // A short window scrolls Power saving with the page rather than lose the page to it
        val short = panes.height < px(520)
        if (!panes.wide && power != null && short) screen.add(power, px(12))
        open.forEach { k -> (folds[k]?.getChildAt(0))?.callOnClick() }

        val root = panes.build(power.takeIf { !short })
        // Test only: the emulator's own launcher can swallow swipes, so the walk asks for a place down the page
        if (debuggable()) intent?.getIntExtra("down", -1)?.takeIf { it >= 0 }?.let { d ->
            if (intent.getBooleanExtra("open", false)) folds.values.forEach { it.body.visibility = View.VISIBLE }
            // Asked until it lands: the first frame can be slow there, and an unlaid page can't move
            for (t in 1..6) main.postDelayed({ this.screen?.root?.scrollTo(0, px(d)) }, t * 600L)
            intent.removeExtra("down")
        }
        setContentView(root)
        if (down > 0) screen.root.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean { screen.root.viewTreeObserver.removeOnPreDrawListener(this); screen.root.scrollTo(0, down); return true }
        })
        if (trip == "tap") main.postDelayed({ Consumo.rows(est.apps, held()).firstOrNull()?.let { touch(it) } }, 1200)
        panes.record(root, parts)
    }

    /** The name, with the way to Settings at its end; on the other two, the way back before it. */
    private fun head(screen: Screen) {
        screen.column.getChildAt(0).visibility = View.GONE
        screen.column.setPadding(px(20), px(10), px(20), px(if (page == Page.GAUGE) 8 else 32))
        screen.title.textSize = 34f
        val row = screen.title.parent as LinearLayout
        if (page == Page.GAUGE) row.addView(Mark(this, false, "Settings") { go(Page.SETTINGS) })
        else row.addView(Mark(this, true, "Back to the gauge") { go(Page.GAUGE) }.apply { layoutParams = LinearLayout.LayoutParams(px(40), px(48)) }, 0)
    }

    private fun rule() = View(this).apply { setBackgroundColor(Kit.HAIRLINE) }.also { it.layoutParams = LinearLayout.LayoutParams(-1, px(1)) }

    /**
     * The page (Job 56, 2 Jan 2027): the gauge, what there is to say, today, and the apps on the screen in the hand. All
     * of it stands on one screen without scrolling, cover or main, on an ordinary day; a trip, a loss or a missing meter
     * adds its own line or card only while there is one.
     */
    private fun gaugePage(screen: Screen, panes: Panes, est: Estimate, settle: Boolean, parts: MutableMap<String, View?>) {
        val seat = held()
        words?.let { screen.add(it, px(16)); parts["words"] = it }
        if (!panes.wide) screen.add(gauge!!, px(14))

        // ---- Veglia (1 Jan 2027): what ran while the screen was off, under the line that says what was lost
        est.lost?.let { screen.add(lost(it), px(14)) }
        // ---- The meter: only says something when readings are not arriving (the Giulietta principle)
        meter(est)?.let { screen.add(it, px(14)) }

        // ---- Today
        val line = TimelineView(this).apply { samples = Model.today(this@MainActivity); away = est.away?.takeIf { !it.tomorrow }; lost = est.lost }
        today = line
        val day = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(rule())
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.BOTTOM
                setPadding(0, px(12), 0, px(4))
                addView(text("Today", 16f, Kit.INK, 450), LinearLayout.LayoutParams(0, -2, 1f))
                est.fill?.let { f -> added = text(f.added(::clock), 13f, Kit.MUTED); addView(added) }
            })
            addView(line, LinearLayout.LayoutParams(-1, -2))
            est.away?.takeIf { !it.tomorrow }?.let { a ->
                addView(text("${a.trip.title}: out ${clock(a.trip.leaveBy)} to ${clock(a.back)}" + (if (a.top != null && a.emptyAt == null) ". The green line is with the top-up." else ""), 13f, Kit.MUTED).apply { setPadding(0, px(4), 0, 0) })
            }
            est.lost?.let { addView(text("The amber line is the ${Math.round(it.stretch.lost)}% lost ${if (it.stretch.folded) "while folded" else "with the screen off"}.", 13f, Kit.MUTED).apply { setPadding(0, px(4), 0, 0) }) }
        }
        screen.add(day, px(14)); parts["today"] = day

        // ---- Consumo: on the cover, each app's time. The main screen has the tank and the words to show instead,
        // and keeps the apps one tap away, where the tank still stands beside them
        if (words == null) {
            val block = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(rule()); setPadding(0, 0, 0, 0) }
            val list = AppList(this, seat, false) { touch(it) }.apply { setPadding(0, px(12), 0, 0); show(est) }
            if (Consumo.rows(est.apps, seat).isNotEmpty()) { block.addView(list); apps = list; if (settle) list.settle() }
            else learning(est, seat)?.let { block.addView(it) }
            if (block.childCount > 1) { screen.add(block, px(10)); parts["list"] = block }
        }

        // ---- The rest of it
        val more = text(if (words == null) "All apps and battery use  ›" else "Apps and battery use  ›", 15f, Kit.CHAMPAGNE, 500).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL; minHeight = px(48)
            isClickable = true
            setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); go(Page.USE) }
            pressable()
        }
        screen.add(more, px(2)); parts["more"] = more

        // ---- What is left over goes to the words and to today's line, so the page ends where the screen does
        val w = View.MeasureSpec.makeMeasureSpec(panes.column, View.MeasureSpec.EXACTLY); val any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        line.tall = 0; words?.room = 1
        screen.column.measure(View.MeasureSpec.makeMeasureSpec(panes.column + px(40), View.MeasureSpec.EXACTLY), any)
        val foot = if (panes.wide || panes.height < px(520)) 0 else px(20 + 56)
        var spare = panes.height - foot - screen.column.measuredHeight - px(2)
        words?.let { v ->
            val most = if (est.away != null || est.lost != null || est.reserve) 430 else 390
            v.room = (spare - px(150)).coerceIn(px(300), px(most)); spare -= v.room
        }
        line.tall = spare.coerceIn(px(if (words == null) 104 else 130), px(320))
        line.requestLayout(); words?.requestLayout()
    }

    /** While an app list can't be drawn yet: how far it has got, or what it is waiting for. Null when nothing is on its way. */
    private fun learning(est: Estimate, seat: Seat): View? {
        val (taskbar, stale) = arriving(est)
        return if (trip == "update" || (trip == null && taskbar && !stale && !Prefs.namesApps(this)))
            Row(this, "Update Fold Taskbar", "The newest version tells Riserva which app is open, so it can learn how long each one would last.").apply { setPadding(0, px(12), 0, px(6)) }
        else if (trip != null || Prefs.namesApps(this))
            Row(this, "Learning what each app uses", Consumo.progress(est.apps, seat)).apply { setPadding(0, px(12), 0, px(6)) }
        else null
    }

    /** Whether Fold Taskbar is there, and whether its readings have stopped coming. */
    private fun arriving(est: Estimate): Pair<Boolean, Boolean> {
        val last = est.lastReading
        return runCatching { packageManager.getPackageInfo(TASKBAR, 0) }.isSuccess to (last == null || System.currentTimeMillis() - last > 3 * 3600_000L)
    }

    private fun meter(est: Estimate): View? {
        val (taskbar, stale) = arriving(est)
        // A made-up charge for the photographs says nothing of a meter the test phone hasn't got
        if ((taskbar && !stale) || demo != null || line != null) return null
        return Card(this).apply {
            row(Row(this@MainActivity, if (!taskbar) "Fold Taskbar is needed" else "No readings from Fold Taskbar",
                if (!taskbar) "It tells Riserva which screen is on. Install it and keep it switched on."
                else "Check that Fold Taskbar is on, and that Read the battery for Riserva is on in its settings. Until then, Riserva only learns while it is open.",
                if (taskbar) endValue("Open  ›", Kit.CHAMPAGNE) else null) {
                packageManager.getLaunchIntentForPackage(TASKBAR)?.let { startActivity(it) }
            })
        }
    }

    /** Battery use: every app known on the screen in the hand, each screen's rate, and the detail behind them. */
    private fun usePage(screen: Screen, est: Estimate, settle: Boolean) {
        val seat = held()
        if (Consumo.known(est.apps, seat).isNotEmpty())
            AppList(this, seat, true) { touch(it) }.apply { show(est) }.also { apps = it; screen.add(it, px(12)); if (settle) it.settle() }
        else learning(est, seat)?.let { screen.add(it, px(4)) }

        // ---- What each screen costs, each beside the colour it has on Today's line
        screen.section("Each screen", Tier.APP)
        screen.add(Card(this).apply {
            fun rate(seat: Seat, r: Rate?, learned: Float) = row(Row(this@MainActivity, seat.label,
                if (r == null) "Learning: ${hm(learned)} of use so far" else "From ${hm(r.hours)} of use in the last week",
                endValue(r?.let { "%.1f%% an hour".format(it.perHour) } ?: "—", if (r == null) Kit.MUTED else Kit.INK)).apply {
                titleView.setCompoundDrawablesRelative(com.cerniera.kit.rounded(when (seat) { Seat.MAIN -> Kit.CHAMPAGNE; Seat.COVER -> Kit.INK; else -> Kit.MUTED }, px(2).toFloat()).apply { setBounds(0, 0, px(14), px(3)) }, null, null, null)
                titleView.compoundDrawablePadding = px(9)
            })
            rate(Seat.MAIN, est.main, est.learnedMain)
            rate(Seat.COVER, est.cover, est.learnedCover)
            rate(Seat.OFF, est.off, 0f)
            // Andatura (10 Dec 2026): every screen together, the last ninety minutes beside the same time on other days
            est.pace?.let { pc ->
                row(Row(this@MainActivity, "Last 90 minutes", "All screens together. Usually %.1f%% an hour at this time".format(pc.usual),
                    endValue("%.1f%% an hour".format(pc.now), if (pc.heavy) Gauge.AMBER else Kit.INK)))
            }
        })
        if (est.main != null && est.cover != null)
            screen.add(text("One hour on the main screen uses as much as %.1f hours on the cover.".format(est.main.perHour / est.cover.perHour), 13.5f, Kit.MUTED).apply { setPadding(px(4), px(10), px(4), 0) })
        if (est.apps.isNotEmpty()) screen.add(com.cerniera.kit.Fold(this, "Each app on both screens", "What it uses an hour, and how long it was seen").apply {
            est.apps.groupBy { it.app }.values.sortedByDescending { l -> l.sumOf { it.hours.toDouble() } }.take(30).forEachIndexed { i, l ->
                body.addView(text(l.first().name, 15f, Kit.INK, 500), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(if (i == 0) 2 else 14) })
                l.sortedBy { it.seat.ordinal }.forEach { u ->
                    body.addView(text("${u.seat.label}: " + (u.perHour?.let { "%.1f%% an hour, from ${hm(u.hours)} of use".format(it) } ?: "learning, ${hm(u.hours)} of use so far"), 13.5f, Kit.MUTED, 400),
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(3) })
                }
            }
            folds["each"] = this
        }, px(16))
    }

    /** Settings (Job 56, 2 Jan 2027): a page of its own, How it works at its head. */
    private fun settingsPage(screen: Screen, est: Estimate) {
        screen.add(howItWorks("The figures, the mark and the lamp", NOTES).also { folds["how"] = it as com.cerniera.kit.Fold }, px(12))

        // ---- Enough for (Rifornimento, 18 Dec 2026)
        screen.section("Enough charge", Tier.APP)
        screen.add(text("While charging, Riserva says when there's enough to last to your next usual charge, with 10% to spare. " +
            (est.finish?.times?.takeIf { it.isNotEmpty() }?.let { t -> "You usually charge around ${t.joinToString(" and ") { m -> "%02d:%02d".format(m / 60, m % 60) }}. " } ?: "It doesn't know when you usually charge yet. ") +
            "Or pick how long you want on the main screen.", 14f, Kit.MUTED, 450).apply { setPadding(px(4), 0, 0, px(8)) })
        val enough = Prefs.ENOUGH_CHOICES
        screen.add(Segmented(this, enough.map { it?.let { h -> "${h.toInt()} h" } ?: "Usual" }, enough.indexOf(Prefs.enoughHours(this)).coerceAtLeast(0)) {
            Prefs.setEnoughHours(this, enough[it]); read()
        })
        screen.add(Card(this).apply {
            row(Row(this@MainActivity, "Tell me when there's enough", "One quiet notification per charge",
                Toggle(this@MainActivity, Prefs.tellEnough(this@MainActivity)) { on ->
                    Prefs.setTellEnough(this@MainActivity, on)
                    if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                }))
        }, px(14))

        // ---- Trips (Trasferta, 29 Dec 2026)
        screen.section("Trips", Tier.APP)
        screen.add(text("Riserva takes the next event in your diary that has a place, adds the drive there and back, and works out the charge you'd get home with.", 14f, Kit.MUTED, 450).apply { setPadding(px(4), 0, 0, px(8)) })
        val next = if (outing != null) est.away?.trip else Trips.next(this)
        if (next == null) screen.add(Card(this).apply {
            row(Row(this@MainActivity, "No trip in the next 24 hours", "It comes from your diary, through Partenza in Fold Widgets. Calendars you only follow, such as fixtures, are left out."))
        })
        else {
            val day = { t: Long -> java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
            screen.add(tripCard(next, est.away, Prefs.skippedTrip(this) != Trasferta.key(next), day(next.leaveBy) > day(System.currentTimeMillis()), est.fill != null) { on ->
                Prefs.setSkippedTrip(this, if (on) null else Trasferta.key(next)); read()
            })
        }
        screen.add(Card(this).apply {
            row(Row(this@MainActivity, "Warn me if I'd run short", "One quiet notification, hours before you leave",
                Toggle(this@MainActivity, Prefs.tellTrips(this@MainActivity)) { on ->
                    Prefs.setTellTrips(this@MainActivity, on)
                    if (!on) TripNotice.withdraw(this@MainActivity)
                    if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                }))
        }, px(14))

        // ---- Screen off (Veglia, 1 Jan 2027)
        screen.section("Screen off", Tier.APP)
        screen.add(Card(this).apply {
            row(Row(this@MainActivity, "Tell me when it loses too much", "When the phone loses far more than usual while folded, or with the screen off, the gauge and the widget say so for three hours.",
                Toggle(this@MainActivity, Vigil.on(this@MainActivity)) { on -> Vigil.setOn(this@MainActivity, on); read() }))
            val open = Vigil.allowed(this@MainActivity)
            row(Row(this@MainActivity, "Name the apps that kept running", if (open) "Android's Usage access is on. Riserva looks only after a loss, and what it reads stays on this phone."
                else "Needs Android's Usage access. Riserva looks only after a loss, and what it reads stays on this phone.",
                endValue(if (open) "On  ›" else "Allow  ›", Kit.CHAMPAGNE)) { Vigil.ask(this@MainActivity) })
        })

        // ---- The reserve lamp
        screen.section("Reserve lamp", Tier.APP)
        val choices = Prefs.RESERVE_CHOICES
        screen.add(text("Lights when you won't reach your next usual charge with 10% left. If there's no forecast, it lights when the main screen has less than:", 14f, Kit.MUTED, 450).apply { setPadding(px(4), 0, 0, px(8)) })
        screen.add(Segmented(this, choices.map { "${it.toInt()} h" }, choices.indexOf(Prefs.reserveHours(this)).coerceAtLeast(0)) {
            Prefs.setReserveHours(this, choices[it]); render()
        })
        screen.add(Card(this).apply {
            row(Row(this@MainActivity, "Tell me when it lights", "A quiet notification, which also lights Spia in Fold Taskbar",
                Toggle(this@MainActivity, Prefs.tell(this@MainActivity)) { on ->
                    Prefs.setTell(this@MainActivity, on)
                    if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                }))
            est.finish?.let { f ->
                row(Row(this@MainActivity, "Usual charge times", when { f.times.isNotEmpty() -> "Learned from the last seven days"; f.learning -> "Needs charges on three days at about the same time"; else -> "No regular times in the last seven days" },
                    endValue(if (f.times.isEmpty()) "—" else f.times.joinToString(" and ") { "%02d:%02d".format(it / 60, it % 60) }, if (f.times.isEmpty()) Kit.MUTED else Kit.INK)))
            }
            row(Row(this@MainActivity, "Forget the readings", "Start learning again", endValue("Forget  ›", Kit.CHAMPAGNE)) { forget() })
        }, px(14))

        screen.add(text("Version " + runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrDefault("?"), 12f, Kit.MUTED).apply { setPadding(px(4), px(16), 0, px(24)) })
    }

    /** The stretch in full: when, against the usual, the apps that kept running, and a way to say it was nothing. */
    private fun lost(l: Lost) = Card(this).apply {
        val s = l.stretch; val a = this@MainActivity
        row(Row(a, l.head(), "${clock(s.start)} to ${clock(s.end)}. You would usually lose ${if (Math.round(l.usual) < 1) "under 1%" else "about ${l.usually()}"} in that time."))
        val kept = l.kept
        if (kept == null) row(Row(a, "See which apps kept running", "Allow Usage access and Riserva names them, for this loss too.", endValue("Allow  ›", Kit.CHAMPAGNE)) { Vigil.ask(a) })
        else if (kept.isEmpty()) row(Row(a, "No app was seen running", "A weak signal or a very cold or hot day can also do this."))
        else {
            // Three are enough to act on; the ones that run through every quiet night come last
            kept.take(3).forEach { k -> row(Row(a, "${k.name} kept running", if (k.often) "It usually does" else "It doesn't usually", endValue(hm((k.ms + 30_000L) / 3600_000f), if (k.often) Kit.MUTED else Kit.INK))) }
            if (kept.size > 3) row(Row(a, "${kept.size - 3} more kept running", kept.drop(3).joinToString(", ") { it.name }))
        }
        row(Row(a, "Not unusual?", kept?.firstOrNull()?.let { "Clears this, and lets ${it.name} pass the next two times." } ?: "Clears this one.", endValue("Clear  ›", Kit.CHAMPAGNE)) {
            if (vigil != null) vigil = null else Vigil.clear(a, l)
            read()
        })
    }

    private fun forget() {
        Sheet.show(this, "Forget the readings", action = "Forget" to { sheet ->
            Store.forget(this); Vigil.forget(this); Lamp.set(this, false); sheet.dismiss(); render()
        }) { sheet ->
            sheet.body.addView(text("This deletes the last two weeks of readings. The figures return after about 20 minutes on each screen, and in each app. Your usual charge times take at least three days.", 14f, Kit.MUTED))
        }
    }

    companion object {
        const val TASKBAR = "com.fergusonconsultancy.foldtaskbar"
        val NOTES = listOf(
            "Two figures, one battery" to "Each figure is how long the charge would last on that screen alone. Using either screen lowers both.",
            "Your usual charge" to "Riserva learns the times you usually charge from the last seven days. There can be more than one, and it looks ahead to the next. The mark on the tank is what will be left by then.",
            "The reserve lamp" to "It lights when you would reach your next usual charge with under 10%, and always when the battery is under 10%. Its notification names the change that would give you the most time. If Solco is your wallpaper, it goes still while the lamp is lit.",
            "Trips" to "When an event in your diary has a place, a line says when you'll be back and with how much charge. It counts the drive both ways and your usual use at those hours. If you'd be back with under 10%, or under 15% after missing a usual charge, it says how long to charge before you go, and the ruled part of the tank shows how far to fill it.",
            "Today" to "The charge since midnight. Each stretch has the colour of the screen that used it, as shown beside each screen in Battery use. Green is charging.",
            "Each app" to "The list follows the screen you're holding, and shows how long the charge would last in each app there: the three that use most, and the one that uses least. Battery use lists every app. Amber uses a lot more than your usual. Off the charger, tap one to see what it would leave by your next usual charge. Anything running in the background counts towards the app you have open.",
            "While folded" to "If the battery loses at least 5% in an hour and a half or more with the screen off, and two and a half times your usual, an amber line says so for three hours. The ruled part of the tank is what went beyond the usual. With Usage access, Riserva names the apps that kept running. That doesn't prove they used the charge, but it's the place to look.",
            "Heavy days" to "An amber line shows how long is left at today's pace, beside your usual. It appears when the last 90 minutes used at least a third more battery than usual.",
            "On the charger" to "Both figures stay as the time left. The line beneath says when there will be enough to last to your next usual charge, counting both screens and the time the screen is off, with 10% to spare. Beside Today is the main-screen time added since you plugged in.",
            "How it learns" to "Fold Taskbar tells Riserva which screen is on, which app is open and the battery level. Recent days count most. Everything stays on this phone, and Forget the readings deletes it.",
        )
    }
}

/** How it works (30 Nov 2026): a folded card of plain notes, near the top of the page. */
fun android.content.Context.howItWorks(sub: String, notes: List<Pair<String, String>>): android.view.View =
    com.cerniera.kit.Fold(this, "How it works", sub).apply {
        val ctx = this@howItWorks
        notes.forEachIndexed { i, (name, words) ->
            body.addView(ctx.text(name, 15f, Kit.INK, 500), LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.px(if (i == 0) 2 else 14) })
            body.addView(ctx.text(words, 13.5f, Kit.MUTED, 400), LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.px(3) })
        }
    }
