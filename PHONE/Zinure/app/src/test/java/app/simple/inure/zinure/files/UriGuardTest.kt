package app.simple.inure.zinure.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UriGuardTest {

    private val own = setOf("app.zinure.provider", "app.zinure.shizuku", "other.authority.of.zinure")
    private val owners = mapOf(
        "com.android.providers.media.documents" to "com.android.providers.media.module",
        "media" to "com.android.providers.media.module",
        "app.zinure.provider" to "app.zinure",
        "sneaky.alias" to "app.zinure",
    )

    private fun ok(scheme: String?, authority: String?) =
        UriGuard.allowed(scheme, authority, "app.zinure", own) { owners[it] }

    @Test
    fun takesContentLinksOfOtherApps() {
        assertTrue(ok("content", "com.android.providers.media.documents"))
        assertTrue(ok("CONTENT", "media"))
        // Links shared across profiles carry "<user>@".
        assertTrue(ok("content", "10@media"))
        // Unknown owner (provider of another profile): allowed.
        assertTrue(ok("content", "com.example.files"))
    }

    @Test
    fun refusesFilesAndZinureProviders() {
        assertFalse(ok("file", null))
        assertFalse(ok("file", "localhost"))
        assertFalse(ok(null, "media"))
        assertFalse(ok("content", null))
        assertFalse(ok("content", ""))
        assertFalse(ok("content", "app.zinure.provider"))
        assertFalse(ok("content", "0@app.zinure.provider"))
        assertFalse(ok("content", "10@APP.ZINURE.SHIZUKU"))
        assertFalse(ok("content", "app.zinure.androidx-startup"))
        assertFalse(ok("content", "other.authority.of.zinure"))
        assertFalse(ok("content", "sneaky.alias"))
    }

    @Test
    fun authorityWithoutUser() {
        assertEquals("media", UriGuard.authorityOf("10@media"))
        assertEquals("a.b", UriGuard.authorityOf(" A.B "))
        assertEquals(null, UriGuard.authorityOf("10@"))
    }
}
