package com.futbol.launcher

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val ANIMATE_HERO = true   // pon false si notas que la caja se pone lenta

class AppItem(val pkg: String, val label: String, val icon: Drawable, val intent: Intent)
class Tab(val id: String?, val tv: TextView, val d: TabDrawable)

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private var matches: List<Match> = emptyList()
    private var filter: String? = null
    private var lastSig = ""
    private val tabs = ArrayList<Tab>()
    private lateinit var hero: FrameLayout
    private lateinit var heroBody: LinearLayout
    private lateinit var tabsRow: LinearLayout
    private lateinit var cardsRow: LinearLayout
    private lateinit var appsRow: LinearLayout
    private lateinit var statusText: TextView
    private var heroArt: ArtDrawable? = null
    private var featured: Match? = null
    private var heroPill: TextView? = null
    private var animator: ValueAnimator? = null

    private val footballPkgs = listOf(
        "onlinefutbol.tv", "com.puertasport.tv.tvnativo", "com.azteca.live",
        "org.xbmc.kodi", "com.streamflixreborn.streamflix", "com.streamvault.app", "com.openplayer.app"
    )

    private val refresher = object : Runnable {
        override fun run() {
            refresh()
            val live = matches.any { it.state == "in" }
            ui.postDelayed(this, if (live) 120_000L else 300_000L)
        }
    }
    private val ticker = object : Runnable {
        override fun run() {
            updatePill()
            ui.postDelayed(this, 30_000L)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Images.init(this)
        matches = loadCache()
        setContentView(buildUi())
        bindHero()
        renderCards()
    }

    override fun onResume() {
        super.onResume()
        renderApps()
        ui.removeCallbacks(refresher); ui.post(refresher)
        ui.removeCallbacks(ticker); ui.post(ticker)
        startAnim()
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(refresher)
        ui.removeCallbacks(ticker)
        animator?.cancel()
    }

    @Deprecated("Launcher")
    override fun onBackPressed() {}

    private fun startAnim() {
        if (!ANIMATE_HERO) return
        animator?.cancel()
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 14000
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = LinearInterpolator()
        a.addUpdateListener { heroArt?.phase = it.animatedFraction }
        a.start()
        animator = a
    }

    // ---------- Estructura ----------

    private fun hsv(inner: LinearLayout): HorizontalScrollView {
        val s = HorizontalScrollView(this)
        s.isHorizontalScrollBarEnabled = false
        s.clipChildren = false
        s.clipToPadding = false
        s.setPadding(0, dp(6), 0, dp(6))
        inner.clipChildren = false
        s.addView(inner)
        return s
    }

    private fun buildUi(): View {
        val page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL
        page.setPadding(dp(40), dp(20), dp(40), dp(14))

        // Hero: el anuncio del partido ocupa lo mas alto de la pantalla
        hero = FrameLayout(this)
        heroBody = LinearLayout(this)
        heroBody.gravity = Gravity.CENTER_VERTICAL
        heroBody.setPadding(dp(28), dp(14), dp(28), dp(14))
        hero.addView(heroBody, FrameLayout.LayoutParams(MATCH, MATCH))
        val cb = LinearLayout(this)
        cb.orientation = LinearLayout.VERTICAL
        cb.gravity = Gravity.END
        val clock = TextClock(this)
        clock.format24Hour = "HH:mm"
        clock.format12Hour = "HH:mm"
        clock.textSize = 24f
        clock.typeface = Typeface.DEFAULT_BOLD
        clock.setTextColor(Color.WHITE)
        clock.setShadowLayer(6f, 0f, 2f, 0xAA000000.toInt())
        cb.addView(clock, LinearLayout.LayoutParams(WRAP, WRAP))
        statusText = TextView(this)
        statusText.text = "Cargando..."
        statusText.textSize = 11f
        statusText.setTextColor(0xFFC8D0E8.toInt())
        cb.addView(statusText, LinearLayout.LayoutParams(WRAP, WRAP))
        val flp = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END)
        flp.setMargins(0, dp(12), dp(22), 0)
        hero.addView(cb, flp)
        page.addView(hero, LinearLayout.LayoutParams(MATCH, dp(196)))

        // Pestanas de competicion
        tabsRow = LinearLayout(this)
        addTab("TODAS", null)
        for (l in Leagues.all) addTab(l.short, l.id)
        val tlp = LinearLayout.LayoutParams(MATCH, WRAP)
        tlp.topMargin = dp(8)
        page.addView(hsv(tabsRow), tlp)

        cardsRow = LinearLayout(this)
        page.addView(hsv(cardsRow), LinearLayout.LayoutParams(MATCH, WRAP))

        appsRow = LinearLayout(this)
        val alp = LinearLayout.LayoutParams(MATCH, WRAP)
        alp.topMargin = dp(4)
        page.addView(hsv(appsRow), alp)

        val sv = ScrollView(this)
        sv.isFillViewport = true
        sv.isVerticalScrollBarEnabled = false
        sv.addView(page)
        return sv
    }

    // ---------- Pestanas ----------

    private fun addTab(text: String, id: String?) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 13f
        tv.typeface = Typeface.DEFAULT_BOLD
        tv.letterSpacing = 0.08f
        tv.setPadding(dp(16), dp(9), dp(16), dp(11))
        tv.isFocusable = true
        tv.isClickable = true
        val d = TabDrawable(resources.displayMetrics.density)
        d.color = Leagues.byId(id ?: "")?.color ?: Color.WHITE
        tv.background = d
        val t = Tab(id, tv, d)
        tv.setOnFocusChangeListener { _, f -> styleTab(t, f) }
        tv.setOnClickListener {
            filter = id
            for (x in tabs) styleTab(x, x.tv.isFocused)
            renderCards()
        }
        tabs.add(t)
        tabsRow.addView(tv)
        styleTab(t, false)
    }

    private fun styleTab(t: Tab, focused: Boolean) {
        val sel = filter == t.id
        t.d.selected = sel
        t.d.focused = focused
        t.d.invalidateSelf()
        t.tv.setTextColor(if (sel || focused) Color.WHITE else 0xFF8A94B5.toInt())
    }

    // ---------- Hero ----------

    private fun mix(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) * (1 - t) + Color.red(b) * t).toInt()
        val g = (Color.green(a) * (1 - t) + Color.green(b) * t).toInt()
        val bl = (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
        return Color.rgb(r, g, bl)
    }

    private fun applyTint(lgId: String?) {
        val acc = Leagues.byId(lgId ?: "")?.color ?: 0xFF4C5C99.toInt()
        val top = mix(acc, 0xFF0B1020.toInt(), 0.80f)
        val g = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(top, 0xFF080C18.toInt(), 0xFF070A14.toInt())
        )
        window.setBackgroundDrawable(g)
    }

    private fun prio(m: Match): Int = Leagues.all.indexOfFirst { it.id == m.leagueId }

    private fun pickFeatured(): Match? {
        val now = System.currentTimeMillis()
        val live = matches.filter { it.state == "in" }
        if (live.isNotEmpty()) return live.sortedBy { prio(it) }.first()
        val pre = matches.filter { it.state == "pre" && it.startMs - now < 48 * 3_600_000L && it.startMs > now - 3_600_000L }
        val today = pre.filter { startOfDayDiff(it.startMs) == 0 }
        if (today.isNotEmpty()) return today.sortedWith(compareBy<Match>({ prio(it) }, { it.startMs })).first()
        if (pre.isNotEmpty()) return pre.sortedBy { it.startMs }.first()
        val done = matches.filter { it.state == "post" && it.detail == "FINAL" && startOfDayDiff(it.startMs) == 0 }
        if (done.isNotEmpty()) return done.sortedBy { prio(it) }.first()
        return null
    }

    private fun bindHero() {
        val m = pickFeatured()
        featured = m
        val lgId = m?.leagueId
        val art = ArtDrawable(lgId, dp(20).toFloat(), true)
        art.phase = animator?.animatedFraction ?: 0f
        heroArt = art
        hero.background = art
        applyTint(lgId)
        heroBody.removeAllViews()
        heroPill = null
        if (m == null) { bindEmptyHero(); return }

        val lg = Leagues.byId(m.leagueId)
        val info = LinearLayout(this)
        info.orientation = LinearLayout.VERTICAL
        info.gravity = Gravity.CENTER_VERTICAL
        val logo = ImageView(this)
        logo.scaleType = ImageView.ScaleType.FIT_START
        info.addView(logo, LinearLayout.LayoutParams(dp(120), dp(60)))
        Images.loadLeague(this, m.leagueId, logo)
        val ln = TextView(this)
        ln.text = (lg?.name ?: "").uppercase()
        ln.textSize = 12f
        ln.typeface = Typeface.DEFAULT_BOLD
        ln.letterSpacing = 0.12f
        ln.setTextColor(lg?.color ?: Color.WHITE)
        ln.setPadding(0, dp(8), 0, dp(10))
        info.addView(ln, LinearLayout.LayoutParams(WRAP, WRAP))
        val pill = TextView(this)
        pill.textSize = 12f
        pill.typeface = Typeface.DEFAULT_BOLD
        pill.letterSpacing = 0.06f
        pill.setPadding(dp(12), dp(5), dp(12), dp(5))
        info.addView(pill, LinearLayout.LayoutParams(WRAP, WRAP))
        heroPill = pill
        updatePill()
        heroBody.addView(info, LinearLayout.LayoutParams(dp(200), WRAP))

        val mid = LinearLayout(this)
        mid.gravity = Gravity.CENTER
        mid.addView(teamCol(m.homeName, m.homeLogo), LinearLayout.LayoutParams(0, WRAP, 1f))
        mid.addView(centerBlock(m), LinearLayout.LayoutParams(dp(170), WRAP))
        mid.addView(teamCol(m.awayName, m.awayLogo), LinearLayout.LayoutParams(0, WRAP, 1f))
        heroBody.addView(mid, LinearLayout.LayoutParams(0, WRAP, 1f))
    }

    private fun bindEmptyHero() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        val t = TextView(this)
        t.text = "SIN PARTIDOS PRÓXIMOS"
        t.textSize = 26f
        t.typeface = Typeface.DEFAULT_BOLD
        t.letterSpacing = 0.1f
        t.setTextColor(Color.WHITE)
        box.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
        val s = TextView(this)
        s.text = "Cuando haya partido, aquí aparecerá el anuncio"
        s.textSize = 14f
        s.setTextColor(0xFF8A94B5.toInt())
        s.setPadding(0, dp(6), 0, 0)
        box.addView(s, LinearLayout.LayoutParams(WRAP, WRAP))
        heroBody.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun teamCol(name: String, logo: String): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        val img = ImageView(this)
        img.scaleType = ImageView.ScaleType.FIT_CENTER
        col.addView(img, LinearLayout.LayoutParams(dp(88), dp(88)))
        Images.load(logo, img)
        val n = TextView(this)
        n.text = name
        n.textSize = 20f
        n.typeface = Typeface.DEFAULT_BOLD
        n.setTextColor(Color.WHITE)
        n.maxLines = 1
        n.ellipsize = TextUtils.TruncateAt.END
        n.gravity = Gravity.CENTER
        n.setShadowLayer(6f, 0f, 2f, 0xAA000000.toInt())
        val nlp = LinearLayout.LayoutParams(MATCH, WRAP)
        nlp.topMargin = dp(8)
        col.addView(n, nlp)
        return col
    }

    private fun centerBlock(m: Match): View {
        val b = LinearLayout(this)
        b.orientation = LinearLayout.VERTICAL
        b.gravity = Gravity.CENTER_HORIZONTAL
        val cap = TextView(this)
        cap.textSize = 12f
        cap.typeface = Typeface.DEFAULT_BOLD
        cap.letterSpacing = 0.15f
        cap.setTextColor(0xFFC8D0E8.toInt())
        val big = TextView(this)
        big.textSize = 46f
        big.typeface = Typeface.DEFAULT_BOLD
        big.setTextColor(Color.WHITE)
        big.setShadowLayer(8f, 0f, 3f, 0xAA000000.toInt())
        when (m.state) {
            "pre" -> {
                cap.text = dayWord(m.startMs)
                big.text = SimpleDateFormat("HH:mm", Locale.US).format(Date(m.startMs))
            }
            "in" -> {
                cap.text = "MARCADOR"
                big.text = "${m.homeScore} - ${m.awayScore}"
            }
            else -> {
                cap.text = "RESULTADO"
                big.text = if (m.detail == "FINAL") "${m.homeScore} - ${m.awayScore}" else "VS"
            }
        }
        b.addView(cap, LinearLayout.LayoutParams(WRAP, WRAP))
        b.addView(big, LinearLayout.LayoutParams(WRAP, WRAP))
        return b
    }

    private fun updatePill() {
        val m = featured ?: return
        val tv = heroPill ?: return
        val bg = GradientDrawable()
        bg.cornerRadius = dp(14).toFloat()
        when (m.state) {
            "in" -> { tv.text = "● EN VIVO  ${m.detail}"; bg.setColor(0xFFE5243B.toInt()) }
            "post" -> { tv.text = m.detail; bg.setColor(0x33FFFFFF) }
            else -> { tv.text = countdown(m.startMs); bg.setColor(0x33FFFFFF) }
        }
        tv.setTextColor(Color.WHITE)
        tv.background = bg
    }

    private fun countdown(ms: Long): String {
        val mins = (ms - System.currentTimeMillis()) / 60000L
        if (mins < 0) return "POR COMENZAR"
        if (mins <= 360) {
            val h = mins / 60
            val mm = mins % 60
            return if (h > 0) "EN $h H $mm MIN" else "EN $mm MIN"
        }
        return whenLabel(ms).uppercase()
    }

    private fun dayWord(ms: Long): String = when (startOfDayDiff(ms)) {
        0 -> "HOY"
        1 -> "MAÑANA"
        else -> SimpleDateFormat("EEE d MMM", Locale("es", "MX")).format(Date(ms)).uppercase()
    }

    private fun startOfDayDiff(ms: Long): Int =
        Math.round((startOfDay(ms) - startOfDay(System.currentTimeMillis())) / 86400000.0).toInt()

    private fun whenLabel(ms: Long): String {
        val loc = Locale("es", "MX")
        val hm = SimpleDateFormat("HH:mm", loc).format(Date(ms))
        return when (startOfDayDiff(ms)) {
            0 -> "Hoy $hm"
            1 -> "Mañana $hm"
            else -> SimpleDateFormat("EEE d HH:mm", loc).format(Date(ms)).replaceFirstChar { it.uppercase() }
        }
    }

    // ---------- Tarjetas ----------

    private fun teamRow(name: String, logo: String, score: String): View {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(8), 0, 0)
        val img = ImageView(this)
        img.scaleType = ImageView.ScaleType.FIT_CENTER
        r.addView(img, LinearLayout.LayoutParams(dp(34), dp(34)))
        Images.load(logo, img)
        val n = TextView(this)
        n.text = name
        n.setTextColor(Color.WHITE)
        n.textSize = 15f
        n.maxLines = 1
        n.ellipsize = TextUtils.TruncateAt.END
        val nlp = LinearLayout.LayoutParams(0, WRAP, 1f)
        nlp.marginStart = dp(10)
        r.addView(n, nlp)
        val s = TextView(this)
        s.text = score
        s.setTextColor(Color.WHITE)
        s.textSize = 20f
        s.typeface = Typeface.DEFAULT_BOLD
        r.addView(s, LinearLayout.LayoutParams(WRAP, WRAP))
        return r
    }

    private fun card(m: Match): View {
        val lg = Leagues.byId(m.leagueId)
        val color = lg?.color ?: 0xFF8A94B5.toInt()
        val soft = (color and 0x00FFFFFF) or 0x55000000
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(16), dp(12), dp(16), dp(14))
        c.isFocusable = true
        c.isClickable = true
        val lp = LinearLayout.LayoutParams(dp(250), WRAP)
        lp.marginEnd = dp(14)
        c.layoutParams = lp
        val art = ArtDrawable(m.leagueId, dp(14).toFloat(), false)
        val border = GradientDrawable()
        border.cornerRadius = dp(14).toFloat()
        border.setColor(Color.TRANSPARENT)
        border.setStroke(dp(1), soft)
        c.background = LayerDrawable(arrayOf<Drawable>(art, border))
        c.setOnFocusChangeListener { _, f ->
            if (f) border.setStroke(dp(3), Color.WHITE) else border.setStroke(dp(1), soft)
            val s = if (f) 1.05f else 1f
            c.animate().scaleX(s).scaleY(s).setDuration(120).start()
        }

        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        val lgi = ImageView(this)
        lgi.scaleType = ImageView.ScaleType.FIT_CENTER
        top.addView(lgi, LinearLayout.LayoutParams(dp(18), dp(18)))
        Images.loadLeague(this, m.leagueId, lgi)
        val lgT = TextView(this)
        lgT.text = lg?.short ?: ""
        lgT.setTextColor(Color.WHITE)
        lgT.textSize = 11f
        lgT.letterSpacing = 0.1f
        lgT.typeface = Typeface.DEFAULT_BOLD
        val llp = LinearLayout.LayoutParams(0, WRAP, 1f)
        llp.marginStart = dp(6)
        top.addView(lgT, llp)
        val st = TextView(this)
        st.textSize = 12f
        st.typeface = Typeface.DEFAULT_BOLD
        when (m.state) {
            "in" -> { st.text = "● EN VIVO  ${m.detail}"; st.setTextColor(0xFFFF6B7A.toInt()) }
            "post" -> { st.text = m.detail; st.setTextColor(0xFFC8D0E8.toInt()) }
            else -> { st.text = whenLabel(m.startMs); st.setTextColor(Color.WHITE) }
        }
        top.addView(st, LinearLayout.LayoutParams(WRAP, WRAP))
        c.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))
        val pre = m.state == "pre"
        c.addView(teamRow(m.homeName, m.homeLogo, if (pre) "" else m.homeScore), LinearLayout.LayoutParams(MATCH, WRAP))
        c.addView(teamRow(m.awayName, m.awayLogo, if (pre) "" else m.awayScore), LinearLayout.LayoutParams(MATCH, WRAP))
        return c
    }

    private fun renderCards() {
        var fi = -1
        for (i in 0 until cardsRow.childCount) if (cardsRow.getChildAt(i).isFocused) fi = i
        cardsRow.removeAllViews()
        val list = matches.filter { filter == null || it.leagueId == filter }
        if (list.isEmpty()) {
            val t = TextView(this)
            t.text = "Sin partidos próximos en esta competición"
            t.setTextColor(0xFF8A94B5.toInt())
            t.textSize = 16f
            t.setPadding(dp(4), dp(40), 0, dp(40))
            cardsRow.addView(t)
            return
        }
        for (m in list) cardsRow.addView(card(m))
        if (fi >= 0 && fi < cardsRow.childCount) cardsRow.getChildAt(fi).requestFocus()
    }

    // ---------- Apps ----------

    private fun loadApps(): List<AppItem> {
        val pm = packageManager
        val seen = HashSet<String>()
        val list = ArrayList<AppItem>()
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val i = Intent(Intent.ACTION_MAIN).addCategory(cat)
            for (ri in pm.queryIntentActivities(i, 0)) {
                val p = ri.activityInfo.packageName
                if (p == packageName || p == "com.google.android.tvlauncher") continue
                if (!seen.add(p)) continue
                val launch = pm.getLeanbackLaunchIntentForPackage(p) ?: pm.getLaunchIntentForPackage(p) ?: continue
                list.add(AppItem(p, ri.loadLabel(pm).toString(), ri.loadIcon(pm), launch))
            }
        }
        return list.sortedWith(
            compareBy<AppItem>(
                { val ix = footballPkgs.indexOf(it.pkg); if (ix < 0) 999 else ix },
                { it.label.lowercase() }
            )
        )
    }

    private fun renderApps() {
        appsRow.removeAllViews()
        for (a in loadApps()) {
            val v = LinearLayout(this)
            v.orientation = LinearLayout.VERTICAL
            v.gravity = Gravity.CENTER_HORIZONTAL
            v.setPadding(dp(8), dp(10), dp(8), dp(8))
            v.isFocusable = true
            v.isClickable = true
            val lp = LinearLayout.LayoutParams(dp(100), WRAP)
            lp.marginEnd = dp(10)
            v.layoutParams = lp
            val ic = ImageView(this)
            ic.setImageDrawable(a.icon)
            v.addView(ic, LinearLayout.LayoutParams(dp(52), dp(52)))
            val t = TextView(this)
            t.text = a.label
            t.textSize = 11f
            t.gravity = Gravity.CENTER
            t.maxLines = 1
            t.ellipsize = TextUtils.TruncateAt.END
            t.setTextColor(0xFFC8D0E8.toInt())
            t.setPadding(0, dp(6), 0, 0)
            v.addView(t, LinearLayout.LayoutParams(MATCH, WRAP))
            fun bg(f: Boolean) {
                val g = GradientDrawable()
                g.cornerRadius = dp(14).toFloat()
                g.setColor(if (f) 0x33FFFFFF else 0x14FFFFFF)
                if (f) g.setStroke(dp(3), Color.WHITE)
                v.background = g
            }
            bg(false)
            v.setOnFocusChangeListener { _, f ->
                bg(f)
                val s = if (f) 1.08f else 1f
                v.animate().scaleX(s).scaleY(s).setDuration(120).start()
            }
            v.setOnClickListener {
                try { startActivity(a.intent) } catch (e: Exception) { }
            }
            appsRow.addView(v)
        }
    }

    // ---------- Datos ----------

    private fun refresh() {
        if (!busy.compareAndSet(false, true)) return
        io.execute {
            val r = try { Api.fetchAll() } catch (e: Exception) { null }
            ui.post {
                busy.set(false)
                if (r == null || r.ok == 0) {
                    statusText.text = "Sin conexión · datos guardados"
                } else {
                    val sig = r.matches.joinToString("|") { "${it.leagueId}${it.id}${it.state}${it.homeScore}${it.awayScore}${it.detail}" } + Api.leagueLogos.size
                    if (sig != lastSig) {
                        lastSig = sig
                        matches = r.matches
                        saveCache()
                        bindHero()
                        renderCards()
                    }
                    val hm = SimpleDateFormat("HH:mm", Locale.US).format(Date())
                    var s = "Actualizado $hm"
                    if (r.failed.isNotEmpty()) s += " · sin datos: " + r.failed.joinToString(", ")
                    statusText.text = s
                }
            }
        }
    }

    private fun saveCache() {
        try {
            val a = JSONArray()
            for (m in matches) a.put(m.toJson())
            val l = JSONObject()
            for ((k, v) in Api.leagueLogos) l.put(k, v)
            getSharedPreferences("c", MODE_PRIVATE).edit()
                .putString("m", a.toString())
                .putString("l", l.toString())
                .apply()
        } catch (e: Exception) { }
    }

    private fun loadCache(): List<Match> {
        try {
            val sp = getSharedPreferences("c", MODE_PRIVATE)
            val ls = sp.getString("l", null)
            if (ls != null) {
                val lo = JSONObject(ls)
                for (k in lo.keys()) Api.leagueLogos[k] = lo.getString(k)
            }
            val s = sp.getString("m", null) ?: return emptyList()
            val a = JSONArray(s)
            val now = System.currentTimeMillis()
            val today = startOfDay(now)
            val out = ArrayList<Match>()
            for (i in 0 until a.length()) {
                val m = Match.fromJson(a.getJSONObject(i))
                if (m.startMs < today) continue
                if (m.state == "in" && now - m.startMs > 3 * 3600 * 1000L) continue
                out.add(m)
            }
            return out
        } catch (e: Exception) {
            return emptyList()
        }
    }
}
