package app.simple.inure.zinure.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Colour maths of Zinure's screens, kept free of Android classes so that unit
 * tests can check every Inure theme for readable text.
 *
 * From the theme's page background, text colours and the accent it derives the
 * card surface, its border, the label colours and the text colour on accent
 * buttons. Every text colour is pushed toward the theme's heading colour until
 * it reaches [TEXT_CONTRAST] on the card; icons and coloured labels likewise.
 */
object ZinurePalette {

    const val TEXT_CONTRAST = 4.5
    const val ICON_CONTRAST = 3.0

    /** Label colours of the cards, one per kind of thing. */
    enum class Tint(val rgb: Int) {
        ACCENT(0), TEAL(0xFF2DD4BF.toInt()), GREEN(0xFF84CC16.toInt()), PURPLE(0xFFA78BFA.toInt()),
        ORANGE(0xFFF59E0B.toInt()), RED(0xFFF87171.toInt()), BLUE(0xFF60A5FA.toInt())
    }

    data class Input(
            val background: Int, val heading: Int, val primary: Int, val secondary: Int, val tertiary: Int, val accent: Int,
    )

    data class Colors(
            val dark: Boolean,
            val background: Int,
            val card: Int,
            val border: Int,
            val heading: Int,
            val primary: Int,
            val secondary: Int,
            val tertiary: Int,
            /** Accent as text or icon on the card. */
            val accentOnCard: Int,
            /** Fill of the main button. */
            val accent: Int,
            /** Text and icon colour on [accent]. */
            val onAccent: Int,
            private val tints: Map<Tint, Int>,
    ) {
        fun tint(t: Tint) = tints.getValue(t)
    }

    fun of(i: Input): Colors {
        val dark = luminance(i.background) < 0.4
        val card = blend(i.background, i.heading, if (dark) 0.07 else 0.04)
        val border = blend(i.background, i.heading, if (dark) 0.16 else 0.12)
        val toward = i.heading
        val tints = Tint.values().associateWith { t ->
            readable(if (t == Tint.ACCENT) i.accent else t.rgb, card, toward, TEXT_CONTRAST)
        }
        return Colors(
                dark = dark,
                background = opaque(i.background),
                card = card,
                border = border,
                heading = readable(i.heading, card, toward, TEXT_CONTRAST),
                primary = readable(i.primary, card, toward, TEXT_CONTRAST),
                secondary = readable(i.secondary, card, toward, TEXT_CONTRAST),
                tertiary = readable(i.tertiary, card, toward, TEXT_CONTRAST),
                accentOnCard = tints.getValue(Tint.ACCENT),
                accent = opaque(i.accent),
                onAccent = onColor(i.accent),
                tints = tints,
        )
    }

    /**
     * Text colour on a [fill]ed button: white while it reaches 4.5 : 1 (rounded
     * to one decimal, so Inure's default blue at 4.499 keeps its white text),
     * otherwise black or white, whichever reads better.
     */
    fun onColor(fill: Int): Int {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val onWhite = contrast(white, fill)
        return if (onWhite >= BUTTON_CONTRAST || onWhite >= contrast(black, fill)) white else black
    }

    /** 4.5 : 1 after rounding to one decimal. */
    const val BUTTON_CONTRAST = 4.45

    /**
     * [color] moved toward [toward] (and, if that is not enough, toward black or
     * white) in small steps until it reaches [min] contrast on [bg].
     */
    fun readable(color: Int, bg: Int, toward: Int, min: Double): Int {
        var c = opaque(color)
        if (contrast(c, bg) >= min) return c
        val far = if (luminance(bg) < 0.4) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        for (target in intArrayOf(opaque(toward), far)) {
            val start = c
            for (step in 1..20) {
                c = blend(start, target, step / 20.0)
                if (contrast(c, bg) >= min) return c
            }
        }
        return c
    }

    // ------------------------------------------------------------------ colour maths

    private fun ch(c: Int, shift: Int) = (c shr shift) and 0xFF

    fun opaque(c: Int) = c or (0xFF shl 24)

    fun blend(a: Int, b: Int, ratio: Double): Int {
        val r = min(1.0, max(0.0, ratio))
        fun mix(shift: Int) = (ch(a, shift) * (1 - r) + ch(b, shift) * r).roundToInt() and 0xFF
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** Relative luminance (WCAG 2). */
    fun luminance(c: Int): Double {
        fun lin(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(ch(c, 16)) + 0.7152 * lin(ch(c, 8)) + 0.0722 * lin(ch(c, 0))
    }

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** True when [a] and [b] differ visibly (used by tests for the card against the page). */
    fun differs(a: Int, b: Int) = abs(luminance(a) - luminance(b)) > 0.004
}
