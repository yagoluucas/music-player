package com.harshRajpurohit.musicPlayer

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView

class BottomNavigation : Fragment(R.layout.fragment_bottom_navigation) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val nav = view as BottomNavigationView
        nav.selectedItemId = when (activity) {
            is FavouriteActivity -> R.id.favourites
            is PlaylistActivity, is PlaylistDetails -> R.id.playlists
            is BaixarMusicas -> R.id.downloads
            else -> R.id.library
        }
        nav.setOnItemSelectedListener { item ->
            val screen = when (item.itemId) {
                R.id.favourites -> FavouriteActivity::class.java
                R.id.playlists -> PlaylistActivity::class.java
                R.id.downloads -> BaixarMusicas::class.java
                else -> MainActivity::class.java
            }
            if (screen != requireActivity().javaClass) {
                startActivity(Intent(requireContext(), screen).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                if (activity is PlaylistDetails || activity is PlayNext) activity?.finish()
            }
            // Each screen owns the selected tab, including after system Back.
            false
        }
    }
}
