package be.entretienvoies.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.exifinterface.media.ExifInterface
import androidx.webkit.WebViewAssetLoader
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors

/**
 * L'app est la même page web que la version Claude (assets/index.html),
 * affichée dans une WebView. Le code Kotlin ajoute ce que la page ne peut pas faire seule :
 * ouvrir directement la caméra, lire l'étiquette sans réseau (ML Kit)
 * et enregistrer l'Excel dans Téléchargements.
 */
class MainActivity : ComponentActivity() {

    private lateinit var web: WebView
    private val worker = Executors.newSingleThreadExecutor()

    private var pendingKey: String? = null
    private var pendingOcr = false
    private var photoFile: File? = null
    private var lastSaved: Uri? = null
    private var lastSavedName: String = ""

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        onPhoto(ok)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        web = WebView(this)
        val root = FrameLayout(this)
        root.setBackgroundColor(0xFF15171A.toInt())
        root.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)

        // Garder la page hors de la barre d'état et de la barre de navigation
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = true
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)
        }
        web.addJavascriptInterface(Bridge(), "Android")
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html")

        // Bouton retour du téléphone : la page recule d'une étape, sinon l'app se ferme
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("(window.__back&&window.__back())?'1':'0'") { res ->
                    if (res?.contains("1") != true) finish()
                }
            }
        })
    }

    private fun js(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }
    private fun q(s: String?) = if (s == null) "null" else JSONObject.quote(s)

    inner class Bridge {
        /** Ouvre la caméra. key = "ph1" (bloc) ou "ph2" (module) ; ocr = lire l'étiquette après la photo. */
        @JavascriptInterface
        fun takePhoto(key: String, ocr: Boolean) = runOnUiThread { launchCamera(key, ocr) }

        /** Enregistre un fichier (base64) dans Téléchargements/Entretien voies. Renvoie "ok" ou un message d'erreur. */
        @JavascriptInterface
        fun saveFile(name: String, base64: String): String = try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Entretien voies")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("dossier Téléchargements introuvable")
            contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            lastSaved = uri
            lastSavedName = name
            "ok"
        } catch (e: Exception) {
            e.message ?: "erreur inconnue"
        }

        /** Ouvre le menu de partage Android (mail, WhatsApp, Drive…) pour le dernier fichier enregistré. */
        @JavascriptInterface
        fun shareLast() = runOnUiThread {
            val uri = lastSaved ?: return@runOnUiThread
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, lastSavedName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Partager le rapport"))
        }

        @JavascriptInterface
        fun isNative(): Boolean = true
    }

    private fun launchCamera(key: String, ocr: Boolean) {
        try {
            val dir = File(cacheDir, "photos").apply { mkdirs() }
            val file = File(dir, "p_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            photoFile = file
            pendingKey = key
            pendingOcr = ocr
            takePicture.launch(uri)
        } catch (e: ActivityNotFoundException) {
            js("window.__note&&window.__note(${q("Aucune app appareil photo trouvée sur ce téléphone.")})")
        } catch (e: Exception) {
            js("window.__note&&window.__note(${q("Caméra impossible : " + (e.message ?: ""))})")
        }
    }

    private fun onPhoto(ok: Boolean) {
        val file = photoFile
        val key = pendingKey ?: return
        val ocr = pendingOcr
        pendingKey = null
        if (!ok || file == null || !file.exists() || file.length() == 0L) {
            file?.delete()
            js("window.__photoCancel&&window.__photoCancel(${q(key)})")
            return
        }
        worker.execute {
            try {
                val big = decodeUpright(file, 2000)
                val small = scale(big, 1280)
                val out = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.JPEG, 72, out)
                val dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                js("window.__photo&&window.__photo(${q(key)},${q(dataUrl)},${ocr})")
                if (ocr) readLabel(big) else big.recycle()
            } catch (e: Exception) {
                js("window.__note&&window.__note(${q("Photo illisible, réessayez.")})")
                if (ocr) js("window.__ocr&&window.__ocr(null)")
            } finally {
                file.delete()
            }
        }
    }

    /** Lit le texte de l'étiquette dans le téléphone et renvoie les lignes dans l'ordre de lecture. */
    private fun readLabel(bitmap: Bitmap) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { text ->
                val lines = JSONArray()
                text.textBlocks
                    .sortedWith(compareBy<Text.TextBlock>({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
                    .forEach { block -> block.lines.forEach { line -> lines.put(line.text.trim()) } }
                js("window.__ocr&&window.__ocr(${q(lines.toString())})")
            }
            .addOnFailureListener {
                js("window.__ocr&&window.__ocr(null)")
            }
            .addOnCompleteListener {
                recognizer.close()
                bitmap.recycle()
            }
    }

    private fun decodeUpright(file: File, maxSide: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalStateException("décodage")
        val degrees = when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bmp
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
        if (rotated != bmp) bmp.recycle()
        return rotated
    }

    private fun scale(src: Bitmap, maxSide: Int): Bitmap {
        val r = maxSide.toFloat() / maxOf(src.width, src.height)
        if (r >= 1f) return src.copy(Bitmap.Config.ARGB_8888, false)
        return Bitmap.createScaledBitmap(src, (src.width * r).toInt(), (src.height * r).toInt(), true)
    }
}
