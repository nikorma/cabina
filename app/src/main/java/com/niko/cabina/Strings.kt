package com.niko.cabina

import android.content.Context
import java.util.Locale

/**
 * Testi dell'app in 6 lingue. La chiave è il testo italiano; {0}, {1}… sono i valori da inserire.
 * Ordine delle traduzioni: inglese, greco, spagnolo, francese, tedesco.
 */
object L {
    val codes = listOf("it", "en", "el", "es", "fr", "de")
    val names = listOf("Italiano", "English", "Ελληνικά", "Español", "Français", "Deutsch")

    var lang = "it"
        private set
    val idx get() = codes.indexOf(lang).coerceAtLeast(0)

    fun init(ctx: Context) {
        val saved = ctx.getSharedPreferences("cabina", Context.MODE_PRIVATE).getString("lang", null)
        val device = Locale.getDefault().language
        lang = saved ?: if (device in codes) device else "en"
    }

    fun set(ctx: Context, code: String) {
        lang = code
        ctx.getSharedPreferences("cabina", Context.MODE_PRIVATE).edit().putString("lang", code).apply()
    }

    /** Nome di una lingua (es. "greco") nella lingua dell'app. */
    fun languageName(code: String): String =
        Locale(code).getDisplayLanguage(Locale(lang)).replaceFirstChar { it.titlecase(Locale(lang)) }

    fun t(key: String, vararg args: Any?): String {
        var s = if (idx == 0) key else table[key]?.getOrNull(idx - 1) ?: key
        args.forEachIndexed { i, v -> s = s.replace("{$i}", v.toString()) }
        return s
    }

    private val table: Map<String, Array<String>> = mapOf(
        // ---- servizio
        "Cabina attiva" to arrayOf("Cabina active", "Η Cabina είναι ενεργή", "Cabina activa", "Cabina active", "Cabina aktiv"),
        "Messaggi" to arrayOf("Messages", "Μηνύματα", "Mensajes", "Messages", "Nachrichten"),
        "Errore visibilità: {0}" to arrayOf("Visibility error: {0}", "Σφάλμα ορατότητας: {0}", "Error de visibilidad: {0}", "Erreur de visibilité : {0}", "Sichtbarkeitsfehler: {0}"),
        "Errore ricerca: {0}" to arrayOf("Search error: {0}", "Σφάλμα αναζήτησης: {0}", "Error de búsqueda: {0}", "Erreur de recherche : {0}", "Suchfehler: {0}"),
        "Sei in \"{0}\" come {1}. Cerco altri telefoni vicini…" to arrayOf(
            "You're in \"{0}\" as {1}. Looking for nearby phones…",
            "Είσαι στο \"{0}\" ως {1}. Αναζήτηση κοντινών τηλεφώνων…",
            "Estás en \"{0}\" como {1}. Buscando teléfonos cercanos…",
            "Tu es dans \"{0}\" en tant que {1}. Recherche des téléphones proches…",
            "Du bist in \"{0}\" als {1}. Suche Handys in der Nähe…"),
        "Cabina attiva · {0}" to arrayOf("Cabina active · {0}", "Cabina ενεργή · {0}", "Cabina activa · {0}", "Cabina active · {0}", "Cabina aktiv · {0}"),
        "Collegati: {0} · Persone in rete: {1}" to arrayOf("Connected: {0} · People in network: {1}", "Συνδεδεμένοι: {0} · Άτομα στο δίκτυο: {1}", "Conectados: {0} · Personas en la red: {1}", "Connectés : {0} · Personnes dans le réseau : {1}", "Verbunden: {0} · Personen im Netz: {1}"),
        "📷 Foto" to arrayOf("📷 Photo", "📷 Φωτογραφία", "📷 Foto", "📷 Photo", "📷 Foto"),
        "📍 Posizione condivisa" to arrayOf("📍 Shared location", "📍 Κοινή τοποθεσία", "📍 Ubicación compartida", "📍 Position partagée", "📍 Geteilter Standort"),
        "{0} è nella rete" to arrayOf("{0} joined the network", "{0}: μπήκε στο δίκτυο", "{0} está en la red", "{0} est dans le réseau", "{0} ist im Netz"),
        "Nessuno collegato: il messaggio non è arrivato a nessuno." to arrayOf("Nobody connected: the message didn't reach anyone.", "Κανείς συνδεδεμένος: το μήνυμα δεν έφτασε σε κανέναν.", "Nadie conectado: el mensaje no llegó a nadie.", "Personne n'est connecté : le message n'est arrivé à personne.", "Niemand verbunden: Die Nachricht hat niemanden erreicht."),
        "Questa persona non è raggiungibile adesso (o non ho ancora la sua chiave). Riprova tra qualche secondo." to arrayOf(
            "This person can't be reached right now (or their key hasn't arrived yet). Try again in a few seconds.",
            "Αυτό το άτομο δεν είναι διαθέσιμο τώρα (ή δεν έχει φτάσει ακόμα το κλειδί του). Δοκίμασε ξανά σε λίγα δευτερόλεπτα.",
            "Esta persona no está disponible ahora (o aún no tengo su clave). Inténtalo de nuevo en unos segundos.",
            "Cette personne n'est pas joignable pour le moment (ou sa clé n'est pas encore arrivée). Réessaie dans quelques secondes.",
            "Diese Person ist gerade nicht erreichbar (oder ihr Schlüssel fehlt noch). Versuch es in ein paar Sekunden erneut."),
        "Nessuno collegato: il messaggio non è arrivato." to arrayOf("Nobody connected: the message wasn't delivered.", "Κανείς συνδεδεμένος: το μήνυμα δεν παραδόθηκε.", "Nadie conectado: el mensaje no se entregó.", "Personne n'est connecté : le message n'a pas été remis.", "Niemand verbunden: Die Nachricht wurde nicht zugestellt."),
        "Nessuno collegato: la foto non è arrivata a nessuno." to arrayOf("Nobody connected: the photo didn't reach anyone.", "Κανείς συνδεδεμένος: η φωτογραφία δεν έφτασε σε κανέναν.", "Nadie conectado: la foto no llegó a nadie.", "Personne n'est connecté : la photo n'est arrivée à personne.", "Niemand verbunden: Das Foto hat niemanden erreicht."),
        "Nessuno collegato: la posizione non è arrivata a nessuno." to arrayOf("Nobody connected: the location didn't reach anyone.", "Κανείς συνδεδεμένος: η τοποθεσία δεν έφτασε σε κανέναν.", "Nadie conectado: la ubicación no llegó a nadie.", "Personne n'est connecté : la position n'est arrivée à personne.", "Niemand verbunden: Der Standort hat niemanden erreicht."),

        // ---- giochi (motore)
        "🎯 Quiz di cabina" to arrayOf("🎯 Cabin Quiz", "🎯 Κουίζ καμπίνας", "🎯 Quiz de cabina", "🎯 Quiz de cabine", "🎯 Kabinen-Quiz"),
        "🌍 Indovina la città" to arrayOf("🌍 Guess the City", "🌍 Βρες την πόλη", "🌍 Adivina la ciudad", "🌍 Devine la ville", "🌍 Errate die Stadt"),
        "{0}: si parte tra 5 secondi!" to arrayOf("{0}: starting in 5 seconds!", "{0}: ξεκινάμε σε 5 δευτερόλεπτα!", "{0}: ¡empezamos en 5 segundos!", "{0} : on commence dans 5 secondes !", "{0}: Start in 5 Sekunden!"),
        "🏁 Partita finita!" to arrayOf("🏁 Game over!", "🏁 Τέλος παιχνιδιού!", "🏁 ¡Fin de la partida!", "🏁 Partie terminée !", "🏁 Spiel vorbei!"),
        "🏆 Vince {0} con {1} punti!" to arrayOf("🏆 {0} wins with {1} points!", "🏆 Κερδίζει: {0} με {1} πόντους!", "🏆 ¡Gana {0} con {1} puntos!", "🏆 {0} gagne avec {1} points !", "🏆 {0} gewinnt mit {1} Punkten!"),
        "{0} avviato da {1}! Tocca 🎮 per giocare." to arrayOf("{0} started by {1}! Tap 🎮 to play.", "{0}: ξεκίνησε από {1}! Πάτα 🎮 για να παίξεις.", "¡{0} iniciado por {1}! Toca 🎮 para jugar.", "{0} lancé par {1} ! Touche 🎮 pour jouer.", "{0} von {1} gestartet! Tippe auf 🎮 zum Spielen."),
        "{0} ha avviato una partita: entra a giocare!" to arrayOf("{0} started a game: join in!", "{0}: ξεκίνησε παιχνίδι, έλα να παίξεις!", "{0} ha iniciado una partida: ¡únete!", "{0} a lancé une partie : rejoins-la !", "{0} hat ein Spiel gestartet: mach mit!"),
        "{0}: {1} ti sfida!" to arrayOf("{0}: {1} challenges you!", "{0}: {1} σε προκαλεί!", "{0}: ¡{1} te desafía!", "{0} : {1} te défie !", "{0}: {1} fordert dich heraus!"),
        "Apri Cabina per accettare" to arrayOf("Open Cabina to accept", "Άνοιξε την Cabina για να δεχτείς", "Abre Cabina para aceptar", "Ouvre Cabina pour accepter", "Öffne Cabina zum Annehmen"),
        "{0} ha accettato: tocca a te!" to arrayOf("{0} accepted: your turn!", "{0}: δέχτηκε, σειρά σου!", "{0} aceptó: ¡te toca!", "{0} a accepté : à toi de jouer !", "{0} hat angenommen: du bist dran!"),
        "Tocca a te contro {0}" to arrayOf("Your turn against {0}", "Σειρά σου απέναντι σε {0}", "Te toca contra {0}", "À toi de jouer contre {0}", "Du bist dran gegen {0}"),
        "Tris" to arrayOf("Tic-tac-toe", "Τρίλιζα", "Tres en raya", "Morpion", "Tic-Tac-Toe"),
        "Forza 4" to arrayOf("Connect 4", "Τέσσερα στη σειρά", "Conecta 4", "Puissance 4", "Vier gewinnt"),

        // ---- ingresso
        "Chat offline con le persone vicine.\nFunziona senza internet, anche in modalità aereo\n(con Bluetooth e Wi‑Fi accesi)." to arrayOf(
            "Offline chat with the people around you.\nWorks without internet, even in airplane mode\n(with Bluetooth and Wi‑Fi on).",
            "Συνομιλία χωρίς internet με όσους είναι κοντά σου.\nΛειτουργεί και σε λειτουργία πτήσης\n(με Bluetooth και Wi‑Fi ανοιχτά).",
            "Chat sin conexión con las personas cercanas.\nFunciona sin internet, incluso en modo avión\n(con Bluetooth y Wi‑Fi activados).",
            "Chat hors ligne avec les personnes autour de toi.\nFonctionne sans internet, même en mode avion\n(Bluetooth et Wi‑Fi activés).",
            "Offline-Chat mit den Leuten in deiner Nähe.\nFunktioniert ohne Internet, auch im Flugmodus\n(mit Bluetooth und WLAN an)."),
        "Il tuo nickname" to arrayOf("Your nickname", "Το ψευδώνυμό σου", "Tu apodo", "Ton pseudo", "Dein Spitzname"),
        "Posto (es. 14C) — facoltativo" to arrayOf("Seat (e.g. 14C) — optional", "Θέση (π.χ. 14C) — προαιρετικό", "Asiento (ej. 14C) — opcional", "Siège (ex. 14C) — facultatif", "Sitzplatz (z. B. 14C) — optional"),
        "Codice volo o gruppo (es. AZ1234)" to arrayOf("Flight or group code (e.g. AZ1234)", "Κωδικός πτήσης ή ομάδας (π.χ. AZ1234)", "Código de vuelo o grupo (ej. AZ1234)", "Code du vol ou du groupe (ex. AZ1234)", "Flug- oder Gruppencode (z. B. AZ1234)"),
        "Entra a bordo ✈️" to arrayOf("Board ✈️", "Επιβίβαση ✈️", "Subir a bordo ✈️", "Embarquer ✈️", "An Bord gehen ✈️"),
        "Tutti devono usare lo stesso codice.\nPiù persone ci sono, più lontano arrivano i messaggi." to arrayOf(
            "Everyone must use the same code.\nThe more people, the farther messages travel.",
            "Όλοι πρέπει να χρησιμοποιούν τον ίδιο κωδικό.\nΌσο περισσότεροι, τόσο πιο μακριά φτάνουν τα μηνύματα.",
            "Todos deben usar el mismo código.\nCuantas más personas, más lejos llegan los mensajes.",
            "Tout le monde doit utiliser le même code.\nPlus il y a de monde, plus les messages vont loin.",
            "Alle müssen denselben Code verwenden.\nJe mehr Leute, desto weiter kommen die Nachrichten."),
        "Inserisci nickname e codice" to arrayOf("Enter nickname and code", "Γράψε ψευδώνυμο και κωδικό", "Introduce apodo y código", "Saisis ton pseudo et le code", "Gib Spitzname und Code ein"),
        "Non riesco ad avviare il servizio" to arrayOf("Couldn't start the service", "Δεν ήταν δυνατή η εκκίνηση της υπηρεσίας", "No se pudo iniciar el servicio", "Impossible de démarrer le service", "Dienst konnte nicht gestartet werden"),
        "Servono i permessi Dispositivi vicini e Posizione" to arrayOf("Nearby devices and Location permissions are required", "Χρειάζονται οι άδειες Κοντινές συσκευές και Τοποθεσία", "Se necesitan los permisos de Dispositivos cercanos y Ubicación", "Les autorisations Appareils à proximité et Position sont nécessaires", "Die Berechtigungen Geräte in der Nähe und Standort werden benötigt"),

        // ---- chat
        "Collegati: {0} · In rete: {1}" to arrayOf("Connected: {0} · In network: {1}", "Συνδεδεμένοι: {0} · Στο δίκτυο: {1}", "Conectados: {0} · En la red: {1}", "Connectés : {0} · Dans le réseau : {1}", "Verbunden: {0} · Im Netz: {1}"),
        "Privato" to arrayOf("Private", "Ιδιωτικό", "Privado", "Privé", "Privat"),
        "Non raggiungibile ora" to arrayOf("Not reachable now", "Μη διαθέσιμο τώρα", "No disponible ahora", "Injoignable pour l'instant", "Gerade nicht erreichbar"),
        "Privato cifrato · {0}" to arrayOf("Encrypted private · {0}", "Κρυπτογραφημένο ιδιωτικό · {0}", "Privado cifrado · {0}", "Privé chiffré · {0}", "Verschlüsselt privat · {0}"),
        "vicino" to arrayOf("nearby", "κοντά", "cerca", "à proximité", "in der Nähe"),
        "via {0} telefoni" to arrayOf("via {0} phones", "μέσω {0} τηλεφώνων", "a través de {0} teléfonos", "via {0} téléphones", "über {0} Handys"),
        "Messaggi privati cifrati: li può leggere solo questa persona, anche se passano dai telefoni degli altri." to arrayOf(
            "Encrypted private messages: only this person can read them, even though they pass through other people's phones.",
            "Κρυπτογραφημένα ιδιωτικά μηνύματα: μόνο αυτό το άτομο μπορεί να τα διαβάσει, ακόμα κι αν περνούν από τηλέφωνα άλλων.",
            "Mensajes privados cifrados: solo esta persona puede leerlos, aunque pasen por los teléfonos de otros.",
            "Messages privés chiffrés : seule cette personne peut les lire, même s'ils passent par les téléphones des autres.",
            "Verschlüsselte private Nachrichten: Nur diese Person kann sie lesen, auch wenn sie über die Handys anderer laufen."),
        "📷 (foto non disponibile)" to arrayOf("📷 (photo not available)", "📷 (η φωτογραφία δεν είναι διαθέσιμη)", "📷 (foto no disponible)", "📷 (photo indisponible)", "📷 (Foto nicht verfügbar)"),
        "Scrivi a tutti" to arrayOf("Message everyone", "Γράψε σε όλους", "Escribe a todos", "Écris à tous", "An alle schreiben"),
        "Messaggio privato" to arrayOf("Private message", "Ιδιωτικό μήνυμα", "Mensaje privado", "Message privé", "Private Nachricht"),
        "Cancella cronologia di questa stanza" to arrayOf("Clear this room's history", "Διαγραφή ιστορικού αυτού του δωματίου", "Borrar el historial de esta sala", "Effacer l'historique de ce salon", "Verlauf dieses Raums löschen"),
        "Esci dalla stanza" to arrayOf("Leave the room", "Έξοδος από το δωμάτιο", "Salir de la sala", "Quitter le salon", "Raum verlassen"),
        "Cancellare messaggi, foto e traccia del volo di \"{0}\"?" to arrayOf("Delete messages, photos and flight track of \"{0}\"?", "Διαγραφή μηνυμάτων, φωτογραφιών και διαδρομής πτήσης του \"{0}\";", "¿Borrar mensajes, fotos y ruta del vuelo de \"{0}\"?", "Supprimer les messages, photos et la trace du vol de \"{0}\" ?", "Nachrichten, Fotos und Flugspur von \"{0}\" löschen?"),
        "Cancella" to arrayOf("Delete", "Διαγραφή", "Borrar", "Supprimer", "Löschen"),
        "Annulla" to arrayOf("Cancel", "Άκυρο", "Cancelar", "Annuler", "Abbrechen"),
        "A bordo ({0})" to arrayOf("On board ({0})", "Στο αεροπλάνο ({0})", "A bordo ({0})", "À bord ({0})", "An Bord ({0})"),
        "Chiudi" to arrayOf("Close", "Κλείσιμο", "Cerrar", "Fermer", "Schließen"),
        "💬 Chat di gruppo" to arrayOf("💬 Group chat", "💬 Ομαδική συνομιλία", "💬 Chat de grupo", "💬 Chat de groupe", "💬 Gruppenchat"),
        "Tutti in \"{0}\"" to arrayOf("Everyone in \"{0}\"", "Όλοι στο \"{0}\"", "Todos en \"{0}\"", "Tout le monde dans \"{0}\"", "Alle in \"{0}\""),
        "{0} (tu)" to arrayOf("{0} (you)", "{0} (εσύ)", "{0} (tú)", "{0} (toi)", "{0} (du)"),
        "Questo telefono" to arrayOf("This phone", "Αυτό το τηλέφωνο", "Este teléfono", "Ce téléphone", "Dieses Handy"),
        "Nessun altro ancora. Aspetta qualche secondo con Bluetooth e Wi‑Fi accesi." to arrayOf("Nobody else yet. Wait a few seconds with Bluetooth and Wi‑Fi on.", "Κανείς άλλος ακόμα. Περίμενε λίγα δευτερόλεπτα με Bluetooth και Wi‑Fi ανοιχτά.", "Nadie más todavía. Espera unos segundos con Bluetooth y Wi‑Fi activados.", "Personne d'autre pour l'instant. Attends quelques secondes avec Bluetooth et Wi‑Fi activés.", "Noch niemand sonst. Warte ein paar Sekunden mit Bluetooth und WLAN an."),
        "vicino a te" to arrayOf("near you", "κοντά σου", "cerca de ti", "près de toi", "in deiner Nähe"),
        "Tocca per un messaggio privato · {0}" to arrayOf("Tap for a private message · {0}", "Πάτα για ιδιωτικό μήνυμα · {0}", "Toca para un mensaje privado · {0}", "Touche pour un message privé · {0}", "Tippen für private Nachricht · {0}"),
        "Messaggio rapido a tutti" to arrayOf("Quick message to everyone", "Γρήγορο μήνυμα σε όλους", "Mensaje rápido a todos", "Message rapide à tous", "Schnellnachricht an alle"),
        "Messaggio rapido privato" to arrayOf("Quick private message", "Γρήγορο ιδιωτικό μήνυμα", "Mensaje rápido privado", "Message rapide privé", "Private Schnellnachricht"),
        "Qualcuno ha un caricatore (USB‑C / Lightning)?" to arrayOf("Does anyone have a charger (USB‑C / Lightning)?", "Έχει κανείς φορτιστή (USB‑C / Lightning);", "¿Alguien tiene un cargador (USB‑C / Lightning)?", "Quelqu'un a un chargeur (USB‑C / Lightning) ?", "Hat jemand ein Ladegerät (USB‑C / Lightning)?"),
        "Qualcuno divide un taxi all'arrivo?" to arrayOf("Anyone want to share a taxi on arrival?", "Μοιράζεται κανείς ταξί στην άφιξη;", "¿Alguien comparte un taxi al llegar?", "Quelqu'un partage un taxi à l'arrivée ?", "Teilt sich jemand bei der Ankunft ein Taxi?"),
        "Qualcuno vuole cambiare posto?" to arrayOf("Anyone want to swap seats?", "Θέλει κανείς να αλλάξουμε θέση;", "¿Alguien quiere cambiar de asiento?", "Quelqu'un veut changer de place ?", "Möchte jemand den Platz tauschen?"),
        "Qualcuno ha una penna per il modulo?" to arrayOf("Does anyone have a pen for the form?", "Έχει κανείς στυλό για το έντυπο;", "¿Alguien tiene un bolígrafo para el formulario?", "Quelqu'un a un stylo pour le formulaire ?", "Hat jemand einen Stift für das Formular?"),
        "Qualcuno sa se ci sarà ritardo?" to arrayOf("Does anyone know if there'll be a delay?", "Ξέρει κανείς αν θα υπάρξει καθυστέρηση;", "¿Alguien sabe si habrá retraso?", "Quelqu'un sait s'il y aura du retard ?", "Weiß jemand, ob es Verspätung gibt?"),
        "Qualcuno ha una cuffia / adattatore jack?" to arrayOf("Does anyone have headphones / a jack adapter?", "Έχει κανείς ακουστικά / αντάπτορα jack;", "¿Alguien tiene auriculares / adaptador jack?", "Quelqu'un a des écouteurs / un adaptateur jack ?", "Hat jemand Kopfhörer / einen Klinkenadapter?"),
        "Ciao a tutti! 👋" to arrayOf("Hi everyone! 👋", "Γεια σε όλους! 👋", "¡Hola a todos! 👋", "Salut tout le monde ! 👋", "Hallo zusammen! 👋"),
        "Grazie mille! 🙏" to arrayOf("Thanks a lot! 🙏", "Ευχαριστώ πολύ! 🙏", "¡Muchas gracias! 🙏", "Merci beaucoup ! 🙏", "Vielen Dank! 🙏"),
        "Dal posto {0}. Accetti?" to arrayOf("From seat {0}. Accept?", "Από τη θέση {0}. Δέχεσαι;", "Desde el asiento {0}. ¿Aceptas?", "Depuis le siège {0}. Tu acceptes ?", "Von Platz {0}. Annehmen?"),
        "Accetti la sfida?" to arrayOf("Accept the challenge?", "Δέχεσαι την πρόκληση;", "¿Aceptas el desafío?", "Tu acceptes le défi ?", "Herausforderung annehmen?"),
        "Accetta" to arrayOf("Accept", "Αποδοχή", "Aceptar", "Accepter", "Annehmen"),
        "Rifiuta" to arrayOf("Decline", "Απόρριψη", "Rechazar", "Refuser", "Ablehnen"),
        "Per ora le foto si mandano solo nella chat di gruppo" to arrayOf("For now photos can only be sent in the group chat", "Προς το παρόν οι φωτογραφίες στέλνονται μόνο στην ομαδική συνομιλία", "Por ahora las fotos solo se envían en el chat de grupo", "Pour l'instant, les photos ne s'envoient que dans le chat de groupe", "Fotos können vorerst nur im Gruppenchat gesendet werden"),
        "Scegli una foto" to arrayOf("Choose a photo", "Διάλεξε φωτογραφία", "Elige una foto", "Choisis une photo", "Foto auswählen"),
        "Preparo la foto…" to arrayOf("Preparing the photo…", "Ετοιμάζω τη φωτογραφία…", "Preparando la foto…", "Préparation de la photo…", "Foto wird vorbereitet…"),
        "Non riesco ad aprire questa foto" to arrayOf("Can't open this photo", "Δεν μπορώ να ανοίξω αυτή τη φωτογραφία", "No puedo abrir esta foto", "Impossible d'ouvrir cette photo", "Dieses Foto lässt sich nicht öffnen"),

        // ---- mappa
        "🗺️ Volo (offline)" to arrayOf("🗺️ Flight (offline)", "🗺️ Πτήση (offline)", "🗺️ Vuelo (sin conexión)", "🗺️ Vol (hors ligne)", "🗺️ Flug (offline)"),
        "Destinazione: codice o città (es. BLQ, Atene)" to arrayOf("Destination: code or city (e.g. LHR, Athens)", "Προορισμός: κωδικός ή πόλη (π.χ. ATH, Ρώμη)", "Destino: código o ciudad (ej. MAD, Atenas)", "Destination : code ou ville (ex. CDG, Athènes)", "Ziel: Code oder Stadt (z. B. MUC, Athen)"),
        "Imposta" to arrayOf("Set", "Ορισμός", "Fijar", "Valider", "Setzen"),
        "Attiva la Posizione" to arrayOf("Turn on Location", "Ενεργοποίηση τοποθεσίας", "Activar ubicación", "Activer la position", "Standort aktivieren"),
        "📍 Condividi la mia posizione in chat" to arrayOf("📍 Share my location in the chat", "📍 Κοινοποίηση της τοποθεσίας μου", "📍 Compartir mi ubicación en el chat", "📍 Partager ma position dans le chat", "📍 Meinen Standort im Chat teilen"),
        "Su {0} · {1}" to arrayOf("Over {0} · {1}", "Πάνω από {0} · {1}", "Sobre {0} · {1}", "Au-dessus de {0} · {1}", "Über {0} · {1}"),
        "A {0} km da {1} · {2}" to arrayOf("{0} km from {1} · {2}", "{0} χλμ από {1} · {2}", "A {0} km de {1} · {2}", "À {0} km de {1} · {2}", "{0} km von {1} · {2}"),
        "quota —" to arrayOf("altitude —", "υψόμετρο —", "altitud —", "altitude —", "Höhe —"),
        "quota {0} m ({1} ft)" to arrayOf("altitude {0} m ({1} ft)", "υψόμετρο {0} m ({1} ft)", "altitud {0} m ({1} ft)", "altitude {0} m ({1} ft)", "Höhe {0} m ({1} ft)"),
        "velocità —" to arrayOf("speed —", "ταχύτητα —", "velocidad —", "vitesse —", "Tempo —"),
        "N NE E SE S SO O NO" to arrayOf("N NE E SE S SW W NW", "Β ΒΑ Α ΝΑ Ν ΝΔ Δ ΒΔ", "N NE E SE S SO O NO", "N NE E SE S SO O NO", "N NO O SO S SW W NW"),
        "Aeroporto non trovato. Prova col codice (es. FCO)" to arrayOf("Airport not found. Try the code (e.g. FCO)", "Το αεροδρόμιο δεν βρέθηκε. Δοκίμασε τον κωδικό (π.χ. ATH)", "Aeropuerto no encontrado. Prueba con el código (ej. MAD)", "Aéroport introuvable. Essaie le code (ex. CDG)", "Flughafen nicht gefunden. Versuch den Code (z. B. MUC)"),
        "Destinazione: {0}" to arrayOf("Destination: {0}", "Προορισμός: {0}", "Destino: {0}", "Destination : {0}", "Ziel: {0}"),
        "La Posizione (GPS) è spenta. Attivala: in modalità aereo il GPS funziona lo stesso." to arrayOf("Location (GPS) is off. Turn it on: GPS works even in airplane mode.", "Η τοποθεσία (GPS) είναι κλειστή. Άνοιξέ την: το GPS λειτουργεί και σε λειτουργία πτήσης.", "La ubicación (GPS) está desactivada. Actívala: el GPS funciona incluso en modo avión.", "La position (GPS) est désactivée. Active-la : le GPS fonctionne même en mode avion.", "Standort (GPS) ist aus. Schalte ihn ein: GPS funktioniert auch im Flugmodus."),
        "In attesa del segnale GPS… (satelliti visti: {0}, usati: {1})\nIn aereo avvicina il telefono al finestrino: possono servire 1–5 minuti." to arrayOf(
            "Waiting for GPS signal… (satellites seen: {0}, used: {1})\nOn a plane, hold the phone near the window: it can take 1–5 minutes.",
            "Αναμονή για σήμα GPS… (δορυφόροι: {0} ορατοί, {1} σε χρήση)\nΣτο αεροπλάνο κράτα το τηλέφωνο κοντά στο παράθυρο: μπορεί να χρειαστούν 1–5 λεπτά.",
            "Esperando señal GPS… (satélites vistos: {0}, usados: {1})\nEn el avión acerca el teléfono a la ventanilla: puede tardar 1–5 minutos.",
            "En attente du signal GPS… (satellites vus : {0}, utilisés : {1})\nEn avion, approche le téléphone du hublot : cela peut prendre 1 à 5 minutes.",
            "Warte auf GPS-Signal… (Satelliten gesehen: {0}, genutzt: {1})\nIm Flugzeug das Handy ans Fenster halten: Das kann 1–5 Minuten dauern."),
        " · rotta {0}° {1}" to arrayOf(" · heading {0}° {1}", " · πορεία {0}° {1}", " · rumbo {0}° {1}", " · cap {0}° {1}", " · Kurs {0}° {1}"),
        "🌍 Stai sorvolando: {0}" to arrayOf("🌍 You're flying over: {0}", "🌍 Πετάς πάνω από: {0}", "🌍 Estás sobrevolando: {0}", "🌍 Tu survoles : {0}", "🌍 Du überfliegst: {0}"),
        "🌊 Sopra il mare" to arrayOf("🌊 Over the sea", "🌊 Πάνω από τη θάλασσα", "🌊 Sobre el mar", "🌊 Au-dessus de la mer", "🌊 Über dem Meer"),
        " (verso {0}, {1})" to arrayOf(" (towards {0}, {1})", " (προς {0}, {1})", " (hacia {0}, {1})", " (vers {0}, {1})", " (Richtung {0}, {1})"),
        "🛬 {0}: mancano {1} km" to arrayOf("🛬 {0}: {1} km to go", "🛬 {0}: απομένουν {1} χλμ", "🛬 {0}: faltan {1} km", "🛬 {0} : encore {1} km", "🛬 {0}: noch {1} km"),
        " · arrivo stimato {0} (tra {1})" to arrayOf(" · estimated arrival {0} (in {1})", " · εκτιμώμενη άφιξη {0} (σε {1})", " · llegada estimada {0} (en {1})", " · arrivée estimée {0} (dans {1})", " · geschätzte Ankunft {0} (in {1})"),
        "🛫 Percorsi {0} km · " to arrayOf("🛫 Flown {0} km · ", "🛫 Διανύθηκαν {0} χλμ · ", "🛫 Recorridos {0} km · ", "🛫 Parcourus {0} km · ", "🛫 Geflogen {0} km · "),
        "±{0} m · satelliti {1}/{2}" to arrayOf("±{0} m · satellites {1}/{2}", "±{0} m · δορυφόροι {1}/{2}", "±{0} m · satélites {1}/{2}", "±{0} m · satellites {1}/{2}", "±{0} m · Satelliten {1}/{2}"),
        " · ultimo dato {0}s fa" to arrayOf(" · last fix {0}s ago", " · τελευταίο σήμα πριν {0}s", " · último dato hace {0}s", " · dernière donnée il y a {0}s", " · letzter Wert vor {0}s"),
        "\nImposta la destinazione in alto per distanza e orario d'arrivo." to arrayOf("\nSet the destination above for distance and arrival time.", "\nΌρισε τον προορισμό επάνω για απόσταση και ώρα άφιξης.", "\nFija el destino arriba para ver distancia y hora de llegada.", "\nIndique la destination en haut pour la distance et l'heure d'arrivée.", "\nGib oben das Ziel ein für Entfernung und Ankunftszeit."),
        "Ancora nessun segnale GPS" to arrayOf("No GPS signal yet", "Ακόμα κανένα σήμα GPS", "Todavía no hay señal GPS", "Pas encore de signal GPS", "Noch kein GPS-Signal"),
        "Aspetta il segnale GPS" to arrayOf("Wait for the GPS signal", "Περίμενε το σήμα GPS", "Espera la señal GPS", "Attends le signal GPS", "Warte auf das GPS-Signal"),

        // ---- schermata giochi
        "🎮 Giochi di cabina" to arrayOf("🎮 Cabin games", "🎮 Παιχνίδια καμπίνας", "🎮 Juegos de cabina", "🎮 Jeux de cabine", "🎮 Kabinenspiele"),
        "Si gioca con chi è nella stanza \"{0}\" ({1} persone in rete)." to arrayOf("Play with everyone in room \"{0}\" ({1} people in network).", "Παίζεις με όσους είναι στο δωμάτιο \"{0}\" ({1} άτομα στο δίκτυο).", "Se juega con quien está en la sala \"{0}\" ({1} personas en la red).", "On joue avec ceux du salon \"{0}\" ({1} personnes dans le réseau).", "Gespielt wird mit allen im Raum \"{0}\" ({1} Personen im Netz)."),
        "{0} in corso" to arrayOf("{0} in progress", "{0} σε εξέλιξη", "{0} en curso", "{0} en cours", "{0} läuft"),
        "Condotto da {0} · round {1}/{2}" to arrayOf("Hosted by {0} · round {1}/{2}", "Παρουσιαστής: {0} · γύρος {1}/{2}", "Presenta {0} · ronda {1}/{2}", "Animé par {0} · manche {1}/{2}", "Moderiert von {0} · Runde {1}/{2}"),
        "Entra nella partita" to arrayOf("Join the game", "Μπες στο παιχνίδι", "Entrar en la partida", "Rejoindre la partie", "Dem Spiel beitreten"),
        "Partita già in corso" to arrayOf("Game already running", "Παιχνίδι ήδη σε εξέλιξη", "Partida ya en curso", "Partie déjà en cours", "Spiel läuft bereits"),
        "Avvia per tutti" to arrayOf("Start for everyone", "Έναρξη για όλους", "Iniciar para todos", "Lancer pour tous", "Für alle starten"),
        "10 domande a tempo per tutto l'aereo. Più rispondi veloce, più punti fai. Classifica con i posti!" to arrayOf(
            "10 timed questions for the whole plane. The faster you answer, the more points. Leaderboard with seats!",
            "10 ερωτήσεις με χρόνο για όλο το αεροπλάνο. Όσο πιο γρήγορα απαντάς, τόσο περισσότεροι πόντοι. Κατάταξη με θέσεις!",
            "10 preguntas cronometradas para todo el avión. Cuanto más rápido respondas, más puntos. ¡Clasificación con asientos!",
            "10 questions chronométrées pour tout l'avion. Plus tu réponds vite, plus tu marques. Classement avec les sièges !",
            "10 Fragen auf Zeit für das ganze Flugzeug. Je schneller du antwortest, desto mehr Punkte. Rangliste mit Sitzplätzen!"),
        "5 città da trovare sulla mappa. Tocca dove pensi che sia: più ti avvicini, più punti." to arrayOf(
            "5 cities to find on the map. Tap where you think it is: the closer, the more points.",
            "5 πόλεις να βρεις στον χάρτη. Πάτα εκεί που νομίζεις: όσο πιο κοντά, τόσο περισσότεροι πόντοι.",
            "5 ciudades para encontrar en el mapa. Toca donde creas que está: cuanto más cerca, más puntos.",
            "5 villes à trouver sur la carte. Touche là où tu penses qu'elle est : plus tu es près, plus tu marques.",
            "5 Städte auf der Karte finden. Tippe, wo du sie vermutest: je näher, desto mehr Punkte."),
        "Sfida una persona a bordo, uno contro uno." to arrayOf("Challenge someone on board, one on one.", "Προκάλεσε κάποιον στο αεροπλάνο, ένας εναντίον ενός.", "Desafía a alguien a bordo, uno contra uno.", "Défie quelqu'un à bord, en tête-à-tête.", "Fordere jemanden an Bord heraus, eins gegen eins."),
        "Sfida: {0}" to arrayOf("Challenge: {0}", "Πρόκληση: {0}", "Desafío: {0}", "Défi : {0}", "Duell: {0}"),
        "Le tue sfide" to arrayOf("Your challenges", "Οι προκλήσεις σου", "Tus desafíos", "Tes défis", "Deine Duelle"),
        "ti ha sfidato!" to arrayOf("challenged you!", "σε προκάλεσε!", "¡te ha desafiado!", "t'a défié !", "hat dich herausgefordert!"),
        "in attesa che accetti…" to arrayOf("waiting for them to accept…", "αναμονή για αποδοχή…", "esperando que acepte…", "en attente d'acceptation…", "warte auf Annahme…"),
        "ha rifiutato" to arrayOf("declined", "αρνήθηκε", "rechazó", "a refusé", "hat abgelehnt"),
        "tocca a te!" to arrayOf("your turn!", "σειρά σου!", "¡te toca!", "à toi !", "du bist dran!"),
        "tocca all'avversario" to arrayOf("opponent's turn", "σειρά του αντιπάλου", "turno del rival", "au tour de l'adversaire", "Gegner ist dran"),
        "hai vinto 🎉" to arrayOf("you won 🎉", "κέρδισες 🎉", "has ganado 🎉", "tu as gagné 🎉", "du hast gewonnen 🎉"),
        "hai perso" to arrayOf("you lost", "έχασες", "has perdido", "tu as perdu", "du hast verloren"),
        "pareggio" to arrayOf("draw", "ισοπαλία", "empate", "match nul", "unentschieden"),
        "{0} con {1}" to arrayOf("{0} with {1}", "{0} με {1}", "{0} con {1}", "{0} avec {1}", "{0} mit {1}"),
        "Nessuno in rete al momento" to arrayOf("Nobody in the network right now", "Κανείς στο δίκτυο αυτή τη στιγμή", "Nadie en la red en este momento", "Personne dans le réseau pour l'instant", "Gerade niemand im Netz"),
        "Chi sfidi? ({0})" to arrayOf("Who do you challenge? ({0})", "Ποιον προκαλείς; ({0})", "¿A quién desafías? ({0})", "Qui défies-tu ? ({0})", "Wen forderst du heraus? ({0})"),
        "Si parte tra pochi secondi…" to arrayOf("Starting in a few seconds…", "Ξεκινάμε σε λίγα δευτερόλεπτα…", "Empezamos en unos segundos…", "On commence dans quelques secondes…", "Gleich geht's los…"),
        "Conduce {0}" to arrayOf("Host: {0}", "Παρουσιαστής: {0}", "Presenta: {0}", "Animateur : {0}", "Moderation: {0}"),
        "Domanda {0} di {1} · conduce {2}" to arrayOf("Question {0} of {1} · host {2}", "Ερώτηση {0} από {1} · παρουσιαστής {2}", "Pregunta {0} de {1} · presenta {2}", "Question {0} sur {1} · animateur {2}", "Frage {0} von {1} · Moderation {2}"),
        "Risposta inviata ✓  Aspetta gli altri…" to arrayOf("Answer sent ✓  Wait for the others…", "Η απάντηση στάλθηκε ✓  Περίμενε τους άλλους…", "Respuesta enviada ✓  Espera a los demás…", "Réponse envoyée ✓  Attends les autres…", "Antwort gesendet ✓  Warte auf die anderen…"),
        "Scegli la risposta!" to arrayOf("Pick your answer!", "Διάλεξε απάντηση!", "¡Elige la respuesta!", "Choisis ta réponse !", "Wähle deine Antwort!"),
        "⏱ Non hai risposto in tempo" to arrayOf("⏱ You didn't answer in time", "⏱ Δεν απάντησες εγκαίρως", "⏱ No respondiste a tiempo", "⏱ Tu n'as pas répondu à temps", "⏱ Du hast nicht rechtzeitig geantwortet"),
        "✅ Giusto! +{0} punti" to arrayOf("✅ Correct! +{0} points", "✅ Σωστό! +{0} πόντοι", "✅ ¡Correcto! +{0} puntos", "✅ Bonne réponse ! +{0} points", "✅ Richtig! +{0} Punkte"),
        "❌ Sbagliato!" to arrayOf("❌ Wrong!", "❌ Λάθος!", "❌ ¡Incorrecto!", "❌ Raté !", "❌ Falsch!"),
        "Tempo scaduto" to arrayOf("Time's up", "Ο χρόνος τελείωσε", "Se acabó el tiempo", "Temps écoulé", "Zeit abgelaufen"),
        "Classifica" to arrayOf("Leaderboard", "Κατάταξη", "Clasificación", "Classement", "Rangliste"),
        "Ancora nessun punto." to arrayOf("No points yet.", "Κανένας πόντος ακόμα.", "Todavía no hay puntos.", "Pas encore de points.", "Noch keine Punkte."),
        "🏆 Fine del quiz!" to arrayOf("🏆 Quiz over!", "🏆 Τέλος του κουίζ!", "🏆 ¡Fin del quiz!", "🏆 Fin du quiz !", "🏆 Quiz vorbei!"),
        "🏆 Fine della partita!" to arrayOf("🏆 Game over!", "🏆 Τέλος του παιχνιδιού!", "🏆 ¡Fin de la partida!", "🏆 Fin de la partie !", "🏆 Spiel vorbei!"),
        "Chiudi partita" to arrayOf("Close game", "Κλείσιμο παιχνιδιού", "Cerrar partida", "Fermer la partie", "Spiel schließen"),
        "Città {0} di {1} · conduce {2}" to arrayOf("City {0} of {1} · host {2}", "Πόλη {0} από {1} · παρουσιαστής {2}", "Ciudad {0} de {1} · presenta {2}", "Ville {0} sur {1} · animateur {2}", "Stadt {0} von {1} · Moderation {2}"),
        "Dov'è {0}?" to arrayOf("Where is {0}?", "Πού είναι: {0};", "¿Dónde está {0}?", "Où est {0} ?", "Wo liegt {0}?"),
        "Inviato ✓  Aspetta gli altri…" to arrayOf("Sent ✓  Wait for the others…", "Στάλθηκε ✓  Περίμενε τους άλλους…", "Enviado ✓  Espera a los demás…", "Envoyé ✓  Attends les autres…", "Gesendet ✓  Warte auf die anderen…"),
        "Tocca la mappa dove pensi che sia (puoi zoomare)" to arrayOf("Tap the map where you think it is (you can zoom)", "Πάτα στον χάρτη εκεί που νομίζεις (μπορείς να κάνεις ζουμ)", "Toca el mapa donde creas que está (puedes hacer zoom)", "Touche la carte là où tu penses qu'elle est (tu peux zoomer)", "Tippe auf die Karte, wo du sie vermutest (Zoomen möglich)"),
        "Puoi spostare il punto toccando altrove" to arrayOf("You can move the pin by tapping elsewhere", "Μπορείς να μετακινήσεις το σημείο πατώντας αλλού", "Puedes mover el punto tocando en otro lugar", "Tu peux déplacer le point en touchant ailleurs", "Tippe woanders hin, um den Punkt zu verschieben"),
        "Conferma" to arrayOf("Confirm", "Επιβεβαίωση", "Confirmar", "Confirmer", "Bestätigen"),
        "⏱ Non hai risposto" to arrayOf("⏱ You didn't answer", "⏱ Δεν απάντησες", "⏱ No respondiste", "⏱ Tu n'as pas répondu", "⏱ Du hast nicht geantwortet"),
        "Eri a {0} km · +{1} punti" to arrayOf("You were {0} km away · +{1} points", "Ήσουν {0} χλμ μακριά · +{1} πόντοι", "Estabas a {0} km · +{1} puntos", "Tu étais à {0} km · +{1} points", "Du warst {0} km entfernt · +{1} Punkte"),
        "Più vicini: {0}" to arrayOf("Closest: {0}", "Πιο κοντά: {0}", "Más cerca: {0}", "Les plus proches : {0}", "Am nächsten: {0}"),
        "{0} ti sfida!" to arrayOf("{0} challenges you!", "{0}: σε προκαλεί!", "¡{0} te desafía!", "{0} te défie !", "{0} fordert dich heraus!"),
        "Invito inviato, aspetto che {0} accetti…" to arrayOf("Invite sent, waiting for {0} to accept…", "Η πρόσκληση στάλθηκε, αναμονή αποδοχής από {0}…", "Invitación enviada, esperando a que {0} acepte…", "Invitation envoyée, j'attends que {0} accepte…", "Einladung gesendet, warte, bis {0} annimmt…"),
        "{0} ha rifiutato la sfida." to arrayOf("{0} declined the challenge.", "{0}: απέρριψε την πρόκληση.", "{0} rechazó el desafío.", "{0} a refusé le défi.", "{0} hat die Herausforderung abgelehnt."),
        "Tocca a te!" to arrayOf("Your turn!", "Σειρά σου!", "¡Te toca!", "À toi de jouer !", "Du bist dran!"),
        "Turno di {0}…" to arrayOf("{0}'s turn…", "Σειρά: {0}…", "Turno de {0}…", "Au tour de {0}…", "{0} ist dran…"),
        "Hai vinto! 🎉" to arrayOf("You won! 🎉", "Κέρδισες! 🎉", "¡Has ganado! 🎉", "Tu as gagné ! 🎉", "Du hast gewonnen! 🎉"),
        "Ha vinto {0}" to arrayOf("{0} won", "Κέρδισε: {0}", "Ha ganado {0}", "{0} a gagné", "{0} hat gewonnen"),
        "Pareggio 🤝" to arrayOf("Draw 🤝", "Ισοπαλία 🤝", "Empate 🤝", "Match nul 🤝", "Unentschieden 🤝"),
        "Tu: {0}   ·   {1}: {2}" to arrayOf("You: {0}   ·   {1}: {2}", "Εσύ: {0}   ·   {1}: {2}", "Tú: {0}   ·   {1}: {2}", "Toi : {0}   ·   {1} : {2}", "Du: {0}   ·   {1}: {2}"),
        "Rivincita" to arrayOf("Rematch", "Ρεβάνς", "Revancha", "Revanche", "Revanche"),
        "Abbandonare la partita?" to arrayOf("Leave the game?", "Εγκατάλειψη του παιχνιδιού;", "¿Abandonar la partida?", "Abandonner la partie ?", "Spiel aufgeben?"),
        "Abbandona" to arrayOf("Leave", "Εγκατάλειψη", "Abandonar", "Abandonner", "Aufgeben"),
        "Continua" to arrayOf("Continue", "Συνέχεια", "Continuar", "Continuer", "Weiterspielen"),

        // ---- sincronizzazione
        "⏳ Nessuno collegato: il messaggio partirà appena qualcuno è vicino." to arrayOf("⏳ Nobody connected: the message will be sent as soon as someone is nearby.", "⏳ Κανείς συνδεδεμένος: το μήνυμα θα σταλεί μόλις βρεθεί κάποιος κοντά.", "⏳ Nadie conectado: el mensaje se enviará en cuanto haya alguien cerca.", "⏳ Personne n'est connecté : le message partira dès que quelqu'un sera à proximité.", "⏳ Niemand verbunden: Die Nachricht wird gesendet, sobald jemand in der Nähe ist."),
        "⏳ Nessuno collegato: la foto partirà appena qualcuno è vicino." to arrayOf("⏳ Nobody connected: the photo will be sent as soon as someone is nearby.", "⏳ Κανείς συνδεδεμένος: η φωτογραφία θα σταλεί μόλις βρεθεί κάποιος κοντά.", "⏳ Nadie conectado: la foto se enviará en cuanto haya alguien cerca.", "⏳ Personne n'est connecté : la photo partira dès que quelqu'un sera à proximité.", "⏳ Niemand verbunden: Das Foto wird gesendet, sobald jemand in der Nähe ist."),
        "⏳ Nessuno collegato: la posizione partirà appena qualcuno è vicino." to arrayOf("⏳ Nobody connected: the location will be sent as soon as someone is nearby.", "⏳ Κανείς συνδεδεμένος: η τοποθεσία θα σταλεί μόλις βρεθεί κάποιος κοντά.", "⏳ Nadie conectado: la ubicación se enviará en cuanto haya alguien cerca.", "⏳ Personne n'est connecté : la position partira dès que quelqu'un sera à proximité.", "⏳ Niemand verbunden: Der Standort wird gesendet, sobald jemand in der Nähe ist."),
        "🔄 Recuperati {0} messaggi persi" to arrayOf("🔄 Recovered {0} missed messages", "🔄 Ανακτήθηκαν {0} χαμένα μηνύματα", "🔄 Recuperados {0} mensajes perdidos", "🔄 {0} messages manqués récupérés", "🔄 {0} verpasste Nachrichten nachgeladen"),

        // ---- lingue e traduzione
        "🌐 Lingua dell'app" to arrayOf("🌐 App language", "🌐 Γλώσσα εφαρμογής", "🌐 Idioma de la app", "🌐 Langue de l'app", "🌐 App-Sprache"),
        "🌐 Traduzione automatica: attiva" to arrayOf("🌐 Auto-translate: on", "🌐 Αυτόματη μετάφραση: ενεργή", "🌐 Traducción automática: activada", "🌐 Traduction automatique : activée", "🌐 Automatische Übersetzung: an"),
        "🌐 Traduzione automatica: spenta" to arrayOf("🌐 Auto-translate: off", "🌐 Αυτόματη μετάφραση: ανενεργή", "🌐 Traducción automática: desactivada", "🌐 Traduction automatique : désactivée", "🌐 Automatische Übersetzung: aus"),
        "🌐 Lingue per tradurre offline" to arrayOf("🌐 Offline translation languages", "🌐 Γλώσσες για μετάφραση offline", "🌐 Idiomas para traducir sin conexión", "🌐 Langues pour traduire hors ligne", "🌐 Sprachen für Offline-Übersetzung"),
        "Scarica le lingue prima del volo: serve internet, circa 30 MB ciascuna. Poi i messaggi in arrivo vengono tradotti anche senza connessione." to arrayOf(
            "Download languages before the flight: needs internet, about 30 MB each. Then incoming messages are translated even offline.",
            "Κατέβασε τις γλώσσες πριν την πτήση: χρειάζεται internet, περίπου 30 MB η καθεμία. Μετά τα μηνύματα μεταφράζονται και χωρίς σύνδεση.",
            "Descarga los idiomas antes del vuelo: necesitas internet, unos 30 MB cada uno. Luego los mensajes se traducen incluso sin conexión.",
            "Télécharge les langues avant le vol : il faut internet, environ 30 Mo chacune. Ensuite, les messages reçus sont traduits même hors ligne.",
            "Lade die Sprachen vor dem Flug herunter: Internet nötig, ca. 30 MB pro Sprache. Danach werden Nachrichten auch offline übersetzt."),
        "✓ scaricata" to arrayOf("✓ downloaded", "✓ λήφθηκε", "✓ descargado", "✓ téléchargée", "✓ geladen"),
        "⬇ scarica" to arrayOf("⬇ download", "⬇ λήψη", "⬇ descargar", "⬇ télécharger", "⬇ laden"),
        "Scarico {0}…" to arrayOf("Downloading {0}…", "Λήψη: {0}…", "Descargando {0}…", "Téléchargement : {0}…", "Lade {0}…"),
        "{0} pronta ✓" to arrayOf("{0} ready ✓", "{0}: έτοιμη ✓", "{0} listo ✓", "{0} prête ✓", "{0} bereit ✓"),
        "Download non riuscito: serve una connessione internet" to arrayOf("Download failed: an internet connection is needed", "Η λήψη απέτυχε: χρειάζεται σύνδεση internet", "Descarga fallida: se necesita conexión a internet", "Échec du téléchargement : une connexion internet est nécessaire", "Download fehlgeschlagen: Internetverbindung nötig"),
        "🌐 Tradotto da: {0}" to arrayOf("🌐 Translated from: {0}", "🌐 Μετάφραση από: {0}", "🌐 Traducido de: {0}", "🌐 Traduit de : {0}", "🌐 Übersetzt aus: {0}"),
        "🌐 Prima di partire: scarica le lingue per tradurre i messaggi offline" to arrayOf("🌐 Before you fly: download languages to translate messages offline", "🌐 Πριν φύγεις: κατέβασε γλώσσες για μετάφραση μηνυμάτων offline", "🌐 Antes de volar: descarga idiomas para traducir mensajes sin conexión", "🌐 Avant de partir : télécharge des langues pour traduire les messages hors ligne", "🌐 Vor dem Abflug: Sprachen für die Offline-Übersetzung laden")
    )
}
