package com.futbol.launcher

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class AppItem(val pkg: String, val label: String, val icon: Drawable, val intent: Intent)

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private var matches: List<Match> = emptyList()
    private var filter: String? = null
    private var lastSig = ""
    private val chips = ArrayList<Pair<String?, TextView>>()
    private lateinit var chipsRow: LinearLayout
    private lateinit var cardsRow: LinearLayout
    private lateinit var appsRow: LinearLayout
    private lateinit var statusText: TextView

    // Apps de futbol que aparecen primero en la fila de apps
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

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Images.init(this)
        window.setBackgroundDrawable(ColorDrawable(0xFF0B1020.toInt()))
        matches = loadCache()
        setContentView(buildUi())
        renderCards()
    }

    override fun onResume() {
        super.onResume()
        renderApps()
        ui.removeCallbacks(refresher)
        ui.post(refresher)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(refresher)
    }

    // Es un launcher: el boton Atras no debe cerrarlo
    @Deprecated("Launcher")
    override fun onBackPressed() {}

    // ---------- Interfaz ----------

    private fun label(text: String): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = 12f
        t.typeface = Typeface.DEFAULT_BOLD
        t.setTextColor(0xFF6F7A9C.toInt())
        t.letterSpacing = 0.15f
        return t
    }

    private fun hsv(inner: LinearLayout): HorizontalScrollView {
        val s = HorizontalScrollView(this)
        s.isHorizontalScrollBarEnabled = false
        s.clipChildren = false
        s.clipToPadding = false
        s.setPadding(0, dp(8), 0, dp(8))
        inner.clipChildren = false
        s.addView(inner)
        return s
    }

    private fun buildUi(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(48), dp(24), dp(48), dp(16))

        val header = LinearLayout(this)
        header.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(this)
        title.text = "FÚTBOL"
        title.textSize = 28f
        title.typeface = Typeface.DEFAULT_BOLD
        title.setTextColor(Color.WHITE)
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        statusText = TextView(this)
        statusText.text = "Cargando..."
        statusText.textSize = 12f
        statusText.setTextColor(0xFF6F7A9C.toInt())
        val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        slp.marginEnd = dp(24)
        header.addView(statusText, slp)
        val clock = TextClock(this)
        clock.format24Hour = "HH:mm"
        clock.format12Hour = "HH:mm"
        clock.textSize = 26f
        clock.setTextColor(Color.WHITE)
        header.addView(clock)
        root.addView(header)

        chipsRow = LinearLayout(this)
        addChip("Todas", null)
        for (l in Leagues.all) addChip(l.short, l.id)
        val chipsScroll = hsv(chipsRow)
        val clp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        clp.topMargin = dp(8)
        root.addView(chipsScroll, clp)

        val l1 = label("PARTIDOS")
        val l1p = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        l1p.topMargin = dp(14)
        root.addView(l1, l1p)
        cardsRow = LinearLayout(this)
        root.addView(hsv(cardsRow))

        val l2 = label("MIS APPS")
        val l2p = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        l2p.topMargin = dp(14)
        root.addView(l2, l2p)
        appsRow = LinearLayout(this)
        root.addView(hsv(appsRow))

        return root
    }

    private fun styleChip(tv: TextView, id: String?, focused: Boolean) {
        val sel = filter == id
        val color = if (id == null) Color.WHITE else (Leagues.byId(id)?.color ?: Color.WHITE)
        val bg = GradientDrawable()
        bg.cornerRadius = dp(20).toFloat()
        bg.setColor(if (sel) color else 0xFF1B2440.toInt())
        if (focused) bg.setStroke(dp(3), Color.WHITE)
        tv.background = bg
        tv.setTextColor(if (sel) Color.BLACK else 0xFFC8D0E8.toInt())
    }

    private fun addChip(text: String, id: String?) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 14f
        tv.typeface = Typeface.DEFAULT_BOLD
        tv.setPadding(dp(18), dp(8), dp(18), dp(8))
        tv.isFocusable = true
        tv.isClickable = true
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.marginEnd = dp(10)
        tv.layoutParams = lp
        tv.setOnFocusChangeListener { _, f -> styleChip(tv, id, f) }
        tv.setOnClickListener {
            filter = id
            for (c in chips) styleChip(c.second, c.first, c.second.isFocused)
            renderCards()
        }
        chips.add(Pair(id, tv))
        chipsRow.addView(tv)
        styleChip(tv, id, false)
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
        val nlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        nlp.marginStart = dp(10)
        r.addView(n, nlp)
        val s = TextView(this)
        s.text = score
        s.setTextColor(Color.WHITE)
        s.textSize = 20f
        s.typeface = Typeface.DEFAULT_BOLD
        r.addView(s)
        return r
    }

    private fun card(m: Match): View {
        val lg = Leagues.byId(m.leagueId)
        val color = lg?.color ?: 0xFF8A94B5.toInt()
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(16), dp(12), dp(16), dp(14))
        c.isFocusable = true
        c.isClickable = true
        val lp = LinearLayout.LayoutParams(dp(250), ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.marginEnd = dp(14)
        c.layoutParams = lp

        fun bg(f: Boolean) {
            val g = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF1A2342.toInt(), 0xFF0F162E.toInt())
            )
            g.cornerRadius = dp(14).toFloat()
            g.setStroke(dp(if (f) 3 else 1), if (f) Color.WHITE else ((color and 0x00FFFFFF) or 0x66000000))
            c.background = g
        }
        bg(false)
        c.setOnFocusChangeListener { _, f ->
            bg(f)
            val s = if (f) 1.05f else 1f
            c.animate().scaleX(s).scaleY(s).setDuration(120).start()
        }

        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        val lgT = TextView(this)
        lgT.text = lg?.short ?: ""
        lgT.setTextColor(color)
        lgT.textSize = 12f
        lgT.typeface = Typeface.DEFAULT_BOLD
        top.addView(lgT, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val st = TextView(this)
        st.textSize = 12f
        st.typeface = Typeface.DEFAULT_BOLD
        when (m.state) {
            "in" -> { st.text = "● EN VIVO  ${m.detail}"; st.setTextColor(0xFFFF4B4B.toInt()) }
            "post" -> { st.text = m.detail; st.setTextColor(0xFF8A94B5.toInt()) }
            else -> { st.text = whenLabel(m.startMs); st.setTextColor(0xFFC8D0E8.toInt()) }
        }
        top.addView(st)
        c.addView(top)
        val pre = m.state == "pre"
        c.addView(teamRow(m.homeName, m.homeLogo, if (pre) "" else m.homeScore))
        c.addView(teamRow(m.awayName, m.awayLogo, if (pre) "" else m.awayScore))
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
            v.setPadding(dp(8), dp(8), dp(8), dp(8))
            v.isFocusable = true
            v.isClickable = true
            val lp = LinearLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.marginEnd = dp(10)
            v.layoutParams = lp
            val ic = ImageView(this)
            ic.setImageDrawable(a.icon)
            v.addView(ic, LinearLayout.LayoutParams(dp(56), dp(56)))
            val t = TextView(this)
            t.text = a.label
            t.textSize = 11f
            t.gravity = Gravity.CENTER
            t.maxLines = 1
            t.ellipsize = TextUtils.TruncateAt.END
            t.setTextColor(0xFFC8D0E8.toInt())
            t.setPadding(0, dp(6), 0, 0)
            v.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            fun bg(f: Boolean) {
                val g = GradientDrawable()
                g.cornerRadius = dp(12).toFloat()
                g.setColor(if (f) 0xFF1F2A52.toInt() else Color.TRANSPARENT)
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
                    val sig = r.matches.joinToString("|") { "${it.leagueId}${it.id}${it.state}${it.homeScore}${it.awayScore}${it.detail}" }
                    if (sig != lastSig) {
                        lastSig = sig
                        matches = r.matches
                        saveCache()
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
            getSharedPreferences("c", MODE_PRIVATE).edit().putString("m", a.toString()).apply()
        } catch (e: Exception) { }
    }

    private fun loadCache(): List<Match> {
        try {
            val s = getSharedPreferences("c", MODE_PRIVATE).getString("m", null) ?: return emptyList()
            val a = JSONArray(s)
            val now = System.currentTimeMillis()
            val today = startOfDay(now)
            val out = ArrayList<Match>()
            for (i in 0 until a.length()) {
                val m = Match.fromJson(a.getJSONObject(i) as JSONObject)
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
