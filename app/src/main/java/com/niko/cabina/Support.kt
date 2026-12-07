package com.niko.cabina

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// ------------------------------------------------------------------ aeroporti

object Airports {
    data class Airport(val iata: String, val name: String, val city: String, val lat: Double, val lon: Double, val country: String) {
        fun label() = "${city.ifEmpty { name }} ($iata)"
    }

    var list: List<Airport> = emptyList()
        private set

    @Synchronized
    fun load(ctx: Context) {
        if (list.isNotEmpty()) return
        list = ctx.assets.open("airports.txt").bufferedReader(Charsets.UTF_8).readLines().mapNotNull {
            val p = it.split("|")
            if (p.size < 6) null else Airport(p[0], p[1], p[2], p[3].toDouble(), p[4].toDouble(), p[5])
        }
    }

    fun byIata(code: String) = list.firstOrNull { it.iata == code.uppercase() }

    /** Cerca per codice IATA, poi per città (anche in italiano, es. "Roma"), poi per nome. */
    fun find(query: String): Airport? {
        val q = query.trim()
        if (q.isEmpty()) return null
        byIata(q)?.let { return it }
        list.firstOrNull { it.city.equals(q, true) }?.let { return it }
        WorldMapView.cities.firstOrNull { c -> c.names.any { it.equals(q, true) } }?.let { c -> nearest(c.lat, c.lon)?.let { return it.first } }
        return list.firstOrNull { it.city.contains(q, true) || it.name.contains(q, true) }
    }

    fun nearest(lat: Double, lon: Double): Pair<Airport, Double>? {
        var best: Airport? = null
        var bestD = Double.MAX_VALUE
        for (a in list) {
            val d = WorldMapView.distanceKm(lat, lon, a.lat, a.lon)
            if (d < bestD) { bestD = d; best = a }
        }
        return best?.let { it to bestD }
    }
}

// ------------------------------------------------------------------ cifratura messaggi privati

/** ECDH P-256 + AES-256-GCM. Ogni telefono ha una coppia di chiavi fissa; la chiave pubblica gira nella rete. */
object Crypto {
    private lateinit var kp: KeyPair
    private val cache = HashMap<String, SecretKeySpec>()
    private val rnd = SecureRandom()

    @Synchronized
    fun init(ctx: Context) {
        if (::kp.isInitialized) return
        val prefs = ctx.getSharedPreferences("cabina_keys", Context.MODE_PRIVATE)
        val kf = KeyFactory.getInstance("EC")
        val priv = prefs.getString("priv", null)
        val pub = prefs.getString("pub", null)
        kp = if (priv != null && pub != null) {
            try {
                KeyPair(kf.generatePublic(X509EncodedKeySpec(b64d(pub))), kf.generatePrivate(PKCS8EncodedKeySpec(b64d(priv))))
            } catch (_: Exception) { generate(prefs) }
        } else generate(prefs)
    }

    private fun generate(prefs: android.content.SharedPreferences): KeyPair {
        val g = KeyPairGenerator.getInstance("EC")
        g.initialize(ECGenParameterSpec("secp256r1"))
        val k = g.generateKeyPair()
        prefs.edit().putString("priv", b64(k.private.encoded)).putString("pub", b64(k.public.encoded)).apply()
        return k
    }

    fun publicKey(): String = b64(kp.public.encoded)

    private fun keyFor(peerPub: String): SecretKeySpec = cache.getOrPut(peerPub) {
        val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(b64d(peerPub)))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(kp.private)
        ka.doPhase(pub, true)
        val secret = ka.generateSecret()
        SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(secret + "cabina-dm-v1".toByteArray()), "AES")
    }

    fun encrypt(peerPub: String, text: String): Pair<String, String> {
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, keyFor(peerPub), GCMParameterSpec(128, iv))
        return b64(iv) to b64(c.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    fun decrypt(peerPub: String, iv: String, ct: String): String? = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, keyFor(peerPub), GCMParameterSpec(128, b64d(iv)))
        String(c.doFinal(b64d(ct)), Charsets.UTF_8)
    } catch (_: Exception) { null }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun b64d(s: String) = Base64.decode(s, Base64.NO_WRAP)
}

// ------------------------------------------------------------------ cronologia

data class ChatItem(
    val id: String,
    val kind: String,          // text, photo, loc, system
    val thread: String,        // "all" = gruppo, altrimenti id della persona (privato)
    val fromId: String,
    val nick: String,
    val seat: String,
    val text: String,
    val ts: Long,
    val hops: Int,
    val mine: Boolean,
    val lat: Double = Double.NaN,
    val lon: Double = Double.NaN,
    val alt: Double = Double.NaN,
    val spd: Double = Double.NaN,
    val photo: String = "",
    var tr: String = "",           // traduzione (se fatta)
    var trFrom: String = "",       // lingua originale
    var status: String = ""        // miei messaggi: pending (⏳), sent (✓), delivered (✓✓)
) {
    fun toJson(): String = JSONObject().apply {
        put("id", id); put("kind", kind); put("thread", thread); put("from", fromId)
        put("nick", nick); put("seat", seat); put("text", text); put("ts", ts); put("hops", hops); put("mine", mine)
        if (!lat.isNaN()) put("lat", lat)
        if (!lon.isNaN()) put("lon", lon)
        if (!alt.isNaN()) put("alt", alt)
        if (!spd.isNaN()) put("spd", spd)
        if (photo.isNotEmpty()) put("photo", photo)
        if (tr.isNotEmpty()) { put("tr", tr); put("trFrom", trFrom) }
        if (status.isNotEmpty()) put("status", status)
    }.toString()

    companion object {
        fun fromJson(s: String): ChatItem? = try {
            val j = JSONObject(s)
            ChatItem(j.getString("id"), j.getString("kind"), j.optString("thread", "all"), j.optString("from"),
                j.optString("nick"), j.optString("seat"), j.optString("text"), j.optLong("ts"), j.optInt("hops"),
                j.optBoolean("mine"), j.optDouble("lat"), j.optDouble("lon"), j.optDouble("alt"), j.optDouble("spd"),
                j.optString("photo"), j.optString("tr"), j.optString("trFrom"), j.optString("status"))
        } catch (_: Exception) { null }
    }
}

/** Salva messaggi, foto e traccia GPS di una stanza nella memoria interna dell'app. */
class Store(ctx: Context, room: String) {
    private val dir = File(ctx.filesDir, "rooms/" + room.replace(Regex("[^A-Za-z0-9_-]"), "_")).apply { mkdirs() }
    private val photos = File(dir, "photos").apply { mkdirs() }
    private val chat = File(dir, "chat.jsonl")
    private val trackFile = File(dir, "track.txt")

    fun loadItems(): List<ChatItem> {
        if (!chat.exists()) return emptyList()
        val out = LinkedHashMap<String, ChatItem>()
        for (line in chat.readLines().takeLast(3000)) {
            val it = ChatItem.fromJson(line) ?: continue
            when (it.kind) {
                "tr" -> out[it.id]?.let { o -> o.tr = it.text; o.trFrom = it.trFrom }
                "st" -> out[it.id]?.let { o -> o.status = it.status }
                else -> out[it.id] = it
            }
        }
        return out.values.toList().takeLast(1500)
    }

    /** Salva la traduzione di un messaggio già presente. */
    fun appendTranslation(id: String, text: String, from: String) = try {
        chat.appendText(JSONObject().apply {
            put("id", id); put("kind", "tr"); put("text", text); put("trFrom", from)
        }.toString() + "\n")
    } catch (_: Exception) { }

    fun appendStatus(id: String, status: String) = try {
        chat.appendText(JSONObject().apply { put("id", id); put("kind", "st"); put("status", status) }.toString() + "\n")
    } catch (_: Exception) { }

    private val rawFile = File(dir, "raw.jsonl")

    /** Copie originali dei messaggi, per ripassarle a chi se le è perse. */
    fun loadRaw(): List<String> {
        if (!rawFile.exists()) return emptyList()
        val lines = rawFile.readLines().filter { it.isNotBlank() }
        val keep = lines.takeLast(600)
        if (lines.size > 900) try { rawFile.writeText(keep.joinToString("\n", postfix = "\n")) } catch (_: Exception) { }
        return keep
    }

    fun appendRaw(raw: String) = try { rawFile.appendText(raw + "\n") } catch (_: Exception) { }

    fun append(item: ChatItem) = try { chat.appendText(item.toJson() + "\n") } catch (_: Exception) { }

    fun savePhoto(name: String, bytes: ByteArray): String {
        File(photos, name).writeBytes(bytes); return name
    }

    fun photoFile(name: String) = File(photos, name)

    fun loadTrack(): ArrayList<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        if (!trackFile.exists()) return out
        trackFile.forEachLine { l ->
            val p = l.split(",")
            if (p.size >= 2) { val a = p[0].toDoubleOrNull(); val b = p[1].toDoubleOrNull(); if (a != null && b != null) out += doubleArrayOf(a, b) }
        }
        return out
    }

    fun appendTrack(lat: Double, lon: Double) = try { trackFile.appendText("$lat,$lon\n") } catch (_: Exception) { }

    fun clear() {
        dir.deleteRecursively(); dir.mkdirs(); photos.mkdirs()
    }
}
