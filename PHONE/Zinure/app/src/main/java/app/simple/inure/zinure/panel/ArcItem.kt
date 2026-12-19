package app.simple.inure.zinure.panel

import android.graphics.drawable.Drawable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * One line of an [ArcList]: a round badge (on / off, a value, an icon or an app's icon), a
 * title and one line under it ("Animasyonlar · açık"). [about] is said in the card under the
 * list while the line is chosen; [crumb] says where it belongs ("Davranış › Animasyonlar").
 * [key] is what the line stands for: a tap is told by it, never by where the line sits.
 */
data class ArcItem(
        val key: Any,
        val title: CharSequence,
        val sub: CharSequence? = null,
        val badge: Badge = Badge.Icon(0),
        val about: CharSequence? = null,
        val crumb: CharSequence? = null,
        val hold: Boolean = false,
        val dim: Boolean = false,
        val tag: Any? = null,
) {

    /** What the round badge on the left shows. */
    sealed class Badge {
        /** A setting that is on or off: a check mark, or an empty ring. */
        data class Toggle(val on: Boolean) : Badge()

        /** A setting with a value ("Orta", "Düşük"), written in the badge. */
        data class Value(val text: CharSequence) : Badge()

        /** An icon in the accent colour, or in [rgb]. */
        data class Icon(val res: Int, val rgb: Int? = null) : Badge()

        /** An icon there is no resource for (one read off another view), in the accent colour or in [rgb]. */
        data class Picture(val drawable: Drawable?, val rgb: Int? = null) : Badge()

        /** The icon of the app [pkg]. */
        data class App(val pkg: String, val enabled: Boolean = true) : Badge()
    }
}

/**
 * Where the lines of an [ArcList] stand, as on a watch: the chosen line in the middle, the
 * biggest and nearest to the side; the others, [d] lines away, smaller and further in along
 * a circle, so that the list looks like the rim of a wheel.
 */
object Arc {

    /** How much smaller a line gets for every line it is away from the chosen one. */
    const val SHRINK = 0.13f

    /** The smallest a line gets. */
    const val LEAST = 0.58f

    /** At this many lines away the lines stop getting smaller. */
    private const val KNEE = (1f - LEAST) / SHRINK

    /** How big (1 = the chosen line) a line [d] lines away is. */
    fun scale(d: Float): Float = max(LEAST, 1f - SHRINK * abs(d))

    /**
     * How far (in heights of a line) the middle of a line [d] lines away is from the middle of
     * the chosen one: the sum of the sizes of the lines in between, so smaller lines come nearer.
     */
    fun offset(d: Float): Float {
        val a = abs(d)
        val y = if (a <= KNEE) a - SHRINK * a * a / 2f else KNEE - SHRINK * KNEE * KNEE / 2f + (a - KNEE) * LEAST
        return sign(d) * y
    }

    /** How far in (0 at the chosen line, 1 four lines away) a line [d] lines away stands. */
    fun indent(d: Float): Float {
        val t = min(abs(d) * 0.3f, 1.5f)
        return (1f - cos(t)) / (1f - cos(1.2f))
    }

    /** How clearly a line [d] lines away is seen. */
    fun alpha(d: Float): Float = (1.12f - 0.17f * abs(d)).coerceIn(0.2f, 1f)
}
