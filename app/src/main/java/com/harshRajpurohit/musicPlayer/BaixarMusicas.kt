package com.harshRajpurohit.musicPlayer

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.util.Log
import android.widget.Button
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
import java.io.File


class BaixarMusicas : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_baixar_musicas)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // Adiciona o Fragment da Bottom Navigation
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.bottom_nav_container, BottomNavigation())
                .commit()
        }

        initYoutubeDL()

        val urlLinkMusicaYoutTube: TextView = findViewById(R.id.TextoLinkDaMusica)
        val botaoBaixarMusicas: Button = findViewById(R.id.BotaoBaixarMusica)

        botaoBaixarMusicas.setOnClickListener {
            baixarMusicaDoYoutube(urlLinkMusicaYoutTube.text.toString())
        }
    }

    private fun baixarMusicaDoYoutube(urlVideo: String) {

        // Executa em background thread
        CoroutineScope(Dispatchers.IO).launch {
            try {

                // Diretório onde será salva a música
                val downloadDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "MinhasMusicas")

                if (!downloadDir.exists()) {
                    downloadDir.mkdirs()
                }

                // Criar request do YoutubeDL
                val request = YoutubeDLRequest(urlVideo)

                // Opções para baixar apenas áudio em melhor qualidade
                request.addOption("-f", "bestaudio/best")
                request.addOption("--extract-audio")
                request.addOption("--audio-format", "mp3")
                request.addOption("--audio-quality", "0") // Melhor qualidade

                // ADICIONE ESTAS OPÇÕES PARA RESOLVER ENCODING
                request.addOption("--encoding", "utf-8")               // Forçar UTF-8
                request.addOption("--restrict-filenames")             // Usar apenas caracteres ASCII

                // Thumbnail e metadados
                request.addOption("--write-thumbnail")
                request.addOption("--embed-thumbnail")
                request.addOption("--convert-thumbnails", "jpg")
                request.addOption("--add-metadata")

                // Nome de arquivo com caracteres seguros
                request.addOption("-o", "${downloadDir.absolutePath}/%(title)s.%(ext)s")

                // Executar download com callback de progresso
                getInstance().execute(request)

                // Download concluído
                runOnUiThread {
                    notifyMediaStore(downloadDir)
                    Toast.makeText(this@BaixarMusicas, "Música baixada!", Toast.LENGTH_LONG).show()
                }

            } catch (e: YoutubeDLException) {
                runOnUiThread {
                    Toast.makeText(this@BaixarMusicas, "Erro ao baixar", Toast.LENGTH_LONG).show()
                    Log.d("Erro", "Erro ao baixar: ${e.message}")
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
        // Notificar o MediaStore para indexar os novos arquivos
        directory.listFiles()?.forEach { file ->
            if (file.isFile && file.extension.lowercase() in listOf("mp3", "m4a", "flac", "wav")) {
                val intent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
                intent.data = Uri.fromFile(file)
                sendBroadcast(intent)
            }
        }
    }

}