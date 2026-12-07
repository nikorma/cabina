package com.niko.cabina

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import java.io.DataInputStream
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Mappa del mondo completamente offline (confini Natural Earth 1:50m + città principali),
 * in proiezione di Mercatore, con zoom/spostamento, posizione GPS, traccia e marcatori.
 */
class WorldMapView(ctx: Context, private val interactive: Boolean = true) : View(ctx) {

    class City(val names: List<String>, val lat: Double, val lon: Double, val capital: Boolean, val pop: Int, val countryIdx: Int) {
        /** Nome nella lingua dell'app. */
        val name get() = names.getOrElse(L.idx) { names[0] }
        val country get() = countryName(countryIdx)
    }
    data class Marker(val lat: Double, val lon: Double, val label: String, val color: Int)

    /** Contorno di una terra: coppie (lon, mercY) + riquadro per scartare ciò che è fuori schermo. */
    private class Ring(val country: Int, val pts: FloatArray, val minX: Float, val maxX: Float, val minY: Float, val maxY: Float)

    companion object {
        private var rings: List<Ring>? = null
        private var countryNames: List<List<String>> = emptyList()

        fun countryName(i: Int): String = countryNames.getOrNull(i)?.let { n -> n.getOrElse(L.idx) { n[0] } } ?: ""
        var cities: List<City> = emptyList()
            private set

        fun mercY(lat: Double): Double {
            val l = lat.coerceIn(-85.0, 85.0)
            return Math.toDegrees(ln(tan(PI / 4 + Math.toRadians(l) / 2)))
        }

        fun latFromMerc(y: Double): Double = Math.toDegrees(2 * atan(exp(Math.toRadians(y))) - PI / 2)

        /** Distanza in km (haversine). */
        fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                    cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
            return 6371.0 * 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
        }

        fun nearestCity(lat: Double, lon: Double): Pair<City, Double>? {
            var best: City? = null
            var bestD = Double.MAX_VALUE
            for (c in cities) {
                val d = distanceKm(lat, lon, c.lat, c.lon)
                if (d < bestD) { bestD = d; best = c }
            }
            return best?.let { it to bestD }
        }

        /** Nome (in italiano) del paese sotto il punto, o null se sei sopra il mare. */
        fun countryAt(lat: Double, lon: Double): String? {
            val all = rings ?: return null
            val x = lon.toFloat(); val y = mercY(lat).toFloat()
            for (r in all) {
                if (x < r.minX || x > r.maxX || y < r.minY || y > r.maxY) continue
                val p = r.pts; var inside = false
                var j = p.size - 2; var i = 0
                while (i < p.size) {
                    val xi = p[i]; val yi = p[i + 1]; val xj = p[j]; val yj = p[j + 1]
                    if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
                    j = i; i += 2
                }
                if (inside) return countryName(r.country)
            }
            return null
        }

        /** Punti intermedi lungo la rotta più breve (ortodromia). */
        fun greatCircle(lat1: Double, lon1: Double, lat2: Double, lon2: Double, n: Int = 64): List<DoubleArray> {
            val p1 = Math.toRadians(lat1); val l1 = Math.toRadians(lon1)
            val p2 = Math.toRadians(lat2); val l2 = Math.toRadians(lon2)
            val d = distanceKm(lat1, lon1, lat2, lon2) / 6371.0
            if (d < 1e-6) return listOf(doubleArrayOf(lat1, lon1), doubleArrayOf(lat2, lon2))
            return (0..n).map { k ->
                val f = k.toDouble() / n
                val a = sin((1 - f) * d) / sin(d); val b = sin(f * d) / sin(d)
                val x = a * cos(p1) * cos(l1) + b * cos(p2) * cos(l2)
                val y = a * cos(p1) * sin(l1) + b * cos(p2) * sin(l2)
                val z = a * sin(p1) + b * sin(p2)
                doubleArrayOf(Math.toDegrees(kotlin.math.atan2(z, sqrt(x * x + y * y))), Math.toDegrees(kotlin.math.atan2(y, x)))
            }
        }

        @Synchronized
        fun load(ctx: Context) {
            if (rings != null) return
            val list = ArrayList<Ring>()
            val names = ArrayList<List<String>>()
            DataInputStream(ctx.assets.open("world.bin").buffered()).use { inp ->
                val nc = inp.readInt()
                repeat(nc) {
                    val len = inp.readUnsignedShort()
                    val b = ByteArray(len); inp.readFully(b)
                    names += String(b, Charsets.UTF_8).split("|")
                }
                val n = inp.readInt()
                repeat(n) {
                    val country = inp.readShort().toInt()
                    val count = inp.readInt()
                    val pts = FloatArray(count * 2)
                    var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
                    var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
                    for (i in 0 until count) {
                        val lon = inp.readShort() / 100f
                        val lat = inp.readShort() / 100.0
                        val y = mercY(lat).toFloat()
                        pts[i * 2] = lon; pts[i * 2 + 1] = y
                        minX = min(minX, lon); maxX = max(maxX, lon)
                        minY = min(minY, y); maxY = max(maxY, y)
                    }
                    list += Ring(country, pts, minX, maxX, minY, maxY)
                }
            }
            rings = list
            countryNames = names
            cities = ctx.assets.open("cities.txt").bufferedReader(Charsets.UTF_8).readLines().mapNotNull { line ->
                val p = line.split("|")
                if (p.size < 6) null
                else City(p[0].split(";"), p[1].toDouble(), p[2].toDouble(), p[3] == "1", p[4].toDoubleOrNull()?.toInt() ?: 0, p[5].toIntOrNull() ?: -1)
            }
        }
    }

    // --- stato della vista
    private val density = resources.displayMetrics.density
    private var cX = 11.34                    // longitudine al centro
    private var cY = mercY(44.49)             // mercY al centro
    var scale = 6f * density                  // pixel per grado
        private set
    var followMe = true

    var me: DoubleArray? = null               // lat, lon, rotta (NaN se assente)
    var track: List<DoubleArray> = emptyList()
    var markers: List<Marker> = emptyList()
    var destination: Marker? = null
    var showCities = true
    var onTap: ((Double, Double) -> Unit)? = null
    /** Linee da disegnare: lat1, lon1, lat2, lon2 (es. distanza tra tentativo e risposta). */
    var lines: List<DoubleArray> = emptyList()
    /** Marcatore speciale (es. la città da indovinare). */
    var target: Marker? = null
    private val startTime = System.currentTimeMillis()
    var route: List<DoubleArray> = emptyList()

    init { load(ctx) }

    fun centerOn(lat: Double, lon: Double, newScale: Float? = null) {
        cX = lon; cY = mercY(lat)
        if (newScale != null) scale = newScale
        invalidate()
    }

    // --- disegno
    private val sea = Color.parseColor("#0A1F36")
    private val landFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E3554"); style = Paint.Style.FILL }
    private val landStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3F6290"); style = Paint.Style.STROKE; strokeWidth = 0.8f * density
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14FFFFFF"); strokeWidth = 1f * density
    }
    private val cityDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFD27A") }
    private val cityText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D6E4F5"); textSize = 11f * density
    }
    private val cityHalo = Paint(cityText).apply {
        color = Color.parseColor("#0A1F36"); style = Paint.Style.STROKE; strokeWidth = 3f * density
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F2A900"); style = Paint.Style.STROKE; strokeWidth = 3f * density
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B388FF"); style = Paint.Style.STROKE; strokeWidth = 2.5f * density
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(10 * density, 7 * density), 0f)
    }
    private val meFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#29B6F6") }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#AAFFFFFF"); style = Paint.Style.STROKE; strokeWidth = 2f * density
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(6 * density, 5 * density), 0f)
    }
    private val planePath = Path()
    private val planeOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0A1F36"); style = Paint.Style.STROKE; strokeWidth = 3f; strokeJoin = Paint.Join.ROUND
    }
    private val meRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 3f * density
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markerText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 12f * density; typeface = Typeface.DEFAULT_BOLD
    }
    private val path = Path()

    private fun sx(lon: Double, off: Double = 0.0) = ((lon + off - cX) * scale + width / 2).toFloat()
    private fun sy(my: Double) = (height / 2 - (my - cY) * scale).toFloat()

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(sea)
        val all = rings ?: return
        val w = width.toFloat(); val h = height.toFloat()
        val halfW = w / 2 / scale; val halfH = h / 2 / scale
        val viewMinX = cX - halfW; val viewMaxX = cX + halfW
        val viewMinY = cY - halfH; val viewMaxY = cY + halfH

        // Terre (anche ripetute a ±360° vicino alla linea del cambio di data)
        for (off in doubleArrayOf(-360.0, 0.0, 360.0)) {
            for (r in all) {
                if (r.maxX + off < viewMinX || r.minX + off > viewMaxX) continue
                if (r.maxY < viewMinY || r.minY > viewMaxY) continue
                path.reset()
                val p = r.pts
                path.moveTo(sx(p[0].toDouble(), off), sy(p[1].toDouble()))
                var i = 2
                while (i < p.size) {
                    path.lineTo(sx(p[i].toDouble(), off), sy(p[i + 1].toDouble()))
                    i += 2
                }
                path.close()
                canvas.drawPath(path, landFill)
                canvas.drawPath(path, landStroke)
            }
        }

        // Reticolo ogni 10° (o 1° quando molto zoomato)
        val step = if (scale > 120 * density) 1 else if (scale > 25 * density) 5 else 10
        var lon = (Math.floor(viewMinX / step) * step)
        while (lon <= viewMaxX) { val x = sx(lon); canvas.drawLine(x, 0f, x, h, gridPaint); lon += step }
        var lat = -80.0
        while (lat <= 80.0) {
            val y = sy(mercY(lat)); if (y in 0f..h) canvas.drawLine(0f, y, w, y, gridPaint); lat += step
        }

        // Città (più zoom = più città), senza sovrapporre le scritte
        val minPop = when {
            scale < 3 * density -> 8_000_000
            scale < 8 * density -> 2_000_000
            scale < 25 * density -> 700_000
            else -> 0
        }
        val used = ArrayList<RectF>()
        if (showCities) for (c in cities) {
            if (c.pop < minPop && !(c.capital && scale >= 5 * density)) continue
            val x = sx(c.lon); val y = sy(mercY(c.lat))
            if (x < -50 || x > w + 50 || y < -20 || y > h + 20) continue
            val tw = cityText.measureText(c.name)
            val rect = RectF(x + 5 * density, y - 12 * density, x + 7 * density + tw, y + 2 * density)
            if (used.any { RectF.intersects(it, rect) }) continue
            used += rect
            canvas.drawCircle(x, y, (if (c.capital) 3.2f else 2.4f) * density, cityDot)
            canvas.drawText(c.name, x + 6 * density, y - 1 * density, cityHalo)
            canvas.drawText(c.name, x + 6 * density, y - 1 * density, cityText)
        }

        // Traccia del volo
        if (track.size > 1) {
            path.reset()
            track.forEachIndexed { i, t ->
                val x = sx(t[1]); val y = sy(mercY(t[0]))
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, trackPaint)
        }

        // Rotta verso la destinazione (tratteggiata)
        if (route.size > 1) {
            path.reset()
            var prevLon = Double.NaN
            route.forEachIndexed { i, t ->
                val x = sx(t[1]); val y = sy(mercY(t[0]))
                if (i == 0 || kotlin.math.abs(t[1] - prevLon) > 180) path.moveTo(x, y) else path.lineTo(x, y)
                prevLon = t[1]
            }
            canvas.drawPath(path, routePaint)
        }
        destination?.let { d ->
            val x = sx(d.lon); val y = sy(mercY(d.lat))
            markerPaint.color = d.color
            canvas.drawRect(x - 7 * density, y - 7 * density, x + 7 * density, y + 7 * density, meRing)
            canvas.drawRect(x - 7 * density, y - 7 * density, x + 7 * density, y + 7 * density, markerPaint)
            canvas.drawText(d.label, x + 10 * density, y + 4 * density, cityHalo)
            canvas.drawText(d.label, x + 10 * density, y + 4 * density, markerText)
        }

        for (l in lines) canvas.drawLine(sx(l[1]), sy(mercY(l[0])), sx(l[3]), sy(mercY(l[2])), linePaint)

        // Altri passeggeri / posizioni condivise
        for (m in markers) {
            val x = sx(m.lon); val y = sy(mercY(m.lat))
            markerPaint.color = m.color
            canvas.drawCircle(x, y, 7 * density, meRing)
            canvas.drawCircle(x, y, 7 * density, markerPaint)
            if (m.label.isNotEmpty()) {
                canvas.drawText(m.label, x + 10 * density, y + 4 * density, cityHalo)
                canvas.drawText(m.label, x + 10 * density, y + 4 * density, markerText)
            }
        }

        // Bersaglio (es. città da indovinare): stella dorata pulsante
        target?.let { tg ->
            val x = sx(tg.lon); val y = sy(mercY(tg.lat))
            val t = ((System.currentTimeMillis() - startTime) % 1500) / 1500f
            pulsePaint.color = tg.color; pulsePaint.alpha = ((1 - t) * 160).toInt()
            canvas.drawCircle(x, y, (8 + 26 * t) * density, pulsePaint)
            markerPaint.color = tg.color
            canvas.drawCircle(x, y, 9 * density, meRing); canvas.drawCircle(x, y, 9 * density, markerPaint)
            if (tg.label.isNotEmpty()) {
                canvas.drawText(tg.label, x + 12 * density, y + 4 * density, cityHalo)
                canvas.drawText(tg.label, x + 12 * density, y + 4 * density, markerText)
            }
            postInvalidateOnAnimation()
        }

        // Io: aereo con onda pulsante
        me?.let { pos ->
            val x = sx(pos[1]); val y = sy(mercY(pos[0]))
            val t = ((System.currentTimeMillis() - startTime) % 2000) / 2000f
            pulsePaint.color = Color.parseColor("#29B6F6"); pulsePaint.alpha = ((1 - t) * 120).toInt()
            canvas.drawCircle(x, y, (10 + 30 * t) * density, pulsePaint)
            val bearing = pos[2]
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(if (bearing.isNaN()) -90f else bearing.toFloat() - 90f)
            canvas.scale(density * 1.1f, density * 1.1f)
            SkyView.drawPlane(canvas, planePath, planeOutline)
            SkyView.drawPlane(canvas, planePath, meFill)
            canvas.restore()
            if (interactive) postInvalidateOnAnimation()
        }
    }

    // --- gesti
    private val scaleDetector = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoomAt(d.scaleFactor, d.focusX, d.focusY); return true
        }
    })

    private val gestureDetector = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            followMe = false
            cX += dx / scale
            cY = (cY - dy / scale).coerceIn(mercY(-85.0), mercY(85.0))
            if (cX > 180) cX -= 360 else if (cX < -180) cX += 360
            invalidate(); return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean { zoomAt(2f, e.x, e.y); return true }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val cb = onTap ?: return false
            var lon = cX + (e.x - width / 2) / scale
            val lat = latFromMerc(cY - (e.y - height / 2) / scale)
            while (lon > 180) lon -= 360
            while (lon < -180) lon += 360
            cb(lat, lon); return true
        }
    })

    private fun zoomAt(factor: Float, fx: Float, fy: Float) {
        val minScale = width / 400f
        val maxScale = 3000f * density
        val newScale = (scale * factor).coerceIn(minScale, maxScale)
        // mantieni fermo il punto sotto le dita
        val lonAt = cX + (fx - width / 2) / scale
        val yAt = cY - (fy - height / 2) / scale
        scale = newScale
        cX = lonAt - (fx - width / 2) / scale
        cY = yAt + (fy - height / 2) / scale
        if (fx != width / 2f || fy != height / 2f) followMe = false
        invalidate()
    }

    fun zoomIn() = zoomAt(2f, width / 2f, height / 2f)
    fun zoomOut() = zoomAt(0.5f, width / 2f, height / 2f)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return super.onTouchEvent(event)
        scaleDetector.onTouchEvent(event)
        if (!scaleDetector.isInProgress) gestureDetector.onTouchEvent(event)
        return true
    }
}
