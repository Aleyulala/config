package app.simple.inure.zinure.guard

/**
 * Zinure: the decisions of the guard (Preferences → Development), without Android, so
 * that they are tested on their own: which accessibility services to put back, whether
 * to switch wireless debugging on again, and how often to try.
 */
object GuardRules {

    /**
     * "pkg/.Svc" and "pkg/pkg.Svc" name the same service; both become "pkg/pkg.Svc".
     * Null for anything that is not a component name.
     */
    fun normalize(component: String): String? {
        val c = component.trim()
        val slash = c.indexOf('/')
        if (slash <= 0 || slash == c.length - 1 || c.indexOf('/', slash + 1) >= 0) return null
        val pkg = c.substring(0, slash)
        var cls = c.substring(slash + 1)
        if (cls.startsWith(".")) cls = pkg + cls
        if (!NAME.matches(pkg) || !NAME.matches(cls)) return null
        return "$pkg/$cls"
    }

    private val NAME = Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*")

    /** The services in Secure "enabled_accessibility_services" (':' between them), normalized, once each. */
    fun parse(value: String?): List<String> =
        value.orEmpty().split(':').mapNotNull { normalize(it) }.distinct()

    fun join(services: List<String>): String = services.joinToString(":")

    /**
     * What the setting should hold when [wanted] services were on and it now holds
     * [current]: the missing ones of [wanted] that are still installed ([available]) are
     * added at the end. Null when nothing is missing (nothing to write).
     */
    fun restore(current: String?, wanted: List<String>, available: Set<String>): String? {
        val now = parse(current)
        val have = now.toSet()
        val missing = wanted.mapNotNull { normalize(it) }.distinct()
            .filter { it !in have && it in available }
        if (missing.isEmpty()) return null
        return join(now + missing)
    }

    /** The list kept after the user turned a new service on: what was kept, then what is on now. */
    fun learn(wanted: List<String>, current: String?): List<String> =
        (wanted.mapNotNull { normalize(it) } + parse(current)).distinct()

    enum class Adb {
        /** Wireless debugging is on, or the guard is off: nothing to do. */
        NOTHING,

        /** Switch it on again. */
        ENABLE,

        /** Not on Wi-Fi now: wait for Wi-Fi. */
        WAIT_FOR_WIFI,

        /** Developer options are off: they are never switched on silently. */
        NEED_DEV_OPTIONS,
    }

    /**
     * Whether wireless debugging (Android 11+) should be switched on again, from Global
     * "development_settings_enabled" and "adb_wifi_enabled" (null: unknown). USB debugging
     * is not needed: Android runs adbd when either of the two is on, and writing
     * adb_wifi_enabled does not switch USB debugging on.
     */
    fun adb(devOptions: Int?, wireless: Int?, onWifi: Boolean): Adb = when {
        wireless == 1 -> Adb.NOTHING
        devOptions != 1 -> Adb.NEED_DEV_OPTIONS
        !onWifi -> Adb.WAIT_FOR_WIFI
        else -> Adb.ENABLE
    }

    /**
     * How often a setting is written again when something keeps switching it back (Android
     * asks before wireless debugging runs on a network it does not trust, and switches it
     * off until the user answers): every try waits twice as long, from [firstMs] up to
     * [maxMs]; a success that lasted ([reset]) starts over.
     */
    class Backoff(private val firstMs: Long = 10_000L, private val maxMs: Long = 10 * 60_000L) {
        private var nextAt = 0L
        private var waitMs = 0L

        fun allowed(nowMs: Long): Boolean = nowMs >= nextAt

        /** A write was made at [nowMs]: the next one waits longer. */
        fun tried(nowMs: Long) {
            waitMs = if (waitMs == 0L) firstMs else (waitMs * 2).coerceAtMost(maxMs)
            nextAt = nowMs + waitMs
        }

        fun reset() {
            nextAt = 0L
            waitMs = 0L
        }

        /** Milliseconds until the next write is allowed (0: now). */
        fun waitLeft(nowMs: Long): Long = (nextAt - nowMs).coerceAtLeast(0L)
    }
}
