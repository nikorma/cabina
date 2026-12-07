package com.niko.cabina

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/** Schermata giochi: elenco, partita di gruppo (quiz / indovina la città) e sfide a due. */
class GameUi(private val act: Activity, private val onClose: () -> Unit) {

    private val density = act.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private val svc get() = MeshService.instance
    private val games get() = svc?.games

    val root = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(T.bg); visibility = View.GONE }
    private val titleText = TextView(act)
    private val body = FrameLayout(act)
    private val handler = Handler(Looper.getMainLooper())

    private var screen = "hub"            // hub, group, duel
    private var lastKey = ""
    private var timerBar: View? = null
    private var timerText: TextView? = null
    private var geoMap: WorldMapView? = null
    private var geoMapKey = ""
    private var geoPending: DoubleArray? = null
    private var board: BoardView? = null

    init {
        val header = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(T.header); setPadding(dp(16), dp(8), dp(8), dp(8))
        }
        titleText.apply { textSize = 18f; setTextColor(T.text); typeface = Typeface.DEFAULT_BOLD }
        header.addView(titleText, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(btn("Chiudi", T.card2) { back() }, LinearLayout.LayoutParams(-2, dp(40)))
        root.addView(header)
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    val visible get() = root.visibility == View.VISIBLE

    fun open(target: String? = null) {
        val g = games
        screen = when {
            target != null -> target
            g?.group != null && g.group?.phase != "end" -> "group"
            else -> "hub"
        }
        lastKey = ""
        root.fadeIn()
        render()
        startTicker()
    }

    fun openDuel(d: Games.Duel) { games?.currentDuel = d.id; open("duel") }

    /** Indietro: dalla partita torna all'elenco, dall'elenco chiude. */
    fun back(): Boolean {
        if (!visible) return false
        if (screen != "hub") { screen = "hub"; lastKey = ""; render(); return true }
        root.visibility = View.GONE
        handler.removeCallbacksAndMessages(null)
        onClose()
        return true
    }

    // ---------------------------------------------------------------- helper grafici

    private fun btn(label: String, color: Int, onClick: () -> Unit) = Button(act).apply {
        text = label; isAllCaps = false; textSize = 15f; setTextColor(Color.WHITE)
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(14), dp(6), dp(14), dp(6))
        background = T.rounded(color, 12 * density)
        setOnClickListener { onClick() }
        pressable()
    }

    private fun text(s: String, size: Float, color: Int = T.text, bold: Boolean = false, center: Boolean = false) = TextView(act).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        if (center) gravity = Gravity.CENTER
    }

    private fun card(c1: Int, c2: Int) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
        background = T.gradient(c1, c2, 18 * density)
    }

    private fun lp(top: Int = 0, bottom: Int = 10) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top); bottomMargin = dp(bottom) }

    private fun scrollBody(): LinearLayout {
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(24)) }
        body.removeAllViews()
        body.addView(ScrollView(act).apply { addView(col) }, FrameLayout.LayoutParams(-1, -1))
        return col
    }

    private fun who(nick: String, seat: String) = if (seat.isNotEmpty()) "$nick · $seat" else nick

    // ---------------------------------------------------------------- rendering

    fun render() {
        if (!visible) return
        val g = games ?: return
        when (screen) {
            "group" -> if (g.group == null) { screen = "hub"; renderHub() } else renderGroup(g.group!!)
            "duel" -> {
                val d = g.currentDuel?.let { g.duels[it] }
                if (d == null) { screen = "hub"; renderHub() } else renderDuel(d)
            }
            else -> renderHub()
        }
    }

    private fun renderHub() {
        titleText.text = "🎮 Giochi di cabina"
        val g = games ?: return
        val s = svc ?: return
        val key = "hub"
        val animate = key != lastKey; lastKey = key
        val col = scrollBody()
        var delay = 0L
        fun add(v: View, l: LinearLayout.LayoutParams = lp()) { col.addView(v, l); if (animate) { v.popIn(delay); delay += 70 } }

        add(text("Si gioca con chi è nella stanza \"${s.room}\" (${s.people.size} persone in rete).", 13f, T.sub))

        val grp = g.group
        if (grp != null && grp.phase != "end") {
            add(card(T.accent, Color.parseColor("#E07B00")).apply {
                addView(text((if (grp.kind == "quiz") "🎯 Quiz" else "🌍 Indovina la città") + " in corso", 17f, Color.BLACK, true))
                addView(text("Condotto da ${grp.hostNick} · round ${grp.idx + 1}/${grp.total}", 13f, Color.parseColor("#3A2A00")))
                addView(btn("Entra nella partita", Color.parseColor("#3A2A00")) { screen = "group"; lastKey = ""; render() }, lp(top = 8, bottom = 0))
            })
        }

        val busy = grp != null && grp.phase != "end"
        add(card(Color.parseColor("#5B2BB5"), Color.parseColor("#8E5BE8")).apply {
            addView(text("🎯 Quiz di cabina", 20f, Color.WHITE, true))
            addView(text("10 domande a tempo per tutto l'aereo. Più rispondi veloce, più punti fai. Classifica con i posti!", 13.5f, Color.parseColor("#E5DAFF")))
            addView(btn(if (busy) "Partita già in corso" else "Avvia per tutti", Color.parseColor("#2A1260")) {
                if (!busy) { g.startGroup("quiz"); screen = "group"; lastKey = ""; render() }
            }.apply { alpha = if (busy) 0.5f else 1f }, lp(top = 10, bottom = 0))
        })
        add(card(Color.parseColor("#0F5FA8"), Color.parseColor("#1CA3D9")).apply {
            addView(text("🌍 Indovina la città", 20f, Color.WHITE, true))
            addView(text("5 città da trovare sulla mappa. Tocca dove pensi che sia: più ti avvicini, più punti.", 13.5f, Color.parseColor("#D8F1FF")))
            addView(btn(if (busy) "Partita già in corso" else "Avvia per tutti", Color.parseColor("#07355E")) {
                if (!busy) { g.startGroup("geo"); screen = "group"; lastKey = ""; render() }
            }.apply { alpha = if (busy) 0.5f else 1f }, lp(top = 10, bottom = 0))
        })
        add(card(Color.parseColor("#9E1C3A"), Color.parseColor("#E5484D")).apply {
            addView(text("⭕ Tris  ·  🔴 Forza 4", 20f, Color.WHITE, true))
            addView(text("Sfida una persona a bordo, uno contro uno.", 13.5f, Color.parseColor("#FFE0E3")))
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(btn("Sfida a Tris", Color.parseColor("#5A0A1C")) { pickOpponent("tris") }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
            row.addView(btn("Sfida a Forza 4", Color.parseColor("#5A0A1C")) { pickOpponent("forza4") }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(row, lp(top = 10, bottom = 0))
        })

        if (g.duels.isNotEmpty()) {
            add(text("Le tue sfide", 16f, T.text, true), lp(top = 8, bottom = 6))
            for (d in g.duels.values.toList().reversed()) {
                val state = when (d.state) {
                    "incoming" -> "ti ha sfidato!"
                    "sent" -> "in attesa che accetti…"
                    "declined" -> "ha rifiutato"
                    "playing" -> if (d.myTurn) "tocca a te!" else "tocca a lui/lei"
                    else -> when (d.winner) { 1 -> "hai vinto 🎉"; 2 -> "hai perso"; else -> "pareggio" }
                }
                add(LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(10), dp(10), dp(10)); background = T.rounded(T.card, 12 * density)
                    val texts = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
                    texts.addView(text("${d.title()} con ${who(d.oppNick, d.oppSeat)}", 15f, T.text, true))
                    texts.addView(text(state, 13f, if (d.state == "incoming" || d.myTurn) T.accent else T.sub))
                    addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                    if (d.state == "incoming") {
                        addView(btn("Accetta", T.ok) { g.respond(d, true); openDuel(d) }, LinearLayout.LayoutParams(-2, dp(38)).apply { rightMargin = dp(6) })
                        addView(btn("No", T.bad) { g.respond(d, false); render() }, LinearLayout.LayoutParams(-2, dp(38)))
                    } else setOnClickListener { openDuel(d) }
                }, lp(bottom = 8))
            }
        }
    }

    private fun pickOpponent(kind: String) {
        val s = svc ?: return
        val list = s.people.entries.toList()
        if (list.isEmpty()) { Toast.makeText(act, "Nessuno in rete al momento", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(act).setTitle(if (kind == "tris") "Chi sfidi a Tris?" else "Chi sfidi a Forza 4?")
            .setItems(list.map { "${who(it.value.nick, it.value.seat)}" }.toTypedArray()) { _, i ->
                s.games.invite(kind, list[i].key)
                screen = "duel"; lastKey = ""; render()
            }.setNegativeButton("Annulla", null).show()
    }

    // ---------------------------------------------------------------- partita di gruppo

    private fun renderGroup(g: Games.Group) {
        val isQuiz = g.kind == "quiz"
        titleText.text = if (isQuiz) "🎯 Quiz di cabina" else "🌍 Indovina la città"
        val key = "${g.id}-${g.idx}-${g.phase}"
        val animate = key != lastKey; lastKey = key
        if (g.phase == "end") { renderPodium(g, animate); return }
        if (!isQuiz && g.phase != "wait") { renderGeo(g, animate, key); return }

        val col = scrollBody()
        timerBar = null; timerText = null
        if (g.phase == "wait") {
            val t = text("Si parte tra pochi secondi…", 22f, T.text, true, true)
            col.addView(text("Conduce ${g.hostNick}", 14f, T.sub, center = true), lp(top = 40))
            col.addView(t, lp(top = 10))
            if (animate) t.popIn()
            pulseLoop(t)
            return
        }
        col.addView(text("Domanda ${g.idx + 1} di ${g.total} · conduce ${g.hostNick}", 13f, T.sub))
        addTimer(col, g)
        val q = text(g.question, 21f, T.text, true).apply {
            setPadding(dp(16), dp(18), dp(16), dp(18)); background = T.rounded(T.card, 16 * density)
        }
        col.addView(q, lp(top = 8, bottom = 14))
        if (animate) q.popIn()

        g.options.forEachIndexed { i, opt ->
            val base = T.optionColors[i % 4]
            val color = when {
                g.phase == "reveal" && i == g.correct -> T.ok
                g.phase == "reveal" && i == g.myChoice -> T.bad
                g.phase == "reveal" -> Color.parseColor("#2A3B55")
                else -> base
            }
            val b = btn(listOf("▲", "◆", "●", "■")[i % 4] + "  " + opt, color) { games?.answerQuiz(i) }.apply {
                textSize = 17f; gravity = Gravity.START or Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
                if (g.phase == "question" && g.myChoice >= 0 && i != g.myChoice) alpha = 0.35f
                if (g.phase != "question" || g.myChoice >= 0) isEnabled = false
            }
            col.addView(b, lp(bottom = 8))
            if (animate) {
                if (g.phase == "question") b.popIn(60L * i)
                if (g.phase == "reveal" && i == g.correct) b.postDelayed({ b.pulse() }, 150)
                if (g.phase == "reveal" && i == g.myChoice && i != g.correct) b.postDelayed({ b.shake() }, 150)
            }
        }
        val msg = when {
            g.phase == "question" && g.myChoice >= 0 -> "Risposta inviata ✓  Aspetta gli altri…"
            g.phase == "question" -> "Scegli la risposta!"
            g.myChoice < 0 -> "⏱ Non hai risposto in tempo"
            g.myChoice == g.correct -> "✅ Giusto! +${g.scores[svc?.myId]?.last ?: 0} punti"
            else -> "❌ Sbagliato!"
        }
        col.addView(text(msg, 16f, if (g.phase == "reveal" && g.myChoice == g.correct) T.ok else T.text, true, true), lp(top = 6))
        if (g.phase == "reveal") addRanking(col, g, 5, animate)
    }

    private fun addTimer(col: LinearLayout, g: Games.Group) {
        val frame = FrameLayout(act).apply { background = T.rounded(Color.parseColor("#22FFFFFF"), 6 * density) }
        val bar = View(act).apply { background = T.rounded(T.accent, 6 * density) }
        frame.addView(bar, FrameLayout.LayoutParams(-1, -1))
        val tt = text("", 13f, T.text, true, true)
        frame.addView(tt, FrameLayout.LayoutParams(-1, -1))
        col.addView(frame, LinearLayout.LayoutParams(-1, dp(22)).apply { topMargin = dp(6) })
        timerBar = bar; timerText = tt
        if (g.phase != "question") { bar.visibility = View.INVISIBLE; tt.text = "Tempo scaduto" }
        updateTimer()
    }

    private fun updateTimer() {
        val g = games?.group ?: return
        val bar = timerBar ?: return
        if (g.phase != "question") return
        val f = g.remainingMs().toFloat() / g.durationMs
        bar.pivotX = 0f; bar.scaleX = f.coerceIn(0f, 1f)
        val secs = (g.remainingMs() / 1000.0).roundToInt()
        timerText?.text = "$secs s"
        (bar.background as? android.graphics.drawable.GradientDrawable)?.setColor(if (f < 0.3f) T.bad else T.accent)
    }

    private fun startTicker() {
        handler.removeCallbacksAndMessages(null)
        handler.post(object : Runnable {
            override fun run() {
                if (!visible) return
                updateTimer()
                handler.postDelayed(this, 100)
            }
        })
    }

    private fun pulseLoop(v: View) {
        v.postDelayed(object : Runnable {
            override fun run() { if (v.isAttachedToWindow) { v.pulse(); v.postDelayed(this, 1200) } }
        }, 600)
    }

    private fun addRanking(col: LinearLayout, g: Games.Group, max: Int, animate: Boolean) {
        col.addView(text("Classifica", 16f, T.text, true), lp(top = 12, bottom = 6))
        val me = svc?.myId
        g.ranking().take(max).forEachIndexed { i, p ->
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = T.rounded(if (p.id == me) T.card2 else T.card, 10 * density)
                addView(text("${i + 1}.", 15f, T.accent, true), LinearLayout.LayoutParams(dp(30), -2))
                addView(text(who(p.nick, p.seat) + if (p.id == me) " (tu)" else "", 15f, T.text), LinearLayout.LayoutParams(0, -2, 1f))
                if (p.last > 0) addView(text("+${p.last}  ", 12f, T.ok))
                addView(text("${p.score}", 15f, T.text, true))
            }
            col.addView(row, lp(bottom = 6))
            if (animate) row.popIn(80L * i)
        }
        if (g.scores.isEmpty()) col.addView(text("Ancora nessun punto.", 13f, T.sub))
    }

    private fun renderPodium(g: Games.Group, animate: Boolean) {
        timerBar = null
        val col = scrollBody()
        col.addView(text(if (g.kind == "quiz") "🏆 Fine del quiz!" else "🏆 Fine della partita!", 24f, T.accent, true, true), lp(top = 10, bottom = 16))
        val top = g.ranking().take(3)
        val podium = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        val order = listOf(1, 0, 2)          // 2°, 1°, 3°
        val heights = mapOf(0 to 150, 1 to 110, 2 to 80)
        val medals = listOf("🥇", "🥈", "🥉")
        for (pos in order) {
            val p = top.getOrNull(pos)
            val colv = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM }
            colv.addView(text(medals[pos], 30f, center = true))
            colv.addView(text(p?.let { who(it.nick, it.seat) } ?: "—", 13f, T.text, true, true))
            colv.addView(text(p?.let { "${it.score}" } ?: "", 12f, T.sub, center = true))
            val block = View(act).apply {
                background = T.gradient(if (pos == 0) T.accent else T.card2, if (pos == 0) Color.parseColor("#E07B00") else T.card, 10 * density)
            }
            colv.addView(block, LinearLayout.LayoutParams(-1, dp(heights[pos] ?: 80)).apply { topMargin = dp(4) })
            podium.addView(colv, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4); rightMargin = dp(4) })
            if (animate) colv.popIn(250L * (2 - pos))
        }
        col.addView(podium, lp(bottom = 16))
        addRanking(col, g, 30, false)
        col.addView(btn("Chiudi partita", T.card2) { games?.closeGroup(); screen = "hub"; lastKey = ""; render() }, lp(top = 16))
    }

    private fun renderGeo(g: Games.Group, animate: Boolean, key: String) {
        timerBar = null; timerText = null
        body.removeAllViews()
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        body.addView(col, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(6)) }
        top.addView(text("Città ${g.idx + 1} di ${g.total} · conduce ${g.hostNick}", 13f, T.sub))
        val q = text(if (g.phase == "reveal") "📍 ${g.city} (${g.country})" else "Dov'è ${g.city}?", 22f, T.text, true)
        top.addView(q)
        if (animate) q.popIn()
        addTimer(top, g)
        col.addView(top)

        // la mappa resta la stessa per tutto il round (non si perde lo zoom)
        val roundKey = "${g.id}-${g.idx}"
        if (geoMap == null || geoMapKey != roundKey) {
            geoMap = WorldMapView(act, interactive = true).apply {
                showCities = false
                val w = act.resources.displayMetrics.widthPixels
                centerOn(25.0, 10.0, w / 360f * 1.2f)
            }
            geoMapKey = roundKey; geoPending = null
        }
        val map = geoMap!!
        (map.parent as? ViewGroup)?.removeView(map)
        val frame = FrameLayout(act)
        frame.addView(map, FrameLayout.LayoutParams(-1, -1))
        col.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        val bottom = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(12)) }
        col.addView(bottom)

        if (g.phase == "question") {
            map.target = null; map.lines = emptyList()
            val sent = !g.myLat.isNaN()
            val mine = if (sent) doubleArrayOf(g.myLat, g.myLon) else geoPending
            map.markers = mine?.let { listOf(WorldMapView.Marker(it[0], it[1], "Tu", T.accent)) } ?: emptyList()
            map.onTap = null
            if (!sent) map.onTap = { lat, lon -> geoPending = doubleArrayOf(lat, lon); render() }
            if (sent) bottom.addView(text("Inviato ✓  Aspetta gli altri…", 16f, T.ok, true, true))
            else {
                bottom.addView(text(if (geoPending == null) "Tocca la mappa dove pensi che sia (puoi zoomare)" else "Puoi spostare il punto toccando altrove", 13f, T.sub, center = true))
                bottom.addView(btn("Conferma", if (geoPending == null) Color.parseColor("#2A3B55") else T.accent) {
                    geoPending?.let { games?.answerGeo(it[0], it[1]) }
                }.apply { isEnabled = geoPending != null; setTextColor(if (geoPending == null) T.sub else Color.BLACK) }, lp(top = 6, bottom = 0))
            }
            map.invalidate()
        } else {
            map.onTap = null
            map.target = WorldMapView.Marker(g.trueLat, g.trueLon, g.city, T.accent)
            map.markers = g.guesses.map { WorldMapView.Marker(it.lat, it.lon, it.nick, if (it.id == svc?.myId) T.sky else T.purple) }
            map.lines = g.guesses.map { doubleArrayOf(it.lat, it.lon, g.trueLat, g.trueLon) }
            if (animate) map.centerOn(g.trueLat, g.trueLon, act.resources.displayMetrics.widthPixels / 360f * 3f)
            val mineG = g.guesses.firstOrNull { it.id == svc?.myId }
            bottom.addView(text(
                if (mineG == null) "⏱ Non hai risposto" else "Eri a ${mineG.km.roundToInt()} km · +${mineG.pts} punti",
                16f, if (mineG != null && mineG.km < 500) T.ok else T.text, true, true))
            val best = g.guesses.take(3).joinToString("   ") { "${it.nick}: ${it.km.roundToInt()} km" }
            if (best.isNotEmpty()) bottom.addView(text("Più vicini: $best", 12.5f, T.sub, center = true))
        }
    }

    // ---------------------------------------------------------------- sfide a due

    private fun renderDuel(d: Games.Duel) {
        timerBar = null
        titleText.text = "${d.title()} con ${d.oppNick}"
        val key = "${d.id}-${d.state}-${d.moves}"
        val animate = key != lastKey; lastKey = key
        val col = scrollBody()
        val g = games ?: return

        val status = when (d.state) {
            "incoming" -> "${d.oppNick} ti sfida!"
            "sent" -> "Invito inviato, aspetto che ${d.oppNick} accetti…"
            "declined" -> "${d.oppNick} ha rifiutato la sfida."
            "playing" -> if (d.myTurn) "Tocca a te!" else "Turno di ${d.oppNick}…"
            else -> when (d.winner) { 1 -> "Hai vinto! 🎉"; 2 -> "Ha vinto ${d.oppNick}"; else -> "Pareggio 🤝" }
        }
        val st = text(status, 22f, if (d.state == "playing" && d.myTurn) T.accent else T.text, true, true)
        col.addView(st, lp(top = 6, bottom = 4))
        if (animate && (d.myTurn || d.state == "over")) st.pulse()

        val myMark = if (d.kind == "tris") (if (d.iStart) "✕" else "◯") else "🟡"
        val oppMark = if (d.kind == "tris") (if (d.iStart) "◯" else "✕") else "🔴"
        col.addView(text("Tu: $myMark   ·   ${who(d.oppNick, d.oppSeat)}: $oppMark", 13f, T.sub, center = true), lp(bottom = 12))

        val bv = board ?: BoardView(act).also { board = it }
        (bv.parent as? ViewGroup)?.removeView(bv)
        bv.duel = d
        bv.onCell = { c -> games?.play(d, c) }
        col.addView(bv, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dp(8); rightMargin = dp(8) })

        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        when (d.state) {
            "incoming" -> {
                row.addView(btn("Accetta", T.ok) { g.respond(d, true); lastKey = ""; render() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
                row.addView(btn("Rifiuta", T.bad) { g.respond(d, false); screen = "hub"; render() }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            "over", "declined" -> {
                if (svc?.people?.containsKey(d.oppId) == true)
                    row.addView(btn("Rivincita", T.accent) { g.closeDuel(d); g.invite(d.kind, d.oppId); lastKey = ""; render() }.apply { setTextColor(Color.BLACK) },
                        LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
                row.addView(btn("Chiudi", T.card2) { g.closeDuel(d); screen = "hub"; render() }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            else -> row.addView(btn("Abbandona", T.card2) {
                AlertDialog.Builder(act).setMessage("Abbandonare la partita?")
                    .setPositiveButton("Abbandona") { _, _ -> g.closeDuel(d); screen = "hub"; render() }
                    .setNegativeButton("Continua", null).show()
            }, LinearLayout.LayoutParams(-1, -2))
        }
        col.addView(row, lp(top = 16))
    }
}
