package com.modosimples.launcher.rules

import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Updates
import org.junit.Assert.assertEquals
import org.junit.Test
import org.json.JSONObject
import java.util.Locale

/** Which notes the new version screen shows, by the installed version. */
class UpdateNotesTest : AppTest() {

    /** Summary file with the notes of [versions], each one named after its version. */
    private fun summary(vararg versions: String) = JSONObject(mapOf("en" to "- For old apps", "versions" to
        versions.associateWith { mapOf("en" to "- News $it", "de" to "- Neues $it") })).toString()

    private val all = summary("2.1.0", "2.2.2", "2.10.0", "2.2.0", "2.10.2", "2.10.1")

    private fun notes(version: String, installed: String, summary: String = all, locale: Locale = Locale.ENGLISH) =
        Updates.summaryFor(Updates.Release(version, summary, "", 0, null), installed, locale)

    @Test fun whoAlreadyHasTheFeaturesSeesTheHotfixesTheyMiss() {
        assertEquals("• News 2.10.2", notes("2.10.2", installed = "2.10.1"))
        assertEquals("2.10.2\n• News 2.10.2\n\n2.10.1\n• News 2.10.1", notes("2.10.2", installed = "2.10.0"))
        assertEquals("• Neues 2.10.2", notes("2.10.2", installed = "2.10.1", locale = Locale.GERMANY))
    }

    @Test fun whoComesFromAnOlderVersionSeesTheFeaturesAndNoHotfix() {
        assertEquals("• News 2.10.0", notes("2.10.2", installed = "2.2.0"))
        assertEquals("• News 2.2.0", notes("2.2.1", installed = "2.1.1", summary = summary("2.1.0", "2.2.0", "2.2.1")))
    }

    @Test fun whoSkippedVersionsSeesTheFeaturesOfAllOfThem() {
        assertEquals("2.10.0\n• News 2.10.0\n\n2.2.0\n• News 2.2.0", notes("2.10.2", installed = "2.1.1"))
    }

    @Test fun releaseWithoutTheNotesOfEachVersionShowsItsOwn() {
        assertEquals("• New", notes("2.3.0", installed = "2.2.1", summary = """{"en": "- New"}"""))
        assertEquals("• For old apps", notes("2.3.0", installed = "2.2.1", summary = summary("2.1.0")))
        assertEquals("", notes("2.3.0", installed = "2.2.1", summary = ""))
    }
}
