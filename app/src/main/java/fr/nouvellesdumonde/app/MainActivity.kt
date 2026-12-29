package fr.nouvellesdumonde.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Écran unique : actualités géopolitiques du jour, filtrables par région
 * et par mot-clé, avec images, mode clair/sombre mémorisé.
 * Les flux sont récupérés à chaque ouverture et via le bouton « Actualiser ».
 */
class MainActivity : Activity() {

    /** Palette de couleurs selon le mode clair ou sombre. */
    private data class Palette(
        val fond: Int,
        val carte: Int,
        val texte: Int,
        val texteSecondaire: Int,
        val accent: Int,
    )

    private val executeur = Executors.newSingleThreadExecutor()
    private lateinit var liste: ListView
    private lateinit var progression: ProgressBar
    private lateinit var statut: TextView
    private lateinit var adaptateur: ArticleAdapter
    private lateinit var palette: Palette
    private var modeSombre: Boolean = true

    private var tousLesArticles: List<Article> = emptyList()
    private var regionChoisie: String = "Tout"
    private var recherche: String = ""
    private var heureMaj: String = ""
    private val boutonsRegion = mutableMapOf<String, Button>()
    private var carteView: CarteView? = null
    private var conteneurCarte: LinearLayout? = null
    private var boutonOngletArticles: Button? = null
    private var boutonOngletCarte: Button? = null
    private var ecranCarte: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modeSombre = modeSombreInitial()
        construireInterface()
        demanderPermissionNotifications()
        DailyWorker.planifier(this)
        AlertWorker.planifier(this)
        actualiser()
    }

    override fun onDestroy() {
        executeur.shutdownNow()
        super.onDestroy()
    }

    /** Choix mémorisé, sinon thème système au premier lancement. */
    private fun modeSombreInitial(): Boolean {
        val prefs = getSharedPreferences("nouvellesdumonde", Context.MODE_PRIVATE)
        if (prefs.contains("mode_sombre")) return prefs.getBoolean("mode_sombre", true)
        val nuitSysteme = (resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return nuitSysteme
    }

    private fun basculerMode() {
        modeSombre = !modeSombre
        getSharedPreferences("nouvellesdumonde", Context.MODE_PRIVATE)
            .edit().putBoolean("mode_sombre", modeSombre).apply()
        construireInterface()
        afficherArticles()
    }

    // ---------------------------------------------------------------- interface

    private fun construireInterface() {
        palette = if (modeSombre) PALETTE_SOMBRE else PALETTE_CLAIRE
        boutonsRegion.clear()

        val racine = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.fond)
            setPadding(dp(16), dp(16), dp(16), dp(8))
        }

        val titre = TextView(this).apply {
            text = "Nouvelles du monde"
            textSize = 28f
            setTextColor(palette.texte)
            typeface = Typeface.DEFAULT_BOLD
        }
        racine.addView(titre)

        val sousTitre = TextView(this).apply {
            text = "L'actualité mondiale du jour — Le Monde, France 24, RFI"
            textSize = 14f
            setTextColor(palette.texteSecondaire)
            setPadding(0, dp(4), 0, dp(12))
        }
        racine.addView(sousTitre)

        // Boutons « Actualiser » et bascule clair/sombre, côte à côte.
        val barreBoutons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val boutonActualiser = Button(this).apply {
            text = "Actualiser"
            setBackgroundColor(palette.accent)
            setTextColor(if (modeSombre) palette.fond else Color.WHITE)
            setOnClickListener { actualiser() }
        }
        barreBoutons.addView(
            boutonActualiser,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(8) },
        )
        val boutonMode = Button(this).apply {
            text = if (modeSombre) "Mode clair" else "Mode sombre"
            setBackgroundColor(palette.carte)
            setTextColor(palette.texte)
            setOnClickListener { basculerMode() }
        }
        barreBoutons.addView(
            boutonMode,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        racine.addView(barreBoutons)

        // Onglets « Articles » / « Carte interactive ».
        val barreOnglets = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        boutonOngletArticles = Button(this).apply {
            text = "Articles"
            setOnClickListener { montrerEcran(false) }
        }
        boutonOngletCarte = Button(this).apply {
            text = "Carte du monde"
            setOnClickListener { montrerEcran(true) }
        }
        barreOnglets.addView(boutonOngletArticles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        barreOnglets.addView(boutonOngletCarte, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        racine.addView(barreOnglets)

        // Recherche par mot-clé, avec bouton pour effacer.
        val barreRecherche = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        val champRecherche = EditText(this).apply {
            hint = "Rechercher (ex. Cuba, Ukraine)…"
            setText(recherche)
            setTextColor(palette.texte)
            setHintTextColor(palette.texteSecondaire)
            setBackgroundColor(palette.carte)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isSingleLine = true
        }
        val boutonEffacer = Button(this).apply {
            text = "Effacer"
            setBackgroundColor(palette.carte)
            setTextColor(palette.texte)
            visibility = if (recherche.isBlank()) View.GONE else View.VISIBLE
            setOnClickListener { champRecherche.setText("") }
        }
        champRecherche.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                recherche = s?.toString().orEmpty()
                boutonEffacer.visibility =
                    if (recherche.isBlank()) View.GONE else View.VISIBLE
                afficherArticles()
            }
        })
        barreRecherche.addView(
            champRecherche,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(8) },
        )
        barreRecherche.addView(
            boutonEffacer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        racine.addView(barreRecherche)

        // Filtres par région, défilables horizontalement.
        val barreRegions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(6))
        }
        for (region in Sources.regions) {
            val bouton = Button(this).apply {
                text = region
                textSize = 13f
                setOnClickListener {
                    regionChoisie = region
                    majBoutonsRegion()
                    afficherArticles()
                }
            }
            boutonsRegion[region] = bouton
            barreRegions.addView(
                bouton,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(8) },
            )
        }
        racine.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(barreRegions)
        })
        majBoutonsRegion()

        statut = TextView(this).apply {
            textSize = 13f
            setTextColor(palette.texteSecondaire)
            setPadding(0, dp(6), 0, dp(6))
        }
        racine.addView(statut)

        progression = ProgressBar(this).apply { visibility = View.GONE }
        racine.addView(
            progression,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.CENTER_HORIZONTAL },
        )

        adaptateur = ArticleAdapter()
        liste = ListView(this).apply {
            adapter = adaptateur
            divider = null
            setOnItemClickListener { _, _, position, _ ->
                val article = adaptateur.getItem(position)
                if (article != null && article.lien.isNotBlank()) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(article.lien)))
                    } catch (e: Exception) {
                        Toast.makeText(
                            this@MainActivity,
                            "Impossible d'ouvrir l'article.",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }
        // Zone de contenu : liste d'articles ou carte interactive.
        val contenu = FrameLayout(this)
        contenu.addView(liste, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val aideCarte = TextView(this).apply {
            text = "Touche une région de la carte pour voir ses actualités. Pince pour zoomer, glisse pour déplacer, double-touche pour recentrer."
            textSize = 13f
            setTextColor(palette.texteSecondaire)
            setPadding(0, dp(4), 0, dp(8))
        }
        carteView = CarteView(this).apply {
            couleurOcean = if (modeSombre) Color.parseColor("#0B2A4A") else Color.parseColor("#BFE3F5")
            couleurTerre = if (modeSombre) Color.parseColor("#2E7D5B") else Color.parseColor("#7FBF9B")
            couleurBordure = if (modeSombre) Color.parseColor("#0B2A1E") else Color.parseColor("#3E7A57")
            couleurMarqueur = palette.accent
            couleurTexte = palette.texte
            comptes = tousLesArticles.groupingBy { it.region }.eachCount()
            onRegionChoisie = { region ->
                regionChoisie = region
                majBoutonsRegion()
                afficherArticles()
                montrerEcran(false)
                Toast.makeText(this@MainActivity, "Actualités : $region", Toast.LENGTH_SHORT).show()
            }
        }
        conteneurCarte = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (ecranCarte) View.VISIBLE else View.GONE
            addView(aideCarte)
            addView(carteView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        contenu.addView(conteneurCarte, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        liste.visibility = if (ecranCarte) View.GONE else View.VISIBLE
        racine.addView(contenu, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        majOnglets()

        setContentView(racine)
    }

    private fun montrerEcran(carte: Boolean) {
        ecranCarte = carte
        conteneurCarte?.visibility = if (carte) View.VISIBLE else View.GONE
        if (::liste.isInitialized) liste.visibility = if (carte) View.GONE else View.VISIBLE
        majOnglets()
    }

    private fun majOnglets() {
        boutonOngletArticles?.apply {
            setBackgroundColor(if (!ecranCarte) palette.accent else palette.carte)
            setTextColor(if (!ecranCarte && modeSombre) palette.fond else if (!ecranCarte) Color.WHITE else palette.texte)
        }
        boutonOngletCarte?.apply {
            setBackgroundColor(if (ecranCarte) palette.accent else palette.carte)
            setTextColor(if (ecranCarte && modeSombre) palette.fond else if (ecranCarte) Color.WHITE else palette.texte)
        }
    }

    private fun majBoutonsRegion() {
        for ((region, bouton) in boutonsRegion) {
            val actif = region == regionChoisie
            bouton.setBackgroundColor(if (actif) palette.accent else palette.carte)
            bouton.setTextColor(
                when {
                    actif && modeSombre -> palette.fond
                    actif -> Color.WHITE
                    else -> palette.texte
                },
            )
        }
    }

    // ------------------------------------------------------------------ données

    private fun actualiser() {
        progression.visibility = View.VISIBLE
        statut.text = "Récupération des actualités…"
        executeur.execute {
            val articles = Rss.recupererTout()
            runOnUiThread {
                progression.visibility = View.GONE
                if (articles.isEmpty()) {
                    statut.text =
                        "Aucune actualité récupérée. Vérifie ta connexion puis appuie sur « Actualiser »."
                } else {
                    tousLesArticles = articles
                    heureMaj = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date())
                    afficherArticles()
                }
            }
        }
    }

    private fun afficherArticles() {
        carteView?.comptes = tousLesArticles.groupingBy { it.region }.eachCount()
        val motCle = AlertWorker.normaliser(recherche.trim())
        val filtres = tousLesArticles.filter { article ->
            (regionChoisie == "Tout" || article.region == regionChoisie) &&
                (motCle.isBlank() ||
                    AlertWorker.normaliser(article.titre + " " + article.resume)
                        .contains(motCle))
        }
        adaptateur.clear()
        adaptateur.addAll(filtres)
        adaptateur.notifyDataSetChanged()

        if (tousLesArticles.isNotEmpty()) {
            statut.text = when {
                filtres.isEmpty() && motCle.isNotBlank() ->
                    "Aucun article pour « ${recherche.trim()} »."
                filtres.isEmpty() ->
                    "Aucun article pour « $regionChoisie » pour le moment."
                motCle.isNotBlank() || regionChoisie != "Tout" ->
                    "${filtres.size} article(s) affiché(s) sur ${tousLesArticles.size}" +
                        if (heureMaj.isNotBlank()) " — mis à jour à $heureMaj" else ""
                else ->
                    "${tousLesArticles.size} articles — mis à jour à $heureMaj"
            }
        }
    }

    private fun demanderPermissionNotifications() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        }
    }

    private fun dp(valeur: Int): Int = (valeur * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------- liste/carte

    private inner class ArticleAdapter : ArrayAdapter<Article>(
        this@MainActivity,
        android.R.layout.simple_list_item_1,
        mutableListOf(),
    ) {
        override fun getView(position: Int, vueRecyclee: View?, parent: ViewGroup): View {
            val article = getItem(position)!!
            val carte = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(palette.carte)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }

            // Image de l'article, seulement si le flux en fournit une.
            if (article.imageUrl.isNotBlank()) {
                val image = ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(180),
                    ).apply { bottomMargin = dp(10) }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    contentDescription = "Image de l'article"
                }
                carte.addView(image)
                Images.charger(article.imageUrl, image)
            }

            val meta = TextView(context).apply {
                val date = if (article.dateMillis > 0) {
                    SimpleDateFormat("d MMM, HH:mm", Locale.FRANCE)
                        .format(Date(article.dateMillis))
                } else {
                    ""
                }
                text = listOf(article.region, article.source, date)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                textSize = 12f
                setTextColor(palette.accent)
            }
            carte.addView(meta)

            val titreArticle = TextView(context).apply {
                text = article.titre
                textSize = 17f
                setTextColor(palette.texte)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(4), 0, 0)
            }
            carte.addView(titreArticle)

            if (article.resume.isNotBlank()) {
                val resume = TextView(context).apply {
                    text = article.resume
                    textSize = 14f
                    setTextColor(palette.texteSecondaire)
                    maxLines = 3
                    setPadding(0, dp(4), 0, 0)
                }
                carte.addView(resume)
            }

            // Marge entre les cartes.
            val conteneur = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, dp(10))
                addView(carte)
            }
            return conteneur
        }
    }

    companion object {
        private val PALETTE_SOMBRE = Palette(
            fond = Color.parseColor("#0F172A"),
            carte = Color.parseColor("#1E293B"),
            texte = Color.WHITE,
            texteSecondaire = Color.parseColor("#94A3B8"),
            accent = Color.parseColor("#38BDF8"),
        )
        private val PALETTE_CLAIRE = Palette(
            fond = Color.parseColor("#F8FAFC"),
            carte = Color.WHITE,
            texte = Color.parseColor("#0F172A"),
            texteSecondaire = Color.parseColor("#475569"),
            accent = Color.parseColor("#0284C7"),
        )
    }
}
