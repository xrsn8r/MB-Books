// Written for MB Books in place of Mihon's, with the same members.
package eu.kanade.tachiyomi.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.IOException
import java.io.InputStream

@Suppress("UNUSED")
object ImageDecoder { fun decode(stream: InputStream): Bitmap = BitmapFactory.decodeStream(stream) ?: throw IOException("This picture can't be read") }
