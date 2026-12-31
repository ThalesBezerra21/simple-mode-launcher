package com.modosimples.launcher.rules

import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Updates
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** Which notes the new version screen shows, by the installed version. */
class UpdateNotesTest : AppTest() {

    private val hotfix = """{"en": "- Both", "hotfix": {"en": "- Fix", "de": "- Reparatur"}, "features": {"en": "- News", "de": "- Neues"}}"""

    private fun notes(version: String, installed: String, summary: String = hotfix, locale: Locale = Locale.ENGLISH) =
        Updates.summaryFor(Updates.Release(version, summary, "", 0, null), installed, locale)

    @Test fun whoAlreadyHasTheFeaturesSeesTheHotfix() {
        assertEquals("• Fix", notes("2.2.1", installed = "2.2.0"))
        assertEquals("• Fix", notes("2.2.3", installed = "2.2.1"))
        assertEquals("• Reparatur", notes("2.2.1", installed = "2.2.0", locale = Locale.GERMANY))
    }

    @Test fun whoComesFromAnOlderVersionSeesTheFeatures() {
        assertEquals("• News", notes("2.2.1", installed = "2.1.1"))
        assertEquals("the same minor of another major", "• News", notes("3.2.1", installed = "2.2.0"))
        assertEquals("• Neues", notes("2.2.1", installed = "2.1.1", locale = Locale.GERMANY))
    }

    @Test fun releaseThatIsNotAHotfixHasOnlyItsOwnNotes() {
        assertEquals("• New", notes("2.3.0", installed = "2.2.1", summary = """{"en": "- New"}"""))
        assertEquals("• New", notes("2.2.1", installed = "2.2.0", summary = """{"en": "- New"}"""))
    }
}
