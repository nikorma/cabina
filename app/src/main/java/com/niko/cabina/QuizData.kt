package com.niko.cabina

/** Domande del Quiz di cabina. La prima opzione è sempre quella giusta (vengono mescolate al momento). */
object QuizData {
    class Q(val text: String, val right: String, vararg val wrong: String)

    val all = listOf(
        Q("Qual è la capitale dell'Australia?", "Canberra", "Sydney", "Melbourne", "Perth"),
        Q("Qual è il fiume più lungo d'Italia?", "Po", "Tevere", "Adige", "Arno"),
        Q("In che anno l'uomo è sbarcato sulla Luna?", "1969", "1965", "1972", "1959"),
        Q("Qual è la moneta del Giappone?", "Yen", "Won", "Yuan", "Ringgit"),
        Q("Qual è la montagna più alta del mondo?", "Everest", "K2", "Kangchenjunga", "Monte Bianco"),
        Q("Qual è la capitale del Canada?", "Ottawa", "Toronto", "Montréal", "Vancouver"),
        Q("Qual è il pianeta più vicino al Sole?", "Mercurio", "Venere", "Marte", "Terra"),
        Q("Chi ha dipinto la Gioconda?", "Leonardo da Vinci", "Michelangelo", "Raffaello", "Caravaggio"),
        Q("Qual è il codice dell'aeroporto di Roma Fiumicino?", "FCO", "FIU", "ROM", "RMF"),
        Q("Qual è il codice dell'aeroporto di Bologna?", "BLQ", "BOL", "BGN", "BLO"),
        Q("Qual è la capitale della Grecia?", "Atene", "Salonicco", "Patrasso", "Heraklion"),
        Q("Qual è l'oceano più grande?", "Pacifico", "Atlantico", "Indiano", "Artico"),
        Q("In quale città si trova la Sagrada Família?", "Barcellona", "Madrid", "Siviglia", "Valencia"),
        Q("Quanti minuti ci sono in un giorno?", "1440", "1240", "1640", "1340"),
        Q("Qual è la lingua ufficiale del Brasile?", "Portoghese", "Spagnolo", "Francese", "Italiano"),
        Q("Qual è il deserto caldo più grande del mondo?", "Sahara", "Gobi", "Kalahari", "Atacama"),
        Q("A che quota volano di solito gli aerei di linea in crociera?", "10.000–12.000 m", "3.000–4.000 m", "20.000–25.000 m", "6.000–7.000 m"),
        Q("Qual è l'isola più grande del Mediterraneo?", "Sicilia", "Sardegna", "Cipro", "Corsica"),
        Q("Qual è la capitale della Turchia?", "Ankara", "Istanbul", "Smirne", "Antalya"),
        Q("Chi ha scritto la Divina Commedia?", "Dante Alighieri", "Francesco Petrarca", "Giovanni Boccaccio", "Alessandro Manzoni"),
        Q("Qual è il simbolo chimico dell'oro?", "Au", "Ag", "Or", "Go"),
        Q("Quanti giocatori per squadra sono in campo nel calcio?", "11", "10", "9", "12"),
        Q("Qual è la capitale del Portogallo?", "Lisbona", "Porto", "Faro", "Coimbra"),
        Q("In che anno è caduto il Muro di Berlino?", "1989", "1991", "1985", "1979"),
        Q("Qual è la moneta del Regno Unito?", "Sterlina", "Euro", "Franco", "Corona"),
        Q("Quale città è detta \"la Grande Mela\"?", "New York", "Chicago", "Los Angeles", "Boston"),
        Q("Qual è il lago più grande d'Italia?", "Lago di Garda", "Lago Maggiore", "Lago di Como", "Lago Trasimeno"),
        Q("Qual è la capitale dell'Egitto?", "Il Cairo", "Alessandria", "Luxor", "Giza"),
        Q("Quanti fusi orari usa ufficialmente la Cina?", "1", "3", "4", "5"),
        Q("Quale vulcano si trova vicino a Napoli?", "Vesuvio", "Etna", "Stromboli", "Vulcano"),
        Q("In quale paese si trova Machu Picchu?", "Perù", "Bolivia", "Cile", "Messico"),
        Q("Quale mare bagna Venezia?", "Adriatico", "Tirreno", "Ionio", "Ligure"),
        Q("Quante stelle ci sono sulla bandiera dell'Unione Europea?", "12", "15", "27", "10"),
        Q("Qual è la velocità di crociera tipica di un Airbus A320?", "Circa 830 km/h", "Circa 450 km/h", "Circa 1.200 km/h", "Circa 600 km/h"),
        Q("Qual è il paese più grande del mondo per superficie?", "Russia", "Canada", "Cina", "Stati Uniti"),
        Q("Qual è la capitale del Marocco?", "Rabat", "Casablanca", "Marrakech", "Fès"),
        Q("Quale strumento indica la quota di un aereo?", "Altimetro", "Anemometro", "Igrometro", "Tachimetro"),
        Q("Qual è il pianeta più grande del Sistema Solare?", "Giove", "Saturno", "Nettuno", "Urano"),
        Q("Chi ha composto \"Le quattro stagioni\"?", "Antonio Vivaldi", "Giuseppe Verdi", "Giacomo Puccini", "Gioachino Rossini"),
        Q("Qual è la capitale della Norvegia?", "Oslo", "Bergen", "Stoccolma", "Helsinki"),
        Q("Il Canale di Suez collega il Mediterraneo con…", "Mar Rosso", "Mar Nero", "Golfo Persico", "Mar Caspio"),
        Q("Secondo la tradizione, in che anno fu fondata Roma?", "753 a.C.", "509 a.C.", "476 d.C.", "1000 a.C."),
        Q("Quale paese è famoso per i fiordi?", "Norvegia", "Paesi Bassi", "Polonia", "Ungheria"),
        Q("Qual è la capitale dell'Argentina?", "Buenos Aires", "Córdoba", "Rosario", "Mendoza"),
        Q("Qual è l'isola greca più grande?", "Creta", "Rodi", "Eubea", "Corfù"),
        Q("Quante ossa ha il corpo umano adulto?", "206", "186", "226", "256"),
        Q("Come si dice la lettera B nell'alfabeto NATO?", "Bravo", "Beta", "Bingo", "Baker"),
        Q("In aviazione, cosa significa ETA?", "Orario stimato di arrivo", "Orario effettivo di partenza", "Tempo di attesa", "Altitudine stimata"),
        Q("In aviazione, cosa significa \"Mayday\"?", "Richiesta di soccorso", "Inizio atterraggio", "Zona di turbolenza", "Fine rifornimento"),
        Q("Qual è la capitale della Svezia?", "Stoccolma", "Göteborg", "Oslo", "Copenaghen"),
        Q("In quale città si trova la Torre di Pisa?", "Pisa", "Firenze", "Lucca", "Siena"),
        Q("Qual è il continente più grande?", "Asia", "Africa", "America", "Europa"),
        Q("Qual è la capitale del Giappone?", "Tokyo", "Kyoto", "Osaka", "Hiroshima"),
        Q("Qual è il monte più alto d'Europa occidentale?", "Monte Bianco", "Cervino", "Monte Rosa", "Gran Paradiso"),
        Q("Quale paese ha come capitale Nairobi?", "Kenya", "Tanzania", "Etiopia", "Uganda"),
        Q("Chi ha scoperto la penicillina?", "Alexander Fleming", "Louis Pasteur", "Robert Koch", "Marie Curie"),
        Q("In quale paese si mangia la moussakà come piatto tipico?", "Grecia", "Spagna", "Francia", "Portogallo"),
        Q("Quanti sono i secondi in un'ora?", "3600", "6000", "360", "1800"),
        Q("Qual è la capitale della Croazia?", "Zagabria", "Spalato", "Dubrovnik", "Fiume"),
        Q("Quale stretto separa l'Europa dall'Africa a ovest?", "Stretto di Gibilterra", "Stretto di Messina", "Bosforo", "Dardanelli")
    )

    /** Domanda pronta da giocare: testo, 4 opzioni mescolate, indice della risposta giusta. */
    fun pick(n: Int): List<Triple<String, List<String>, Int>> =
        all.shuffled().take(n).map { q ->
            val opts = (listOf(q.right) + q.wrong.toList()).shuffled()
            Triple(q.text, opts, opts.indexOf(q.right))
        }
}
