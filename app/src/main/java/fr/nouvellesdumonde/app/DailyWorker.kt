package fr.nouvellesdumonde.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Tâche quotidienne : chaque matin à 9 h, récupère les actualités
 * et envoie une notification avec le titre principal du jour.
 */
class DailyWorker(
    contexte: Context,
    parametres: WorkerParameters,
) : CoroutineWorker(contexte, parametres) {

    override suspend fun doWork(): Result {
        return try {
            val articles = Rss.recupererTout()
            val principal = articles.firstOrNull()
            notifier(
                titre = "Nouvelles du monde — l'essentiel du matin",
                texte = principal?.titre
                    ?: "Les nouvelles actualités géopolitiques sont disponibles.",
            )
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun notifier(titre: String, texte: String) {
        val gestionnaire =
            applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(
                CANAL_ID,
                "Actualités du matin",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "Le résumé géopolitique quotidien de 9 h" }
            gestionnaire.createNotificationChannel(canal)
        }

        val intention = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val intentionEnAttente = PendingIntent.getActivity(
            applicationContext,
            0,
            intention,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = android.app.Notification.Builder(applicationContext, CANAL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(titre)
            .setContentText(texte)
            .setStyle(android.app.Notification.BigTextStyle().bigText(texte))
            .setContentIntent(intentionEnAttente)
            .setAutoCancel(true)
            .build()

        gestionnaire.notify(1, notification)
    }

    companion object {
        private const val CANAL_ID = "actualites_matin"
        private const val NOM_TACHE = "nouvellesdumonde_quotidien_9h"

        /** Planifie (ou replanifie) la tâche quotidienne à 9 h, heure locale. */
        fun planifier(contexte: Context) {
            val maintenant = Calendar.getInstance()
            val prochain9h = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 9)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (before(maintenant)) add(Calendar.DAY_OF_YEAR, 1)
            }
            val delaiInitial = prochain9h.timeInMillis - maintenant.timeInMillis

            val requete = PeriodicWorkRequestBuilder<DailyWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(delaiInitial, TimeUnit.MILLISECONDS)
                .build()

            WorkManager.getInstance(contexte).enqueueUniquePeriodicWork(
                NOM_TACHE,
                ExistingPeriodicWorkPolicy.UPDATE,
                requete,
            )
        }
    }
}
