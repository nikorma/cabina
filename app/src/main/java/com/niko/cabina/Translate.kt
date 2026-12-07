package com.niko.cabina

import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Traduzione dei messaggi sul telefono, senza internet (Google ML Kit).
 * I pacchetti delle lingue vanno scaricati prima, con una connessione.
 */
object Tx {
    /** Lingue proposte per il download. */
    val offered = listOf("it", "en", "el", "es", "fr", "de", "pt", "ru", "uk", "pl", "ro", "nl", "tr", "ar", "zh", "ja")

    private val downloaded = HashSet<String>()
    private val translators = HashMap<String, Translator>()
    private lateinit var appCtx: Context
    private val identifier by lazy { LanguageIdentification.getClient() }

    var enabled: Boolean
        get() = appCtx.getSharedPreferences("cabina", Context.MODE_PRIVATE).getBoolean("autoTr", true)
        set(v) { appCtx.getSharedPreferences("cabina", Context.MODE_PRIVATE).edit().putBoolean("autoTr", v).apply() }

    fun init(ctx: Context) {
        if (::appCtx.isInitialized) return
        appCtx = ctx.applicationContext
        refresh {}
    }

    fun refresh(done: () -> Unit) {
        try {
            RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java)
                .addOnSuccessListener { set ->
                    downloaded.clear(); set.forEach { downloaded += it.language }; done()
                }
                .addOnFailureListener { done() }
        } catch (_: Exception) { done() }
    }

    fun isDownloaded(code: String) = code == TranslateLanguage.ENGLISH || code in downloaded

    fun download(code: String, done: (Boolean) -> Unit) {
        val lang = TranslateLanguage.fromLanguageTag(code) ?: return done(false)
        RemoteModelManager.getInstance()
            .download(TranslateRemoteModel.Builder(lang).build(), DownloadConditions.Builder().build())
            .addOnSuccessListener { downloaded += code; done(true) }
            .addOnFailureListener { done(false) }
    }

    fun delete(code: String, done: () -> Unit) {
        val lang = TranslateLanguage.fromLanguageTag(code) ?: return done()
        RemoteModelManager.getInstance().deleteDownloadedModel(TranslateRemoteModel.Builder(lang).build())
            .addOnCompleteListener { downloaded -= code; done() }
    }

    /** Riconosce la lingua del testo (offline). null se non è sicuro. */
    fun identify(text: String, done: (String?) -> Unit) {
        try {
            identifier.identifyLanguage(text)
                .addOnSuccessListener { tag -> done(if (tag == "und") null else tag.substringBefore('-')) }
                .addOnFailureListener { done(null) }
        } catch (_: Exception) { done(null) }
    }

    /** Traduce se entrambe le lingue sono scaricate; altrimenti restituisce null. */
    fun translate(text: String, from: String, to: String, done: (String?) -> Unit) {
        if (from == to) return done(null)
        val src = TranslateLanguage.fromLanguageTag(from) ?: return done(null)
        val tgt = TranslateLanguage.fromLanguageTag(to) ?: return done(null)
        if (!isDownloaded(from) || !isDownloaded(to)) return done(null)
        val t = translators.getOrPut("$src>$tgt") {
            Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(tgt).build())
        }
        t.translate(text)
            .addOnSuccessListener { done(it) }
            .addOnFailureListener { done(null) }
    }
}
