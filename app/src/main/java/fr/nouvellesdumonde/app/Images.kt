package fr.nouvellesdumonde.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Téléchargement d'images simple, sans dépendance externe :
 * HttpURLConnection + BitmapFactory, cache mémoire (LRU ~16 Mo).
 */
object Images {

    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(cle: String, valeur: Bitmap): Int = valeur.byteCount
    }
    private val executeur = Executors.newFixedThreadPool(4)
    private val filPrincipal = Handler(Looper.getMainLooper())

    /**
     * Charge [url] dans [vue]. La vue reste masquée tant que l'image n'est pas
     * arrivée (et définitivement si le téléchargement échoue) : pas d'espace vide.
     */
    fun charger(url: String, vue: ImageView) {
        vue.tag = url
        val enCache = cache.get(url)
        if (enCache != null) {
            vue.setImageBitmap(enCache)
            vue.visibility = View.VISIBLE
            return
        }
        vue.setImageBitmap(null)
        vue.visibility = View.GONE
        executeur.execute {
            val bitmap = telecharger(url)
            if (bitmap != null) cache.put(url, bitmap)
            filPrincipal.post {
                // La vue a pu être recyclée pour un autre article entre-temps.
                if (vue.tag == url && bitmap != null) {
                    vue.setImageBitmap(bitmap)
                    vue.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun telecharger(url: String): Bitmap? {
        return try {
            val octets = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 12_000
                setRequestProperty("User-Agent", "GeopolitiqueAndroid/1.1")
            }.inputStream.use { it.readBytes() }

            // Décodage réduit si l'image est très grande (économie de mémoire).
            val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(octets, 0, octets.size, bornes)
            var echantillon = 1
            while (bornes.outWidth / (echantillon * 2) >= 800) echantillon *= 2
            BitmapFactory.decodeByteArray(
                octets, 0, octets.size,
                BitmapFactory.Options().apply { inSampleSize = echantillon },
            )
        } catch (e: Exception) {
            null
        }
    }
}
