package by.kbp.schedule

import org.junit.Assert.*
import org.junit.Test

class ReleasesTest {
    @Test fun plainReleaseNotesAndFileSize() {
        assertEquals("Виджет\nТаймер", releaseNotes("## Новое\n- **Виджет**\n* Таймер\n## Установка\nСкачайте APK"))
        assertEquals("",releaseNotes("null"))
        assertEquals(10,releaseNotes((1..15).joinToString("\n")).lines().size)
        assertEquals("1,6 МБ",apkSize(1552057))
        assertEquals("800 КБ",apkSize(800000))
    }

    @Test fun githubResponses() {
        assertEquals(ReleaseResult.Stable("v1.0.1"), releaseResult(200, "v1.0.1"))
        assertEquals(ReleaseResult.Unsupported, releaseResult(200, "v1.1-beta"))
        assertEquals(ReleaseResult.Missing, releaseResult(404))
        assertEquals(ReleaseResult.Limited, releaseResult(429))
        assertEquals(ReleaseResult.Failed, releaseResult(503))
    }

    @Test fun versionNumbers() {
        assertTrue(newerRelease("v1.10.0","1.9.9"))
        assertTrue(newerRelease("1.0.1","1.0"))
        assertFalse(newerRelease("v1.0.0","1.0"))
        assertFalse(newerRelease("1.8","2.0"))
    }
    @Test fun skipPreviewsAndInvalidTags() {
        for (tag in listOf("v2.0-beta","nightly","2.0/other", "2.0.1.4", "")) {
            assertFalse(newerRelease(tag,"1.0"))
        }
    }
}
