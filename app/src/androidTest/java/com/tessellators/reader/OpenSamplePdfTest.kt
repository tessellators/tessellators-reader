package com.tessellators.reader

import android.net.Uri
import androidx.pdf.SandboxedPdfLoader
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpenSamplePdfTest {

    @Test
    fun opensBundledSampleAndReadsPageCount() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val file = File(target.cacheDir, "sample.pdf")
        instrumentation.context.assets.open("sample.pdf").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        // Fail fast instead of hanging CI if the rendering sandbox never binds.
        val document = withTimeout(60_000) {
            SandboxedPdfLoader(target).openDocument(Uri.fromFile(file))
        }
        try {
            assertEquals(3, document.pageCount)
            assertEquals(595, document.getPageInfo(0).width)
        } finally {
            document.close()
        }
    }
}
