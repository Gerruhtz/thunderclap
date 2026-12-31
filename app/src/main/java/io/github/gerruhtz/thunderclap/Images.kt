package io.github.gerruhtz.thunderclap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val CACHE_BYTES = 64 * 1024 * 1024

private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

/** Loads [file] at roughly [size] pixels, or null while loading or without a file. */
@Composable
fun rememberImage(file: File?, size: Int): ImageBitmap? {
    val key = "${file?.path}@$size@${file?.lastModified()}"
    val image by produceState(cache.get(key), key) {
        value = cache.get(key)
        if (value == null && file != null) {
            value = withContext(Dispatchers.IO) { decode(file, size) }?.also { cache.put(key, it) }
        }
    }
    return image?.asImageBitmap()
}

private fun decode(file: File, size: Int): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    var sample = 1
    while (maxOf(options.outWidth, options.outHeight) / (sample * 2) >= size) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    return BitmapFactory.decodeFile(file.path, options)
}

fun Drawable.toImage(size: Int): ImageBitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    setBounds(0, 0, size, size)
    draw(Canvas(bitmap))
    return bitmap.asImageBitmap()
}
