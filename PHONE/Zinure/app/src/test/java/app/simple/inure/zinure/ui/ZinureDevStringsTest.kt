package app.simple.inure.zinure.ui

import android.app.Application
import android.content.res.Configuration
import app.simple.inure.preferences.DevelopmentPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Settings → Development: every setting has its own Turkish title and description,
 * English stays English, and the sorted list still holds every setting once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ZinureDevStringsTest {

    private fun context(locale: Locale) = RuntimeEnvironment.getApplication().let {
        it.createConfigurationContext(Configuration(it.resources.configuration).apply { setLocale(locale) })
    }

    @Test
    fun everySettingIsInTurkish() {
        val tr = context(Locale("tr", "TR"))
        val en = context(Locale.ENGLISH)
        val all = DevelopmentPreferences.developmentPreferences
        assertTrue(all.size >= 30)
        // Zinure's own switches are in the list.
        assertTrue(all.map { it.key }.containsAll(app.simple.inure.zinure.guard.ZinureGuard.keys))
        for (m in all) {
            val title = ZinureDevStrings.title(tr, m)
            val description = ZinureDevStrings.description(tr, m)
            assertTrue(m.key, title.isNotBlank() && description.isNotBlank())
            assertNotEquals("${m.key} title", m.title, title)
            assertNotEquals("${m.key} description", m.description, description)
            assertNotEquals("${m.key} English", ZinureDevStrings.title(en, m), title)
        }
        assertEquals(all.size, all.map { ZinureDevStrings.title(tr, it) }.toSet().size)

        val sorted = ZinureDevStrings.sorted(tr, all)
        assertEquals(all.map { it.key }.toSet(), sorted.map { it.key }.toSet())
        assertEquals(all.size, sorted.size)
        val titles = sorted.map { ZinureDevStrings.title(tr, it) }
        val collator = java.text.Collator.getInstance(Locale("tr", "TR"))
        assertEquals(titles.sortedWith(collator), titles)
    }
}
