package com.harshRajpurohit.musicPlayer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

const val audioPermission = Manifest.permission.READ_EXTERNAL_STORAGE

fun Context.hasAudioAccess() =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
        ContextCompat.checkSelfPermission(this, audioPermission) == PackageManager.PERMISSION_GRANTED

private val gson = Gson()

fun Context.restoreLibrary() {
    val prefs = getSharedPreferences("FAVOURITES", Context.MODE_PRIVATE)
    val type = object : TypeToken<ArrayList<Music>>() {}.type
    FavouriteActivity.favouriteSongs = runCatching {
        gson.fromJson<ArrayList<Music>>(prefs.getString("FavouriteSongs", null), type)
    }.getOrNull() ?: arrayListOf()
    PlaylistActivity.musicPlaylist = runCatching {
        gson.fromJson(prefs.getString("MusicPlaylist", null), MusicPlaylist::class.java)
    }.getOrNull() ?: MusicPlaylist()
}

fun Context.saveLibrary() {
    getSharedPreferences("FAVOURITES", Context.MODE_PRIVATE).edit()
        .putString("FavouriteSongs", gson.toJson(FavouriteActivity.favouriteSongs))
        .putString("MusicPlaylist", gson.toJson(PlaylistActivity.musicPlaylist))
        .apply()
}

fun Context.recentIds(): List<String> = getSharedPreferences("HISTORY", Context.MODE_PRIVATE)
    .getString("tracks", null)?.split(',').orEmpty()

internal fun Context.forgetRecentTrack(id: String) {
    val remaining = recentIds().filterNot { it == id }
    val edit = getSharedPreferences("HISTORY", Context.MODE_PRIVATE).edit()
    if (remaining.isEmpty()) edit.remove("tracks")
    else edit.putString("tracks", remaining.joinToString(","))
    edit.apply()
}

fun Context.rememberTrack(id: String) {
    if (id.toLongOrNull() == null && !id.startsWith("old:")) return
    val ids = recentIds()
    if (ids.firstOrNull() == id) return
    getSharedPreferences("HISTORY", Context.MODE_PRIVATE).edit()
        .putString("tracks", (listOf(id) + (ids - id)).take(10).joinToString(","))
        .apply()
}

fun filterSongs(songs: List<Music>, query: String): ArrayList<Music> {
    val term = query.trim()
    return songs.filterTo(arrayListOf()) {
        it.title.contains(term, true) || it.displayArtist.contains(term, true) || it.album.contains(term, true)
    }
}

fun Context.readTracks(order: Int): ArrayList<Music> =
    if (hasAudioAccess()) DownloadStorage(this).tracks(order) else arrayListOf()
