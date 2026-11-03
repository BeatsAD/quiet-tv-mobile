package home.quiet.mobile.personal

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.IOException

object QrDecoder {
    fun decode(context: Context, uri: Uri): String {
        require(uri.scheme == "content") { "请使用系统相机或图片选择器提供二维码" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= 100000000) { "二维码图片尺寸无法读取或超限" }
        val options = BitmapFactory.Options().apply { while (bounds.outWidth / inSampleSize.coerceAtLeast(1) > 2048 || bounds.outHeight / inSampleSize.coerceAtLeast(1) > 2048) inSampleSize = inSampleSize.coerceAtLeast(1) * 2 }
        var bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException("二维码图片无法解码")
        try {
            repeat(4) { rotation ->
                val pixels = IntArray(bitmap.width * bitmap.height); bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                try {
                    val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
                    val hints = mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.CHARACTER_SET to "UTF-8")
                    val result = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
                    require(result.toByteArray().size in 1..8192) { "二维码内容超限" }; return result
                } catch (_: ReaderException) { /* try the next camera orientation */ }
                if (rotation < 3) {
                    val next = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(90f) }, false)
                    if (next !== bitmap) bitmap.recycle(); bitmap = next
                }
            }
            throw IOException("未识别到二维码，请靠近电视二维码并重新拍摄，或选择清晰图片")
        } finally { bitmap.recycle() }
    }
}
