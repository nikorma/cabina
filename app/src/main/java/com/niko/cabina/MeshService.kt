package com.niko.cabina

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Base64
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
import java.util.UUID

/**
 * Servizio in primo piano: tiene viva la rete mesh e il GPS anche a schermo spento,
 * salva la cronologia e manda le notifiche dei nuovi messaggi.
 */
class MeshService : Service() {

    companion object {
        var instance: MeshService? = null
            private set

        const val THREAD_ALL = "all"
        private const val SERVICE_ID = "com.niko.cabina.mesh"
        private const val MAX_TTL = 6
        private const val TICK_MS = 10_000L
        private const val PEOPLE_TIMEOUT_MS = 60_000L
        private const val CHUNK_BYTES = 18_000
        private const val NOTIF_SERVICE = 1
        private const val CH_SERVICE = "servizio"
        private const val CH_MSG = "messaggi"

        fun start(ctx: Context) {
            val i = Intent(ctx, MeshService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }

    interface Listener {
        fun onItem(item: ChatItem)
        fun onStatus()
        fun onLocation()
        fun onItemUpdated(item: ChatItem)
    }

    data class Person(var nick: String, var seat: String, var lastSeen: Long, var pk: String, var hops: Int)

    var listener: Listener? = null
    var uiVisible = false
    var viewingThread: String = THREAD_ALL

    lateinit var myId: String

        private set
    var nick = ""
        private set
    var room = ""
        private set
    var seat = ""
        private set
    var running = false
        private set

    val people = LinkedHashMap<String, Person>()
    val items = ArrayList<ChatItem>()
    val unread = HashMap<String, Int>()
    var connectedCount = 0
        private set

    var myLoc: Location? = null

        private set
    var track = ArrayList<DoubleArray>()
        private set
    var trackKm = 0.0
        private set
    var satsUsed = 0
        private set
    var satsSeen = 0
        private set
    var destination: Airports.Airport? = null
        private set

    val games = Games(this)

    lateinit var store: Store

        private set

    private lateinit var client: ConnectionsClient
    private lateinit var lm: LocationManager
    private val handler = Handler(Looper.getMainLooper())
    private val strategy = Strategy.P2P_CLUSTER
    private val connected = mutableSetOf<String>()
    private val pending = mutableSetOf<String>()
    private val found = mutableMapOf<String, String>()
    private val seen = LinkedHashSet<String>()
    private var counter = 0
    private var gpsOn = false
    private var wakeLock: PowerManager.WakeLock? = null

    private class PhotoBuf(val n: Int, val from: String, val nick: String, val seat: String, val ts: Long, val hops: Int) {
        val parts = arrayOfNulls<String>(n); var got = 0
    }
    private val photoBufs = LinkedHashMap<String, PhotoBuf>()

    // ---- sincronizzazione: copia dei messaggi da ripassare a chi se li è persi
    private val archive = LinkedHashMap<String, String>()      // id -> messaggio originale (JSON)
    private val archiveTs = HashMap<String, Long>()
    private val pendingIds = LinkedHashSet<String>()            // miei messaggi non ancora partiti
    private val knownKeys = HashMap<String, String>()           // chiavi pubbliche viste (anche di chi è uscito)
    private var recovered = 0
    private val syncTypes = setOf("msg", "dm", "loc", "photo")

    // ---------------------------------------------------------------- ciclo di vita

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        client = Nearby.getConnectionsClient(this)
        lm = getSystemService(LOCATION_SERVICE) as LocationManager
        L.init(this)
        Tx.init(this)
        Crypto.init(this)
        WorldMapView.load(this)
        Airports.load(this)
        val prefs = getSharedPreferences("cabina", MODE_PRIVATE)
        myId = prefs.getString("myId", null) ?: UUID.randomUUID().toString().replace("-", "").take(10).also {
            prefs.edit().putString("myId", it).apply()
        }
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_SERVICE, L.t("Cabina attiva"), NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_MSG, L.t("Messaggi"), NotificationManager.IMPORTANCE_HIGH))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("cabina", MODE_PRIVATE)
        val n = prefs.getString("nick", "") ?: ""
        val r = prefs.getString("room", "") ?: ""
        val s = prefs.getString("seat", "") ?: ""
        val fg = goForeground()   // va chiamato subito, entro pochi secondi dall'avvio
        if (!fg || n.isEmpty() || r.isEmpty()) {
            if (fg) stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(); return START_NOT_STICKY
        }
        if (!running || r != room) {
            if (running) shutdownMesh()
            nick = n; room = r; seat = s
            begin()
        } else { nick = n; seat = s }
        return START_STICKY
    }

    private fun goForeground(): Boolean {
        val notif = serviceNotification()
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val loc = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                if (loc) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                try { startForeground(NOTIF_SERVICE, notif, type) }
                catch (_: Exception) { startForeground(NOTIF_SERVICE, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
            } else startForeground(NOTIF_SERVICE, notif)
            true
        } catch (_: Exception) { false }
    }

    override fun onDestroy() {
        shutdownMesh()
        instance = null
        super.onDestroy()
    }

    /** Esce dalla stanza e spegne il servizio. */
    fun leave() {
        shutdownMesh()
        getSharedPreferences("cabina", MODE_PRIVATE).edit().putBoolean("active", false).apply()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @SuppressLint("WakelockTimeout")
    private fun begin() {
        running = true
        store = Store(this, room)
        items.clear(); items.addAll(store.loadItems())
        track = store.loadTrack()
        trackKm = 0.0
        for (i in 1 until track.size) trackKm += WorldMapView.distanceKm(track[i - 1][0], track[i - 1][1], track[i][0], track[i][1])
        destination = getSharedPreferences("cabina", MODE_PRIVATE).getString("dest_$room", null)?.let { Airports.byIata(it) }
        people.clear(); unread.clear(); connected.clear(); pending.clear(); found.clear(); photoBufs.clear()
        items.forEach { seen += it.id }
        archive.clear(); archiveTs.clear(); pendingIds.clear(); knownKeys.clear(); recovered = 0
        for (line in store.loadRaw()) {
            try {
                val j = JSONObject(line); val id = j.getString("id")
                archive[id] = line; archiveTs[id] = j.optLong("ts"); seen += id
            } catch (_: Exception) { }
        }
        items.filter { it.mine && it.status == "pending" }.forEach { pendingIds += it.id }
        getSharedPreferences("cabina", MODE_PRIVATE).edit().putBoolean("active", true).apply()

        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cabina:mesh").apply { acquire() }

        client.startAdvertising(myName(), SERVICE_ID, lifecycle, AdvertisingOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { system(L.t("Errore visibilità: {0}", it.message)) }
        client.startDiscovery(SERVICE_ID, discovery, DiscoveryOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { system(L.t("Errore ricerca: {0}", it.message)) }
        startGps()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 3000)
        system(L.t("Sei in \"{0}\" come {1}. Cerco altri telefoni vicini…", room, nick + if (seat.isNotEmpty()) " ($seat)" else ""))
        updateStatus()
    }

    private fun shutdownMesh() {
        if (!running) return
        running = false
        handler.removeCallbacks(tick)
        stopGps()
        try {
            client.stopAdvertising(); client.stopDiscovery(); client.stopAllEndpoints()
        } catch (_: Exception) { }
        connected.clear(); pending.clear(); found.clear(); people.clear(); photoBufs.clear()
        connectedCount = 0
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    // ---------------------------------------------------------------- notifiche

    private fun openAppIntent(thread: String, games: Boolean = false): PendingIntent {
        val i = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("thread", thread)
            if (games) putExtra("games", true)
        }
        return PendingIntent.getActivity(this, if (games) 777 else thread.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun notifyGame(title: String, text: String) {
        if (uiVisible) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val n = builder(CH_MSG)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(title).setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(THREAD_ALL, games = true))
            .build()
        getSystemService(NotificationManager::class.java).notify(777, n)
    }

    fun sendGame(body: JSONObject) {
        if (!running) return
        val m = makeMsg("game")
        val keys = body.keys()
        while (keys.hasNext()) { val k = keys.next(); m.put(k, body.get(k)) }
        send(m)
    }

    @Suppress("DEPRECATION")
    private fun builder(channel: String) =
        if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channel) else Notification.Builder(this)

    private fun serviceNotification(): Notification = builder(CH_SERVICE)
        .setSmallIcon(android.R.drawable.sym_action_chat)
        .setContentTitle(L.t("Cabina attiva · {0}", room))
        .setContentText(L.t("Collegati: {0} · Persone in rete: {1}", connectedCount, people.size))
        .setOngoing(true)
        .setContentIntent(openAppIntent(THREAD_ALL))
        .build()

    private fun notifyMessage(item: ChatItem) {
        if (uiVisible) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val title = (if (item.thread != THREAD_ALL) "🔒 " else "") + item.nick + (if (item.seat.isNotEmpty()) " · ${item.seat}" else "")
        val text = when (item.kind) {
            "photo" -> L.t("📷 Foto")
            "loc" -> L.t("📍 Posizione condivisa")
            else -> item.tr.ifEmpty { item.text }
        }
        val n = builder(CH_MSG)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(item.thread))
            .build()
        getSystemService(NotificationManager::class.java).notify(1000 + (item.thread.hashCode() and 0xFFFF), n)
    }

    fun clearNotifications() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.activeNotifications.filter { it.id != NOTIF_SERVICE }.forEach { nm.cancel(it.id) }
    }

    // ---------------------------------------------------------------- elementi della chat

    private fun addItem(item: ChatItem, persist: Boolean = true, quiet: Boolean = false) {
        items += item
        if (items.size > 3000) items.removeAt(0)
        if (persist) store.append(item)
        if (!item.mine && item.kind != "system") {
            if (!uiVisible || item.thread != viewingThread) unread[item.thread] = (unread[item.thread] ?: 0) + 1
            if (quiet) noteRecovered() else notifyMessage(item)
        }
        listener?.onItem(item)
    }

    fun system(text: String) {
        addItem(ChatItem(newId(), "system", viewingThread, myId, "", "", text, System.currentTimeMillis(), 0, true), persist = false)
    }

    fun clearHistory() {
        store.clear()
        items.clear(); track.clear(); trackKm = 0.0; unread.clear()
        listener?.onStatus(); listener?.onLocation()
    }

    fun markRead(thread: String) { unread.remove(thread) }

    // ---------------------------------------------------------------- mesh

    private fun myName() = "$room|$myId|$nick"

    private fun parseName(name: String): Triple<String, String, String>? {
        val p = name.split("|", limit = 3)
        return if (p.size == 3) Triple(p[0], p[1], p[2]) else null
    }

    private fun updateStatus() {
        connectedCount = connected.size
        if (running) {
            try { getSystemService(NotificationManager::class.java).notify(NOTIF_SERVICE, serviceNotification()) } catch (_: Exception) { }
        }
        listener?.onStatus()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            sendPresence()
            for ((endpointId, peerId) in found.toMap()) tryConnect(endpointId, peerId)
            val now = System.currentTimeMillis()
            people.entries.removeAll { now - it.value.lastSeen > PEOPLE_TIMEOUT_MS }
            updateStatus()
            handler.postDelayed(this, TICK_MS)
        }
    }

    private fun tryConnect(endpointId: String, peerId: String) {
        if (!running || endpointId in connected || endpointId in pending) return
        if (myId >= peerId) return
        pending += endpointId
        client.requestConnection(myName(), endpointId, lifecycle).addOnFailureListener { pending -= endpointId }
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val p = parseName(info.endpointName) ?: return
            if (p.first != room || p.second == myId) return
            found[endpointId] = p.second
            tryConnect(endpointId, p.second)
        }
        override fun onEndpointLost(endpointId: String) { found.remove(endpointId) }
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
                connected += endpointId; sendPresence(); sendHave(endpointId)
            }
            updateStatus()
        }
        override fun onDisconnected(endpointId: String) { connected -= endpointId; updateStatus() }
    }

    private val payloadCb = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            try {
                val m = JSONObject(String(bytes, Charsets.UTF_8))
                if (m.optString("type") == "sync_have") onHave(m, endpointId) else handle(m, endpointId)
            } catch (_: Exception) { }
        }
        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
    }

    private fun markSeen(id: String): Boolean {
        if (!seen.add(id)) return false
        if (seen.size > 6000) { val it = seen.iterator(); it.next(); it.remove() }
        return true
    }

    private fun newId() = "$myId-${counter++}-${System.currentTimeMillis()}"

    private fun makeMsg(type: String) = JSONObject().apply {
        put("id", newId()); put("room", room); put("from", myId); put("nick", nick); put("seat", seat)
        put("type", type); put("ts", System.currentTimeMillis()); put("ttl", MAX_TTL); put("lang", L.lang)
    }

    private fun send(m: JSONObject): Boolean {
        val id = m.getString("id")
        markSeen(id)
        archiveMsg(m)
        broadcast(m, null)
        if (connected.isEmpty() && m.optString("type") in syncTypes) pendingIds += id
        return connected.isNotEmpty()
    }

    // ---------------------------------------------------------------- sincronizzazione

    private fun archiveMsg(m: JSONObject) {
        val type = m.optString("type")
        if (type !in syncTypes) return
        val id = m.optString("id")
        if (id.isEmpty() || archive.containsKey(id)) return
        val copy = JSONObject(m.toString()).apply { remove("sync") }
        val raw = copy.toString()
        archive[id] = raw; archiveTs[id] = copy.optLong("ts", System.currentTimeMillis())
        if (::store.isInitialized) store.appendRaw(raw)
        while (archive.size > 600) { val k = archive.keys.first(); archive.remove(k); archiveTs.remove(k) }
    }

    /** Appena collegati: dico al vicino quali messaggi ho, così mi manda quelli che mi mancano. */
    private fun sendHave(endpointId: String) {
        val ids = archive.keys.toList().takeLast(600).joinToString(",")
        val m = JSONObject().apply { put("type", "sync_have"); put("room", room); put("ids", ids) }
        client.sendPayload(endpointId, Payload.fromBytes(m.toString().toByteArray(Charsets.UTF_8)))
        // i miei messaggi in coda partono adesso
        if (pendingIds.isNotEmpty()) handler.postDelayed({ flushPending() }, 1500)
    }

    private fun onHave(m: JSONObject, endpointId: String) {
        if (!running || m.optString("room") != room) return
        val theirs = m.optString("ids").split(",").toHashSet()
        val photoLimit = System.currentTimeMillis() - 3 * 3600_000L
        val missing = archive.entries.filter { (id, raw) ->
            id !in theirs && (!raw.contains("\"type\":\"photo\"") || (archiveTs[id] ?: 0) > photoLimit)
        }.map { it.key to it.value }
        missing.forEachIndexed { i, (id, raw) ->
            handler.postDelayed({
                if (!running || endpointId !in connected) return@postDelayed
                val out = JSONObject(raw).apply { put("ttl", 3); put("sync", 1) }
                client.sendPayload(endpointId, Payload.fromBytes(out.toString().toByteArray(Charsets.UTF_8)))
                markSent(id)
            }, 60L * i)
        }
    }

    private fun flushPending() {
        if (connected.isEmpty()) return
        for (id in pendingIds.toList()) {
            archive[id]?.let { broadcast(JSONObject(it), null) }
            markSent(id)        // anche le foto (i loro pezzi sono partiti qui sopra)
        }
    }

    private fun markSent(id: String) {
        if (!pendingIds.remove(id)) return
        setStatus(id, "sent")
    }

    private fun setStatus(id: String, st: String) {
        val item = items.lastOrNull { it.id == id } ?: return
        if (item.status == st || (item.status == "delivered" && st == "sent")) return
        item.status = st
        store.appendStatus(id, st)
        listener?.onItemUpdated(item)
    }

    private val recoveredNote = Runnable {
        if (recovered > 0) system(L.t("🔄 Recuperati {0} messaggi persi", recovered))
        recovered = 0
    }

    private fun noteRecovered() {
        recovered++
        handler.removeCallbacks(recoveredNote)
        handler.postDelayed(recoveredNote, 2500)
    }

    private fun broadcast(m: JSONObject, except: String?) {
        val targets = connected.filter { it != except }
        if (targets.isEmpty()) return
        client.sendPayload(targets, Payload.fromBytes(m.toString().toByteArray(Charsets.UTF_8)))
    }

    private fun sendPresence() {
        if (!running || connected.isEmpty()) return
        send(makeMsg("presence").apply { put("pk", Crypto.publicKey()) })
    }

    private fun handle(m: JSONObject, fromEndpoint: String) {
        if (!running) return
        val id = m.optString("id")
        if (id.isEmpty() || !markSeen(id)) return
        if (m.optString("room") != room) return

        val type = m.optString("type")
        val sender = m.optString("from")
        val sNick = m.optString("nick", "?")
        val sSeat = m.optString("seat", "")
        val ttl = m.optInt("ttl", 0)
        val hops = MAX_TTL - ttl
        val ts = m.optLong("ts", System.currentTimeMillis())
        val quiet = m.optInt("sync", 0) == 1 || System.currentTimeMillis() - ts > 10 * 60_000L
        archiveMsg(m)

        if (sender != myId && sender.isNotEmpty()) {
            val pk = m.optString("pk", "")
            if (pk.isNotEmpty()) knownKeys[sender] = pk
            // i messaggi recuperati non aggiornano lo stato "in rete" delle persone
            if (m.optInt("sync", 0) != 1) {
            val p = people[sender]
            if (p == null) {
                people[sender] = Person(sNick, sSeat, System.currentTimeMillis(), pk, hops)
                if (type == "presence") system(L.t("{0} è nella rete", sNick + if (sSeat.isNotEmpty()) " ($sSeat)" else ""))
            } else {
                p.nick = sNick; p.seat = sSeat; p.lastSeen = System.currentTimeMillis(); p.hops = hops
                if (pk.isNotEmpty()) p.pk = pk
            }
            }
        }

        when (type) {
            "msg" -> {
                val item = ChatItem(id, "text", THREAD_ALL, sender, sNick, sSeat, m.optString("text"), ts, hops, false)
                addItem(item, quiet = quiet); autoTranslate(item, m.optString("lang"))
            }
            "dm" -> if (m.optString("to") == myId) {
                val text = Crypto.decrypt(m.optString("pk"), m.optString("iv"), m.optString("ct"))
                if (text != null) {
                    val item = ChatItem(id, "text", sender, sender, sNick, sSeat, text, ts, hops, false)
                    addItem(item, quiet = quiet); autoTranslate(item, m.optString("lang"))
                }
                // conferma di consegna (✓✓) a chi l'ha scritto
                send(makeMsg("ack").apply { put("to", sender); put("ref", id) })
            }
            "ack" -> if (m.optString("to") == myId) setStatus(m.optString("ref"), "delivered")
            "photo" -> receivePhotoChunk(m, sender, sNick, sSeat, ts, hops, quiet)
            "game" -> games.onMessage(m, sender, sNick, sSeat)
            "loc" -> {
                val lat = m.optDouble("lat"); val lon = m.optDouble("lon")
                if (!lat.isNaN() && !lon.isNaN())
                    addItem(ChatItem(id, "loc", THREAD_ALL, sender, sNick, sSeat, "", ts, hops, false,
                        lat, lon, m.optDouble("alt"), m.optDouble("spd")), quiet = quiet)
            }
        }

        // i messaggi privati per me non vanno inoltrati oltre
        val forMeOnly = (type == "dm" || type == "game" || type == "ack") && m.optString("to") == myId
        if (ttl - 1 > 0 && !forMeOnly) {
            m.put("ttl", ttl - 1)
            broadcast(m, except = fromEndpoint)
        }
        updateStatus()
    }

    /** Traduce un messaggio in arrivo nella lingua dell'app, se servono e ci sono i pacchetti. */
    private fun autoTranslate(item: ChatItem, senderLang: String) {
        if (!Tx.enabled || item.text.isBlank()) return
        val target = L.lang
        Tx.identify(item.text) { detected ->
            val src = detected ?: senderLang.ifEmpty { null } ?: return@identify
            if (src == target) return@identify
            Tx.translate(item.text, src, target) { result ->
                if (result.isNullOrBlank() || result.trim().equals(item.text.trim(), true)) return@translate
                item.tr = result; item.trFrom = src
                if (::store.isInitialized) store.appendTranslation(item.id, result, src)
                listener?.onItemUpdated(item)
            }
        }
    }

    // ---------------------------------------------------------------- invio

    fun sendText(thread: String, text: String) {
        if (!running || text.isBlank()) return
        if (thread == THREAD_ALL) {
            val m = makeMsg("msg").apply { put("text", text) }
            val item = ChatItem(m.getString("id"), "text", THREAD_ALL, myId, nick, seat, text, m.getLong("ts"), 0, true,
                status = if (connected.isEmpty()) "pending" else "sent")
            addItem(item)
            if (!send(m)) system(L.t("⏳ Nessuno collegato: il messaggio partirà appena qualcuno è vicino."))
        } else {
            val pk = people[thread]?.pk?.ifEmpty { null } ?: knownKeys[thread]
            if (pk == null) {
                system(L.t("Questa persona non è raggiungibile adesso (o non ho ancora la sua chiave). Riprova tra qualche secondo."))
                return
            }
            val (iv, ct) = Crypto.encrypt(pk, text)
            val m = makeMsg("dm").apply { put("to", thread); put("iv", iv); put("ct", ct); put("pk", Crypto.publicKey()) }
            addItem(ChatItem(m.getString("id"), "text", thread, myId, nick, seat, text, m.getLong("ts"), 0, true,
                status = if (connected.isEmpty()) "pending" else "sent"))
            if (!send(m)) system(L.t("⏳ Nessuno collegato: il messaggio partirà appena qualcuno è vicino."))
        }
    }

    fun sendPhoto(jpeg: ByteArray) {
        if (!running) return
        val pid = newId()
        val name = store.savePhoto("$pid.jpg", jpeg)
        val ts = System.currentTimeMillis()
        val offline = connected.isEmpty()
        addItem(ChatItem(pid, "photo", THREAD_ALL, myId, nick, seat, "", ts, 0, true, photo = name,
            status = if (offline) "pending" else "sent"))
        if (offline) { pendingIds += pid; system(L.t("⏳ Nessuno collegato: la foto partirà appena qualcuno è vicino.")) }
        val n = (jpeg.size + CHUNK_BYTES - 1) / CHUNK_BYTES
        for (i in 0 until n) {
            val part = jpeg.copyOfRange(i * CHUNK_BYTES, minOf(jpeg.size, (i + 1) * CHUNK_BYTES))
            send(makeMsg("photo").apply {
                put("pid", pid); put("idx", i); put("n", n); put("ts", ts)
                put("data", Base64.encodeToString(part, Base64.NO_WRAP))
            })
        }
    }

    private fun receivePhotoChunk(m: JSONObject, from: String, sNick: String, sSeat: String, ts: Long, hops: Int, quiet: Boolean) {
        val pid = m.optString("pid"); val n = m.optInt("n"); val idx = m.optInt("idx", -1)
        if (pid.isEmpty() || n !in 1..40 || idx !in 0 until n) return
        if (items.any { it.id == pid }) return
        val buf = photoBufs.getOrPut(pid) {
            if (photoBufs.size > 20) photoBufs.remove(photoBufs.keys.first())
            PhotoBuf(n, from, sNick, sSeat, ts, hops)
        }
        if (buf.parts[idx] != null) return
        buf.parts[idx] = m.optString("data"); buf.got++
        if (buf.got < buf.n) return
        photoBufs.remove(pid)
        try {
            val out = ByteArrayOutputStream()
            buf.parts.forEach { out.write(Base64.decode(it, Base64.NO_WRAP)) }
            val name = store.savePhoto("$pid.jpg", out.toByteArray())
            addItem(ChatItem(pid, "photo", THREAD_ALL, buf.from, buf.nick, buf.seat, "", buf.ts, buf.hops, false, photo = name), quiet = quiet)
        } catch (_: Exception) { }
    }

    fun shareLocation(): Boolean {
        val l = myLoc ?: return false
        val alt = if (l.hasAltitude()) l.altitude else Double.NaN
        val spd = if (l.hasSpeed()) l.speed * 3.6 else Double.NaN
        val m = makeMsg("loc").apply {
            put("lat", l.latitude); put("lon", l.longitude)
            if (!alt.isNaN()) put("alt", alt)
            if (!spd.isNaN()) put("spd", spd)
        }
        addItem(ChatItem(m.getString("id"), "loc", THREAD_ALL, myId, nick, seat, "", m.getLong("ts"), 0, true,
            l.latitude, l.longitude, alt, spd, status = if (connected.isEmpty()) "pending" else "sent"))
        if (!send(m)) system(L.t("⏳ Nessuno collegato: la posizione partirà appena qualcuno è vicino."))
        return true
    }

    fun setDestination(a: Airports.Airport?) {
        destination = a
        getSharedPreferences("cabina", MODE_PRIVATE).edit().putString("dest_$room", a?.iata).apply()
        listener?.onLocation()
    }

    // ---------------------------------------------------------------- GPS

    private val locListener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onNewLocation(location)
        override fun onProviderEnabled(provider: String) { listener?.onLocation() }
        override fun onProviderDisabled(provider: String) { listener?.onLocation() }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            for (i in 0 until status.satelliteCount) if (status.usedInFix(i)) used++
            satsUsed = used; satsSeen = status.satelliteCount
            listener?.onLocation()
        }
    }

    fun gpsEnabled() = lm.isProviderEnabled(LocationManager.GPS_PROVIDER)

    @SuppressLint("MissingPermission")
    fun startGps() {
        if (!running || gpsOn) return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        if (!gpsEnabled()) return
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, locListener, Looper.getMainLooper())
            lm.registerGnssStatusCallback(gnssCallback, handler)
            gpsOn = true
        } catch (_: Exception) { }
    }

    private fun stopGps() {
        if (!gpsOn) return
        try { lm.removeUpdates(locListener); lm.unregisterGnssStatusCallback(gnssCallback) } catch (_: Exception) { }
        gpsOn = false
    }

    private fun onNewLocation(l: Location) {
        myLoc = l
        val last = track.lastOrNull()
        val d = if (last == null) Double.MAX_VALUE else WorldMapView.distanceKm(last[0], last[1], l.latitude, l.longitude)
        if (d > 0.3) {
            if (last != null && d < 50) trackKm += d   // salti enormi = errori GPS
            track += doubleArrayOf(l.latitude, l.longitude)
            store.appendTrack(l.latitude, l.longitude)
            if (track.size > 30000) track.removeAt(0)
        }
        listener?.onLocation()
    }
}
