package com.futbol.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object Images {
    private val cache = LruCache<String, Bitmap>(80)
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private var dir: File? = null

    fun init(ctx: Context) {
        val d = File(ctx.cacheDir, "img")
        d.mkdirs()
        dir = d
    }

    fun load(url: String, view: ImageView) {
        view.setImageDrawable(null)
        if (url.isEmpty()) return
        view.tag = url
        val hit = cache.get(url)
        if (hit != null) { view.setImageBitmap(hit); return }
        pool.execute {
            val bmp = fetch(url)
            if (bmp != null) {
                cache.put(url, bmp)
                main.post { if (view.tag == url) view.setImageBitmap(bmp) }
            }
        }
    }

    /** Logo de competicion: primero assets/logos/<id>.png, si no, el que publica ESPN. */
    fun loadLeague(ctx: Context, id: String, view: ImageView) {
        view.setImageDrawable(null)
        val key = "L:$id"
        view.tag = key
        val hit = cache.get(key)
        if (hit != null) { view.setImageBitmap(hit); return }
        val app = ctx.applicationContext
        pool.execute {
            var bmp: Bitmap? = null
            try {
                app.assets.open("logos/$id.png").use { bmp = decode(it.readBytes()) }
            } catch (e: Exception) { }
            if (bmp == null) {
                val u = Api.leagueLogos[id]
                if (u != null) bmp = fetch(u)
            }
            val b = bmp
            if (b != null) {
                cache.put(key, b)
                main.post { if (view.tag == key) view.setImageBitmap(b) }
            }
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1
        while (o.outWidth / (s * 2) >= 128) s *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = s
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2)
    }

    private fun fetch(url: String): Bitmap? {
        return try {
            val f = File(dir, Integer.toHexString(url.hashCode()))
            val bytes: ByteArray = if (f.exists() && f.length() > 0) {
                f.readBytes()
            } else {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 10000
                c.setRequestProperty("User-Agent", "Mozilla/5.0")
                val b = c.inputStream.use { it.readBytes() }
                c.disconnect()
                f.writeBytes(b)
                b
            }
            decode(bytes)
        } catch (e: Exception) {
            null
        }
    }
}
