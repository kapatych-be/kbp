package by.kbp.schedule

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class UpdateTest {
    @Test fun publishedApk() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val latest = fetchRelease(BuildConfig.RELEASES_REPO) as ReleaseResult.Stable
        val asset = requireNotNull(latest.apk)
        var progress = 0f
        val file = runBlocking { context.fetchApk(asset) { progress = it } }
        try {
            assertEquals(1f, progress, 0f)
            assertEquals(asset.size, file.length())
            // The public APK is signed with a different key from the debug test build.
            assertFalse(context.verifyUpdate(file, latest.tag))
        } finally { file.delete() }
    }
}
