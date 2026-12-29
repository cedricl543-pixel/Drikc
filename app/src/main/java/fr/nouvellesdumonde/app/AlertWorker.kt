package fr.nouvellesdumonde.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/**
 * Alertes « grosses actualités » : toutes les ~45 minutes (réseau requis),
 * vérifie les flux et notifie les NOUVEAUX articles dont le titre contient
 * un mot-clé d'alerte. Au premier passage, les articles présents sont
 * simplement mémorisés, sans notification, pour éviter une rafale.
 */
class AlertWorker(
    contexte: Context,
    parametres: WorkerParameters,
) : CoroutineWorker(contexte, parametres) {

    override suspend fun doWork(): Result {
        return try {
            val articles = Rss.recupererTout()
            if (articles.isEmpty()) return Result.retry()

            val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val dejaVus = prefs.getStringSet(CLE_VUS, null)
            val liensActuels = articles.map { it.lien.ifBlank { it.titre } }.toSet()

            if (dejaVus == null) {
                // Premier passage : on mémorise sans notifier.
                prefs.edit().putStringSet(CLE_VUS, liensActuels).apply()
                return Result.success()
            }

            val nouveauxMajeurs = articles.filter { article ->
                val cle = article.lien.ifBlank { article.titre }
                cle !in dejaVus && estMajeur(article.titre)
            }

            // Anti-spam : au maximum 3 notifications par vérification.
            nouveauxMajeurs.take(3).forEach { notifier(it) }

            // Mémorise les liens vus (borné : on ne garde que les liens actuels
            // plus les anciens tant que l'ensemble reste raisonnable).
            val aConserver = (dejaVus + liensActuels).let {
                if (it.size > 600) liensActuels else it
            }
            prefs.edit().putStringSet(CLE_VUS, aConserver).apply()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun estMajeur(titre: String): Boolean {
        val normalise = normaliser(titre)
        return MOTS_CLES.any { normalise.contains(it) }
    }

    private fun notifier(article: Article) {
        // Respect de la permission notifications (Android 13+).
        if (Build.VERSION.SDK_INT >= 33 &&
            applicationContext.checkSelfPermission("android.permission.POST_NOTIFICATIONS") !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val gestionnaire =
            applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(
                CANAL_ID,
                "Alertes grosses actualités",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "Notification quand une actualité majeure apparaît" }
            gestionnaire.createNotificationChannel(canal)
        }

        val intention = if (article.lien.isNotBlank()) {
            Intent(Intent.ACTION_VIEW, Uri.parse(article.lien))
        } else {
            Intent(applicationContext, MainActivity::class.java)
        }.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        val intentionEnAttente = PendingIntent.getActivity(
            applicationContext,
            article.lien.hashCode(),
            intention,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = android.app.Notification.Builder(applicationContext, CANAL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Nouvelles du monde — actualité majeure")
            .setContentText(article.titre)
            .setStyle(android.app.Notification.BigTextStyle().bigText(article.titre))
            .setContentIntent(intentionEnAttente)
            .setAutoCancel(true)
            .build()

        gestionnaire.notify(article.lien.hashCode(), notification)
    }

    companion object {
        private const val CANAL_ID = "alertes_actualites"
        private const val NOM_TACHE = "nouvellesdumonde_alertes"
        private const val PREFS = "nouvellesdumonde"
        private const val CLE_VUS = "liens_vus_alertes"

        private val MOTS_CLES = listOf(
            "frappe", "bombardement", "guerre", "attaque", "missile", "invasion",
            "cessez-le-feu", "cessez le feu", "sommet", "election", "coup d'etat",
            "seisme", "attentat", "offensive", "explosion", "otage", "nucleaire",
        )

        /** Minuscules sans accents, pour comparer titres et mots-clés. */
        fun normaliser(texte: String): String =
            Normalizer.normalize(texte.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")

        /** Planifie la vérification périodique (~45 min, réseau requis). */
        fun planifier(contexte: Context) {
            val contraintes = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val requete = PeriodicWorkRequestBuilder<AlertWorker>(45, TimeUnit.MINUTES)
                .setConstraints(contraintes)
                .build()
            WorkManager.getInstance(contexte).enqueueUniquePeriodicWork(
                NOM_TACHE,
                ExistingPeriodicWorkPolicy.UPDATE,
                requete,
            )
        }
    }
}
