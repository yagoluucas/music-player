package com.harshRajpurohit.musicPlayer

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever

class Utils {
    fun getEmbeddedArt(path: String): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val art = retriever.embeddedPicture
            if (art != null) BitmapFactory.decodeByteArray(art, 0, art.size) else null
        } catch (e: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    /**
     * Está função formata o nome do artista para ele servir como nome do album quando a música é baixada no Youtube DL
     * Quando baixamos por lá o nome do artista não vem, por este motivo devemos formatar
     */
    fun formatAlbumNameYoutubeDl(artistName: String, musicName: String): String {
        if(musicName.contains(" - ") || musicName.contains(" -- ")) {
            return musicName.replaceAfter("-", "").replace("-", "").replaceFirst("^\\d+\\.\\s".toRegex(), "").trim()
            // return musicName.contains("^\\d+\\.\\s").toString()
        }

        if (artistName.isNotEmpty() && !artistName.contains("Unknown", true)) {
            return artistName.replaceAfter(",", "").replace(",", "").replace(".", "")
        }

        return "Desconhecido"
    }

    fun formatNameMusic (musicName: String): String {
        val youtubeTextSufix = """(?i)\s*[\(\[]?(official\s+video|video\soficial|lyric\s+video|lyrics|audio\s+
            |official|vídeo\s+oficial|vídeo\s+clipe|remix|official audio|ao vivo|Official Music Video|live|hd|clipe oficial|feat\.?.*?|ft\.?.*?|prod\.?.*?)[)\]]?"""
            .trimMargin().toRegex()

        return musicName.replace(youtubeTextSufix, "").trim()
    }

    object ThemeHelper {

        private val currentThemeNav = arrayOf(
            R.style.coolPinkNav,
            R.style.coolBlueNav,
            R.style.coolPurpleNav,
            R.style.coolGreenNav,
            R.style.coolBlackNav
        )

        fun applyNavigationTheme(activity: Activity) {
            val themePrefs = activity.getSharedPreferences("THEMES", Context.MODE_PRIVATE)
            val themeIndex = themePrefs.getInt("themeIndex", 0)
            activity.setTheme(currentThemeNav[themeIndex])
        }
    }
}