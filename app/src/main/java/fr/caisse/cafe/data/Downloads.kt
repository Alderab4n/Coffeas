package fr.caisse.cafe.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Copie [f] dans Téléchargements (ou son sous-dossier [subdir]) ; renvoie le dossier où il a été rangé. */
fun saveToDownloads(ctx: Context, f: File, mime: String, subdir: String? = null): String {
    val rel = Environment.DIRECTORY_DOWNLOADS + (subdir?.let { "/$it" } ?: "")
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("dossier Téléchargements inaccessible")
        ctx.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } } ?: error("écriture impossible")
        return rel
    }
    // shortcut: avant Android 10, copie dans le dossier de l'app (pas de permission de stockage demandée).
    val base = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: error("stockage indisponible")
    val dir = File(base, subdir ?: "").apply { mkdirs() }
    f.copyTo(File(dir, f.name), overwrite = true)
    return dir.path
}

/** Garde les [keep] fichiers les plus récents de Téléchargements/[subdir] commençant par [prefix], supprime les autres. */
fun pruneDownloads(ctx: Context, subdir: String, prefix: String, keep: Int) {
    if (Build.VERSION.SDK_INT >= 29) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        // Seuls les fichiers créés par l'app sont visibles ici (stockage partagé d'Android 10+).
        val old = ctx.contentResolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
            arrayOf("${Environment.DIRECTORY_DOWNLOADS}/$subdir/", "$prefix%"),
            "${MediaStore.MediaColumns.DATE_ADDED} DESC, ${MediaStore.MediaColumns._ID} DESC",
        )?.use { c -> buildList<Uri> { while (c.moveToNext()) add(ContentUris.withAppendedId(collection, c.getLong(0))) } } ?: return
        old.drop(keep).forEach { ctx.contentResolver.delete(it, null, null) }
    } else {
        val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return, subdir)
        dir.listFiles { f -> f.name.startsWith(prefix) }?.sortedByDescending { it.lastModified() }?.drop(keep)?.forEach { it.delete() }
    }
}
