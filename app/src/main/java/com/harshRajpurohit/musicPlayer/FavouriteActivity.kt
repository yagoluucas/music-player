package com.harshRajpurohit.musicPlayer

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.harshRajpurohit.musicPlayer.databinding.ActivityFavouriteBinding

class FavouriteActivity : AppCompatActivity() {
    private lateinit var binding: ActivityFavouriteBinding

    companion object {
        var favouriteSongs = arrayListOf<Music>()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(MainActivity.currentTheme[MainActivity.themeIndex])
        super.onCreate(savedInstanceState)
        binding = ActivityFavouriteBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.favouriteRV.layoutManager = LinearLayoutManager(this)
        binding.shuffleBtnFA.setOnClickListener {
            startActivity(Intent(this, PlayerActivity::class.java).putExtra("class", "FavouriteShuffle"))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDownloads {
            val visible = favouriteSongs.downloadedOnly()
            binding.favouriteRV.adapter = FavouriteAdapter(this, visible)
            binding.shuffleBtnFA.isVisible = visible.isNotEmpty()
            binding.instructionFV.isVisible = visible.isEmpty()
        }
    }
}
