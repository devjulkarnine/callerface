package app.callerface.data.source

import app.callerface.core.root.RootShell
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A root shell backed by a simulated filesystem.
 *
 * The root path cannot be exercised on an emulator without root, so the
 * resolvers are tested against a fake that pretends certain paths exist. This is
 * what makes the naming rules, and the order they are tried in, verifiable.
 */
class FakeRootShell(
    private val files: Set<String> = emptySet(),
    private val directories: Set<String> = emptySet(),
    private val rooted: Boolean = true,
) : RootShell {

    /** Every path that was checked, in order. */
    val checked = mutableListOf<String>()

    override suspend fun isRooted(): Boolean = rooted

    override suspend fun exists(path: String): Boolean {
        checked.add(path)
        return files.contains(path) || directories.contains(path)
    }

    override suspend fun isDirectory(path: String): Boolean {
        checked.add(path)
        return directories.contains(path)
    }

    override suspend fun list(path: String): List<String> = emptyList()

    override suspend fun copyToReadable(source: String, destination: File): Boolean = false
}

class WhatsAppProfileResolverTest {

    private fun resolver(shell: FakeRootShell) = WhatsAppProfileResolver(
        shell = shell,
        cacheDir = File("/tmp"),
    )

    @Test
    fun `a picture named after the number is found`() = runTest {
        val path = "/data/data/com.whatsapp/media/Profile Pictures/15551234567.jpg"
        val shell = FakeRootShell(
            files = setOf(path),
            directories = setOf("/data/data/com.whatsapp/media/Profile Pictures"),
        )

        val found = resolver(shell).findPhoto("+15551234567")
        assertEquals(path, found)
    }

    @Test
    fun `a picture named after the national number is found`() = runTest {
        // WhatsApp stored the number without the country code in some versions.
        val path = "/data/data/com.whatsapp/media/Profile Pictures/5551234567.jpg"
        val shell = FakeRootShell(
            files = setOf(path),
            directories = setOf("/data/data/com.whatsapp/media/Profile Pictures"),
        )

        val found = resolver(shell).findPhoto("+15551234567")
        assertEquals(path, found)
    }

    @Test
    fun `the later directory is used when the first has nothing`() = runTest {
        val path = "/sdcard/Android/media/com.whatsapp/Profile Pictures/15551234567.jpg"
        val shell = FakeRootShell(
            files = setOf(path),
            directories = setOf("/sdcard/Android/media/com.whatsapp/Profile Pictures"),
        )

        val found = resolver(shell).findPhoto("+15551234567")
        assertEquals(path, found)
    }

    @Test
    fun `nothing is found when the device has no such picture`() = runTest {
        val shell = FakeRootShell(
            directories = setOf("/data/data/com.whatsapp/media/Profile Pictures"),
        )

        assertNull(resolver(shell).findPhoto("+15551234567"))
    }

    @Test
    fun `a short number is never looked up`() = runTest {
        val shell = FakeRootShell()
        assertNull(resolver(shell).findPhoto("+123"))
        assertTrue("nothing should have been checked", shell.checked.isEmpty())
    }
}

class TelegramProfileResolverTest {

    @Test
    fun `suffix candidates cover every length from eleven down to seven`() {
        val resolver = TelegramProfileResolver(
            shell = FakeRootShell(),
            cacheDir = File("/tmp"),
        )
        val suffixes = resolver.suffixCandidates("13800000000")

        assertEquals(5, suffixes.size)
        assertEquals("13800000000", suffixes[0])
        assertEquals("3800000000", suffixes[1])
        assertEquals("0000000", suffixes.last())
    }

    @Test
    fun `a number shorter than seven digits has no candidates`() {
        val resolver = TelegramProfileResolver(
            shell = FakeRootShell(),
            cacheDir = File("/tmp"),
        )
        assertTrue(resolver.suffixCandidates("12345").isEmpty())
    }

    @Test
    fun `a bare file name is expanded against the image folders`() {
        val resolver = TelegramProfileResolver(
            shell = FakeRootShell(),
            cacheDir = File("/tmp"),
        )
        val candidates = resolver.expandPhotoPath("photo_1.jpg")
        assertTrue(candidates.any { it == "/storage/emulated/0/Telegram/Telegram Images/photo_1.jpg" })
    }
}

class RootMediaSourceDirectoryTest {

    @Test
    fun `the simple resolver finds a picture by its national name`() = runTest {
        val path = "/data/data/org.thoughtcrime.securesms/media/profile/5551234567.jpg"
        val shell = FakeRootShell(
            files = setOf(path),
            directories = setOf("/data/data/org.thoughtcrime.securesms/media/profile"),
        )
        val resolver = RootMediaSource.SimpleFolderProfileResolver(
            appName = "Signal",
            shell = shell,
            directories = listOf("/data/data/org.thoughtcrime.securesms/media"),
            photoDirectory = "profile",
        )

        assertEquals(path, resolver.findPhoto("+15551234567"))
    }

    @Test
    fun `a missing directory is skipped without an error`() = runTest {
        val shell = FakeRootShell()
        val resolver = RootMediaSource.SimpleFolderProfileResolver(
            appName = "Signal",
            shell = shell,
            directories = listOf("/data/data/org.thoughtcrime.securesms/media"),
            photoDirectory = "profile",
        )

        assertNull(resolver.findPhoto("+15551234567"))
    }
}
