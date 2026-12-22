package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.ImageView
import androidx.annotation.WorkerThread
import androidx.core.graphics.withSave
import com.bumptech.glide.Glide
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.ResourceDecoder
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.model.UnitModelLoader
import com.bumptech.glide.load.resource.bitmap.BitmapResource

// Glide keys each request by the actual files and modification dates, never ALBUM_ID.
internal data class Cover(val tracks: List<Music>, val emptyName: String = "")

internal fun Playlist.cover(playlist: List<Music> = this.playlist): Cover {
    // Snapshot the songs before Glide switches threads. Spread the tiles across the
    // playlist so that lists starting with the same songs can still look different.
    val tracks = when {
        playlist.isEmpty() -> return Cover(emptyList(), name)
        playlist.size <= 4 -> playlist.toList()
        else -> List(4) { playlist[(it * playlist.lastIndex + 1) / 3] }
    }
    return Cover(tracks)
}

fun registerCoverLoader(context: Context) {
    val glide = Glide.get(context)
    glide.registry
        .append(Cover::class.java, Cover::class.java, UnitModelLoader.Factory.getInstance<Cover>())
        .append(Cover::class.java, Bitmap::class.java, CoverDecoder(context.applicationContext))
}

fun ImageView.loadCover(song: Music) = loadCover(Cover(listOf(song)))

fun ImageView.loadCover(playlist: Playlist, visible: List<Music>) = loadCover(playlist.cover(visible))

private fun ImageView.loadCover(cover: Cover) {
    Glide.with(this)
        .asBitmap()
        .load(cover)
        .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
        .placeholder(R.color.surface_card)
        .centerCrop()
        .into(this)
}

private class CoverDecoder(private val context: Context) : ResourceDecoder<Cover, Bitmap> {
    override fun handles(source: Cover, options: Options) = true

    override fun decode(source: Cover, width: Int, height: Int, options: Options): BitmapResource {
        val side = maxOf(width, height).takeIf { it > 0 }?.coerceIn(2, 1200) ?: 512
        return BitmapResource(source.render(context, side), Glide.get(context).bitmapPool)
    }
}

@WorkerThread
fun Music.notificationCover(context: Context): Bitmap = Cover(listOf(this)).render(context, 384)

private fun Cover.render(context: Context, size: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val side = size.toFloat()
    if (tracks.isEmpty()) {
        canvas.drawRecord(emptyName.hashCode(), side)
        return bitmap
    }
    val half = (size / 2).toFloat()
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    tracks.forEachIndexed { index, track ->
        val tile = when (tracks.size) {
            1 -> RectF(0f, 0f, side, side)
            2 -> if (index == 0) RectF(0f, 0f, half, side) else RectF(half, 0f, side, side)
            3 -> when (index) {
                0 -> RectF(0f, 0f, half, side)
                1 -> RectF(half, 0f, side, half)
                else -> RectF(half, half, side, side)
            }
            else -> RectF(
                if (index % 2 == 0) 0f else half, if (index < 2) 0f else half,
                if (index % 2 == 0) half else side, if (index < 2) half else side
            )
        }
        val tileSide = maxOf(tile.width(), tile.height())
        val art = track.embeddedArt(context, tileSide.toInt())
        canvas.withSave {
            clipRect(tile)
            if (art == null) {
                translate(tile.centerX() - tileSide / 2, tile.centerY() - tileSide / 2)
                drawRecord(track.path.hashCode(), tileSide)
            } else {
                val ratio = maxOf(tile.width() / art.width, tile.height() / art.height)
                translate(tile.centerX() - art.width * ratio / 2, tile.centerY() - art.height * ratio / 2)
                scale(ratio, ratio)
                drawBitmap(art, 0f, 0f, paint)
                art.recycle()
            }
        }
    }
    return bitmap
}

private fun Music.embeddedArt(context: Context, size: Int): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        if (path.startsWith("content://")) retriever.setDataSource(context, Uri.parse(path))
        else retriever.setDataSource(path)
        val bytes = retriever.embeddedPicture ?: return null
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            inSampleSize = 1
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val longestSide = maxOf(options.outWidth, options.outHeight)
        while (longestSide / options.inSampleSize >= size * 2) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    } catch (_: Exception) {
        // Missing permissions or damaged files should not leave the previous cover visible.
        null
    } finally {
        runCatching { retriever.release() }
    }
}

// A two-tone record sleeve, stable for a track or an empty playlist across launches.
private fun Canvas.drawRecord(seed: Int, side: Float) {
    val hue = (seed ushr 1) % 360f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(
        0f, 0f, side, side,
        Color.HSVToColor(floatArrayOf(hue, .56f, .95f)),
        Color.HSVToColor(floatArrayOf((hue + 48f) % 360f, .78f, .38f)),
        Shader.TileMode.CLAMP
    )
    drawRect(0f, 0f, side, side, paint)
    paint.shader = null
    val x = if (seed and 1 == 0) .41f * side else .59f * side
    val y = if (seed and 2 == 0) .38f * side else .62f * side
    paint.color = 0xBB111318.toInt()
    drawCircle(x, y, side * .48f, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = side * .009f
    paint.color = 0x30FFFFFF
    repeat(6) { drawCircle(x, y, side * (.24f + it * .04f), paint) }
    paint.style = Paint.Style.FILL
    paint.color = 0xFFD1FB70.toInt()
    drawCircle(x, y, side * .15f, paint)
    paint.color = 0xFF141719.toInt()
    drawCircle(x, y, side * .035f, paint)
}
