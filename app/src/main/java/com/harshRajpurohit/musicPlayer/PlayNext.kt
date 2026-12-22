package com.harshRajpurohit.musicPlayer

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.harshRajpurohit.musicPlayer.databinding.ActivityPlayNextBinding

class PlayNext : AppCompatActivity() {
    companion object {
        var playNextList = arrayListOf<Music>()
    }

    private lateinit var binding: ActivityPlayNextBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(MainActivity.currentTheme[MainActivity.themeIndex])
        super.onCreate(savedInstanceState)
        binding = ActivityPlayNextBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.playNextRV.layoutManager = LinearLayoutManager(this)
        binding.backBtnPN.setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        binding.playNextRV.adapter = FavouriteAdapter(this, playNextList, playNext = true)
        binding.instructionPN.isVisible = playNextList.isEmpty()
    }
}
