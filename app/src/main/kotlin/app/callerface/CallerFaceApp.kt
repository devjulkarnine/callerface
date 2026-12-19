package app.callerface

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import dagger.hilt.android.HiltAndroidApp

/**
 * Application entry point.
 *
 * Nothing heavy happens here. The database opens lazily, the lookup engine is
 * stateless, and the first network call only happens when a call arrives or the
 * user searches a number.
 */
@HiltAndroidApp
class CallerFaceApp : Application() {

    override fun onCreate() {
        super.onCreate()
        createDefaultChannels()
    }

    private fun createDefaultChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_GENERAL,
                getString(R.string.channel_general_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = getString(R.string.channel_general_description)
            },
        )
    }

    companion object {
        const val CHANNEL_GENERAL = "callerface.general"
    }
}
