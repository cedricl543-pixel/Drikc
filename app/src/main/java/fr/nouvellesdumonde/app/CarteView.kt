package fr.nouvellesdumonde.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.hypot

/**
 * Carte du monde interactive, dessinée en natif (aucune tuile, aucune clé API,
 * fonctionne hors-ligne) : zoom par pincement, déplacement au doigt, et toucher
 * une région (ou son marqueur) affiche les actualités de cette région.
 * Les continents sont des polygones simplifiés en longitude/latitude,
 * projetés en équirectangulaire.
 */
class CarteView(context: Context) : View(context) {

    /** Appelé quand l'utilisateur touche une région de la carte. */
    var onRegionChoisie: ((String) -> Unit)? = null

    // Couleurs, réglées par l'activité selon le mode clair/sombre.
    var couleurOcean: Int = Color.parseColor("#0B2A4A")
    var couleurTerre: Int = Color.parseColor("#2E7D5B")
    var couleurBordure: Int = Color.parseColor("#123524")
    var couleurMarqueur: Int = Color.parseColor("#38BDF8")
    var couleurTexte: Int = Color.WHITE

    /** Nombre d'articles par région, affiché sur les marqueurs. */
    var comptes: Map<String, Int> = emptyMap()
        set(valeur) {
            field = valeur
            invalidate()
        }

    private var echelle = 1f
    private var decalageX = 0f
    private var decalageY = 0f
    private var initialise = false

    private val peintureTerre = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val peintureBordure = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val peintureMarqueur = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val peintureTexte = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val peintureCompte = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private val detecteurEchelle = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val nouvelle = (echelle * detector.scaleFactor).coerceIn(0.6f, 6f)
                // Zoom centré sur le point pincé.
                decalageX = detector.focusX - (detector.focusX - decalageX) * nouvelle / echelle
                decalageY = detector.focusY - (detector.focusY - decalageY) * nouvelle / echelle
                echelle = nouvelle
                invalidate()
                return true
            }
        },
    )

    private val detecteurGestes = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                decalageX -= distanceX
                decalageY -= distanceY
                invalidate()
                return true
            }

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                toucher(e.x, e.y)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                // Double toucher : recentrer la carte entière.
                ajuster()
                invalidate()
                return true
            }
        },
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initialise && w > 0 && h > 0) {
            ajuster()
            initialise = true
        }
    }

    /** Cadre la carte entière dans la vue. */
    private fun ajuster() {
        if (width == 0 || height == 0) return
        echelle = minOf(width / 360f, height / 170f)
        decalageX = (width - 360f * echelle) / 2f
        decalageY = (height - 170f * echelle) / 2f
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        detecteurEchelle.onTouchEvent(event)
        if (!detecteurEchelle.isInProgress) detecteurGestes.onTouchEvent(event)
        return true
    }

    /** Longitude/latitude -> pixels écran. */
    private fun projeter(lon: Double, lat: Double): PointF {
        val x = decalageX + ((lon + 180.0) * echelle).toFloat()
        val y = decalageY + ((85.0 - lat) * echelle).toFloat()
        return PointF(x, y)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(couleurOcean)
        peintureTerre.color = couleurTerre
        peintureBordure.color = couleurBordure
        for (continent in CONTINENTS) {
            val chemin = Path()
            continent.forEachIndexed { index, (lon, lat) ->
                val p = projeter(lon, lat)
                if (index == 0) chemin.moveTo(p.x, p.y) else chemin.lineTo(p.x, p.y)
            }
            chemin.close()
            canvas.drawPath(chemin, peintureTerre)
            canvas.drawPath(chemin, peintureBordure)
        }
        // Marqueurs des régions : cercle + nom + nombre d'articles.
        val densite = resources.displayMetrics.density
        for (region in REGIONS) {
            val p = projeter(region.lon, region.lat)
            val rayon = 17f * densite
            peintureMarqueur.color = couleurMarqueur
            canvas.drawCircle(p.x, p.y, rayon, peintureMarqueur)
            peintureCompte.textSize = 13f * densite
            val compte = comptes[region.nom]
            canvas.drawText(
                if (compte != null && compte > 0) compte.toString() else "•",
                p.x,
                p.y + 4.5f * densite,
                peintureCompte,
            )
            peintureTexte.color = couleurTexte
            peintureTexte.textSize = 13f * densite
            peintureTexte.setShadowLayer(3f, 0f, 1f, Color.BLACK)
            canvas.drawText(region.nom, p.x, p.y + rayon + 15f * densite, peintureTexte)
            peintureTexte.clearShadowLayer()
        }
    }

    private fun toucher(x: Float, y: Float) {
        val densite = resources.displayMetrics.density
        // 1) Marqueur le plus proche, dans un rayon généreux pour le doigt.
        var meilleure: RegionCarte? = null
        var meilleureDistance = 56f * densite
        for (region in REGIONS) {
            val p = projeter(region.lon, region.lat)
            val d = hypot(x - p.x, y - p.y)
            if (d < meilleureDistance) {
                meilleureDistance = d
                meilleure = region
            }
        }
        if (meilleure != null) {
            onRegionChoisie?.invoke(meilleure.nom)
            return
        }
        // 2) Sinon, la zone géographique touchée (longitude/latitude).
        val lon = (x - decalageX) / echelle - 180.0
        val lat = 85.0 - (y - decalageY) / echelle
        val region = when {
            lon in -170.0..-30.0 && lat in -60.0..85.0 -> "Amériques"
            lon in -25.0..45.0 && lat in 35.0..72.0 -> "Europe"
            lon in -20.0..55.0 && lat in -40.0..35.0 -> "Afrique"
            lon in 25.0..65.0 && lat in 12.0..42.0 -> "Moyen-Orient"
            lon in 45.0..180.0 && lat in -50.0..75.0 -> "Asie-Pacifique"
            else -> "Monde"
        }
        onRegionChoisie?.invoke(region)
    }

    private data class RegionCarte(val nom: String, val lon: Double, val lat: Double)

    companion object {
        private val REGIONS = listOf(
            RegionCarte("Amériques", -95.0, 38.0),
            RegionCarte("Europe", 12.0, 50.0),
            RegionCarte("Afrique", 20.0, 5.0),
            RegionCarte("Moyen-Orient", 45.0, 27.0),
            RegionCarte("Asie-Pacifique", 110.0, 32.0),
            RegionCarte("Monde", -160.0, -25.0),
        )

        // Continents simplifiés : listes de (longitude, latitude).
        private val CONTINENTS: List<List<Pair<Double, Double>>> = listOf(
            // Amérique du Nord
            listOf(
                -168.0 to 66.0, -140.0 to 70.0, -125.0 to 71.0, -110.0 to 68.0,
                -95.0 to 69.0, -85.0 to 66.0, -80.0 to 62.0, -78.0 to 58.0,
                -65.0 to 50.0, -60.0 to 46.0, -70.0 to 42.0, -74.0 to 39.0,
                -76.0 to 35.0, -80.0 to 32.0, -81.0 to 26.0, -84.0 to 30.0,
                -89.0 to 29.0, -94.0 to 29.0, -97.0 to 26.0, -97.0 to 22.0,
                -94.0 to 18.0, -90.0 to 21.0, -87.0 to 21.0, -88.0 to 16.0,
                -83.0 to 9.0, -79.0 to 9.0, -83.0 to 15.0, -92.0 to 15.0,
                -105.0 to 20.0, -110.0 to 24.0, -114.0 to 29.0, -117.0 to 33.0,
                -122.0 to 37.0, -124.0 to 46.0, -130.0 to 54.0, -145.0 to 60.0,
                -155.0 to 59.0, -162.0 to 61.0, -168.0 to 66.0,
            ),
            // Groenland
            listOf(
                -45.0 to 60.0, -30.0 to 68.0, -22.0 to 70.0, -25.0 to 76.0,
                -40.0 to 80.0, -55.0 to 76.0, -55.0 to 68.0, -50.0 to 62.0,
                -45.0 to 60.0,
            ),
            // Amérique du Sud
            listOf(
                -79.0 to 9.0, -72.0 to 12.0, -64.0 to 10.0, -52.0 to 5.0,
                -44.0 to -3.0, -35.0 to -8.0, -39.0 to -15.0, -40.0 to -22.0,
                -48.0 to -26.0, -52.0 to -33.0, -58.0 to -39.0, -62.0 to -41.0,
                -65.0 to -45.0, -67.0 to -50.0, -69.0 to -54.0, -71.0 to -54.0,
                -74.0 to -48.0, -73.0 to -40.0, -72.0 to -32.0, -70.0 to -22.0,
                -70.0 to -18.0, -75.0 to -15.0, -79.0 to -8.0, -81.0 to -4.0,
                -80.0 to 1.0, -77.0 to 4.0, -79.0 to 9.0,
            ),
            // Europe
            listOf(
                -9.0 to 43.0, -2.0 to 44.0, -1.0 to 46.0, -5.0 to 48.0,
                0.0 to 49.0, 2.0 to 51.0, 5.0 to 53.0, 8.0 to 54.0,
                8.0 to 57.0, 12.0 to 56.0, 18.0 to 56.0, 21.0 to 60.0,
                25.0 to 60.0, 30.0 to 60.0, 28.0 to 66.0, 25.0 to 71.0,
                18.0 to 69.0, 12.0 to 65.0, 5.0 to 60.0, 5.0 to 58.0,
                0.0 to 52.0, -3.0 to 53.0, -5.0 to 50.0, -2.0 to 50.0,
                -1.0 to 46.0, -9.0 to 43.0, -9.0 to 37.0, -6.0 to 36.0,
                -2.0 to 37.0, 3.0 to 42.0, 7.0 to 44.0, 10.0 to 44.0,
                12.0 to 42.0, 16.0 to 40.0, 18.0 to 40.0, 15.0 to 38.0,
                16.0 to 38.0, 19.0 to 42.0, 23.0 to 40.0, 23.0 to 36.0,
                26.0 to 38.0, 28.0 to 41.0, 28.0 to 45.0, 30.0 to 46.0,
                28.0 to 41.0, 22.0 to 40.0, 19.0 to 45.0, 14.0 to 45.0,
                10.0 to 47.0, 6.0 to 46.0, 3.0 to 43.0, 0.0 to 46.0,
            ),
            // Royaume-Uni et Irlande
            listOf(
                -5.0 to 50.0, -3.0 to 53.0, -5.0 to 55.0, -3.0 to 58.0,
                -1.0 to 57.0, 1.0 to 52.0, 1.0 to 51.0, -5.0 to 50.0,
            ),
            listOf(
                -10.0 to 52.0, -6.0 to 52.0, -6.0 to 55.0, -8.0 to 55.0,
                -10.0 to 54.0, -10.0 to 52.0,
            ),
            // Afrique
            listOf(
                -6.0 to 35.0, 0.0 to 36.0, 10.0 to 37.0, 11.0 to 34.0,
                20.0 to 32.0, 30.0 to 31.0, 32.0 to 31.0, 34.0 to 28.0,
                35.0 to 24.0, 38.0 to 21.0, 40.0 to 15.0, 43.0 to 12.0,
                48.0 to 11.0, 51.0 to 12.0, 51.0 to 10.0, 48.0 to 5.0,
                42.0 to -2.0, 40.0 to -10.0, 40.0 to -18.0, 36.0 to -22.0,
                33.0 to -26.0, 28.0 to -33.0, 20.0 to -35.0, 17.0 to -32.0,
                15.0 to -27.0, 12.0 to -18.0, 13.0 to -12.0, 9.0 to -1.0,
                9.0 to 4.0, -3.0 to 5.0, -8.0 to 5.0, -13.0 to 8.0,
                -17.0 to 15.0, -17.0 to 21.0, -15.0 to 27.0, -10.0 to 31.0,
                -6.0 to 35.0,
            ),
            // Madagascar
            listOf(
                44.0 to -16.0, 49.0 to -14.0, 50.0 to -18.0, 47.0 to -24.0,
                45.0 to -25.0, 44.0 to -20.0, 44.0 to -16.0,
            ),
            // Asie (avec Moyen-Orient, Inde, Asie du Sud-Est)
            listOf(
                28.0 to 41.0, 36.0 to 36.0, 36.0 to 33.0, 35.0 to 29.0,
                39.0 to 21.0, 43.0 to 12.0, 45.0 to 12.0, 52.0 to 15.0,
                59.0 to 22.0, 57.0 to 27.0, 51.0 to 28.0, 48.0 to 30.0,
                50.0 to 26.0, 56.0 to 27.0, 61.0 to 25.0, 66.0 to 25.0,
                72.0 to 20.0, 73.0 to 16.0, 76.0 to 10.0, 77.0 to 8.0,
                80.0 to 13.0, 80.0 to 16.0, 85.0 to 19.0, 88.0 to 22.0,
                92.0 to 22.0, 92.0 to 16.0, 95.0 to 16.0, 98.0 to 10.0,
                100.0 to 6.0, 103.0 to 1.0, 104.0 to 8.0, 107.0 to 11.0,
                109.0 to 15.0, 106.0 to 20.0, 110.0 to 20.0, 114.0 to 22.0,
                118.0 to 25.0, 122.0 to 30.0, 122.0 to 37.0, 126.0 to 38.0,
                130.0 to 42.0, 135.0 to 45.0, 140.0 to 46.0, 142.0 to 52.0,
                150.0 to 60.0, 160.0 to 65.0, 170.0 to 67.0, 178.0 to 66.0,
                170.0 to 70.0, 150.0 to 71.0, 130.0 to 72.0, 110.0 to 74.0,
                90.0 to 75.0, 70.0 to 73.0, 55.0 to 69.0, 45.0 to 68.0,
                35.0 to 65.0, 32.0 to 70.0, 28.0 to 71.0, 25.0 to 71.0,
                30.0 to 60.0, 30.0 to 50.0, 28.0 to 45.0, 28.0 to 41.0,
            ),
            // Indonésie / Nouvelle-Guinée (simplifié)
            listOf(
                95.0 to 5.0, 104.0 to -3.0, 110.0 to -7.0, 119.0 to -9.0,
                130.0 to -3.0, 141.0 to -3.0, 147.0 to -7.0, 150.0 to -9.0,
                142.0 to -8.0, 131.0 to -4.0, 120.0 to -2.0, 109.0 to 1.0,
                100.0 to 2.0, 95.0 to 5.0,
            ),
            // Japon (simplifié)
            listOf(
                130.0 to 31.0, 133.0 to 34.0, 137.0 to 35.0, 140.0 to 36.0,
                141.0 to 40.0, 142.0 to 44.0, 140.0 to 45.0, 139.0 to 38.0,
                135.0 to 34.0, 131.0 to 33.0, 130.0 to 31.0,
            ),
            // Australie
            listOf(
                113.0 to -22.0, 114.0 to -28.0, 115.0 to -34.0, 118.0 to -35.0,
                124.0 to -33.0, 130.0 to -32.0, 135.0 to -35.0, 138.0 to -36.0,
                140.0 to -38.0, 145.0 to -38.0, 150.0 to -37.0, 153.0 to -32.0,
                153.0 to -27.0, 151.0 to -24.0, 149.0 to -20.0, 146.0 to -19.0,
                143.0 to -15.0, 142.0 to -11.0, 142.0 to -14.0, 141.0 to -17.0,
                136.0 to -15.0, 135.0 to -12.0, 132.0 to -11.0, 126.0 to -14.0,
                122.0 to -17.0, 118.0 to -20.0, 113.0 to -22.0,
            ),
            // Nouvelle-Zélande (simplifié)
            listOf(
                167.0 to -45.0, 171.0 to -42.0, 174.0 to -39.0, 178.0 to -37.0,
                175.0 to -36.0, 173.0 to -39.0, 169.0 to -43.0, 167.0 to -46.0,
                167.0 to -45.0,
            ),
        )
    }
}
