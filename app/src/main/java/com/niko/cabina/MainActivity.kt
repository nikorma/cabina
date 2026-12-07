package com.niko.cabina

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Cabina — chat offline di gruppo (interfaccia).
 * La rete, il GPS e la cronologia vivono in MeshService, che resta attivo anche a schermo spento.
 */
class MainActivity : Activity(), MeshService.Listener, Games.Listener {

    companion object {
        private const val REQ_PERMS = 42
        private const val REQ_PHOTO = 43
        private const val PHOTO_MAX_BYTES = 170_000
        private val QUICK = listOf(
            "Qualcuno ha un caricatore (USB‑C / Lightning)?",
            "Qualcuno divide un taxi all'arrivo?",
            "Qualcuno vuole cambiare posto?",
            "Qualcuno ha una penna per il modulo?",
            "Qualcuno sa se ci sarà ritardo?",
            "Qualcuno ha una cuffia / adattatore jack?",
            "Ciao a tutti! 👋",
            "Grazie mille! 🙏"
        ).map { it }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val svc get() = MeshService.instance
    private var thread = MeshService.THREAD_ALL
    private var lastRenderedTs = 0L

    private lateinit var joinView: View
    private lateinit var chatView: View
    private lateinit var mapScreen: View
    private lateinit var nickInput: EditText
    private lateinit var seatInput: EditText
    private lateinit var roomInput: EditText
    private lateinit var backBtn: Button
    private lateinit var peopleBtn: Button
    private lateinit var photoBtn: Button
    private lateinit var titleText: TextView
    private lateinit var statusText: TextView
    private lateinit var messagesBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var msgInput: EditText
    private lateinit var bigMap: WorldMapView
    private lateinit var gpsInfo: TextView
    private lateinit var gpsSettingsBtn: Button
    private lateinit var destInput: EditText
    private lateinit var gamesBtn: Button
    private lateinit var gameUi: GameUi

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.ITALY)
    private val thumbs = LruCache<String, Bitmap>(40)
    private val markerColors = intArrayOf(0xFFD81B60.toInt(), 0xFF43A047.toInt(), 0xFF8E24AA.toInt(),
        0xFFF4511E.toInt(), 0xFF00897B.toInt(), 0xFF6D4C41.toInt(), 0xFFFDD835.toInt())

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        L.init(this)
        Tx.init(this)
        WorldMapView.load(this)
        Airports.load(this)
        buildUi()
        intent?.getStringExtra("thread")?.let { thread = it }
        if (svc?.running == true) {
            showChat()
            if (intent?.getBooleanExtra("games", false) == true) openGames()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (svc?.running != true) return
        if (intent.getBooleanExtra("games", false)) { mapScreen.visibility = View.GONE; showChat(); openGames(); return }
        intent.getStringExtra("thread")?.let { mapScreen.visibility = View.GONE; gameUi.root.visibility = View.GONE; switchThread(it) }
    }

    override fun onResume() {
        super.onResume()
        svc?.let { s ->
            s.listener = this; s.uiVisible = true; s.viewingThread = thread; s.games.listener = this
            if (s.running) {
                s.markRead(thread); s.clearNotifications(); s.startGps()
                if (chatView.visibility == View.VISIBLE) renderThread()
                updateHeader()
            }
        }
    }

    override fun onPause() {
        svc?.uiVisible = false
        super.onPause()
    }

    override fun onDestroy() {
        if (svc?.listener === this) svc?.listener = null
        if (svc?.games?.listener === this) svc?.games?.listener = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            gameUi.visible -> gameUi.back()
            mapScreen.visibility == View.VISIBLE -> closeMap()
            chatView.visibility == View.VISIBLE && thread != MeshService.THREAD_ALL -> switchThread(MeshService.THREAD_ALL)
            chatView.visibility == View.VISIBLE -> moveTaskToBack(true)   // resta attiva in background
            else -> super.onBackPressed()
        }
    }

    // ---------------------------------------------------------------- eventi dal servizio

    override fun onItem(item: ChatItem) {
        if (chatView.visibility == View.VISIBLE && item.thread == thread) {
            // un messaggio recuperato più vecchio va messo al suo posto: ridisegno tutto
            if (item.kind != "system" && item.ts < lastRenderedTs - 30_000) renderThread()
            else {
                renderItem(item, animate = true)
                if (item.kind != "system") lastRenderedTs = maxOf(lastRenderedTs, item.ts)
            }
            svc?.markRead(thread)
        }
        if (item.kind == "loc") refreshMapLayers()
        updateHeader()
    }

    override fun onStatus() = updateHeader()

    override fun onGameChanged() {
        if (gameUi.visible) gameUi.render()
        updateHeader()
    }

    override fun onDuelInvite(d: Games.Duel) {
        if (!(svc?.uiVisible ?: false)) return
        AlertDialog.Builder(this)
            .setTitle(L.t("{0}: {1} ti sfida!", d.title(), d.oppNick))
            .setMessage(if (d.oppSeat.isNotEmpty()) L.t("Dal posto {0}. Accetti?", d.oppSeat) else L.t("Accetti la sfida?"))
            .setPositiveButton(L.t("Accetta")) { _, _ -> svc?.games?.respond(d, true); showChat(); gameUi.openDuel(d) }
            .setNegativeButton(L.t("Rifiuta")) { _, _ -> svc?.games?.respond(d, false) }
            .show()
    }

    private fun openGames() {
        mapScreen.visibility = View.GONE
        svc?.games?.listener = this
        gameUi.open()
    }

    override fun onLocation() {
        refreshMapLayers()
        if (mapScreen.visibility == View.VISIBLE) refreshGpsInfo()
    }

    // ---------------------------------------------------------------- UI

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 16) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }

    private fun smallButton(label: String, bg: String, onClick: (View) -> Unit) = Button(this).apply {
        text = label; setTextColor(Color.WHITE); textSize = 15f; isAllCaps = false
        background = rounded(Color.parseColor(bg), 10)
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener { onClick(it) }
        pressable()
    }

    private fun field(hint: String, value: String?, caps: Boolean = false) = EditText(this).apply {
        this.hint = hint; setSingleLine()
        if (caps) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        setText(value ?: "")
        background = rounded(Color.parseColor("#26FFFFFF"), 14); setPadding(dp(16), dp(14), dp(16), dp(14))
        setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#99D6E4F5"))
    }

    private fun buildUi() {
        val prefs = getSharedPreferences("cabina", MODE_PRIVATE)
        val root = FrameLayout(this).apply { fitsSystemWindows = true; setBackgroundColor(T.bg) }

        // --- ingresso
        val join = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(110), dp(24), dp(24))
        }
        join.addView(TextView(this).apply {
            text = "✈️ Cabina"; textSize = 34f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        })
        join.addView(TextView(this).apply {
            text = L.t("Chat offline con le persone vicine.\nFunziona senza internet, anche in modalità aereo\n(con Bluetooth e Wi‑Fi accesi).")
            textSize = 15f; setTextColor(Color.parseColor("#CFE3F0")); gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(28))
        })
        nickInput = field(L.t("Il tuo nickname"), prefs.getString("nick", ""))
        seatInput = field(L.t("Posto (es. 14C) — facoltativo"), prefs.getString("seat", ""), caps = true)
        roomInput = field(L.t("Codice volo o gruppo (es. AZ1234)"), prefs.getString("room", ""), caps = true)
        join.addView(nickInput, lp(bottom = 10))
        join.addView(seatInput, lp(bottom = 10))
        join.addView(roomInput, lp(bottom = 20))
        join.addView(Button(this).apply {
            text = L.t("Entra a bordo ✈️"); textSize = 17f; setTextColor(Color.BLACK); isAllCaps = false
            background = rounded(T.accent, 14)
            setOnClickListener { onJoinClicked() }
            pressable()
        }, LinearLayout.LayoutParams(-1, dp(54)))
        join.addView(TextView(this).apply {
            text = L.t("Tutti devono usare lo stesso codice.\nPiù persone ci sono, più lontano arrivano i messaggi.") + "\n\nv0.6 · © 2026 nikorma — Orma Studio"
            textSize = 13f; setTextColor(Color.parseColor("#9FC2D8")); gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, 0)
        })
        val joinTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        joinTools.addView(smallButton("🌐 " + L.names[L.idx], "#33FFFFFF") { showLanguagePicker() },
            LinearLayout.LayoutParams(-2, dp(40)).apply { rightMargin = dp(8) })
        joinTools.addView(smallButton("⬇ " + L.t("🌐 Lingue per tradurre offline").removePrefix("🌐 "), "#33FFFFFF") { showTranslationLanguages() },
            LinearLayout.LayoutParams(-2, dp(40)))
        join.addView(joinTools, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        for (i in 0 until join.childCount) join.getChildAt(i).popIn(120L * i)
        joinView = FrameLayout(this).apply {
            addView(SkyView(this@MainActivity), FrameLayout.LayoutParams(-1, -1))
            addView(ScrollView(this@MainActivity).apply { isFillViewport = true; addView(join) }, FrameLayout.LayoutParams(-1, -1))
        }

        // --- chat
        val chat = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(T.header); setPadding(dp(8), dp(8), dp(6), dp(8))
        }
        backBtn = smallButton("←", "#1D3560") { switchThread(MeshService.THREAD_ALL) }.apply { visibility = View.GONE }
        header.addView(backBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(6) })
        val headerTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6), 0, 0, 0) }
        titleText = TextView(this).apply { textSize = 17f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; setSingleLine() }
        statusText = TextView(this).apply { textSize = 12f; setTextColor(Color.parseColor("#CFE3F0")); setSingleLine() }
        headerTexts.addView(titleText); headerTexts.addView(statusText)
        header.addView(headerTexts, LinearLayout.LayoutParams(0, -2, 1f))
        peopleBtn = smallButton("👥", "#1D3560") { showPeople() }
        header.addView(peopleBtn, LinearLayout.LayoutParams(-2, dp(40)).apply { rightMargin = dp(5) })
        gamesBtn = smallButton("🎮", "#1D3560") { openGames() }
        header.addView(gamesBtn, LinearLayout.LayoutParams(-2, dp(40)).apply { rightMargin = dp(5) })
        header.addView(smallButton("🗺️", "#1D3560") { openMap(null) }, LinearLayout.LayoutParams(-2, dp(40)).apply { rightMargin = dp(5) })
        header.addView(smallButton("⋮", "#1D3560") { showMenu(it) }, LinearLayout.LayoutParams(dp(36), dp(40)))
        chat.addView(header)

        messagesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        scroll = ScrollView(this).apply { addView(messagesBox) }
        chat.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(6), dp(6), dp(8))
        }
        fun roundBtn(t: String, onClick: () -> Unit) = Button(this).apply {
            text = t; textSize = 17f; minWidth = 0; minimumWidth = 0; setPadding(0, 0, 0, 0)
            background = rounded(T.card2, 22); setOnClickListener { onClick() }; pressable()
        }
        bottom.addView(roundBtn("⚡") { showQuick() }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(4) })
        photoBtn = roundBtn("📷") { pickPhoto() }
        bottom.addView(photoBtn, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(6) })
        msgInput = EditText(this).apply {
            hint = L.t("Scrivi a tutti"); maxLines = 4
            imeOptions = EditorInfo.IME_ACTION_SEND
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = rounded(T.card, 22); setPadding(dp(14), dp(11), dp(14), dp(11))
            setTextColor(T.text); setHintTextColor(T.sub)
            setOnEditorActionListener { _, actionId, _ -> if (actionId == EditorInfo.IME_ACTION_SEND) { sendText(); true } else false }
        }
        bottom.addView(msgInput, LinearLayout.LayoutParams(0, -2, 1f))
        bottom.addView(Button(this).apply {
            text = "➤"; textSize = 18f; setTextColor(Color.WHITE); minWidth = 0; minimumWidth = 0
            background = rounded(T.accent, 24); setTextColor(Color.BLACK); setOnClickListener { sendText() }; pressable()
        }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { leftMargin = dp(6) })
        chat.addView(bottom)
        chatView = chat

        // --- mappa
        val mapCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setBackgroundColor(T.bg) }
        val mapHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(T.header); setPadding(dp(16), dp(8), dp(8), dp(8))
        }
        mapHeader.addView(TextView(this).apply {
            text = L.t("🗺️ Volo (offline)"); textSize = 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        mapHeader.addView(smallButton(L.t("Chiudi"), "#1D3560") { closeMap() }, LinearLayout.LayoutParams(-2, dp(40)))
        mapCol.addView(mapHeader)

        val destRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(T.bg2)
        }
        destInput = EditText(this).apply {
            hint = L.t("Destinazione: codice o città (es. BLQ, Atene)"); setSingleLine(); textSize = 14f
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = rounded(T.card, 10); setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextColor(T.text); setHintTextColor(T.sub)
            setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { applyDestination(); true } else false }
        }
        destRow.addView(destInput, LinearLayout.LayoutParams(0, -2, 1f))
        destRow.addView(smallButton(L.t("Imposta"), "#6A1B9A") { applyDestination() },
            LinearLayout.LayoutParams(-2, dp(40)).apply { leftMargin = dp(8) })
        mapCol.addView(destRow)

        val mapFrame = FrameLayout(this)
        bigMap = WorldMapView(this, interactive = true)
        mapFrame.addView(bigMap, FrameLayout.LayoutParams(-1, -1))
        val mapButtons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun mapBtn(t: String, action: () -> Unit) = Button(this).apply {
            text = t; textSize = 20f; setTextColor(T.text); minWidth = 0; minimumWidth = 0
            background = rounded(Color.parseColor("#CC16294A"), 24); setOnClickListener { action() }; pressable()
        }
        mapButtons.addView(mapBtn("+") { bigMap.zoomIn() }, LinearLayout.LayoutParams(dp(46), dp(46)).apply { bottomMargin = dp(8) })
        mapButtons.addView(mapBtn("−") { bigMap.zoomOut() }, LinearLayout.LayoutParams(dp(46), dp(46)).apply { bottomMargin = dp(8) })
        mapButtons.addView(mapBtn("◎") { recenterOnMe() }, LinearLayout.LayoutParams(dp(46), dp(46)))
        mapFrame.addView(mapButtons, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM).apply {
            rightMargin = dp(12); bottomMargin = dp(12)
        })
        mapCol.addView(mapFrame, LinearLayout.LayoutParams(-1, 0, 1f))

        gpsInfo = TextView(this).apply { textSize = 13.5f; setTextColor(T.text); setPadding(dp(14), dp(8), dp(14), dp(4)) }
        mapCol.addView(gpsInfo)
        gpsSettingsBtn = smallButton(L.t("Attiva la Posizione"), "#F2A900") {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }.apply { visibility = View.GONE }
        mapCol.addView(gpsSettingsBtn, LinearLayout.LayoutParams(-1, dp(42)).apply { leftMargin = dp(14); rightMargin = dp(14); bottomMargin = dp(6) })
        mapCol.addView(smallButton(L.t("📍 Condividi la mia posizione in chat"), "#1F7A66") { shareLocation() },
            LinearLayout.LayoutParams(-1, dp(46)).apply { leftMargin = dp(14); rightMargin = dp(14); bottomMargin = dp(10); topMargin = dp(4) })
        mapScreen = mapCol

        root.addView(joinView, FrameLayout.LayoutParams(-1, -1))
        root.addView(chat, FrameLayout.LayoutParams(-1, -1))
        root.addView(mapCol, FrameLayout.LayoutParams(-1, -1))
        gameUi = GameUi(this) { updateHeader() }
        root.addView(gameUi.root, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    private fun lp(bottom: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(bottom) }

    private fun who(nick: String, seat: String) = if (seat.isNotEmpty()) "$nick · $seat" else nick

    private fun updateHeader() {
        val s = svc ?: return
        if (!s.running) return
        if (thread == MeshService.THREAD_ALL) {
            titleText.text = "✈️ ${s.room}"
            statusText.text = L.t("Collegati: {0} · In rete: {1}", s.connectedCount, s.people.size)
        } else {
            val p = s.people[thread]
            val name = p?.let { who(it.nick, it.seat) } ?: s.items.lastOrNull { it.thread == thread && !it.mine }?.let { who(it.nick, it.seat) } ?: L.t("Privato")
            titleText.text = "🔒 $name"
            statusText.text = if (p == null) L.t("Non raggiungibile ora") else L.t("Privato cifrato · {0}", if (p.hops <= 1) L.t("vicino") else L.t("via {0} telefoni", p.hops))
        }
        val otherUnread = s.unread.filterKeys { it != thread }.values.sum()
        peopleBtn.text = if (otherUnread > 0) "👥 ${s.people.size} 🔴$otherUnread" else "👥 ${s.people.size}"
        backBtn.visibility = if (thread == MeshService.THREAD_ALL) View.GONE else View.VISIBLE
        val gm = s.games
        val gameAlert = (gm.group?.let { it.phase == "question" || it.phase == "wait" } ?: false) ||
                gm.duels.values.any { it.state == "incoming" || it.myTurn }
        gamesBtn.text = if (gameAlert) "🎮🔴" else "🎮"
        if (gameAlert && gamesBtn.tag != true) gamesBtn.pulse()
        gamesBtn.tag = gameAlert
        photoBtn.alpha = if (thread == MeshService.THREAD_ALL) 1f else 0.4f
    }

    // ---------------------------------------------------------------- rendering

    private fun renderThread() {
        val s = svc ?: return
        messagesBox.removeAllViews()
        val list = s.items.filter { it.thread == thread }.sortedBy { it.ts }.takeLast(300)
        list.forEach { renderItem(it, scrollAfter = false) }
        lastRenderedTs = list.lastOrNull()?.ts ?: 0L
        if (thread != MeshService.THREAD_ALL && messagesBox.childCount == 0)
            renderItem(ChatItem("x", "system", thread, "", "", "", L.t("Messaggi privati cifrati: li può leggere solo questa persona, anche se passano dai telefoni degli altri."), System.currentTimeMillis(), 0, true), false)
        scrollDown()
    }

    private fun renderItem(item: ChatItem, scrollAfter: Boolean = true, animate: Boolean = false) {
        when (item.kind) {
            "system" -> renderSystem(item.text)
            "text" -> bubbleShell(item) { b -> fillText(b, item) }
            "photo" -> bubbleShell(item) { b ->
                val bmp = loadThumb(item.photo)
                if (bmp == null) b.addView(TextView(this).apply { text = L.t("📷 (foto non disponibile)") })
                else {
                    val w = dp(230); val h = (bmp.height.toFloat() / bmp.width * w).roundToInt().coerceAtMost(dp(320))
                    b.addView(ImageView(this).apply {
                        setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP
                        setOnClickListener { showFullPhoto(item.photo) }
                    }, LinearLayout.LayoutParams(w, h))
                }
            }
            "loc" -> bubbleShell(item) { b ->
                val color = if (item.mine) Color.parseColor("#1E88E5") else markerColors[Math.floorMod(item.fromId.hashCode(), markerColors.size)]
                val thumb = WorldMapView(this, interactive = false).apply {
                    centerOn(item.lat, item.lon, 14f * resources.displayMetrics.density)
                    markers = listOf(WorldMapView.Marker(item.lat, item.lon, "", color))
                    setOnClickListener { openMap(doubleArrayOf(item.lat, item.lon)) }
                }
                b.addView(thumb, LinearLayout.LayoutParams(dp(230), dp(140)))
                b.addView(TextView(this).apply {
                    text = "📍 " + describePlace(item.lat, item.lon) + "\n" + formatAltSpeed(item.alt, item.spd)
                    textSize = 13f; setTextColor(T.text); setPadding(0, dp(4), 0, 0)
                }, LinearLayout.LayoutParams(dp(230), -2))
            }
        }
        if (animate && messagesBox.childCount > 0) {
            val v = messagesBox.getChildAt(messagesBox.childCount - 1)
            v.popIn(0, (if (item.mine) 40f else -40f) * resources.displayMetrics.density * (if (item.kind == "system") 0f else 1f))
        }
        if (scrollAfter) scrollDown()
    }

    /** Testo del messaggio; se tradotto mostra la traduzione e sotto l'originale. */
    private fun fillText(b: LinearLayout, item: ChatItem) {
        b.addView(TextView(this).apply {
            text = item.tr.ifEmpty { item.text }; textSize = 16f; setTextColor(T.text); tag = "txt"
        })
        if (item.tr.isNotEmpty()) {
            b.addView(TextView(this).apply {
                text = L.t("🌐 Tradotto da: {0}", L.languageName(item.trFrom)) + "\n" + item.text
                textSize = 12f; setTextColor(T.sub); setTypeface(typeface, Typeface.ITALIC)
                setPadding(0, dp(4), 0, 0)
            })
        }
    }

    override fun onItemUpdated(item: ChatItem) {
        if (chatView.visibility != View.VISIBLE || item.thread != thread) return
        val row = messagesBox.findViewWithTag<View>(item.id) ?: return
        val index = messagesBox.indexOfChild(row)
        messagesBox.removeView(row)
        renderItem(item, scrollAfter = false)
        val newRow = messagesBox.getChildAt(messagesBox.childCount - 1)
        messagesBox.removeView(newRow)
        messagesBox.addView(newRow, index)
        newRow.alpha = 0.3f; newRow.animate().alpha(1f).setDuration(400).start()
    }

    private fun showLanguagePicker() {
        AlertDialog.Builder(this).setTitle(L.t("🌐 Lingua dell'app"))
            .setSingleChoiceItems(L.names.toTypedArray(), L.idx) { d, i ->
                d.dismiss()
                if (L.codes[i] != L.lang) { L.set(this, L.codes[i]); recreate() }
            }.setNegativeButton(L.t("Annulla"), null).show()
    }

    private fun showTranslationLanguages() {
        Tx.refresh {
            val codes = Tx.offered
            val labels = codes.map { c ->
                L.languageName(c) + "   " + if (Tx.isDownloaded(c)) L.t("✓ scaricata") else L.t("⬇ scarica")
            }
            AlertDialog.Builder(this).setTitle(L.t("🌐 Lingue per tradurre offline"))
                .setItems(labels.toTypedArray()) { _, i ->
                    val c = codes[i]
                    if (Tx.isDownloaded(c)) return@setItems
                    Toast.makeText(this, L.t("Scarico {0}…", L.languageName(c)), Toast.LENGTH_SHORT).show()
                    Tx.download(c) { ok ->
                        Toast.makeText(this,
                            if (ok) L.t("{0} pronta ✓", L.languageName(c)) else L.t("Download non riuscito: serve una connessione internet"),
                            Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton(L.t("Chiudi"), null)
                .create().apply {
                    setMessage(null)
                    show()
                }
            Toast.makeText(this, L.t("Scarica le lingue prima del volo: serve internet, circa 30 MB ciascuna. Poi i messaggi in arrivo vengono tradotti anche senza connessione."), Toast.LENGTH_LONG).show()
        }
    }

    private fun bubbleShell(item: ChatItem, content: (LinearLayout) -> Unit) {
        val row = LinearLayout(this).apply { gravity = if (item.mine) Gravity.END else Gravity.START; setPadding(0, dp(3), 0, dp(3)); tag = item.id }
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(if (item.mine) T.mine else T.other, 14)
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        if (!item.mine && item.thread == MeshService.THREAD_ALL) bubble.addView(TextView(this).apply {
            text = who(item.nick, item.seat); textSize = 13f; typeface = Typeface.DEFAULT_BOLD; setTextColor(colorFor(item.nick))
            setOnClickListener { if (item.fromId.isNotEmpty()) switchThread(item.fromId) }
        })
        content(bubble)
        val meta = timeFmt.format(Date(item.ts)) + (if (item.hops > 0) " · " + L.t("via {0} telefoni", item.hops) else "") +
                (if (item.thread != MeshService.THREAD_ALL) " · 🔒" else "") +
                (if (item.mine) when (item.status) { "pending" -> "  ⏳"; "sent" -> "  ✓"; "delivered" -> "  ✓✓"; else -> "" } else "")
        bubble.addView(TextView(this).apply { text = meta; textSize = 11f; setTextColor(T.sub); gravity = Gravity.END }, LinearLayout.LayoutParams(-1, -2))
        row.addView(bubble, LinearLayout.LayoutParams(-2, -2).apply { if (item.mine) leftMargin = dp(48) else rightMargin = dp(48) })
        messagesBox.addView(row)
    }

    private fun renderSystem(text: String) {
        messagesBox.addView(TextView(this).apply {
            this.text = text; textSize = 12f; setTextColor(Color.parseColor("#BFD2E6")); gravity = Gravity.CENTER
            background = rounded(Color.parseColor("#1A2B44"), 10); setPadding(dp(10), dp(6), dp(10), dp(6))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(6); leftMargin = dp(24); rightMargin = dp(24) })
    }

    private fun scrollDown() = scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }

    private fun colorFor(name: String): Int {
        val palette = intArrayOf(0xFF1E88E5.toInt(), 0xFFD81B60.toInt(), 0xFF43A047.toInt(),
            0xFF8E24AA.toInt(), 0xFFF4511E.toInt(), 0xFF00897B.toInt(), 0xFF6D4C41.toInt())
        return palette[Math.floorMod(name.hashCode(), palette.size)]
    }

    private fun loadThumb(name: String): Bitmap? {
        thumbs.get(name)?.let { return it }
        val f = svc?.store?.photoFile(name) ?: return null
        if (!f.exists()) return null
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, b)
        var sample = 1
        while (max(b.outWidth, b.outHeight) / (sample * 2) >= 600) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        thumbs.put(name, bmp)
        return bmp
    }

    private fun showFullPhoto(name: String) {
        val f = svc?.store?.photoFile(name) ?: return
        val bmp = BitmapFactory.decodeFile(f.path) ?: return
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(ImageView(this).apply {
            setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.BLACK)
            setOnClickListener { d.dismiss() }
        })
        d.show()
    }

    // ---------------------------------------------------------------- navigazione

    private fun showChat() {
        joinView.visibility = View.GONE
        mapScreen.visibility = View.GONE
        if (chatView.visibility != View.VISIBLE) chatView.fadeIn()
        svc?.let { it.listener = this; it.uiVisible = true }
        switchThread(thread)
    }

    private fun switchThread(t: String) {
        thread = t
        svc?.let { it.viewingThread = t; it.markRead(t) }
        msgInput.hint = L.t(if (t == MeshService.THREAD_ALL) "Scrivi a tutti" else "Messaggio privato")
        renderThread()
        updateHeader()
    }

    private fun showMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 3, 0, L.t(if (Tx.enabled) "🌐 Traduzione automatica: attiva" else "🌐 Traduzione automatica: spenta"))
        pm.menu.add(0, 4, 1, L.t("🌐 Lingue per tradurre offline"))
        pm.menu.add(0, 5, 2, L.t("🌐 Lingua dell'app") + " · " + L.names[L.idx])
        pm.menu.add(0, 1, 3, L.t("Cancella cronologia di questa stanza"))
        pm.menu.add(0, 2, 4, L.t("Esci dalla stanza"))
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> AlertDialog.Builder(this).setMessage(L.t("Cancellare messaggi, foto e traccia del volo di \"{0}\"?", svc?.room))
                    .setPositiveButton(L.t("Cancella")) { _, _ -> svc?.clearHistory(); renderThread() }
                    .setNegativeButton(L.t("Annulla"), null).show()
                3 -> { Tx.enabled = !Tx.enabled; Toast.makeText(this, L.t(if (Tx.enabled) "🌐 Traduzione automatica: attiva" else "🌐 Traduzione automatica: spenta"), Toast.LENGTH_SHORT).show() }
                4 -> showTranslationLanguages()
                5 -> showLanguagePicker()
                2 -> leave()
            }
            true
        }
        pm.show()
    }

    private fun showPeople() {
        val s = svc ?: return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        val dialog = AlertDialog.Builder(this).setTitle(L.t("A bordo ({0})", s.people.size + 1))
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton(L.t("Chiudi"), null).create()
        fun row(title: String, sub: String, badge: Int, onClick: (() -> Unit)?) {
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(10))
                background = rounded(T.card, 10)
                addView(TextView(this@MainActivity).apply {
                    text = title + if (badge > 0) "   🔴 $badge" else ""; textSize = 16f; setTextColor(T.text)
                    typeface = Typeface.DEFAULT_BOLD
                })
                addView(TextView(this@MainActivity).apply { text = sub; textSize = 12f; setTextColor(T.sub) })
                if (onClick != null) setOnClickListener { dialog.dismiss(); onClick() }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        row(L.t("💬 Chat di gruppo"), L.t("Tutti in \"{0}\"", s.room), s.unread[MeshService.THREAD_ALL] ?: 0) { switchThread(MeshService.THREAD_ALL) }
        row("👤 " + L.t("{0} (tu)", who(s.nick, s.seat)), L.t("Questo telefono"), 0, null)
        val list = s.people.entries.sortedWith(compareBy<Map.Entry<String, MeshService.Person>>({ seatSortKey(it.value.seat) }, { it.value.nick.lowercase() }))
        if (list.isEmpty()) box.addView(TextView(this).apply {
            text = L.t("Nessun altro ancora. Aspetta qualche secondo con Bluetooth e Wi‑Fi accesi."); setPadding(dp(8), dp(8), dp(8), dp(8))
        })
        for ((id, p) in list) {
            val dist = if (p.hops <= 1) L.t("vicino a te") else L.t("via {0} telefoni", p.hops)
            row("🔒 ${who(p.nick, p.seat)}", L.t("Tocca per un messaggio privato · {0}", dist), s.unread[id] ?: 0) { switchThread(id) }
        }
        dialog.show()
    }

    /** Ordina i posti in modo naturale: 2A prima di 10C. */
    private fun seatSortKey(seat: String): String {
        val num = seat.takeWhile { it.isDigit() }
        return if (num.isEmpty()) "zzz$seat" else num.padStart(3, '0') + seat.drop(num.length)
    }

    private fun showQuick() {
        val quick = QUICK.map { L.t(it) }
        AlertDialog.Builder(this).setTitle(L.t(if (thread == MeshService.THREAD_ALL) "Messaggio rapido a tutti" else "Messaggio rapido privato"))
            .setItems(quick.toTypedArray()) { _, i -> svc?.sendText(thread, quick[i]) }
            .setNegativeButton(L.t("Annulla"), null).show()
    }

    // ---------------------------------------------------------------- ingresso / uscita

    private fun onJoinClicked() {
        val nick = nickInput.text.toString().trim().replace("|", "")
        val seat = seatInput.text.toString().trim().uppercase(Locale.ROOT).replace("|", "").take(5)
        val room = roomInput.text.toString().trim().uppercase(Locale.ROOT).replace("|", "")
        if (nick.isEmpty() || room.isEmpty()) { Toast.makeText(this, L.t("Inserisci nickname e codice"), Toast.LENGTH_SHORT).show(); return }
        getSharedPreferences("cabina", MODE_PRIVATE).edit().putString("nick", nick).putString("room", room).putString("seat", seat).apply()
        if (hasPerms()) startService() else requestPermissions(neededPerms(), REQ_PERMS)
    }

    private fun startService() {
        MeshService.start(this)
        thread = MeshService.THREAD_ALL
        waitForService(0)
    }

    private fun waitForService(tries: Int) {
        if (svc?.running == true) { showChat(); return }
        if (tries > 30) { Toast.makeText(this, L.t("Non riesco ad avviare il servizio"), Toast.LENGTH_LONG).show(); return }
        handler.postDelayed({ waitForService(tries + 1) }, 150)
    }

    private fun leave() {
        svc?.leave()
        thread = MeshService.THREAD_ALL
        mapScreen.visibility = View.GONE
        chatView.visibility = View.GONE
        gameUi.root.visibility = View.GONE
        joinView.fadeIn()
    }

    private fun requiredPerms(): List<String> {
        val l = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) {
            l += Manifest.permission.BLUETOOTH_SCAN; l += Manifest.permission.BLUETOOTH_ADVERTISE; l += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.NEARBY_WIFI_DEVICES
        return l
    }

    private fun neededPerms(): Array<String> {
        val l = requiredPerms().toMutableList()
        if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.POST_NOTIFICATIONS
        return l.toTypedArray()
    }

    private fun hasPerms() = requiredPerms().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERMS) return
        if (hasPerms()) startService()
        else Toast.makeText(this, L.t("Servono i permessi Dispositivi vicini e Posizione"), Toast.LENGTH_LONG).show()
    }

    // ---------------------------------------------------------------- invio

    private fun sendText() {
        val text = msgInput.text.toString().trim()
        if (text.isEmpty()) return
        svc?.sendText(thread, text)
        msgInput.setText("")
    }

    @Suppress("DEPRECATION")
    private fun pickPhoto() {
        if (thread != MeshService.THREAD_ALL) {
            Toast.makeText(this, L.t("Per ora le foto si mandano solo nella chat di gruppo"), Toast.LENGTH_SHORT).show(); return
        }
        val i = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE) }
        startActivityForResult(Intent.createChooser(i, L.t("Scegli una foto")), REQ_PHOTO)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        Toast.makeText(this, L.t("Preparo la foto…"), Toast.LENGTH_SHORT).show()
        Thread {
            val bytes = try { compressPhoto(uri) } catch (_: Exception) { null }
            runOnUiThread {
                if (bytes == null) Toast.makeText(this, L.t("Non riesco ad aprire questa foto"), Toast.LENGTH_SHORT).show()
                else svc?.sendPhoto(bytes)
            }
        }.start()
    }

    /** Riduce la foto a max ~1024 px e ~170 KB, raddrizzandola secondo l'EXIF. */
    private fun compressPhoto(uri: Uri): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1024) sample *= 2
        val bmp = contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IllegalStateException("decode")
        val rotation = try {
            contentResolver.openInputStream(uri)!!.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
        } catch (_: Exception) { 0f }
        var maxSide = 1024
        var quality = 62
        while (true) {
            val longSide = max(bmp.width, bmp.height)
            val f = if (longSide > maxSide) maxSide.toFloat() / longSide else 1f
            val mtx = Matrix().apply { postScale(f, f); postRotate(rotation) }
            val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, mtx, true)
            val bytes = ByteArrayOutputStream().use { s -> out.compress(Bitmap.CompressFormat.JPEG, quality, s); s.toByteArray() }
            if (out !== bmp) out.recycle()
            if (bytes.size <= PHOTO_MAX_BYTES || maxSide <= 480) return bytes
            if (quality > 45) quality -= 10 else maxSide = (maxSide * 0.75).toInt()
        }
    }

    // ---------------------------------------------------------------- mappa e info volo

    private fun describePlace(lat: Double, lon: Double): String {
        val near = WorldMapView.nearestCity(lat, lon)
        val coords = String.format(Locale.ITALY, "%.4f, %.4f", lat, lon)
        return when {
            near == null -> coords
            near.second < 15 -> L.t("Su {0} · {1}", near.first.name, coords)
            else -> L.t("A {0} km da {1} · {2}", near.second.roundToInt(), near.first.name, coords)
        }
    }

    private fun formatAltSpeed(alt: Double, speedKmh: Double): String {
        val a = if (alt.isNaN()) L.t("quota —") else L.t("quota {0} m ({1} ft)", alt.roundToInt(), (alt * 3.28084).roundToInt())
        val s = if (speedKmh.isNaN()) L.t("velocità —") else "${speedKmh.roundToInt()} km/h"
        return "$a · $s"
    }

    private fun cardinal(b: Float): String {
        val dirs = L.t("N NE E SE S SO O NO").split(" ")
        return dirs[Math.floorMod(((b + 22.5f) / 45f).toInt(), 8)]
    }

    private fun applyDestination() {
        val s = svc ?: return
        val q = destInput.text.toString()
        if (q.isBlank()) { s.setDestination(null); refreshGpsInfo(); return }
        val a = Airports.find(q)
        if (a == null) { Toast.makeText(this, L.t("Aeroporto non trovato. Prova col codice (es. FCO)"), Toast.LENGTH_LONG).show(); return }
        s.setDestination(a)
        destInput.setText(a.iata)
        destInput.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(destInput.windowToken, 0)
        refreshGpsInfo()
        Toast.makeText(this, L.t("Destinazione: {0}", a.name), Toast.LENGTH_SHORT).show()
    }

    private fun refreshMapLayers() {
        val s = svc ?: return
        val l = s.myLoc
        bigMap.track = s.track
        bigMap.me = l?.let {
            doubleArrayOf(it.latitude, it.longitude, if (it.hasBearing() && it.hasSpeed() && it.speed > 2f) it.bearing.toDouble() else Double.NaN)
        }
        // ultima posizione condivisa da ciascuna persona
        val last = LinkedHashMap<String, ChatItem>()
        s.items.filter { it.kind == "loc" && !it.mine }.forEach { last[it.fromId] = it }
        bigMap.markers = last.values.map {
            WorldMapView.Marker(it.lat, it.lon, it.nick, markerColors[Math.floorMod(it.fromId.hashCode(), markerColors.size)])
        }
        val d = s.destination
        bigMap.destination = d?.let { WorldMapView.Marker(it.lat, it.lon, it.iata, Color.parseColor("#6A1B9A")) }
        val from = l?.let { doubleArrayOf(it.latitude, it.longitude) } ?: s.track.lastOrNull()
        bigMap.route = if (d != null && from != null) WorldMapView.greatCircle(from[0], from[1], d.lat, d.lon) else emptyList()
        if (l != null && bigMap.followMe && mapScreen.visibility == View.VISIBLE) bigMap.centerOn(l.latitude, l.longitude)
        else bigMap.invalidate()
    }

    private fun refreshGpsInfo() {
        val s = svc ?: return
        val enabled = s.gpsEnabled()
        gpsSettingsBtn.visibility = if (enabled) View.GONE else View.VISIBLE
        val l = s.myLoc
        val sb = StringBuilder()
        when {
            !enabled -> sb.append(L.t("La Posizione (GPS) è spenta. Attivala: in modalità aereo il GPS funziona lo stesso."))
            l == null -> sb.append(L.t("In attesa del segnale GPS… (satelliti visti: {0}, usati: {1})\nIn aereo avvicina il telefono al finestrino: possono servire 1–5 minuti.", s.satsSeen, s.satsUsed))
            else -> {
                val spd = if (l.hasSpeed()) l.speed * 3.6 else Double.NaN
                val alt = if (l.hasAltitude()) l.altitude else Double.NaN
                val dir = if (l.hasBearing() && l.hasSpeed() && l.speed > 2f) L.t(" · rotta {0}° {1}", l.bearing.roundToInt(), cardinal(l.bearing)) else ""
                sb.append("📍 ").append(describePlace(l.latitude, l.longitude)).append('\n')
                val country = WorldMapView.countryAt(l.latitude, l.longitude)
                if (country != null) sb.append(L.t("🌍 Stai sorvolando: {0}", country)).append('\n')
                else {
                    val near = WorldMapView.nearestCity(l.latitude, l.longitude)?.first
                    sb.append(L.t("🌊 Sopra il mare")).append(if (near != null) L.t(" (verso {0}, {1})", near.name, near.country) else "").append('\n')
                }
                sb.append(formatAltSpeed(alt, spd)).append(dir).append('\n')
                val d = s.destination
                if (d != null) {
                    val rem = WorldMapView.distanceKm(l.latitude, l.longitude, d.lat, d.lon)
                    sb.append(L.t("🛬 {0}: mancano {1} km", d.label(), rem.roundToInt()))
                    if (!spd.isNaN() && spd > 150) {
                        val min = (rem / spd * 60).roundToInt()
                        val eta = timeFmt.format(Date(System.currentTimeMillis() + min * 60_000L))
                        sb.append(L.t(" · arrivo stimato {0} (tra {1})", eta, if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"))
                    }
                    sb.append('\n')
                }
                if (s.trackKm > 1) sb.append(L.t("🛫 Percorsi {0} km · ", s.trackKm.roundToInt()))
                sb.append(L.t("±{0} m · satelliti {1}/{2}", l.accuracy.roundToInt(), s.satsUsed, s.satsSeen))
                val age = (System.currentTimeMillis() - l.time) / 1000
                if (age > 30) sb.append(L.t(" · ultimo dato {0}s fa", age))
            }
        }
        if (s.destination == null && l != null) sb.append(L.t("\nImposta la destinazione in alto per distanza e orario d'arrivo."))
        gpsInfo.text = sb.toString()
    }

    private fun openMap(focus: DoubleArray?) {
        val s = svc ?: return
        s.startGps()
        destInput.setText(s.destination?.iata ?: "")
        chatView.visibility = View.GONE
        mapScreen.fadeIn()
        refreshMapLayers()
        val l = s.myLoc
        when {
            focus != null -> { bigMap.followMe = false; bigMap.centerOn(focus[0], focus[1], 14f * resources.displayMetrics.density) }
            l != null -> { bigMap.followMe = true; bigMap.centerOn(l.latitude, l.longitude) }
            s.track.isNotEmpty() -> bigMap.centerOn(s.track.last()[0], s.track.last()[1])
        }
        refreshGpsInfo()
    }

    private fun closeMap() {
        mapScreen.visibility = View.GONE
        chatView.fadeIn()
        renderThread()
    }

    private fun recenterOnMe() {
        val l = svc?.myLoc
        if (l == null) { Toast.makeText(this, L.t("Ancora nessun segnale GPS"), Toast.LENGTH_SHORT).show(); return }
        bigMap.followMe = true
        bigMap.centerOn(l.latitude, l.longitude)
    }

    private fun shareLocation() {
        val s = svc ?: return
        if (!s.shareLocation()) { Toast.makeText(this, L.t("Aspetta il segnale GPS"), Toast.LENGTH_SHORT).show(); return }
        thread = MeshService.THREAD_ALL
        closeMap()
        switchThread(MeshService.THREAD_ALL)
    }
}
