package com.niko.cabina

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Colori del tema "notte in volo". */
object T {
    val bg = Color.parseColor("#0B1626")
    val bg2 = Color.parseColor("#102036")
    val header = Color.parseColor("#08111E")
    val card = Color.parseColor("#16294A")
    val card2 = Color.parseColor("#1D3560")
    val accent = Color.parseColor("#F2A900")
    val sky = Color.parseColor("#29B6F6")
    val text = Color.parseColor("#EAF2FA")
    val sub = Color.parseColor("#8FA7C0")
    val mine = Color.parseColor("#1F7A66")
    val other = Color.parseColor("#1A2E4C")
    val ok = Color.parseColor("#2EB872")
    val bad = Color.parseColor("#E5484D")
    val purple = Color.parseColor("#8E5BE8")
    val optionColors = intArrayOf(Color.parseColor("#E5484D"), Color.parseColor("#2F80ED"),
        Color.parseColor("#F2A900"), Color.parseColor("#2EB872"))

    fun rounded(color: Int, radiusPx: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radiusPx }
    fun gradient(c1: Int, c2: Int, radiusPx: Float) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2)).apply { cornerRadius = radiusPx }
}

/** Effetto "pressione" sui pulsanti: si rimpiccioliscono un attimo al tocco. */
@SuppressLint("ClickableViewAccessibility")
fun View.pressable(): View {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(OvershootInterpolator(3f)).start()
        }
        false
    }
    return this
}

/** Entrata animata (dal basso, con rimbalzo). */
fun View.popIn(delay: Long = 0, fromX: Float = 0f) {
    alpha = 0f; translationY = 24f * resources.displayMetrics.density; translationX = fromX; scaleX = 0.94f; scaleY = 0.94f
    animate().alpha(1f).translationY(0f).translationX(0f).scaleX(1f).scaleY(1f)
        .setStartDelay(delay).setDuration(320).setInterpolator(OvershootInterpolator(1.2f)).start()
}

fun View.fadeIn(duration: Long = 250) {
    alpha = 0f; visibility = View.VISIBLE
    animate().alpha(1f).setDuration(duration).setInterpolator(DecelerateInterpolator()).start()
}

/** Scossa orizzontale (risposta sbagliata). */
fun View.shake() {
    val d = resources.displayMetrics.density
    ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 400
        addUpdateListener { translationX = (sin(it.animatedFraction * Math.PI * 6) * 10 * d * (1 - it.animatedFraction)).toFloat() }
        start()
    }
}

/** Battito (risposta giusta, turno). */
fun View.pulse() {
    animate().scaleX(1.08f).scaleY(1.08f).setDuration(140).withEndAction {
        animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(3f)).start()
    }.start()
}

/** Cielo notturno animato: stelle che brillano, nuvole che scorrono e un aereo che attraversa lo schermo. */
class SkyView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val stars = List(70) { floatArrayOf(Random.nextFloat(), Random.nextFloat() * 0.7f, Random.nextFloat() * 6.28f, 0.6f + Random.nextFloat() * 1.4f) }
    private val clouds = List(6) { floatArrayOf(Random.nextFloat(), 0.25f + Random.nextFloat() * 0.7f, 0.5f + Random.nextFloat(), 0.006f + Random.nextFloat() * 0.012f) }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val planePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2 * d; strokeCap = Paint.Cap.ROUND }
    private val blink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF5252") }
    private val skyPaint = Paint()
    private val start = System.currentTimeMillis()
    private val plane = Path()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        skyPaint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(Color.parseColor("#050B16"), Color.parseColor("#0B1F3A"), Color.parseColor("#1B3B66")), null, Shader.TileMode.CLAMP)
        cloudPaint.shader = RadialGradient(0f, 0f, 1f, Color.parseColor("#55FFFFFF"), Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val t = (System.currentTimeMillis() - start) / 1000f
        c.drawRect(0f, 0f, w, h, skyPaint)
        for (s in stars) {
            starPaint.alpha = (140 + 115 * sin(t * s[3] + s[2])).toInt().coerceIn(0, 255)
            c.drawCircle(s[0] * w, s[1] * h, s[3] * d, starPaint)
        }
        // nuvole
        for (cl in clouds) {
            val x = ((cl[0] + t * cl[3]) % 1.4f - 0.2f) * w
            val y = cl[1] * h
            val r = 90 * d * cl[2]
            c.save(); c.translate(x, y)
            for ((dx, dy, rr) in listOf(Triple(0f, 0f, 1f), Triple(0.7f, 0.1f, 0.8f), Triple(-0.7f, 0.15f, 0.75f))) {
                c.save(); c.translate(dx * r, dy * r); c.scale(r * rr * 1.4f, r * rr * 0.55f)
                c.drawCircle(0f, 0f, 1f, cloudPaint); c.restore()
            }
            c.restore()
        }
        // aereo con scia
        val period = 14f
        val f = (t % period) / period
        val px = -60 * d + f * (w + 120 * d)
        val py = h * 0.22f - f * h * 0.08f
        trailPaint.shader = LinearGradient(px - 160 * d, py, px - 20 * d, py, Color.TRANSPARENT, Color.parseColor("#AAFFFFFF"), Shader.TileMode.CLAMP)
        c.drawLine(px - 160 * d, py + 18 * d, px - 22 * d, py + 3 * d, trailPaint)
        c.save(); c.translate(px, py); c.rotate(-6f); c.scale(d * 1.3f, d * 1.3f)
        drawPlane(c, plane, planePaint)
        if ((t * 2).toInt() % 2 == 0) c.drawCircle(-2f, 9f, 1.6f, blink)
        c.restore()
        postInvalidateOnAnimation()
    }

    companion object {
        /** Sagoma di aereo vista dall'alto, muso verso destra, centrata in 0,0 (circa 30 unità). */
        fun drawPlane(c: Canvas, p: Path, paint: Paint) {
            p.reset()
            p.moveTo(16f, 0f)
            p.cubicTo(16f, -1.6f, 13f, -2.2f, 10f, -2.2f)
            p.lineTo(3f, -2.2f); p.lineTo(-4f, -13f); p.lineTo(-7f, -13f); p.lineTo(-3f, -2.2f)
            p.lineTo(-10f, -2.2f); p.lineTo(-13f, -6.5f); p.lineTo(-15f, -6.5f); p.lineTo(-13f, -1.2f)
            p.lineTo(-14f, 0f)
            p.lineTo(-13f, 1.2f); p.lineTo(-15f, 6.5f); p.lineTo(-13f, 6.5f); p.lineTo(-10f, 2.2f)
            p.lineTo(-3f, 2.2f); p.lineTo(-7f, 13f); p.lineTo(-4f, 13f); p.lineTo(3f, 2.2f)
            p.lineTo(10f, 2.2f)
            p.cubicTo(13f, 2.2f, 16f, 1.6f, 16f, 0f)
            p.close()
            c.drawPath(p, paint)
        }
    }
}

/** Griglia di Tris (3×3) o Forza 4 (7×6) con animazioni: gettoni che cadono, segni che compaiono. */
class BoardView(ctx: Context) : View(ctx) {
    var duel: Games.Duel? = null
        set(value) {
            val animateNew = value != null && value.lastCell >= 0 && (field !== value || value.lastCell != lastSeenCell || value.moves != lastSeenMoves)
            val kindChanged = field?.kind != value?.kind
            field = value
            if (kindChanged) requestLayout()
            if (animateNew) startDrop(value!!.lastCell) else invalidate()
        }
    var onCell: ((Int) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3A5A8C"); strokeWidth = 4 * d; strokeCap = Paint.Cap.ROUND }
    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = T.bg }
    private val boardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E4FA3") }
    private val mePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = T.accent }
    private val oppPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = T.bad }
    private val markMe = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = T.accent; style = Paint.Style.STROKE; strokeWidth = 7 * d; strokeCap = Paint.Cap.ROUND }
    private val markOpp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = T.sky; style = Paint.Style.STROKE; strokeWidth = 7 * d; strokeCap = Paint.Cap.ROUND }
    private val winPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 4 * d }

    private var lastSeenCell = -1
    private var lastSeenMoves = -1
    private var animCell = -1
    private var animF = 1f

    private fun startDrop(cell: Int) {
        val dd = duel ?: return
        lastSeenCell = cell; lastSeenMoves = dd.moves
        animCell = cell
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (dd.kind == "tris") 260 else 420
            interpolator = if (dd.kind == "tris") OvershootInterpolator(2f) else android.view.animation.BounceInterpolator()
            addUpdateListener { animF = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        val dd = duel
        val ratio = if (dd == null || dd.kind == "tris") 1f else 6f / 7f
        setMeasuredDimension(w, (w * ratio).toInt())
    }

    private fun cellSize(dd: Games.Duel) = min(width.toFloat() / dd.cols, height.toFloat() / dd.rows)

    override fun onDraw(c: Canvas) {
        val dd = duel ?: return
        val s = cellSize(dd)
        val ox = (width - s * dd.cols) / 2; val oy = (height - s * dd.rows) / 2
        if (dd.kind == "tris") {
            for (i in 1..2) {
                c.drawLine(ox + s * i, oy + s * 0.08f, ox + s * i, oy + s * 3 - s * 0.08f, gridPaint)
                c.drawLine(ox + s * 0.08f, oy + s * i, ox + s * 3 - s * 0.08f, oy + s * i, gridPaint)
            }
            for (i in dd.board.indices) {
                val v = dd.board[i]; if (v == 0) continue
                val f = if (i == animCell) animF else 1f
                val cx = ox + s * (i % 3) + s / 2; val cy = oy + s * (i / 3) + s / 2
                val r = s * 0.28f * f
                if ((v == 1) == dd.iStart) {           // chi inizia usa la X
                    val p = if (v == 1) markMe else markOpp
                    c.drawLine(cx - r, cy - r, cx + r, cy + r, p); c.drawLine(cx + r, cy - r, cx - r, cy + r, p)
                } else c.drawCircle(cx, cy, r, if (v == 1) markMe else markOpp)
            }
        } else {
            c.drawRoundRect(ox, oy, ox + s * dd.cols, oy + s * dd.rows, 14 * d, 14 * d, boardPaint)
            for (i in dd.board.indices) {
                val col = i % dd.cols; val row = i / dd.cols
                val cx = ox + s * col + s / 2; val cy = oy + s * row + s / 2
                c.drawCircle(cx, cy, s * 0.38f, holePaint)
                val v = dd.board[i]; if (v == 0) continue
                val y = if (i == animCell) oy - s / 2 + (cy - (oy - s / 2)) * animF else cy
                c.drawCircle(cx, y, s * 0.38f, if (v == 1) mePaint else oppPaint)
            }
        }
        if (dd.winLine.isNotEmpty() && animF >= 1f) {
            val a = dd.winLine.first(); val b = dd.winLine.last()
            val ax = ox + s * (a % dd.cols) + s / 2; val ay = oy + s * (a / dd.cols) + s / 2
            val bx = ox + s * (b % dd.cols) + s / 2; val by = oy + s * (b / dd.cols) + s / 2
            winPaint.strokeWidth = (if (dd.kind == "tris") 8 else 6) * d
            c.drawLine(ax, ay, bx, by, winPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val dd = duel ?: return false
        if (e.action == MotionEvent.ACTION_UP) {
            val s = cellSize(dd)
            val ox = (width - s * dd.cols) / 2; val oy = (height - s * dd.rows) / 2
            val col = ((e.x - ox) / s).toInt(); val row = ((e.y - oy) / s).toInt()
            if (col in 0 until dd.cols && row in 0 until dd.rows) onCell?.invoke(if (dd.kind == "tris") row * 3 + col else col)
        }
        return true
    }
}
