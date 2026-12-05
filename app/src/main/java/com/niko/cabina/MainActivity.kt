package com.niko.cabina

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Cabina — chat offline di gruppo.
 * I telefoni si trovano via Bluetooth/Wi-Fi (Google Nearby Connections, senza internet)
 * e ogni telefono inoltra i messaggi ai suoi vicini (mesh a "inondazione" con TTL).
 */
class MainActivity : Activity() {

    companion object {
        private const val SERVICE_ID = "com.niko.cabina.mesh"
        private const val REQ_PERMS = 42
        private const val MAX_TTL = 6
        private const val TICK_MS = 10_000L
        private const val PEOPLE_TIMEOUT_MS = 45_000L
    }

    private lateinit var client: ConnectionsClient
    private val handler = Handler(Looper.getMainLooper())
    private val strategy = Strategy.P2P_CLUSTER

    private val myId = UUID.randomUUID().toString().replace("-", "").take(8)
    private var nick = ""
    private var room = ""
    private var running = false
    private var counter = 0

    private val connected = mutableSetOf<String>()          // endpoint collegati direttamente
    private val pending = mutableSetOf<String>()            // connessioni in corso
    private val found = mutableMapOf<String, String>()      // endpointId -> peerId trovati
    private val seen = LinkedHashSet<String>()              // id messaggi già visti
    private val people = mutableMapOf<String, Pair<String, Long>>() // peerId -> (nick, ultimo segnale)

    private lateinit var joinView: View
    private lateinit var chatView: View
    private lateinit var nickInput: EditText
    private lateinit var roomInput: EditText
    private lateinit var titleText: TextView
    private lateinit var statusText: TextView
    private lateinit var messagesBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var msgInput: EditText

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.ITALY)

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = Nearby.getConnectionsClient(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
    }

    override fun onDestroy() {
        if (running) stopMesh()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (running) leave() else super.onBackPressed()
    }

    // ---------------------------------------------------------------- UI

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 16) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }

    private fun buildUi() {
        val prefs = getSharedPreferences("cabina", MODE_PRIVATE)
        val root = FrameLayout(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(Color.parseColor("#ECE5DD"))
        }

        // --- schermata di ingresso
        val join = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
            setBackgroundColor(Color.parseColor("#0B3D5C"))
        }
        join.addView(TextView(this).apply {
            text = "✈️ Cabina"; textSize = 34f; setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        })
        join.addView(TextView(this).apply {
            text = "Chat offline con le persone vicine.\nFunziona senza internet, anche in modalità aereo\n(con Bluetooth e Wi‑Fi accesi)."
            textSize = 15f; setTextColor(Color.parseColor("#CFE3F0")); gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(32))
        })
        nickInput = EditText(this).apply {
            hint = "Il tuo nickname"; setSingleLine()
            setText(prefs.getString("nick", ""))
            background = rounded(Color.WHITE, 12); setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        roomInput = EditText(this).apply {
            hint = "Codice volo o gruppo (es. AZ1234)"; setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setText(prefs.getString("room", ""))
            background = rounded(Color.WHITE, 12); setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        join.addView(nickInput, lp(matchW = true, bottom = 12))
        join.addView(roomInput, lp(matchW = true, bottom = 20))
        join.addView(Button(this).apply {
            text = "Entra"; textSize = 17f; setTextColor(Color.WHITE)
            background = rounded(Color.parseColor("#F2A900"), 12)
            setOnClickListener { onJoinClicked() }
        }, lp(matchW = true))
        join.addView(TextView(this).apply {
            text = "Tutti devono usare lo stesso codice.\nPiù persone ci sono, più lontano arrivano i messaggi."
            textSize = 13f; setTextColor(Color.parseColor("#9FC2D8")); gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, 0)
        })
        joinView = join

        // --- schermata chat
        val chat = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B3D5C"))
            setPadding(dp(16), dp(10), dp(8), dp(10))
        }
        val headerTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleText = TextView(this).apply { textSize = 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD }
        statusText = TextView(this).apply { textSize = 12f; setTextColor(Color.parseColor("#CFE3F0")) }
        headerTexts.addView(titleText); headerTexts.addView(statusText)
        header.addView(headerTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(Button(this).apply {
            text = "Esci"; setTextColor(Color.WHITE); background = rounded(Color.parseColor("#1E5A80"), 10)
            setOnClickListener { leave() }
        })
        chat.addView(header)

        messagesBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        scroll = ScrollView(this).apply { addView(messagesBox) }
        chat.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(8))
        }
        msgInput = EditText(this).apply {
            hint = "Scrivi un messaggio"; maxLines = 4
            imeOptions = EditorInfo.IME_ACTION_SEND
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = rounded(Color.WHITE, 22); setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) { sendText(); true } else false
            }
        }
        bottom.addView(msgInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(Button(this).apply {
            text = "➤"; textSize = 18f; setTextColor(Color.WHITE)
            background = rounded(Color.parseColor("#128C7E"), 24)
            setOnClickListener { sendText() }
        }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { leftMargin = dp(6) })
        chat.addView(bottom)
        chatView = chat

        root.addView(join, FrameLayout.LayoutParams(-1, -1))
        root.addView(chat, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    private fun lp(matchW: Boolean = false, bottom: Int = 0) = LinearLayout.LayoutParams(
        if (matchW) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(bottom) }

    private fun addBubble(name: String, text: String, ts: Long, mine: Boolean, hops: Int) {
        val row = LinearLayout(this).apply {
            gravity = if (mine) Gravity.END else Gravity.START
            setPadding(0, dp(3), 0, dp(3))
        }
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(if (mine) Color.parseColor("#DCF8C6") else Color.WHITE, 12)
            setPadding(dp(12), dp(8), dp(12), dp(6))
        }
        if (!mine) bubble.addView(TextView(this).apply {
            this.text = name; textSize = 13f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorFor(name))
        })
        bubble.addView(TextView(this).apply { this.text = text; textSize = 16f; setTextColor(Color.parseColor("#111111")) })
        val meta = timeFmt.format(Date(ts)) + if (hops > 0) " · via $hops telefoni" else ""
        bubble.addView(TextView(this).apply {
            this.text = meta; textSize = 11f; setTextColor(Color.GRAY); gravity = Gravity.END
        })
        row.addView(bubble, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (mine) leftMargin = dp(48) else rightMargin = dp(48)
        })
        messagesBox.addView(row)
        scrollDown()
    }

    private fun system(text: String) {
        messagesBox.addView(TextView(this).apply {
            this.text = text; textSize = 12f; setTextColor(Color.parseColor("#555555"))
            gravity = Gravity.CENTER
            background = rounded(Color.parseColor("#FFF5C4"), 10)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6); bottomMargin = dp(6); leftMargin = dp(24); rightMargin = dp(24)
        })
        scrollDown()
    }

    private fun scrollDown() = scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }

    private fun colorFor(name: String): Int {
        val palette = intArrayOf(0xFF1E88E5.toInt(), 0xFFD81B60.toInt(), 0xFF43A047.toInt(),
            0xFF8E24AA.toInt(), 0xFFF4511E.toInt(), 0xFF00897B.toInt(), 0xFF6D4C41.toInt())
        return palette[Math.floorMod(name.hashCode(), palette.size)]
    }

    private fun updateStatus() {
        if (!running) return
        titleText.text = "✈️ $room"
        statusText.text = "Collegati direttamente: ${connected.size} · Persone in rete: ${people.size}"
    }

    // ---------------------------------------------------------------- ingresso / uscita

    private fun onJoinClicked() {
        nick = nickInput.text.toString().trim().replace("|", "")
        room = roomInput.text.toString().trim().uppercase(Locale.ROOT).replace("|", "")
        if (nick.isEmpty() || room.isEmpty()) {
            Toast.makeText(this, "Inserisci nickname e codice", Toast.LENGTH_SHORT).show(); return
        }
        getSharedPreferences("cabina", MODE_PRIVATE).edit()
            .putString("nick", nick).putString("room", room).apply()
        if (hasPerms()) startMesh() else requestPermissions(neededPerms(), REQ_PERMS)
    }

    private fun leave() {
        stopMesh()
        chatView.visibility = View.GONE
        joinView.visibility = View.VISIBLE
    }

    private fun neededPerms(): Array<String> {
        val l = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) {
            l += Manifest.permission.BLUETOOTH_SCAN
            l += Manifest.permission.BLUETOOTH_ADVERTISE
            l += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.NEARBY_WIFI_DEVICES
        return l.toTypedArray()
    }

    private fun hasPerms() = neededPerms().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERMS) return
        if (hasPerms()) startMesh()
        else Toast.makeText(this, "Servono i permessi Dispositivi vicini e Posizione", Toast.LENGTH_LONG).show()
    }

    // ---------------------------------------------------------------- mesh

    private fun myName() = "$room|$myId|$nick"

    private fun parseName(name: String): Triple<String, String, String>? {
        val p = name.split("|", limit = 3)
        return if (p.size == 3) Triple(p[0], p[1], p[2]) else null
    }

    private fun startMesh() {
        running = true
        connected.clear(); pending.clear(); found.clear(); people.clear()
        joinView.visibility = View.GONE
        chatView.visibility = View.VISIBLE
        messagesBox.removeAllViews()
        system("Sei in \"$room\" come $nick.\nCerco altri telefoni vicini…\nRicorda: Bluetooth e Wi‑Fi accesi (e la posizione su alcuni telefoni).")
        updateStatus()

        client.startAdvertising(myName(), SERVICE_ID, lifecycle,
            AdvertisingOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { system("Errore visibilità: ${it.message}") }
        client.startDiscovery(SERVICE_ID, discovery,
            DiscoveryOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { system("Errore ricerca: ${it.message}") }

        handler.removeCallbacks(tick)
        handler.postDelayed(tick, TICK_MS)
    }

    private fun stopMesh() {
        running = false
        handler.removeCallbacks(tick)
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        connected.clear(); pending.clear(); found.clear(); people.clear()
    }

    /** Ogni 10 s: annuncia la presenza, ritenta le connessioni, pulisce chi è sparito. */
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            sendPresence()
            for ((endpointId, peerId) in found.toMap()) tryConnect(endpointId, peerId)
            val now = System.currentTimeMillis()
            people.entries.removeAll { now - it.value.second > PEOPLE_TIMEOUT_MS }
            updateStatus()
            handler.postDelayed(this, TICK_MS)
        }
    }

    private fun tryConnect(endpointId: String, peerId: String) {
        if (!running || endpointId in connected || endpointId in pending) return
        // Solo uno dei due chiede la connessione, per evitare richieste incrociate.
        if (myId >= peerId) return
        pending += endpointId
        client.requestConnection(myName(), endpointId, lifecycle)
            .addOnFailureListener { pending -= endpointId }
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val p = parseName(info.endpointName) ?: return
            if (p.first != room || p.second == myId) return
            found[endpointId] = p.second
            tryConnect(endpointId, p.second)
        }

        override fun onEndpointLost(endpointId: String) {
            found.remove(endpointId)
        }
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            val p = parseName(info.endpointName)
            if (running && p != null && p.first == room) client.acceptConnection(endpointId, payloadCb)
            else client.rejectConnection(endpointId)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            pending -= endpointId
            if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                connected += endpointId
                sendPresence()
            }
            updateStatus()
        }

        override fun onDisconnected(endpointId: String) {
            connected -= endpointId
            updateStatus()
        }
    }

    private val payloadCb = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            try {
                handle(JSONObject(String(bytes, Charsets.UTF_8)), endpointId)
            } catch (_: Exception) { }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
    }

    private fun markSeen(id: String): Boolean {
        if (!seen.add(id)) return false
        if (seen.size > 2000) {
            val it = seen.iterator(); it.next(); it.remove()
        }
        return true
    }

    private fun makeMsg(type: String, text: String = "") = JSONObject().apply {
        put("id", "$myId-${counter++}-${System.currentTimeMillis()}")
        put("room", room)
        put("from", myId)
        put("nick", nick)
        put("type", type)
        put("text", text)
        put("ts", System.currentTimeMillis())
        put("ttl", MAX_TTL)
    }

    private fun handle(m: JSONObject, fromEndpoint: String) {
        if (!running) return
        val id = m.optString("id")
        if (id.isEmpty() || !markSeen(id)) return
        if (m.optString("room") != room) return

        val sender = m.optString("from")
        val senderNick = m.optString("nick", "?")
        val ttl = m.optInt("ttl", 0)
        if (sender != myId) {
            val isNew = sender !in people
            people[sender] = senderNick to System.currentTimeMillis()
            if (isNew && m.optString("type") == "presence") system("$senderNick è nella rete")
        }

        if (m.optString("type") == "msg") {
            addBubble(senderNick, m.optString("text"), m.optLong("ts", System.currentTimeMillis()),
                mine = false, hops = MAX_TTL - ttl)
        }

        // Inoltro ai vicini (tranne a chi ce l'ha mandato)
        if (ttl - 1 > 0) {
            m.put("ttl", ttl - 1)
            broadcast(m, except = fromEndpoint)
        }
        updateStatus()
    }

    private fun broadcast(m: JSONObject, except: String?) {
        val targets = connected.filter { it != except }
        if (targets.isEmpty()) return
        client.sendPayload(targets, Payload.fromBytes(m.toString().toByteArray(Charsets.UTF_8)))
    }

    private fun sendPresence() {
        if (!running || connected.isEmpty()) return
        val m = makeMsg("presence")
        markSeen(m.getString("id"))
        broadcast(m, null)
    }

    private fun sendText() {
        val text = msgInput.text.toString().trim()
        if (text.isEmpty() || !running) return
        val m = makeMsg("msg", text)
        markSeen(m.getString("id"))
        addBubble(nick, text, m.getLong("ts"), mine = true, hops = 0)
        msgInput.setText("")
        if (connected.isEmpty()) system("Nessuno collegato: il messaggio non è arrivato a nessuno.")
        else broadcast(m, null)
    }
}
