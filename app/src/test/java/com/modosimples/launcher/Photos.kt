package com.modosimples.launcher

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import java.io.File

/** Photo with a single [color], as if picked from the gallery. */
fun photo(ctx: Context, color: Int): Uri {
    val file = File(ctx.cacheDir, "photo-$color.png")
    val bitmap = Bitmap.createBitmap(300, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return Uri.fromFile(file)
}
