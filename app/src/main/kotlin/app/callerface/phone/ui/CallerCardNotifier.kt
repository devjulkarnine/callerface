package app.callerface.phone.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.callerface.MainActivity
import app.callerface.R
import app.callerface.core.block.BlockReason
import app.callerface.core.block.ScreeningDecision
import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.NameSource
import app.callerface.core.model.SpamVerdict
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The caller card, delivered as a high priority notification.
 *
 * A notification is used rather than a floating window because it survives the
 * lock screen, works on every OEM skin, and does not need the overlay permission.
 * The card shows the resolved name, the photo when one is known, and the verdict.
 */
@Singleton
class CallerCardNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val manager = NotificationManagerCompat.from(context)

    init {
        createChannels()
    }

    private fun createChannels() {
        val incoming = NotificationChannel(
            CHANNEL_INCOMING,
            context.getString(R.string.channel_incoming_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_incoming_description)
            setShowBadge(false)
        }
        val blocked = NotificationChannel(
            CHANNEL_BLOCKED,
            context.getString(R.string.channel_blocked_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_blocked_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(incoming)
        manager.createNotificationChannel(blocked)
    }

    /** Shows the caller card for a resolved identity. */
    fun showCaller(number: String, identity: CallerIdentity, isLive: Boolean) {
        val title = identity.displayName?.takeIf { it.isNotBlank() } ?: number
        val subtitle = buildString {
            append(identity.spamVerdict.display())
            identity.category?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
            identity.location?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
            if (!isLive) append(" · ").append(context.getString(R.string.card_cached))
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_callerface)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText(identity)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(openApp(number))

        identity.photoUrl?.takeIf { it.isNotBlank() }?.let {
            // Coil cannot load into a notification directly; the caller card screen
            // loads the image when it is opened, so only the hint is set here.
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(bigText(identity)))
        }

        manager.notify(idFor(number), builder.build())
    }

    /** Shows the card for a number nothing is known about. */
    fun showUnknown(number: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_callerface)
            .setContentTitle(number)
            .setContentText(context.getString(R.string.card_unknown))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(openApp(number))
            .build()
        manager.notify(idFor(number), notification)
    }

    /**
     * Shows the card for a lookup that failed.
     *
     * This is deliberately not "unknown". A failed lookup means the app could not
     * check, which is a different statement from "there is nothing to report".
     */
    fun showLookupFailed(number: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_callerface)
            .setContentTitle(number)
            .setContentText(context.getString(R.string.card_lookup_failed))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(openApp(number))
            .build()
        manager.notify(idFor(number), notification)
    }

    /** Shows a low key note that a call was blocked. */
    fun showBlocked(number: String, decision: ScreeningDecision) {
        val notification = NotificationCompat.Builder(context, CHANNEL_BLOCKED)
            .setSmallIcon(R.drawable.ic_stat_callerface)
            .setContentTitle(number)
            .setContentText(decision.reason?.label ?: context.getString(R.string.card_blocked))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(openApp(number))
            .build()
        manager.notify(idFor(number), notification)
    }

    /** Removes any card for a number. */
    fun dismiss(number: String) {
        manager.cancel(idFor(number))
    }

    private fun bigText(identity: CallerIdentity): String = buildString {
        identity.displayName?.takeIf { it.isNotBlank() }?.let { append(it).append('\n') }
        append(identity.number).append('\n')
        append(identity.spamVerdict.display())
        identity.nameSource.takeIf { it != NameSource.UNKNOWN }?.let {
            append(" · ").append(it.display())
        }
        identity.category?.takeIf { it.isNotBlank() }?.let { append('\n').append(it) }
        identity.carrier?.takeIf { it.isNotBlank() }?.let { append('\n').append(it) }
        identity.location?.takeIf { it.isNotBlank() }?.let { append('\n').append(it) }
        if (identity.reportCount > 0) {
            append('\n').append(
                context.resources.getQuantityString(
                    R.plurals.card_report_count,
                    identity.reportCount,
                    identity.reportCount,
                ),
            )
        }
    }

    private fun openApp(number: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = android.net.Uri.parse("callerface://lookup/$number")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            number.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun idFor(number: String): Int = number.hashCode() and 0x7FFFFFFF

    companion object {
        const val CHANNEL_INCOMING = "callerface.incoming"
        const val CHANNEL_BLOCKED = "callerface.blocked"
    }
}

/** Human readable verdict. */
fun SpamVerdict.display(): String = when (this) {
    SpamVerdict.UNKNOWN -> "No verdict yet"
    SpamVerdict.SAFE -> "Looks legitimate"
    SpamVerdict.SUSPICIOUS -> "Suspicious"
    SpamVerdict.SPAM -> "Spam"
    SpamVerdict.SCAM -> "Likely scam"
    SpamVerdict.HARASSMENT -> "Harassment"
}

/** Human readable name source. */
fun NameSource.display(): String = when (this) {
    NameSource.CONTACT -> "From your contacts"
    NameSource.SELF_REGISTERED -> "Registered user"
    NameSource.VERIFIED_BUSINESS -> "Verified business"
    NameSource.DIRECTORY -> "From a directory"
    NameSource.COMMUNITY -> "Community label"
    NameSource.PHOTO_ONLY -> "Photo found"
    NameSource.UNKNOWN -> "Unknown source"
}

/**
 * Describes where the information on a card came from.
 *
 * When there is no name, the source of the verdict is the useful answer, so a
 * card that only knows "this is spam" says so instead of "unknown source".
 */
fun CallerIdentity.describeSource(): String {
    if (nameSource != NameSource.UNKNOWN) return nameSource.display()
    return when {
        spamVerdict != SpamVerdict.UNKNOWN -> "Community spam database"
        reportCount > 0 -> "Community reports"
        else -> "No source"
    }
}

/** Human readable block reason. */
fun BlockReason?.display(): String = this?.label ?: "Blocked"
