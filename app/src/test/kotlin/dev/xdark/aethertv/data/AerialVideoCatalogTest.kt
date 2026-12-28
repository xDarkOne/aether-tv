package dev.xdark.aethertv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AerialVideoCatalogTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun writeSizedFile(file: File, bytes: Int = 150_000): File {
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(bytes))
        return file
    }

    @Test
    fun scanLocalVideos_readsOnlyDedicatedDirs_ignoringMoviesRoot() {
        val root = tmp.newFolder("sdcard")
        // Movie placed in generic Movies root must NOT be picked up when scanning dedicated folders
        writeSizedFile(File(root, "Movies/Harry.Potter.2001.2160p.mkv"))
        writeSizedFile(File(root, "Download/Klaus.2019.mkv"))
        val dedicatedA = File(root, "AetherTV/Aerials")
        val dedicatedB = File(root, "Movies/AetherTV")
        writeSizedFile(File(dedicatedA, "02_Forest_Loop.mp4"))
        writeSizedFile(File(dedicatedB, "01_Ocean_Waves.mov"))
        writeSizedFile(File(dedicatedA, ".hidden_loop.mp4"))
        writeSizedFile(File(dedicatedA, "tiny.mp4"), bytes = 10_000)
        writeSizedFile(File(dedicatedA, "readme.txt"))

        val found = AerialVideoCatalog.scanLocalVideos(listOf(dedicatedA, dedicatedB))

        assertEquals(listOf("02_Forest_Loop", "01_Ocean_Waves"), found.map { it.title })
        assertTrue(found.all { it.isLocal })
    }

    @Test
    fun scanLocalVideos_returnsEmptyWhenDedicatedDirsMissing() {
        val missingA = File(tmp.root, "does-not-exist/AetherTV/Aerials")
        val missingB = File(tmp.root, "does-not-exist/Movies/AetherTV")

        val found = AerialVideoCatalog.scanLocalVideos(listOf(missingA, missingB))

        assertTrue(found.isEmpty())
    }

    @Test
    fun byId_fallsBackToAppleAerialWhenOldLocalMovieIdRemoved() {
        val resolved = AerialVideoCatalog.byId("local:/sdcard/Movies/HarryPotter.mkv", AerialVideoCatalog.appleAerials)
        assertEquals(AerialVideoCatalog.appleAerials.first().id, resolved.id)
    }
}
