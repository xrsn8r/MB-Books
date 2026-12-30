// Written for MB Books in place of Mihon's, with the same members.
package eu.kanade.tachiyomi

import eu.kanade.tachiyomi.source.model.SManga

@Suppress("UNUSED")
object AppInfo {
    @JvmSynthetic var version: Pair<Int, String> = 1 to "1"
    fun getVersionCode(): Int = version.first
    fun getVersionName(): String = version.second
    fun getSupportedImageMimeTypes(): List<String> = listOf("image/jpeg", "image/png", "image/gif", "image/webp", "image/avif", "image/heif")
    fun getMaxContentRating(): SManga.ContentRating = SManga.ContentRating.Adults
}
