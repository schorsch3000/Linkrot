package io.github.schorsch3000.linkrot.model

import io.github.schorsch3000.linkrot.api.Limits
import io.github.schorsch3000.linkrot.api.Quota
import io.github.schorsch3000.linkrot.api.RmAfterLimits
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test
    fun bytesLikeTheCli() {
        assertEquals("4 B", Format.bytes(4))
        assertEquals("1.5 KiB", Format.bytes(1536))
        assertEquals("12.3 MiB", Format.bytes((12.3 * 1024 * 1024).toLong()))
        assertEquals("100.0 GB", Format.decimalBytes(100_000_000_000))
    }

    @Test
    fun remainingLikeTheCli() {
        assertEquals("expired", Format.remaining(100, 100))
        assertEquals("<1h", Format.remaining(3599, 0))
        assertEquals("5h", Format.remaining(5 * 3600 + 59, 0))
        assertEquals("2d", Format.remaining(2 * 86400, 0))
        assertEquals("6d 23h", Format.remaining(7 * 86400 - 1, 0))
    }

    @Test
    fun quota() {
        assertEquals("1.5 KB used, no limit", Format.quota(Quota(1500)))
        assertEquals("50.0 MB of 100.0 MB used (50%)", Format.quota(Quota(50_000_000, 100_000_000)))
    }

    @Test
    fun lifetimesStayWithinTheCapOfTheHost() {
        val limits = Limits(RmAfterLimits("2d", 2 * 86400L, "10d", 10 * 86400L))

        assertEquals(listOf("1h", "1d", "2d", "1w", "10d"), Lifetimes.choices(limits).map { it.value })
        assertEquals("2 days", Lifetimes.default(limits).label)
        assertEquals(listOf("1h", "1d", "1w", "1m", "1y"), Lifetimes.choices(Limits.Unknown).map { it.value })
        assertEquals(30 * 86400L, Lifetimes.seconds("1m"))
        assertEquals(null, Lifetimes.seconds("0d"))
    }

    @Test
    fun fileKindsLikeTheDownloadPage() {
        assertEquals(FileKind.Document, FileKind.of("report.PDF"))
        assertEquals(FileKind.Archive, FileKind.of("backup.tar.gz"))
        assertEquals("tar.gz", FileKind.extension("backup.tar.gz"))
        assertEquals(FileKind.Image, FileKind.of("IMG_0001.HEIC"))
        assertEquals(FileKind.Generic, FileKind.of(".bashrc"))
        assertEquals(null, FileKind.extension("README"))
        assertEquals(FileKind.C64, FileKind.of("game.d64"))
    }
}
