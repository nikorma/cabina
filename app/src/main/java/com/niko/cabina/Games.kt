package com.niko.cabina

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Motore dei giochi, vive dentro MeshService.
 * - Giochi di gruppo ("quiz" e "geo"): un telefono fa da conduttore, manda le domande e calcola i punti.
 * - Sfide a due ("tris" e "forza4"): mosse scambiate direttamente tra i due giocatori.
 */
class Games(private val svc: MeshService) {

    interface Listener {
        fun onGameChanged()
        fun onDuelInvite(d: Duel)
    }

    var listener: Listener? = null
    private val handler = Handler(Looper.getMainLooper())

    class Player(val id: String, var nick: String, var seat: String, var score: Int = 0, var last: Int = 0)

    class Guess(val id: String, val nick: String, val lat: Double, val lon: Double, val km: Double, val pts: Int)

    // ================================================================ GIOCHI DI GRUPPO

    class Group(val id: String, val kind: String, val hostId: String, val hostNick: String, val total: Int) {
        var idx = -1
        var phase = "wait"                 // wait, question, reveal, end
        var durationMs = 15_000L
        var startedAt = 0L
        // quiz
        var question = ""
        var options: List<String> = emptyList()
        var correct = -1
        var myChoice = -1
        // geo
        var cityIdx = -1
        var cityFallback = ""
        var countryFallback = ""
        /** Nome della città / del paese nella lingua dell'app. */
        val city get() = WorldMapView.cities.getOrNull(cityIdx)?.name ?: cityFallback
        val country get() = WorldMapView.cities.getOrNull(cityIdx)?.country ?: countryFallback
        var trueLat = Double.NaN
        var trueLon = Double.NaN
        var myLat = Double.NaN
        var myLon = Double.NaN
        var guesses: List<Guess> = emptyList()
        // punteggi
        val scores = LinkedHashMap<String, Player>()
        fun ranking() = scores.values.sortedByDescending { it.score }
        fun remainingMs() = max(0L, startedAt + durationMs - System.currentTimeMillis())
        // solo conduttore
        var hostQuiz: List<QuizData.Picked> = emptyList()
        var hostCities: List<WorldMapView.City> = emptyList()
        val answers = HashMap<String, JSONObject>()
    }

    var group: Group? = null
        private set

    val isHost get() = group?.hostId == svc.myId

    fun startGroup(kind: String) {
        val total = if (kind == "quiz") 10 else 5
        val g = Group("g-" + System.currentTimeMillis() + "-" + svc.myId, kind, svc.myId, svc.nick, total)
        if (kind == "quiz") g.hostQuiz = QuizData.pick(total)
        else g.hostCities = WorldMapView.cities.filter { it.pop >= 1_000_000 }.shuffled().take(total)
        group = g
        send(JSONObject().apply { put("g", kind); put("act", "start"); put("gid", g.id); put("total", total) })
        svc.system(L.t("{0}: si parte tra 5 secondi!", L.t(if (kind == "quiz") "🎯 Quiz di cabina" else "🌍 Indovina la città")))
        changed()
        handler.postDelayed({ hostNext(g) }, 5000)
    }

    private fun hostNext(g: Group) {
        if (group !== g) return
        g.idx++
        if (g.idx >= g.total) { hostEnd(g); return }
        g.answers.clear()
        val m = JSONObject().apply { put("g", g.kind); put("act", "q"); put("gid", g.id); put("idx", g.idx); put("total", g.total) }
        if (g.kind == "quiz") {
            val q = g.hostQuiz[g.idx]
            m.put("dur", 15_000)
            m.put("text", q.textIt); m.put("opts", JSONArray(q.optsIt))
            m.put("text_en", q.textEn); m.put("opts_en", JSONArray(q.optsEn))
        } else {
            val c = g.hostCities[g.idx]
            m.put("dur", 25_000); m.put("ci", WorldMapView.cities.indexOf(c)); m.put("city", c.name)
        }
        send(m)
        applyQuestion(g, m)
        handler.postDelayed({ hostReveal(g) }, g.durationMs + 1500)
    }

    private fun hostReveal(g: Group) {
        if (group !== g) return
        val m = JSONObject().apply { put("g", g.kind); put("act", "r"); put("gid", g.id); put("idx", g.idx) }
        // la mia risposta conta come le altre
        myAnswerJson(g)?.let { g.answers[svc.myId] = it.apply { put("nick", svc.nick); put("seat", svc.seat) } }
        for (p in g.scores.values) p.last = 0
        if (g.kind == "quiz") {
            val right = g.hostQuiz[g.idx].correct
            m.put("correct", right)
            for ((id, a) in g.answers) {
                val p = g.scores.getOrPut(id) { Player(id, a.optString("nick"), a.optString("seat")) }
                if (a.optInt("choice", -1) == right) {
                    val frac = (a.optLong("ms", g.durationMs).toDouble() / g.durationMs).coerceIn(0.0, 1.0)
                    p.last = (500 + 500 * (1 - frac)).roundToInt(); p.score += p.last
                }
            }
        } else {
            val c = g.hostCities[g.idx]
            m.put("lat", c.lat); m.put("lon", c.lon); m.put("country", c.country)
            val arr = JSONArray()
            for ((id, a) in g.answers) {
                val lat = a.optDouble("lat"); val lon = a.optDouble("lon")
                if (lat.isNaN() || lon.isNaN()) continue
                val km = WorldMapView.distanceKm(lat, lon, c.lat, c.lon)
                val pts = (5000 * exp(-km / 1500.0)).roundToInt()
                val p = g.scores.getOrPut(id) { Player(id, a.optString("nick"), a.optString("seat")) }
                p.last = pts; p.score += pts
                arr.put(JSONObject().apply {
                    put("id", id); put("nick", p.nick); put("lat", lat); put("lon", lon); put("km", km); put("pts", pts)
                })
            }
            m.put("guesses", arr)
        }
        m.put("scores", scoresJson(g))
        send(m)
        applyReveal(g, m)
        handler.postDelayed({ hostNext(g) }, if (g.kind == "quiz") 5000 else 8000)
    }

    private fun hostEnd(g: Group) {
        val m = JSONObject().apply { put("g", g.kind); put("act", "end"); put("gid", g.id); put("scores", scoresJson(g)) }
        send(m)
        applyEnd(g, m)
    }

    private fun scoresJson(g: Group) = JSONArray().apply {
        g.ranking().forEach { p ->
            put(JSONObject().apply { put("id", p.id); put("nick", p.nick); put("seat", p.seat); put("score", p.score); put("last", p.last) })
        }
    }

    private fun readScores(g: Group, arr: JSONArray?) {
        arr ?: return
        g.scores.clear()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            g.scores[o.getString("id")] = Player(o.getString("id"), o.optString("nick"), o.optString("seat"), o.optInt("score"), o.optInt("last"))
        }
    }

    private fun applyQuestion(g: Group, m: JSONObject) {
        g.idx = m.optInt("idx"); g.phase = "question"
        g.durationMs = m.optLong("dur", 15_000)
        g.startedAt = System.currentTimeMillis()
        g.myChoice = -1; g.correct = -1
        g.myLat = Double.NaN; g.myLon = Double.NaN; g.guesses = emptyList()
        g.trueLat = Double.NaN; g.trueLon = Double.NaN; g.countryFallback = ""
        if (g.kind == "quiz") {
            val useIt = L.lang == "it" || !m.has("text_en")
            g.question = m.optString(if (useIt) "text" else "text_en")
            val o = m.optJSONArray(if (useIt) "opts" else "opts_en")
            g.options = (0 until (o?.length() ?: 0)).map { o!!.getString(it) }
        } else { g.cityIdx = m.optInt("ci", -1); g.cityFallback = m.optString("city") }
        changed()
    }

    private fun applyReveal(g: Group, m: JSONObject) {
        g.phase = "reveal"
        if (g.kind == "quiz") g.correct = m.optInt("correct", -1)
        else {
            g.trueLat = m.optDouble("lat"); g.trueLon = m.optDouble("lon"); g.countryFallback = m.optString("country")
            val arr = m.optJSONArray("guesses")
            g.guesses = (0 until (arr?.length() ?: 0)).map {
                val o = arr!!.getJSONObject(it)
                Guess(o.getString("id"), o.optString("nick"), o.optDouble("lat"), o.optDouble("lon"), o.optDouble("km"), o.optInt("pts"))
            }.sortedBy { it.km }
        }
        readScores(g, m.optJSONArray("scores"))
        changed()
    }

    private fun applyEnd(g: Group, m: JSONObject) {
        g.phase = "end"
        readScores(g, m.optJSONArray("scores"))
        val top = g.ranking().firstOrNull()
        svc.system(L.t("🏁 Partita finita!") + if (top != null) " " + L.t("🏆 Vince {0} con {1} punti!", top.nick, top.score) else "")
        changed()
    }

    private fun myAnswerJson(g: Group): JSONObject? = when {
        g.kind == "quiz" && g.myChoice >= 0 -> JSONObject().apply { put("choice", g.myChoice); put("ms", g.durationMs - g.remainingMs()) }
        g.kind == "geo" && !g.myLat.isNaN() -> JSONObject().apply { put("lat", g.myLat); put("lon", g.myLon) }
        else -> null
    }

    fun answerQuiz(choice: Int) {
        val g = group ?: return
        if (g.phase != "question" || g.myChoice >= 0) return
        g.myChoice = choice
        if (!isHost) myAnswerJson(g)?.let { sendAnswer(g, it) }
        changed()
    }

    fun answerGeo(lat: Double, lon: Double) {
        val g = group ?: return
        if (g.phase != "question" || !g.myLat.isNaN()) return
        g.myLat = lat; g.myLon = lon
        if (!isHost) myAnswerJson(g)?.let { sendAnswer(g, it) }
        changed()
    }

    private fun sendAnswer(g: Group, a: JSONObject) {
        a.put("g", g.kind); a.put("act", "a"); a.put("gid", g.id); a.put("idx", g.idx)
        send(a, to = g.hostId)
    }

    fun closeGroup() {
        val g = group ?: return
        if (g.hostId == svc.myId && g.phase != "end") {
            send(JSONObject().apply { put("g", g.kind); put("act", "end"); put("gid", g.id); put("scores", scoresJson(g)) })
        }
        handler.removeCallbacksAndMessages(null)
        group = null
        changed()
    }

    // ================================================================ SFIDE A DUE

    class Duel(val id: String, val kind: String, val oppId: String, var oppNick: String, var oppSeat: String, val iStart: Boolean) {
        val cols = if (kind == "tris") 3 else 7
        val rows = if (kind == "tris") 3 else 6
        val board = IntArray(cols * rows)       // 0 vuoto, 1 io, 2 avversario
        var state = "sent"                      // sent, incoming, playing, over, declined
        var moves = 0
        var lastCell = -1
        var winner = 0                          // 0 in corso, 1 io, 2 avversario, 3 pareggio
        var winLine: List<Int> = emptyList()
        val myTurn get() = state == "playing" && ((moves % 2 == 0) == iStart)
        fun title() = if (kind == "tris") "⭕ " + L.t("Tris") else "🔴 " + L.t("Forza 4")
    }

    val duels = LinkedHashMap<String, Duel>()
    var currentDuel: String? = null

    fun invite(kind: String, oppId: String) {
        val p = svc.people[oppId] ?: return
        val d = Duel("d-" + System.currentTimeMillis() + "-" + svc.myId, kind, oppId, p.nick, p.seat, iStart = true)
        duels[d.id] = d; currentDuel = d.id
        send(JSONObject().apply { put("g", "duel"); put("act", "invite"); put("gid", d.id); put("kind", kind) }, to = oppId)
        changed()
    }

    fun respond(d: Duel, accept: Boolean) {
        if (d.state != "incoming") return
        d.state = if (accept) "playing" else "declined"
        if (accept) currentDuel = d.id else duels.remove(d.id)
        send(JSONObject().apply { put("g", "duel"); put("act", if (accept) "accept" else "decline"); put("gid", d.id) }, to = d.oppId)
        changed()
    }

    fun play(d: Duel, colOrCell: Int) {
        if (!d.myTurn) return
        val cell = target(d, colOrCell)
        if (cell < 0) return
        place(d, cell, 1)
        send(JSONObject().apply { put("g", "duel"); put("act", "move"); put("gid", d.id); put("cell", cell); put("n", d.moves) }, to = d.oppId)
        changed()
    }

    fun closeDuel(d: Duel) {
        if (d.state == "playing") send(JSONObject().apply { put("g", "duel"); put("act", "quit"); put("gid", d.id) }, to = d.oppId)
        duels.remove(d.id)
        if (currentDuel == d.id) currentDuel = null
        changed()
    }

    /** Per Forza 4 la mossa è una colonna: il gettone cade nella casella libera più in basso. */
    private fun target(d: Duel, colOrCell: Int): Int {
        if (d.kind == "tris") return if (colOrCell in d.board.indices && d.board[colOrCell] == 0) colOrCell else -1
        val col = colOrCell % d.cols
        for (r in d.rows - 1 downTo 0) { val c = r * d.cols + col; if (d.board[c] == 0) return c }
        return -1
    }

    private fun place(d: Duel, cell: Int, who: Int) {
        d.board[cell] = who; d.moves++; d.lastCell = cell
        val line = findWin(d, who)
        if (line != null) { d.winner = who; d.winLine = line; d.state = "over" }
        else if (d.board.none { it == 0 }) { d.winner = 3; d.state = "over" }
    }

    private fun findWin(d: Duel, who: Int): List<Int>? {
        val need = if (d.kind == "tris") 3 else 4
        val dirs = listOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)
        for (r in 0 until d.rows) for (c in 0 until d.cols) for ((dr, dc) in dirs) {
            val cells = (0 until need).map { k -> (r + dr * k) to (c + dc * k) }
            if (cells.all { (rr, cc) -> rr in 0 until d.rows && cc in 0 until d.cols && d.board[rr * d.cols + cc] == who })
                return cells.map { (rr, cc) -> rr * d.cols + cc }
        }
        return null
    }

    // ================================================================ rete

    private fun send(body: JSONObject, to: String? = null) {
        if (to != null) body.put("to", to)
        svc.sendGame(body)
    }

    private fun changed() = listener?.onGameChanged()

    /** Chiamato da MeshService per ogni messaggio di tipo "game". */
    fun onMessage(m: JSONObject, from: String, nick: String, seat: String) {
        val to = m.optString("to", "")
        if (to.isNotEmpty() && to != svc.myId) return
        val gid = m.optString("gid")
        when (m.optString("g")) {
            "quiz", "geo" -> onGroupMessage(m, gid, from, nick, seat)
            "duel" -> onDuelMessage(m, gid, from, nick, seat)
        }
    }

    private fun onGroupMessage(m: JSONObject, gid: String, from: String, nick: String, seat: String) {
        val kind = m.optString("g")
        when (m.optString("act")) {
            "start" -> {
                handler.removeCallbacksAndMessages(null)
                group = Group(gid, kind, from, nick, m.optInt("total", 10))
                val name = L.t(if (kind == "quiz") "🎯 Quiz di cabina" else "🌍 Indovina la città")
                svc.system(L.t("{0} avviato da {1}! Tocca 🎮 per giocare.", name, nick))
                svc.notifyGame(name, L.t("{0} ha avviato una partita: entra a giocare!", nick))
                changed()
            }
            "q" -> {
                var g = group
                if (g == null || g.id != gid) { g = Group(gid, kind, from, nick, m.optInt("total", 10)); group = g }
                applyQuestion(g, m)
            }
            "a" -> {
                val g = group ?: return
                if (!isHost || g.id != gid || m.optInt("idx") != g.idx || g.phase != "question") return
                if (!g.answers.containsKey(from)) g.answers[from] = m.apply { put("nick", nick); put("seat", seat) }
            }
            "r" -> { val g = group ?: return; if (g.id == gid) applyReveal(g, m) }
            "end" -> { val g = group ?: return; if (g.id == gid && g.phase != "end") applyEnd(g, m) }
        }
    }

    private fun onDuelMessage(m: JSONObject, gid: String, from: String, nick: String, seat: String) {
        when (m.optString("act")) {
            "invite" -> {
                val d = Duel(gid, m.optString("kind", "tris"), from, nick, seat, iStart = false).apply { state = "incoming" }
                duels[gid] = d
                svc.notifyGame(L.t("{0}: {1} ti sfida!", d.title(), nick), L.t("Apri Cabina per accettare"))
                listener?.onDuelInvite(d)
                changed()
            }
            "accept" -> duels[gid]?.let { it.state = "playing"; svc.notifyGame(it.title(), L.t("{0} ha accettato: tocca a te!", nick)); changed() }
            "decline" -> duels[gid]?.let { it.state = "declined"; changed() }
            "quit" -> duels[gid]?.let { if (it.state == "playing") { it.state = "over"; it.winner = 1 }; changed() }
            "move" -> {
                val d = duels[gid] ?: return
                val cell = m.optInt("cell", -1)
                if (d.state != "playing" || d.myTurn || cell !in d.board.indices || d.board[cell] != 0) return
                place(d, cell, 2)
                if (d.state == "playing") svc.notifyGame(d.title(), L.t("Tocca a te contro {0}", d.oppNick))
                changed()
            }
        }
    }
}
