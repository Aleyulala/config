package app.simple.inure.zinure.files

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri

/**
 * Zinure: which links from other apps Zinure opens.
 *
 * Screens that other apps can reach ("Save to Zinure", "open with" for
 * archives) read the link with Zinure's own rights. A file:// link or a link
 * into one of Zinure's own providers could make Zinure copy its private files
 * out to shared storage, so only content:// links of other apps are taken.
 */
object UriGuard {

    /** Authority without the "<user>@" prefix that links across profiles carry. */
    fun authorityOf(raw: String?): String? =
        raw?.substringAfterLast('@')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /**
     * True when the link may be opened: content:// and not served by [ownPackage].
     * [ownerOf] names the app serving an authority (null when unknown).
     */
    fun allowed(scheme: String?, rawAuthority: String?, ownPackage: String,
                ownAuthorities: Set<String>, ownerOf: (String) -> String?): Boolean {
        if (scheme?.lowercase() != "content") return false
        val authority = authorityOf(rawAuthority) ?: return false
        val own = ownPackage.lowercase()
        if (authority == own || authority.startsWith("$own.")) return false
        if (authority in ownAuthorities) return false
        return ownerOf(authority)?.lowercase() != own
    }

    fun allowed(context: Context, uri: Uri): Boolean {
        val pm = context.packageManager
        val mine = runCatching {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_PROVIDERS).providers
                ?.flatMap { it.authority?.split(';') ?: emptyList() }
                ?.mapNotNull { authorityOf(it) }?.toSet()
        }.getOrNull() ?: emptySet()
        return allowed(uri.scheme, uri.authority, context.packageName, mine) { a ->
            runCatching { pm.resolveContentProvider(a, 0)?.packageName }.getOrNull()
        }
    }
}
