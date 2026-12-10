package me.Integer.WorkTimer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented smoke test.
 *
 * Verifies the package rename propagated through `namespace`, `applicationId` and the manifest.
 * If the assertion below fails, one of those three still references the old `Template` name.
 */
@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {

    @Test
    fun useAppContext() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("me.Integer.WorkTimer", appContext.packageName)
    }
}
