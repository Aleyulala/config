package app.simple.inure.zinure.ui

import app.simple.inure.zinure.ui.ZinurePalette.Tint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Zinure's screens cannot be looked at here (no emulator), so this checks the
 * one thing a screenshot would show first: that every text and label stays
 * readable on the cards in each Inure theme, whatever accent is chosen.
 */
class ZinurePaletteTest {

    private fun c(hex: String) = (0xFF000000 or hex.removePrefix("#").toLong(16)).toInt()

    /** Inure's themes (themes/manager/Theme.kt): heading, primary, secondary, tertiary, background. */
    private val themes = mapOf(
            "LIGHT" to listOf("#121212", "#2B2B2B", "#5A5A5A", "#7A7A7A", "#ffffff"),
            "HIGH_CONTRAST_LIGHT" to listOf("#000000", "#000000", "#000000", "#000000", "#ffffff"),
            "SOAPSTONE" to listOf("#161813", "#1e201b", "#5A5A5A", "#7A7A7A", "#fbfdf8"),
            "DARK" to listOf("#F1F1F1", "#E4E4E4", "#C8C8C8", "#AAAAAA", "#171717"),
            "AMOLED" to listOf("#F1F1F1", "#E4E4E4", "#C8C8C8", "#AAAAAA", "#000000"),
            "SLATE" to listOf("#F1F1F1", "#E4E4E4", "#C8C8C8", "#AAAAAA", "#20272e"),
            "OIL" to listOf("#e6e6e6", "#f6f8f5", "#C8C8C8", "#AAAAAA", "#1A1C1B"),
            "HIGH_CONTRAST" to listOf("#ffffff", "#ffffff", "#ffffff", "#ffffff", "#000000"),
            // Material You takes the wallpaper's colours: two typical sets.
            "MATERIAL_YOU_LIGHT" to listOf("#1D1B20", "#1D1B20", "#49454F", "#79747E", "#FEF7FF"),
            "MATERIAL_YOU_DARK" to listOf("#E6E0E9", "#E6E0E9", "#CAC4D0", "#938F99", "#141218"),
    )

    /** Inure's default blue and accents that are hard on one side or the other. */
    private val accents = listOf("#2F6BFF", "#FFEB3B", "#F59E0B", "#00E676", "#FF80AB", "#1A237E", "#000000", "#FFFFFF", "#7C4DFF")

    private fun palette(theme: List<String>, accent: String) = ZinurePalette.of(ZinurePalette.Input(
            background = c(theme[4]), heading = c(theme[0]), primary = c(theme[1]), secondary = c(theme[2]), tertiary = c(theme[3]),
            accent = c(accent)))

    @Test
    fun everyTextIsReadableOnCards() {
        val problems = ArrayList<String>()
        for ((name, theme) in themes) for (accent in accents) {
            val p = palette(theme, accent)
            fun check(what: String, fg: Int, bg: Int, min: Double) {
                val r = ZinurePalette.contrast(fg, bg)
                if (r < min) problems.add("$name/$accent $what %.2f < $min".format(r))
            }
            check("heading", p.heading, p.card, 4.5)
            check("primary", p.primary, p.card, 4.5)
            check("secondary", p.secondary, p.card, 4.5)
            check("tertiary", p.tertiary, p.card, 4.5)
            check("accent text", p.accentOnCard, p.card, 4.5)
            check("button text", p.onAccent, p.accent, ZinurePalette.BUTTON_CONTRAST)
            for (t in Tint.values()) check("label $t", p.tint(t), p.card, 4.5)
            // Titles and labels sit on the page too, outside cards.
            check("heading on page", p.heading, p.background, 4.5)
            check("accent on page", p.accentOnCard, p.background, 3.0)
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun cardsStandOutFromThePage() {
        for ((name, theme) in themes) {
            val p = palette(theme, "#2F6BFF")
            assertTrue("$name card", ZinurePalette.differs(p.card, p.background))
            assertTrue("$name border", ZinurePalette.differs(p.border, p.card))
        }
    }

    @Test
    fun darkThemesAreDark() {
        for ((name, theme) in themes) {
            assertEquals(name, name.contains("DARK") || name in setOf("AMOLED", "SLATE", "OIL", "HIGH_CONTRAST"), palette(theme, "#2F6BFF").dark)
        }
    }

    @Test
    fun readableKeepsGoodColoursAsTheyAre() {
        // Inure's own text colours already pass on light and dark cards: they must not be changed.
        val light = palette(themes.getValue("LIGHT"), "#2F6BFF")
        assertEquals(c("#121212"), light.heading)
        assertEquals(c("#2B2B2B"), light.primary)
        val dark = palette(themes.getValue("DARK"), "#2F6BFF")
        assertEquals(c("#F1F1F1"), dark.heading)
        assertEquals(c("#C8C8C8"), dark.secondary)
        // White text on Inure's default blue, black on yellow.
        assertEquals(c("#FFFFFF"), light.onAccent)
        assertEquals(c("#000000"), palette(themes.getValue("LIGHT"), "#FFEB3B").onAccent)
    }

    @Test
    fun contrastMaths() {
        assertEquals(21.0, ZinurePalette.contrast(c("#000000"), c("#FFFFFF")), 0.01)
        assertEquals(1.0, ZinurePalette.contrast(c("#777777"), c("#777777")), 0.0001)
        assertEquals(c("#808080"), ZinurePalette.blend(c("#000000"), c("#FFFFFF"), 0.5))
        assertEquals(c("#000000"), ZinurePalette.blend(c("#000000"), c("#FFFFFF"), -1.0))
    }
}
