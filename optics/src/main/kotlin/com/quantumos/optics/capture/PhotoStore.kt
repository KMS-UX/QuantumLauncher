package com.quantumos.optics.capture

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/*
 * Reads photos, and adds new ones to the phone's gallery. It can't change a photo that is already
 * there: nothing in CAM can, which is the point.
 */
class PhotoStore(private val app: Context) {
    private val resolver get() = app.contentResolver
    private val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /**
     * Adds a copy of [file] to Pictures/Blackhole, and returns it once every byte has been read back.
     * Until then the gallery doesn't show it, and if anything fails it's removed and this is null.
     */
    fun publish(file: File, name: String, takenAt: Long): Uri? {
        val row = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Blackhole")
            put(MediaStore.MediaColumns.DATE_TAKEN, takenAt)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(collection, row) }.getOrNull() ?: return null
        val whole = runCatching {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            check(resolver.openInputStream(uri)!!.use { copy -> file.inputStream().use { JpegCheck.same(it, copy) } })
            val shown = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            check(resolver.update(uri, shown, null, null) == 1)
        }.isSuccess
        if (whole) return uri
        // Half a photo must never look like a photo.
        runCatching { resolver.delete(uri, null, null) }
        return null
    }

    /** True when Android recognises a picture there. */
    fun isPhoto(uri: Uri): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        bounds.outWidth > 0 && bounds.outHeight > 0
    }.getOrDefault(false)

    /** The picture the right way up, or null if it's gone or can't be read. */
    fun decodeUpright(uri: Uri): Bitmap? = runCatching {
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val stored = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: return@runCatching null
        val turn = when (exif(uri)?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (turn == 0f) return@runCatching stored
        val matrix = Matrix().apply { postRotate(turn) }
        val upright = Bitmap.createBitmap(stored, 0, 0, stored.width, stored.height, matrix, true)
        if (upright !== stored) stored.recycle()
        upright
    }.getOrNull()

    fun exposure(uri: Uri): ExposureReading {
        val exif = exif(uri)
        return ExposureReading.of(
            iso = exif?.getAttributeInt("ISOSpeedRatings", 0) ?: 0,
            exposureSeconds = exif?.getAttributeDouble("ExposureTime", 0.0) ?: 0.0,
            fNumber = exif?.getAttributeDouble("FNumber", 0.0) ?: 0.0,
        )
    }

    /**
     * Writes [picture] as a new file in the app's own space, with the date and camera details of the
     * photo it was made from. Null, and no file, unless the whole of it was written.
     */
    fun write(picture: Bitmap, madeFrom: Uri): File? {
        val folder = File(app.cacheDir, "optics")
        folder.mkdirs()
        val file = runCatching { File.createTempFile("film_", ".jpg", folder) }.getOrNull() ?: return null
        fun encode() = runCatching {
            check(file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) })
            check(JpegCheck.isWhole(file))
        }.isSuccess
        var whole = encode()
        // The details are worth having, but a picture isn't worth losing over them.
        if (whole && (runCatching { copyDetails(madeFrom, file) }.isFailure || !JpegCheck.isWhole(file))) whole = encode()
        if (whole) return file
        file.delete()
        return null
    }

    private fun exif(uri: Uri): ExifInterface? = runCatching {
        resolver.openInputStream(uri)?.use { ExifInterface(it) }
    }.getOrNull()

    /** The picture is already the right way up, so the orientation is the one detail not copied. */
    private fun copyDetails(from: Uri, to: File) {
        val source = exif(from) ?: return
        val target = ExifInterface(to.path)
        for (tag in DETAILS) source.getAttribute(tag)?.let { target.setAttribute(tag, it) }
        target.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        target.saveAttributes()
    }

    private companion object {
        val DETAILS = listOf(
            "DateTime", "DateTimeOriginal", "DateTimeDigitized",
            "OffsetTime", "OffsetTimeOriginal", "OffsetTimeDigitized",
            "SubSecTime", "SubSecTimeOriginal", "SubSecTimeDigitized",
            "Make", "Model", "FNumber", "ExposureTime", "ISOSpeedRatings",
            "ExposureBiasValue", "FocalLength", "FocalLengthIn35mmFilm", "WhiteBalance", "Flash",
        )
    }
}
