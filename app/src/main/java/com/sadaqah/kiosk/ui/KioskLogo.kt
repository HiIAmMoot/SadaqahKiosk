package com.sadaqah.kiosk.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * @notice Draws the kiosk logo fitted in a [size] square, shrunk with an area-average filter.
 * @dev Replaces Image(rememberAsyncImagePainter(uri)), which hands the GPU the logo at
 *  its original size; see [LogoDownscale] for why that looks pixelated. The square
 *  keeps its space while the logo loads or if it fails to load, as before.
 */
@Composable
fun KioskLogo(uri: Uri, contentDescription: String?, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val boxPx = with(LocalDensity.current) { size.roundToPx() }
    val image by produceState<ImageBitmap?>(null, uri, boxPx) {
        value = loadFitted(context, uri, boxPx)
    }
    val img = image
    if (img != null) {
        Image(
            painter = BitmapPainter(img),
            contentDescription = contentDescription,
            modifier = modifier.size(size),
            contentScale = ContentScale.Fit
        )
    } else {
        Spacer(modifier.size(size))
    }
}

private suspend fun loadFitted(context: Context, uri: Uri, boxPx: Int): ImageBitmap? = try {
    // 2x the box caps decode memory for a huge photo logo (the average holds ~20
    // bytes per source pixel) while leaving it enough pixels to smooth the edges.
    // A software bitmap is needed to read the pixels.
    val request = ImageRequest.Builder(context)
        .data(uri)
        .size(boxPx * 2)
        .precision(Precision.INEXACT)
        .allowHardware(false)
        .build()
    val bmp = (context.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
    bmp?.let { withContext(Dispatchers.Default) { fit(it, boxPx).asImageBitmap() } }
} catch (e: CancellationException) {
    throw e
} catch (t: Throwable) {
    Log.w("KioskLogo", "Could not load the logo: ${t.message}")
    null
}

private fun fit(bmp: Bitmap, boxPx: Int): Bitmap {
    val (w, h) = LogoDownscale.fitSize(bmp.width, bmp.height, boxPx, boxPx)
    if (w == bmp.width && h == bmp.height) return bmp
    val src = IntArray(bmp.width * bmp.height)
    bmp.getPixels(src, 0, bmp.width, 0, 0, bmp.width, bmp.height)
    val out = LogoDownscale.areaAverage(src, bmp.width, bmp.height, w, h)
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}
