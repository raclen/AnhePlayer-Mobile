package android.net

import android.os.Parcel

/**
 * 纯 JVM 单测用的最小 Uri 实现。
 *
 * android.jar 中 Uri.parse()/Uri.EMPTY 在 unitTests.returnDefaultValues=true 下会返回 null，
 * 但 Media3 DataSpec.Builder.setUri() 要求非空 Uri；这里只提供 DataSpec 所需的对象身份。
 */
class QmcTestUri(private val value: String) : Uri() {
    override fun buildUpon(): Uri.Builder = throw UnsupportedOperationException()

    override fun getAuthority(): String? = null
    override fun getEncodedAuthority(): String? = null
    override fun getEncodedFragment(): String? = null
    override fun getEncodedPath(): String? = null
    override fun getEncodedQuery(): String? = null
    override fun getEncodedSchemeSpecificPart(): String = value
    override fun getEncodedUserInfo(): String? = null
    override fun getFragment(): String? = null
    override fun getHost(): String? = null
    override fun getLastPathSegment(): String? = null
    override fun getPath(): String? = null
    override fun getPathSegments(): List<String> = emptyList()
    override fun getPort(): Int = -1
    override fun getQuery(): String? = null
    override fun getScheme(): String? = null
    override fun getSchemeSpecificPart(): String = value
    override fun getUserInfo(): String? = null
    override fun isHierarchical(): Boolean = false
    override fun isRelative(): Boolean = false

    override fun describeContents(): Int = 0
    override fun writeToParcel(dest: Parcel, flags: Int) = Unit

    override fun toString(): String = value
}
