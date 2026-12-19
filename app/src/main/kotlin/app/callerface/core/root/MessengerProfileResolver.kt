package app.callerface.core.root

/**
 * Finds a messenger app's profile photo for a phone number on a rooted device.
 *
 * Each messenger stores its pictures differently, so each one gets its own
 * resolver. A resolver returns an absolute path to a readable image, or null
 * when it has nothing for that number.
 */
interface MessengerProfileResolver {

    /** The name of the app, for the source health screen. */
    val appName: String

    /**
     * Looks up the profile photo for a number.
     *
     * @param number the number in E.164 form, digits and a leading `+`.
     * @return an absolute path to the photo, or null.
     */
    suspend fun findPhoto(number: String): String?
}
