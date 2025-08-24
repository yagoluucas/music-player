package com.harshRajpurohit.musicPlayer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDL.getInstance
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class BaixarMusicas : AppCompatActivity() {

    private lateinit var progressBar: ProgressBar
    private lateinit var botaoBaixarMusicas: Button
    private lateinit var urlLinkMusicaYoutTube: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_baixar_musicas)
        progressBar = findViewById<ProgressBar>(R.id.progressBar)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.bottom_nav_container, BottomNavigation())
                .commit()
        }

        initYoutubeDL()

        urlLinkMusicaYoutTube = findViewById(R.id.TextoLinkDaMusica)
        botaoBaixarMusicas = findViewById(R.id.BotaoBaixarMusica)

        botaoBaixarMusicas.setOnClickListener {
            if (urlLinkMusicaYoutTube.text.length >= 1) {
                baixarMusicaDoYoutube(urlLinkMusicaYoutTube.text.toString())
            } else {
                Toast.makeText(this, "Coloque o link de um vídeo do Youtube", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun baixarMusicaDoYoutube(urlVideo: String) {
        CoroutineScope(Dispatchers.IO).launch {
            runOnUiThread {
                progressBar.visibility = View.VISIBLE
                botaoBaixarMusicas.text = "Aguarde..."
            }
            try {
                val downloadDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "MinhasMusicas")
                if (!downloadDir.exists()) {
                    downloadDir.mkdirs()
                }

                val request = YoutubeDLRequest(urlVideo)
                request.addOption("-f", "bestaudio/best")
                request.addOption("--extract-audio")
                request.addOption("--audio-format", "m4a")
                request.addOption("--audio-quality", "0")
                request.addOption("--write-thumbnail")
                request.addOption("--embed-thumbnail")
                request.addOption("--convert-thumbnails", "jpg")
                request.addOption("--add-metadata")
                request.addOption("-o", "${downloadDir.absolutePath}/%(title)s.%(ext)s")

                getInstance().execute(request)

                runOnUiThread {
                    botaoBaixarMusicas.text = "Baixar"
                    urlLinkMusicaYoutTube.text = ""
                    progressBar.visibility = View.GONE
                    notifyMediaStore(downloadDir)
                    Toast.makeText(this@BaixarMusicas, "Música baixada com sucesso!", Toast.LENGTH_LONG).show()
                }

            } catch (e: YoutubeDLException) {
                runOnUiThread {
                    progressBar.visibility = View.GONE
                    Toast.makeText(this@BaixarMusicas, "Erro ao baixar: $e", Toast.LENGTH_LONG).show()
                    Log.d("Erro", "Erro ao baixar: ${e.message}")
                    botaoBaixarMusicas.text = "Baixar"
                    urlLinkMusicaYoutTube.text = ""
                }
            }
        }
    }

    private fun initYoutubeDL() {
        try {
            getInstance().init(this)
            FFmpeg.getInstance().init(this)
            Log.d("YoutubeDL", "Inicializado com sucesso")
        } catch (e: YoutubeDLException) {
            Log.e("YoutubeDL", "Erro ao inicializar YoutubeDL", e)
            Toast.makeText(this, "Erro ao inicializar downloader", Toast.LENGTH_LONG).show()
        }
    }

    private fun notifyMediaStore(directory: File) {
        directory.listFiles()?.forEach { file ->
            if (file.isFile && file.extension.lowercase() in listOf("mp3", "m4a", "flac", "wav")) {
                val intent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
                intent.data = Uri.fromFile(file)
                sendBroadcast(intent)
            }
        }
    }
}