package fr.caisse.cafe.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import fr.caisse.cafe.data.Appearance
import fr.caisse.cafe.data.Badge
import fr.caisse.cafe.data.Product
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Copie les photos choisies dans le stockage privé de l'app (réduites à 512 px) et les met en cache. */
object ImageStore {
    private const val MAX_SIZE = 512
    private val cache = LruCache<String, ImageBitmap>(64)

    fun cached(path: String): ImageBitmap? = cache.get(path)

    fun load(path: String): ImageBitmap? =
        cache.get(path) ?: BitmapFactory.decodeFile(path)?.asImageBitmap()?.also { cache.put(path, it) }

    private val brightness = HashMap<String, Float>()

    /** Luminosité moyenne de l'image (0 = noir, 1 = blanc), calculée sur une version réduite. */
    fun brightness(path: String): Float? = synchronized(brightness) { brightness[path] } ?: run {
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 8 }) ?: return null
        val small = Bitmap.createScaledBitmap(bmp, 24, 24, true)
        var sum = 0f
        for (x in 0 until small.width) for (y in 0 until small.height) sum += Color(small.getPixel(x, y)).luminance()
        val v = sum / (small.width * small.height)
        synchronized(brightness) { brightness[path] = v }
        v
    }

    /** Importe l'image [uri] et renvoie le chemin du fichier créé, ou null en cas d'échec. */
    fun import(ctx: Context, uri: Uri): String? = try {
        val bmp = decodeScaled(ctx, uri)
        if (bmp == null) null else {
            val dir = File(ctx.filesDir, "images").apply { mkdirs() }
            val f = File(dir, UUID.randomUUID().toString() + ".jpg")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            f.absolutePath
        }
    } catch (e: Exception) {
        null
    }

    private fun decodeScaled(ctx: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) {
            // ImageDecoder respecte l'orientation des photos (EXIF).
            val src = ImageDecoder.createSource(ctx.contentResolver, uri)
            return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = minOf(1f, MAX_SIZE.toFloat() / maxOf(w, h))
                decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIZE) sample *= 2
        val b = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val s = minOf(1f, MAX_SIZE.toFloat() / maxOf(b.width, b.height))
        return if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true) else b
    }
}

/** Charge une image locale hors du thread UI. */
@Composable
fun rememberImage(path: String?): ImageBitmap? {
    val img by produceState(initialValue = path?.let { ImageStore.cached(it) }, path) {
        value = path?.let { withContext(Dispatchers.IO) { ImageStore.load(it) } }
    }
    return img
}

/** Photo du produit, sinon son emoji. */
@Composable
fun ProductIcon(p: Product, size: Dp, emojiSize: TextUnit = (size.value * 0.6f).sp) {
    val img = rememberImage(p.image)
    if (img != null) {
        Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.18f)))
    } else {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) { Text(p.emoji.ifBlank { "🛒" }, fontSize = emojiSize) }
    }
}

/** Médaille ronde : photo du badge, sinon son emoji. [dim] = badge pas encore gagné. */
@Composable
fun BadgeIcon(b: Badge, size: Dp, dim: Boolean = false) {
    val img = rememberImage(b.image)
    Box(
        Modifier.size(size).alpha(if (dim) 0.35f else 1f).clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (img != null) Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text(b.emoji.ifBlank { "🏅" }, fontSize = (size.value * 0.55f).sp)
    }
}

/** Logo de la caisse (photo ou emoji). */
@Composable
fun AppLogo(a: Appearance, size: Dp) {
    val img = rememberImage(a.iconImage)
    if (img != null) {
        Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.size(size).clip(CircleShape))
    } else {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Text(a.iconEmoji.ifBlank { "☕" }, fontSize = (size.value * 0.65f).sp)
        }
    }
}

/** Fond d'écran personnalisé (photo, couleur ou thème par défaut) derrière [content]. */
@Composable
fun AppBackground(a: Appearance, content: @Composable () -> Unit) {
    val img = rememberImage(a.bgImage)
    val photoBrightness by produceState<Float?>(initialValue = null, a.bgImage) {
        value = a.bgImage?.let { p -> withContext(Dispatchers.IO) { ImageStore.brightness(p) } }
    }
    // Texte sombre sur fond clair, texte clair sur fond sombre.
    val textColor = when {
        img != null && photoBrightness != null -> readableOn(photoBrightness!!)
        img == null && a.bgColor != null -> readableOn(Color(a.bgColor).luminance())
        else -> MaterialTheme.colorScheme.onBackground
    }
    Box(Modifier.fillMaxSize()) {
        when {
            img != null -> Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            a.bgColor != null -> Box(Modifier.fillMaxSize().background(Color(a.bgColor)))
            else -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        }
        CompositionLocalProvider(LocalContentColor provides textColor) { content() }
    }
}

private fun readableOn(luminance: Float): Color =
    if (luminance > 0.45f) Color(0xFF1C1B1F) else Color(0xFFF4EFF4)

/** Aperçu + boutons « Choisir une photo » / « Retirer ». */
@Composable
fun ImagePicker(path: String?, onChange: (String?) -> Unit, round: Boolean, placeholder: String = "📷") {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    val import: (Uri) -> Unit = { uri ->
        loading = true
        scope.launch {
            val p = withContext(Dispatchers.IO) { ImageStore.import(ctx, uri) }
            loading = false
            if (p != null) onChange(p)
            else Toast.makeText(ctx, "Impossible de lire cette image", Toast.LENGTH_SHORT).show()
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) import(uri) }
    val takePhoto = rememberTakePhoto(import)
    val img = rememberImage(path)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(72.dp)
                .clip(if (round) CircleShape else RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            when {
                loading -> CircularProgressIndicator(Modifier.size(28.dp))
                img != null -> Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else -> Text(placeholder, fontSize = 30.sp)
            }
        }
        Column {
            OutlinedButton(onClick = {
                launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Text("Galerie") }
            OutlinedButton(onClick = takePhoto) { Text("Appareil photo") }
            if (path != null) TextButton(onClick = { onChange(null) }) { Text("Retirer la photo") }
        }
    }
}
