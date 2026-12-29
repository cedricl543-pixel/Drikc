package fr.nouvellesdumonde.app

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale

/** Un article d'actualité du monde entier. */
data class Article(
    val titre: String,
    val lien: String,
    val resume: String,
    val source: String,
    val region: String,
    val dateMillis: Long,
    val imageUrl: String = "",
)

/** Un flux RSS public (sans clé API), rattaché à une région. */
data class Flux(val source: String, val region: String, val url: String)

object Sources {
    // Flux publics en français. Les flux régionaux du Monde donnent le filtre par région ;
    // France 24 et RFI complètent avec l'actualité mondiale générale.
    val flux: List<Flux> = listOf(
        Flux("Le Monde", "Europe", "https://www.lemonde.fr/europe/rss_full.xml"),
        Flux("Le Monde", "Moyen-Orient", "https://www.lemonde.fr/proche-orient/rss_full.xml"),
        Flux("Le Monde", "Amériques", "https://www.lemonde.fr/ameriques/rss_full.xml"),
        Flux("Le Monde", "Afrique", "https://www.lemonde.fr/afrique/rss_full.xml"),
        Flux("Le Monde", "Asie-Pacifique", "https://www.lemonde.fr/asie-pacifique/rss_full.xml"),
        Flux("Le Monde", "Monde", "https://www.lemonde.fr/international/rss_full.xml"),
        Flux("Le Monde", "Économie", "https://www.lemonde.fr/economie/rss_full.xml"),
        Flux("Le Monde", "Sciences", "https://www.lemonde.fr/sciences/rss_full.xml"),
        Flux("Le Monde", "Culture", "https://www.lemonde.fr/culture/rss_full.xml"),
        Flux("Le Monde", "Planète", "https://www.lemonde.fr/planete/rss_full.xml"),
        Flux("France 24", "Monde", "https://www.france24.com/fr/rss"),
        Flux("RFI", "Monde", "https://www.rfi.fr/fr/rss"),
    )

    val regions: List<String> =
        listOf("Tout", "Monde", "Europe", "Amériques", "Asie-Pacifique", "Afrique", "Moyen-Orient", "Économie", "Sciences", "Culture", "Planète")
}

object Rss {

    /** Récupère tous les flux ; un flux en échec est simplement ignoré. À appeler hors du fil UI. */
    fun recupererTout(): List<Article> {
        val articles = mutableListOf<Article>()
        for (flux in Sources.flux) {
            try {
                articles += recuperer(flux)
            } catch (e: Exception) {
                // Source momentanément indisponible : on continue avec les autres.
            }
        }
        // Déduplication par lien, tri du plus récent au plus ancien.
        return articles
            .distinctBy { it.lien.ifBlank { it.titre } }
            .sortedByDescending { it.dateMillis }
    }

    private fun recuperer(flux: Flux): List<Article> {
        val connexion = (URL(flux.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "GeopolitiqueAndroid/1.0")
            setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml")
        }
        connexion.inputStream.use { entree ->
            val parseur = Xml.newPullParser()
            parseur.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parseur.setInput(entree, null)
            return analyser(parseur, flux)
        }
    }

    private fun analyser(parseur: XmlPullParser, flux: Flux): List<Article> {
        val articles = mutableListOf<Article>()
        var dansItem = false
        var titre = ""
        var lien = ""
        var description = ""
        var contenu = ""
        var date = ""
        var balise = ""
        var imageUrl = ""
        var largeurImage = -1

        var evenement = parseur.eventType
        while (evenement != XmlPullParser.END_DOCUMENT) {
            when (evenement) {
                XmlPullParser.START_TAG -> {
                    balise = parseur.name ?: ""
                    if (balise == "item") {
                        dansItem = true
                        titre = ""; lien = ""; description = ""; contenu = ""; date = ""
                        imageUrl = ""; largeurImage = -1
                    } else if (dansItem) {
                        // Image fournie par le flux : media:content / media:thumbnail /
                        // enclosure. On garde la plus large quand plusieurs tailles existent.
                        val urlAttr = parseur.getAttributeValue(null, "url")?.trim().orEmpty()
                        val typeAttr = parseur.getAttributeValue(null, "type")?.lowercase().orEmpty()
                        val mediumAttr = parseur.getAttributeValue(null, "medium")?.lowercase().orEmpty()
                        val estImage = when (balise) {
                            "media:thumbnail" -> urlAttr.isNotBlank()
                            "media:content" ->
                                urlAttr.isNotBlank() &&
                                    (mediumAttr == "image" || typeAttr.startsWith("image") ||
                                        (mediumAttr.isBlank() && typeAttr.isBlank()))
                            "enclosure" -> urlAttr.isNotBlank() && typeAttr.startsWith("image")
                            else -> false
                        }
                        if (estImage) {
                            val largeur =
                                parseur.getAttributeValue(null, "width")?.toIntOrNull() ?: 0
                            if (imageUrl.isBlank() || largeur > largeurImage) {
                                imageUrl = urlAttr
                                largeurImage = largeur
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (dansItem) {
                        val texte = parseur.text ?: ""
                        when (balise) {
                            "title" -> titre += texte
                            "link" -> lien += texte
                            "description" -> description += texte
                            "content:encoded" -> contenu += texte
                            "pubDate" -> date += texte
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parseur.name == "item" && dansItem) {
                        dansItem = false
                        if (titre.isNotBlank()) {
                            // Repli : première <img> du contenu ou de la description.
                            val image = imageUrl.ifBlank {
                                extraireImageHtml(contenu).ifBlank {
                                    extraireImageHtml(description)
                                }
                            }
                            articles += Article(
                                titre = nettoyer(titre),
                                lien = lien.trim(),
                                resume = nettoyer(description),
                                source = flux.source,
                                region = flux.region,
                                dateMillis = analyserDate(date.trim()),
                                imageUrl = image,
                            )
                        }
                    }
                    balise = ""
                }
            }
            evenement = parseur.next()
        }
        return articles
    }

    /** Première URL d'image (<img src=…>) trouvée dans un fragment HTML, sinon "". */
    private fun extraireImageHtml(html: String): String {
        if (html.isBlank()) return ""
        val correspondance = Regex(
            """<img[^>]+src\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        ).find(html) ?: return ""
        return correspondance.groupValues[1]
            .replace("&amp;", "&")
            .trim()
            .takeIf { it.startsWith("http") }
            .orEmpty()
    }

    /** Retire les balises HTML et décode les entités les plus courantes. */
    private fun nettoyer(texte: String): String =
        texte.replace(Regex("<[^>]*>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Dates RSS au format RFC 822, ex. « Mon, 28 Dec 2026 20:00:00 +0100 ». */
    private fun analyserDate(date: String): Long {
        val formats = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm Z",
        )
        for (format in formats) {
            try {
                return SimpleDateFormat(format, Locale.US).parse(date)?.time ?: 0L
            } catch (e: Exception) {
                // On essaie le format suivant.
            }
        }
        return 0L
    }
}
