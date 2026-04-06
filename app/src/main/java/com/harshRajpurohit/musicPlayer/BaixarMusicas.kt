package com.harshRajpurohit.musicPlayer

import android.content.Context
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
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class BaixarMusicas : AppCompatActivity() {

    private lateinit var progressBar: ProgressBar
    private lateinit var botaoBaixarMusicas: Button
    private lateinit var urlLinkMusicaYoutTube: TextView
    private lateinit var botaoAtualizarYTDL: Button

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
        copiarCookieDosAssetsSeNecessario()

        urlLinkMusicaYoutTube = findViewById(R.id.TextoLinkDaMusica)
        botaoBaixarMusicas = findViewById(R.id.BotaoBaixarMusica)
        botaoAtualizarYTDL = findViewById(R.id.BtnAtualizarYTDL)

        botaoBaixarMusicas.setOnClickListener {
            if (urlLinkMusicaYoutTube.text.length >= 1) {
                baixarMusicaDoYoutube(urlLinkMusicaYoutTube.text.toString())
            } else {
                Toast.makeText(this, "Coloque o link de um vídeo do Youtube", Toast.LENGTH_LONG).show()
            }
        }

        botaoAtualizarYTDL.setOnClickListener {
            atualizarYoutubeDLEmBackground()
        }
    }

    private fun baixarMusicaDoYoutube(urlVideo: String) {
        CoroutineScope(Dispatchers.IO).launch {
            runOnUiThread {
                progressBar.visibility = View.VISIBLE
                botaoBaixarMusicas.text = "Aguarde..."
            }

            try {
                val downloadDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "MinhasMusicas"
                )

                if (!downloadDir.exists()) {
                    downloadDir.mkdirs()
                }

                val cookieFile = File(filesDir, "cookies.txt")

                try {
                    // 1ª tentativa: sem cookie
                    val requestSemCookie = criarRequest(urlVideo, downloadDir, null)
                    YoutubeDL.getInstance().execute(requestSemCookie)

                    runOnUiThread {
                        botaoBaixarMusicas.text = "Baixar"
                        urlLinkMusicaYoutTube.text = ""
                        progressBar.visibility = View.GONE
                        notifyMediaStore(downloadDir)
                    }
                    showToast(this@BaixarMusicas, "Música baixada com sucesso!")

                } catch (e: Exception) {
                    Log.e("Download", "Falha sem cookie", e)

                    val deveTentarComCookie = erroPareceExigirCookie(e.message)
                    val cookieExiste = cookieFile.exists()

                    Log.d("Cookie exite ?", cookieExiste.toString())
                    Log.d("Deve tentar com cookie ?", deveTentarComCookie.toString())
                    Log.d("Mensage", e.message.toString())

                    if (deveTentarComCookie && cookieExiste) {
                        try {
                            Log.d("Download", "Tentando novamente com cookies.txt")

                            val requestComCookie = criarRequest(urlVideo, downloadDir, cookieFile)
                            YoutubeDL.getInstance().execute(requestComCookie)

                            runOnUiThread {
                                botaoBaixarMusicas.text = "Baixar"
                                urlLinkMusicaYoutTube.text = ""
                                progressBar.visibility = View.GONE
                                notifyMediaStore(downloadDir)
                            }
                            showToast(this@BaixarMusicas, "Música baixada com sucesso com cookie!")

                        } catch (e2: Exception) {
                            Log.e("Download", "Falha também com cookie", e2)

                            runOnUiThread {
                                progressBar.visibility = View.GONE
                                botaoBaixarMusicas.text = "Baixar"
                                urlLinkMusicaYoutTube.text = ""
                            }
                            showToast(this@BaixarMusicas, "Erro ao baixar: ${e2.message}")
                        }
                    } else {
                        val motivo = when {
                            !cookieExiste && deveTentarComCookie ->
                                "O vídeo parece exigir autenticação e o arquivo cookies.txt não foi encontrado."
                            else ->
                                e.message ?: "Erro desconhecido"
                        }

                        runOnUiThread {
                            progressBar.visibility = View.GONE
                            botaoBaixarMusicas.text = "Baixar"
                            urlLinkMusicaYoutTube.text = ""
                            showToast(this@BaixarMusicas, "Erro ao baixar: $motivo")
                        }
                    }
                }

            } catch (e: Exception) {
                Log.e("Download", "Erro geral", e)

                runOnUiThread {
                    progressBar.visibility = View.GONE
                    botaoBaixarMusicas.text = "Baixar"
                    urlLinkMusicaYoutTube.text = ""
                    showToast(this@BaixarMusicas, "Erro ao preparar download: ${e.message}")
                }
            }
        }
    }

    private fun initYoutubeDL() {
        try {
            YoutubeDL.getInstance().init(this)
            FFmpeg.getInstance().init(this)
            Log.d("YoutubeDL", "Inicializado com sucesso")
        } catch (e: Exception) {
            Log.e("YoutubeDL", "Erro ao inicializar YoutubeDL", e)
            runOnUiThread {
                Toast.makeText(
                    this@BaixarMusicas,
                    "Erro ao inicializar downloader: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun atualizarYoutubeDLEmBackground() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                YoutubeDL.getInstance().updateYoutubeDL(
                    this@BaixarMusicas,
                    YoutubeDL.UpdateChannel.STABLE
                )
                Log.d("YoutubeDL", "Atualizado com sucesso")
                showToast(this@BaixarMusicas, "Youtube DL Atualizado com sucesso")
            } catch (e: Exception) {
                Log.e("YoutubeDL", "Erro ao atualizar", e)
                showToast(this@BaixarMusicas, "Erro ao atualizar")
            }
        }
    }

    private fun criarRequest(urlVideo: String, downloadDir: File, cookieFile: File? = null): YoutubeDLRequest {
        val request = YoutubeDLRequest(urlVideo)

        request.addOption("-f", "bestaudio/best")
        request.addOption("--extract-audio")
        request.addOption("--audio-format", "m4a")
        request.addOption("--audio-quality", "0")
        request.addOption("--no-playlist")
        request.addOption("--add-metadata")
        request.addOption("--verbose")
        request.addOption("-o", "${downloadDir.absolutePath}/%(title)s.%(ext)s")
        request.addOption("--write-thumbnail")
        request.addOption("--embed-thumbnail")
        request.addOption("--convert-thumbnails", "jpg")

        if (cookieFile != null && cookieFile.exists()) {
            request.addOption("--cookies", cookieFile.absolutePath)
        }

        return request
    }

    private fun copiarCookieDosAssetsSeNecessario() {
        val destino = File(filesDir, "cookies.txt")

        if (!destino.exists()) {
            assets.open("cookies.txt").use { input ->
                destino.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }

        Log.d("COOKIE", "Arquivo em: ${destino.absolutePath}")
    }

    private fun erroPareceExigirCookie(errorMessage: String?): Boolean {
        if (errorMessage.isNullOrBlank()) return false

        val msg = errorMessage
            .lowercase()
            .replace("\n", " ")
            .replace("\r", " ")
            .trim()

        val termos = listOf(
            "please sign in",
            "sign in to confirm",
            "use --cookies",
            "cookies",
            "login required",
            "authentication",
            "age-restricted",
            "age restricted",
            "confirm you're not a bot",
            "not a bot",
            "captcha",
            "private video",
            "members-only",
            "members only",
            "unavailable for authenticated users"
        )

        return termos.any { msg.contains(it) }
    }

    private fun showToast(context: Context, toastText: String){
        runOnUiThread {
            Toast.makeText(
                context,
                toastText,
                Toast.LENGTH_LONG
            ).show()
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