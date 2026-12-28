package android.net

import android.os.Parcel

/**
 * Minimal [Uri] stub for pure-JVM unit tests (where [Uri.EMPTY] is null in android.jar stubs).
 */
internal class StubUri(
    private val lastSegment: String? = null,
) : Uri() {
    override fun buildUpon(): Builder = throw UnsupportedOperationException()
    override fun getAuthority(): String? = null
    override fun getEncodedAuthority(): String? = null
    override fun getEncodedFragment(): String? = null
    override fun getEncodedPath(): String? = null
    override fun getEncodedQuery(): String? = null
    override fun getEncodedSchemeSpecificPart(): String? = null
    override fun getEncodedUserInfo(): String? = null
    override fun getFragment(): String? = null
    override fun getHost(): String? = null
    override fun getLastPathSegment(): String? = lastSegment
    override fun getPath(): String? = lastSegment?.let { "/$it" }
    override fun getPathSegments(): MutableList<String> =
        lastSegment?.let { mutableListOf(it) } ?: mutableListOf()
    override fun getPort(): Int = -1
    override fun getQuery(): String? = null
    override fun getScheme(): String? = null
    override fun getSchemeSpecificPart(): String? = null
    override fun getUserInfo(): String? = null
    override fun isHierarchical(): Boolean = true
    override fun isRelative(): Boolean = false
    override fun toString(): String = lastSegment ?: ""
    override fun describeContents(): Int = 0
    override fun writeToParcel(dest: Parcel, flags: Int) = Unit
}
