package com.niko.cabina

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.Base64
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
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Cabina — chat offline di gruppo.
 * I telefoni si trovano via Bluetooth/Wi-Fi (Google Nearby Connections, senza internet)
 * e ogni telefono inoltra i messaggi ai suoi vicini (mesh a "inondazione" con TTL).
 * v0.2: foto (divise in pezzi da ~18 KB) e posizione GPS su mappa offline.
 */
class MainActivity : Activity() {

    companion object {
        private const val SERVICE_ID = "com.niko.cabina.mesh"
        private const val REQ_PERMS = 42
        private const val REQ_PHOTO = 43
        private const val MAX_TTL = 6
        private const val TICK_MS = 10_000L
        private const val PEOPLE_TIMEOUT_MS = 45_000L
        private const val CHUNK_BYTES = 18_000          // < 32 KB per payload dopo base64 + JSON
        private const val PHOTO_MAX_BYTES = 170_000
    }

    private lateinit var client: ConnectionsClient
    private val handler = Handler(Looper.getMainLooper())
    private val strategy = Strategy.P2P_CLUSTER

    private val myId = UUID.randomUUID().toString().replace("-", "").take(8)
    private var nick = ""
    private var room = ""
    private var running = false
    private var counter = 0

    private val connected = mutableSetOf<String>()
    private val pending = mutableSetOf<String>()
    private val found = mutableMapOf<String, String>()
    private val seen = LinkedHashSet<String>()
    private val people = mutableMapOf<String, Pair<String, Long>>()

    // foto in arrivo: id foto -> pezzi
    private class PhotoBuf(val n: Int, val nick: String, val ts: Long, val hops: Int) {
        val parts = arrayOfNulls<String>(n)
        var got = 0
    }
    private val photoBufs = mutableMapOf<String, PhotoBuf>()

    // posizione
    private lateinit var locationManager: LocationManager
    private var myLoc: Location? = null
    private val track = ArrayList<DoubleArray>()
    private var satsUsed = 0
    private var satsSeen = 0
    private var gpsOn = false
    private val othersPos = mutableMapOf<String, WorldMapView.Marker>()

    // viste
    private lateinit var joinView: View
    private lateinit var chatView: View
    private lateinit var mapScreen: View
    private lateinit var nickInput: EditText
    private lateinit var roomInput: EditText
    private lateinit var titleText: TextView
    private lateinit var statusText: TextView
    private lateinit var messagesBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var msgInput: EditText
    private lateinit var bigMap: WorldMapView
    private lateinit var gpsInfo: TextView
    private lateinit var gpsSettingsBtn: Button

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.ITALY)
    private val markerColors = intArrayOf(0xFFD81B60.toInt(), 0xFF43A047.toInt(), 0xFF8E24AA.toInt(),
        0xFFF4511E.toInt(), 0xFF00897B.toInt(), 0xFF6D4C41.toInt(), 0xFFFDD835.toInt())

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = Nearby.getConnectionsClient(this)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        if (running) startGps()   // es. dopo aver attivato la posizione nelle impostazioni
    }

    override fun onDestroy() {
        if (running) stopMesh()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            mapScreen.visibility == View.VISIBLE -> closeMap()
            running -> leave()
            else -> super.onBackPressed()
        }
    }

    // ---------------------------------------------------------------- UI

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 16) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }

    private fun smallButton(label: String, bg: String, onClick: () -> Unit) = Button(this).apply {
        text = label; setTextColor(Color.WHITE); textSize = 15f; isAllCaps = false
        background = rounded(Color.parseColor(bg), 10)
        minWidth = 0; minimumWidth = 0; setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener { onClick() }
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
            text = "Tutti devono usare lo stesso codice.\nPiù persone ci sono, più lontano arrivano i messaggi.\n\nv0.2 · © 2026 nikorma — Orma Studio"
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
        header.addView(smallButton("🗺️ Mappa", "#1E5A80") { openMap(null) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { rightMargin = dp(6) })
        header.addView(smallButton("Esci", "#1E5A80") { leave() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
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
        bottom.addView(Button(this).apply {
            text = "📷"; textSize = 18f
            background = rounded(Color.parseColor("#D0D7DC"), 24)
            setOnClickListener { pickPhoto() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(6) })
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

        // --- schermata mappa
        val mapCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            setBackgroundColor(Color.WHITE)
        }
        val mapHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B3D5C"))
            setPadding(dp(16), dp(10), dp(8), dp(10))
        }
        mapHeader.addView(TextView(this).apply {
            text = "🗺️ Posizione (offline)"; textSize = 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        mapHeader.addView(smallButton("Chiudi", "#1E5A80") { closeMap() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        mapCol.addView(mapHeader)

        val mapFrame = FrameLayout(this)
        bigMap = WorldMapView(this, interactive = true)
        mapFrame.addView(bigMap, FrameLayout.LayoutParams(-1, -1))
        val mapButtons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun mapBtn(t: String, action: () -> Unit) = Button(this).apply {
            text = t; textSize = 20f; setTextColor(Color.parseColor("#0B3D5C"))
            background = rounded(Color.WHITE, 24); setOnClickListener { action() }
        }
        mapButtons.addView(mapBtn("+") { bigMap.zoomIn() }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(8) })
        mapButtons.addView(mapBtn("−") { bigMap.zoomOut() }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(8) })
        mapButtons.addView(mapBtn("◎") { recenterOnMe() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        mapFrame.addView(mapButtons, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM).apply {
            rightMargin = dp(12); bottomMargin = dp(12)
        })
        mapCol.addView(mapFrame, LinearLayout.LayoutParams(-1, 0, 1f))

        gpsInfo = TextView(this).apply {
            textSize = 14f; setTextColor(Color.parseColor("#222222")); setPadding(dp(16), dp(10), dp(16), dp(4))
        }
        mapCol.addView(gpsInfo)
        gpsSettingsBtn = smallButton("Attiva la Posizione", "#F2A900") {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }.apply { visibility = View.GONE }
        mapCol.addView(gpsSettingsBtn, LinearLayout.LayoutParams(-1, dp(44)).apply {
            leftMargin = dp(16); rightMargin = dp(16); bottomMargin = dp(6)
        })
        mapCol.addView(smallButton("📍 Condividi la mia posizione in chat", "#128C7E") { shareLocation() },
            LinearLayout.LayoutParams(-1, dp(48)).apply {
                leftMargin = dp(16); rightMargin = dp(16); bottomMargin = dp(12); topMargin = dp(4)
            })
        mapScreen = mapCol

        root.addView(join, FrameLayout.LayoutParams(-1, -1))
        root.addView(chat, FrameLayout.LayoutParams(-1, -1))
        root.addView(mapCol, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    private fun lp(matchW: Boolean = false, bottom: Int = 0) = LinearLayout.LayoutParams(
        if (matchW) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(bottom) }

    /** Crea una "nuvoletta" della chat e restituisce il contenitore interno per aggiungere contenuti. */
    private fun bubbleShell(name: String, ts: Long, mine: Boolean, hops: Int, content: (LinearLayout) -> Unit) {
        val row = LinearLayout(this).apply {
            gravity = if (mine) Gravity.END else Gravity.START
            setPadding(0, dp(3), 0, dp(3))
        }
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(if (mine) Color.parseColor("#DCF8C6") else Color.WHITE, 12)
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        if (!mine) bubble.addView(TextView(this).apply {
            text = name; textSize = 13f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorFor(name))
        })
        content(bubble)
        val meta = timeFmt.format(Date(ts)) + if (hops > 0) " · via $hops telefoni" else ""
        bubble.addView(TextView(this).apply {
            text = meta; textSize = 11f; setTextColor(Color.GRAY); gravity = Gravity.END
        }, LinearLayout.LayoutParams(-1, -2))
        row.addView(bubble, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (mine) leftMargin = dp(48) else rightMargin = dp(48)
        })
        messagesBox.addView(row)
        scrollDown()
    }

    private fun addTextBubble(name: String, text: String, ts: Long, mine: Boolean, hops: Int) =
        bubbleShell(name, ts, mine, hops) { b ->
            b.addView(TextView(this).apply { this.text = text; textSize = 16f; setTextColor(Color.parseColor("#111111")) })
        }

    private fun addPhotoBubble(name: String, bmp: Bitmap, ts: Long, mine: Boolean, hops: Int) =
        bubbleShell(name, ts, mine, hops) { b ->
            val maxW = dp(230)
            val h = (bmp.height.toFloat() / bmp.width * maxW).roundToInt().coerceAtMost(dp(320))
            b.addView(ImageView(this).apply {
                setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP
                setOnClickListener { showFullPhoto(bmp) }
            }, LinearLayout.LayoutParams(maxW, h))
        }

    private fun addLocationBubble(name: String, lat: Double, lon: Double, alt: Double, speedKmh: Double,
                                  ts: Long, mine: Boolean, hops: Int, color: Int) =
        bubbleShell(name, ts, mine, hops) { b ->
            val thumb = WorldMapView(this, interactive = false).apply {
                centerOn(lat, lon, 14f * resources.displayMetrics.density)
                markers = listOf(WorldMapView.Marker(lat, lon, "", color))
                setOnClickListener { openMap(doubleArrayOf(lat, lon)) }
            }
            b.addView(thumb, LinearLayout.LayoutParams(dp(230), dp(140)))
            b.addView(TextView(this).apply {
                text = "📍 " + describePlace(lat, lon) + "\n" + formatAltSpeed(alt, speedKmh)
                textSize = 13f; setTextColor(Color.parseColor("#111111")); setPadding(0, dp(4), 0, 0)
            }, LinearLayout.LayoutParams(dp(230), -2))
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

    private fun showFullPhoto(bmp: Bitmap) {
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(ImageView(this).apply {
            setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            setOnClickListener { d.dismiss() }
        })
        d.show()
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
        mapScreen.visibility = View.GONE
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
        photoBufs.clear(); othersPos.clear(); track.clear(); myLoc = null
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

        startGps()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, TICK_MS)
    }

    private fun stopMesh() {
        running = false
        handler.removeCallbacks(tick)
        stopGps()
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        connected.clear(); pending.clear(); found.clear(); people.clear(); photoBufs.clear()
    }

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
        if (myId >= peerId) return   // solo uno dei due chiede, per evitare richieste incrociate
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
        if (seen.size > 3000) {
            val it = seen.iterator(); it.next(); it.remove()
        }
        return true
    }

    private fun newId() = "$myId-${counter++}-${System.currentTimeMillis()}"

    private fun makeMsg(type: String, text: String = "") = JSONObject().apply {
        put("id", newId())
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
        val hops = MAX_TTL - ttl
        val ts = m.optLong("ts", System.currentTimeMillis())
        if (sender != myId) {
            val isNew = sender !in people
            people[sender] = senderNick to System.currentTimeMillis()
            if (isNew && m.optString("type") == "presence") system("$senderNick è nella rete")
        }

        when (m.optString("type")) {
            "msg" -> addTextBubble(senderNick, m.optString("text"), ts, mine = false, hops = hops)
            "photo" -> receivePhotoChunk(m, senderNick, ts, hops)
            "loc" -> {
                val lat = m.optDouble("lat"); val lon = m.optDouble("lon")
                if (!lat.isNaN() && !lon.isNaN()) {
                    val color = markerColors[Math.floorMod(sender.hashCode(), markerColors.size)]
                    othersPos[sender] = WorldMapView.Marker(lat, lon, senderNick, color)
                    bigMap.markers = othersPos.values.toList(); bigMap.invalidate()
                    addLocationBubble(senderNick, lat, lon, m.optDouble("alt"), m.optDouble("spd"),
                        ts, mine = false, hops = hops, color = color)
                }
            }
        }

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
        addTextBubble(nick, text, m.getLong("ts"), mine = true, hops = 0)
        msgInput.setText("")
        if (connected.isEmpty()) system("Nessuno collegato: il messaggio non è arrivato a nessuno.")
        else broadcast(m, null)
    }

    // ---------------------------------------------------------------- foto

    @Suppress("DEPRECATION")
    private fun pickPhoto() {
        if (!running) return
        val i = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE) }
        startActivityForResult(Intent.createChooser(i, "Scegli una foto"), REQ_PHOTO)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        system("Preparo la foto…")
        Thread {
            val result = try { compressPhoto(uri) } catch (e: Exception) { null }
            runOnUiThread {
                if (result == null) system("Non riesco ad aprire questa foto.")
                else sendPhoto(result.first, result.second)
            }
        }.start()
    }

    /** Riduce la foto a max ~1024 px e ~170 KB, raddrizzandola secondo l'EXIF. */
    private fun compressPhoto(uri: Uri): Pair<Bitmap, ByteArray> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1024) sample *= 2
        var bmp = contentResolver.openInputStream(uri)!!.use {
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
            if (bytes.size <= PHOTO_MAX_BYTES || maxSide <= 480) return out to bytes
            if (quality > 45) quality -= 10 else maxSide = (maxSide * 0.75).toInt()
            if (out !== bmp) out.recycle()
        }
    }

    private fun sendPhoto(preview: Bitmap, jpeg: ByteArray) {
        addPhotoBubble(nick, preview, System.currentTimeMillis(), mine = true, hops = 0)
        if (connected.isEmpty()) { system("Nessuno collegato: la foto non è arrivata a nessuno."); return }
        val pid = newId()
        val n = (jpeg.size + CHUNK_BYTES - 1) / CHUNK_BYTES
        val ts = System.currentTimeMillis()
        for (i in 0 until n) {
            val part = jpeg.copyOfRange(i * CHUNK_BYTES, minOf(jpeg.size, (i + 1) * CHUNK_BYTES))
            val m = makeMsg("photo").apply {
                put("pid", pid); put("idx", i); put("n", n); put("ts", ts)
                put("data", Base64.encodeToString(part, Base64.NO_WRAP))
            }
            markSeen(m.getString("id"))
            broadcast(m, null)
        }
        system("Foto inviata (${jpeg.size / 1024} KB, $n pezzi)")
    }

    private fun receivePhotoChunk(m: JSONObject, senderNick: String, ts: Long, hops: Int) {
        val pid = m.optString("pid"); val n = m.optInt("n"); val idx = m.optInt("idx", -1)
        if (pid.isEmpty() || n !in 1..40 || idx !in 0 until n) return
        val buf = photoBufs.getOrPut(pid) {
            if (photoBufs.size > 20) photoBufs.remove(photoBufs.keys.first())
            PhotoBuf(n, senderNick, ts, hops)
        }
        if (buf.parts[idx] != null) return
        buf.parts[idx] = m.optString("data"); buf.got++
        if (buf.got < buf.n) return
        photoBufs.remove(pid)
        try {
            val out = ByteArrayOutputStream()
            buf.parts.forEach { out.write(Base64.decode(it, Base64.NO_WRAP)) }
            val bytes = out.toByteArray()
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
            addPhotoBubble(buf.nick, bmp, buf.ts, mine = false, hops = buf.hops)
        } catch (_: Exception) { }
    }

    // ---------------------------------------------------------------- GPS e mappa

    private val locListener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onNewLocation(location)
        override fun onProviderEnabled(provider: String) { refreshGpsInfo() }
        override fun onProviderDisabled(provider: String) { refreshGpsInfo() }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            for (i in 0 until status.satelliteCount) if (status.usedInFix(i)) used++
            satsUsed = used; satsSeen = status.satelliteCount
            if (mapScreen.visibility == View.VISIBLE) refreshGpsInfo()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGps() {
        if (gpsOn || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) { refreshGpsInfo(); return }
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, locListener, Looper.getMainLooper())
            locationManager.registerGnssStatusCallback(gnssCallback, handler)
            gpsOn = true
        } catch (_: Exception) { }
        refreshGpsInfo()
    }

    private fun stopGps() {
        if (!gpsOn) return
        try {
            locationManager.removeUpdates(locListener)
            locationManager.unregisterGnssStatusCallback(gnssCallback)
        } catch (_: Exception) { }
        gpsOn = false
    }

    private fun onNewLocation(l: Location) {
        myLoc = l
        val last = track.lastOrNull()
        if (last == null || WorldMapView.distanceKm(last[0], last[1], l.latitude, l.longitude) > 0.2) {
            track += doubleArrayOf(l.latitude, l.longitude)
            if (track.size > 20000) track.removeAt(0)
        }
        bigMap.me = doubleArrayOf(l.latitude, l.longitude,
            if (l.hasBearing() && l.hasSpeed() && l.speed > 2f) l.bearing.toDouble() else Double.NaN)
        bigMap.track = track
        if (bigMap.followMe) bigMap.centerOn(l.latitude, l.longitude) else bigMap.invalidate()
        if (mapScreen.visibility == View.VISIBLE) refreshGpsInfo()
    }

    private fun describePlace(lat: Double, lon: Double): String {
        val near = WorldMapView.nearestCity(lat, lon)
        val coords = String.format(Locale.ITALY, "%.4f, %.4f", lat, lon)
        return if (near == null) coords
        else if (near.second < 15) "Su ${near.first.name} · $coords"
        else "A ${near.second.roundToInt()} km da ${near.first.name} · $coords"
    }

    private fun formatAltSpeed(alt: Double, speedKmh: Double): String {
        val a = if (alt.isNaN()) "quota —" else "quota ${alt.roundToInt()} m (${(alt * 3.28084).roundToInt()} ft)"
        val s = if (speedKmh.isNaN()) "velocità —" else "${speedKmh.roundToInt()} km/h"
        return "$a · $s"
    }

    private fun cardinal(b: Float): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
        return dirs[Math.floorMod(((b + 22.5f) / 45f).toInt(), 8)]
    }

    private fun refreshGpsInfo() {
        if (!::gpsInfo.isInitialized) return
        val enabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        gpsSettingsBtn.visibility = if (enabled) View.GONE else View.VISIBLE
        val l = myLoc
        gpsInfo.text = when {
            !enabled -> "La Posizione (GPS) è spenta. Attivala: in modalità aereo il GPS funziona lo stesso."
            l == null -> "In attesa del segnale GPS… (satelliti visti: $satsSeen, usati: $satsUsed)\n" +
                    "In aereo avvicina il telefono al finestrino: possono servire 1–5 minuti."
            else -> {
                val age = (System.currentTimeMillis() - l.time) / 1000
                val spd = if (l.hasSpeed()) l.speed * 3.6 else Double.NaN
                val alt = if (l.hasAltitude()) l.altitude else Double.NaN
                val dir = if (l.hasBearing() && l.hasSpeed() && l.speed > 2f) " · rotta ${l.bearing.roundToInt()}° ${cardinal(l.bearing)}" else ""
                "📍 " + describePlace(l.latitude, l.longitude) + "\n" +
                        formatAltSpeed(alt, spd) + dir + "\n" +
                        "Precisione ±${l.accuracy.roundToInt()} m · satelliti $satsUsed/$satsSeen" +
                        (if (age > 30) " · ultimo dato ${age}s fa" else "")
            }
        }
    }

    private fun openMap(focus: DoubleArray?) {
        startGps()
        bigMap.markers = othersPos.values.toList()
        bigMap.track = track
        val l = myLoc
        when {
            focus != null -> { bigMap.followMe = false; bigMap.centerOn(focus[0], focus[1], 14f * resources.displayMetrics.density) }
            l != null -> { bigMap.followMe = true; bigMap.centerOn(l.latitude, l.longitude) }
        }
        chatView.visibility = View.GONE
        mapScreen.visibility = View.VISIBLE
        refreshGpsInfo()
    }

    private fun closeMap() {
        mapScreen.visibility = View.GONE
        chatView.visibility = View.VISIBLE
    }

    private fun recenterOnMe() {
        val l = myLoc
        if (l == null) { Toast.makeText(this, "Ancora nessun segnale GPS", Toast.LENGTH_SHORT).show(); return }
        bigMap.followMe = true
        bigMap.centerOn(l.latitude, l.longitude)
    }

    private fun shareLocation() {
        val l = myLoc
        if (l == null) { Toast.makeText(this, "Aspetta il segnale GPS", Toast.LENGTH_SHORT).show(); return }
        val alt = if (l.hasAltitude()) l.altitude else Double.NaN
        val spd = if (l.hasSpeed()) l.speed * 3.6 else Double.NaN
        val m = makeMsg("loc").apply {
            put("lat", l.latitude); put("lon", l.longitude)
            if (!alt.isNaN()) put("alt", alt)
            if (!spd.isNaN()) put("spd", spd)
        }
        markSeen(m.getString("id"))
        closeMap()
        addLocationBubble(nick, l.latitude, l.longitude, alt, spd, m.getLong("ts"),
            mine = true, hops = 0, color = Color.parseColor("#1E88E5"))
        if (connected.isEmpty()) system("Nessuno collegato: la posizione non è arrivata a nessuno.")
        else broadcast(m, null)
    }
}
