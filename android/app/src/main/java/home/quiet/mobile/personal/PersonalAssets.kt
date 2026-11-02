package home.quiet.mobile.personal

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class PreparedMedia(val file: File, val mime: String, val uri: String)
object PersonalAssets {
    fun prepare(context: Context, uri: Uri, kind: String, maximum: Long, active: () -> Unit): PreparedMedia {
        require(uri.scheme == "content" && kind in setOf("image", "video", "avatar")) { "请选择已授权的手机素材" }
        val directory = File(context.filesDir, "personal_media"); check(directory.isDirectory || directory.mkdirs())
        val file = File(directory, "material-${UUID.randomUUID()}.bin"); var size = 0L
        requireNotNull(context.contentResolver.openInputStream(uri)).use { input -> FileOutputStream(file).use { out ->
            val b = ByteArray(65536)
            while (true) { active(); val n = input.read(b); if (n == -1) break; size += n; require(size <= maximum) { "素材大小超过电视接收范围" }; out.write(b, 0, n) }
            require(size > 0) { "素材文件为空" }; out.fd.sync()
        } }
        val header = ByteArray(16); val count = file.inputStream().use { it.read(header) }
        val mime = when {
            count >= 8 && header.copyOfRange(0, 8).contentEquals(byteArrayOf(-119,80,78,71,13,10,26,10)) -> "image/png"
            count >= 3 && header[0] == (-1).toByte() && header[1] == (-40).toByte() && header[2] == (-1).toByte() -> "image/jpeg"
            count >= 12 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" && header.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WEBP" -> "image/webp"
            count >= 12 && header.copyOfRange(4, 8).toString(Charsets.US_ASCII) == "ftyp" -> "video/mp4"
            else -> error("当前支持 JPEG、PNG、WebP 图片与 MP4 视频，请重新选择")
        }
        require((kind == "video") == mime.startsWith("video/")) { "素材实际格式与所选类型不同" }
        if (mime.startsWith("image/")) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(file.path, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= 16777216) { "素材图片尺寸无法读取或超出 1600 万像素" }
        } else {
            val reader = MediaMetadataRetriever()
            try { reader.setDataSource(file.path); require(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?.let { it > 0 } == true) { "手机无法读取此视频" } }
            finally { reader.release() }
        }
        active()
        return PreparedMedia(file, mime, FileProvider.getUriForFile(context, context.packageName + ".personalmedia", file).toString())
    }
}
