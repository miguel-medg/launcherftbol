package com.futbol.launcher

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class League(val id: String, val slug: String, val name: String, val short: String, val color: Int)

object Leagues {
    // El orden de la lista es la prioridad
    val all = listOf(
        League("ligamx", "mex.1", "Liga MX", "LIGA MX", 0xFF2ECC71.toInt()),
        League("champions", "uefa.champions", "UEFA Champions League", "CHAMPIONS", 0xFF3D7BFF.toInt()),
        League("libertadores", "conmebol.libertadores", "Copa Libertadores", "LIBERTADORES", 0xFFF1C40F.toInt()),
        League("premier", "eng.1", "Premier League", "PREMIER", 0xFFB44CFF.toInt()),
        League("laliga", "esp.1", "LaLiga", "LA LIGA", 0xFFFF4B4B.toInt()),
        League("concacaf", "concacaf.champions", "Concacaf Champions Cup", "CONCACAF", 0xFF2FA8FF.toInt())
    )
    fun byId(id: String): League? = all.firstOrNull { it.id == id }
}

data class Match(
    val id: String, val leagueId: String, val startMs: Long, val state: String, val detail: String,
    val homeName: String, val homeLogo: String, val homeScore: String,
    val awayName: String, val awayLogo: String, val awayScore: String
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("lg", leagueId).put("t", startMs).put("s", state).put("d", detail)
        .put("hn", homeName).put("hl", homeLogo).put("hs", homeScore)
        .put("an", awayName).put("al", awayLogo).put("as", awayScore)

    companion object {
        fun fromJson(o: JSONObject) = Match(
            o.getString("id"), o.getString("lg"), o.getLong("t"), o.getString("s"), o.getString("d"),
            o.getString("hn"), o.getString("hl"), o.getString("hs"),
            o.getString("an"), o.getString("al"), o.getString("as")
        )
    }
}

fun startOfDay(ms: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = ms
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

class FetchResult(val matches: List<Match>, val ok: Int, val failed: List<String>)

object Api {
    val leagueLogos = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun grabLogo(root: JSONObject, leagueId: String) {
        val logos = root.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("logos") ?: return
        var first = ""
        var dark = ""
        for (i in 0 until logos.length()) {
            val l = logos.getJSONObject(i)
            val href = l.optString("href", "")
            if (first.isEmpty()) first = href
            val rel = l.optJSONArray("rel")
            if (rel != null) for (k in 0 until rel.length()) if (rel.optString(k) == "dark") dark = href
        }
        val u = if (dark.isNotEmpty()) dark else first
        if (u.isNotEmpty()) leagueLogos[leagueId] = u
    }

    private fun http(url: String): String? {
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.setRequestProperty("User-Agent", "Mozilla/5.0")
            if (c.responseCode != 200) {
                c.disconnect(); null
            } else {
                val s = c.inputStream.bufferedReader().use { it.readText() }
                c.disconnect(); s
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun parseDate(s: String): Long {
        for (p in listOf("yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'")) {
            try {
                val f = SimpleDateFormat(p, Locale.US)
                f.timeZone = TimeZone.getTimeZone("UTC")
                return f.parse(s)!!.time
            } catch (e: Exception) { }
        }
        return 0L
    }

    private fun teamName(t: JSONObject?): String {
        if (t == null) return "?"
        val s = t.optString("shortDisplayName", "")
        return if (s.isNotEmpty()) s else t.optString("displayName", "?")
    }

    private fun parse(json: String, leagueId: String): List<Match> {
        val out = ArrayList<Match>()
        val root = JSONObject(json)
        grabLogo(root, leagueId)
        val events = root.optJSONArray("events") ?: return out
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            val comp = e.optJSONArray("competitions")?.optJSONObject(0) ?: continue
            val cs = comp.optJSONArray("competitors") ?: continue
            var home: JSONObject? = null
            var away: JSONObject? = null
            for (k in 0 until cs.length()) {
                val c = cs.getJSONObject(k)
                if (c.optString("homeAway") == "home") home = c else away = c
            }
            if (home == null || away == null) continue
            val typ = e.optJSONObject("status")?.optJSONObject("type")
            var state = typ?.optString("state", "pre") ?: "pre"
            val tname = typ?.optString("name", "") ?: ""
            var detail = ""
            if (tname.contains("POSTPONED") || tname.contains("CANCELED")) {
                state = "post"
                detail = if (tname.contains("POSTPONED")) "PREPUESTO" else "CANCELADO"
            } else if (state == "in") {
                detail = typ?.optString("shortDetail", "") ?: ""
            } else if (state == "post") {
                detail = "FINAL"
            }
            val ht = home.optJSONObject("team")
            val at = away.optJSONObject("team")
            out.add(
                Match(
                    e.optString("id"), leagueId, parseDate(e.optString("date")), state, detail,
                    teamName(ht), ht?.optString("logo", "") ?: "", home.optString("score", ""),
                    teamName(at), at?.optString("logo", "") ?: "", away.optString("score", "")
                )
            )
        }
        return out
    }

    fun sortMatches(l: List<Match>): List<Match> = l.sortedWith(
        compareBy<Match>(
            { when (it.state) { "in" -> 0; "pre" -> 1; else -> 2 } },
            { if (it.state == "post") -it.startMs else it.startMs },
            { m -> Leagues.all.indexOfFirst { it.id == m.leagueId } }
        )
    )

    fun fetchAll(): FetchResult {
        val df = SimpleDateFormat("yyyyMMdd", Locale.US)
        val pool = Executors.newFixedThreadPool(4)
        val tasks = ArrayList<Callable<Triple<String, Boolean, List<Match>>>>()
        for (lg in Leagues.all) {
            for (off in -1..2) {
                val cal = Calendar.getInstance()
                cal.add(Calendar.DAY_OF_YEAR, off)
                val day = df.format(cal.time)
                tasks.add(Callable<Triple<String, Boolean, List<Match>>> {
                    val body = http("https://site.api.espn.com/apis/site/v2/sports/soccer/${lg.slug}/scoreboard?dates=$day")
                    if (body == null) Triple(lg.id, false, emptyList<Match>())
                    else Triple(lg.id, true, try { parse(body, lg.id) } catch (e: Exception) { emptyList<Match>() })
                })
            }
        }
        val results = pool.invokeAll(tasks)
        pool.shutdown()
        val okByLeague = HashMap<String, Int>()
        val all = LinkedHashMap<String, Match>()
        var ok = 0
        for (f in results) {
            val (id, good, list) = f.get()
            if (good) { ok++; okByLeague[id] = (okByLeague[id] ?: 0) + 1 }
            for (m in list) all[m.leagueId + m.id] = m
        }
        val failed = Leagues.all.filter { (okByLeague[it.id] ?: 0) == 0 }.map { it.short }
        val today = startOfDay(System.currentTimeMillis())
        val kept = all.values.filter { it.state == "in" || it.startMs >= today }
        return FetchResult(sortMatches(kept), ok, failed)
    }
}
