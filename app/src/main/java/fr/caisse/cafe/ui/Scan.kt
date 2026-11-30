package fr.caisse.cafe.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.mlkit.vision.barcode.BarcodeScanning
import java.io.File
import java.util.UUID

/** Renvoie une action qui demande la permission caméra si besoin, puis lance [onGranted]. */
@Composable
fun rememberCameraAction(onGranted: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) onGranted() else Toast.makeText(ctx, "Autorisez la caméra pour utiliser cette fonction.", Toast.LENGTH_LONG).show()
    }
    return {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) onGranted()
        else ask.launch(Manifest.permission.CAMERA)
    }
}

/** Renvoie une action qui prend une photo avec l'appareil photo et passe son Uri à [onPhoto]. */
@Composable
fun rememberTakePhoto(onPhoto: (Uri) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val target = remember { arrayOfNulls<Uri>(1) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = target[0]
        if (ok && uri != null) onPhoto(uri)
    }
    return rememberCameraAction {
        val dir = File(ctx.cacheDir, "photos").apply { mkdirs() }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", File(dir, UUID.randomUUID().toString() + ".jpg"))
        target[0] = uri
        take.launch(uri)
    }
}

/** Plein écran caméra qui lit un code-barres (modèle ML Kit embarqué) et le passe à [onCode]. */
@Composable
fun BarcodeScannerDialog(onCode: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scanner = remember { BarcodeScanning.getClient() }
    val controller = remember { LifecycleCameraController(ctx) }
    val done = remember { booleanArrayOf(false) }

    DisposableEffect(Unit) {
        controller.setImageAnalysisAnalyzer(
            ContextCompat.getMainExecutor(ctx),
            MlKitAnalyzer(listOf(scanner), CameraController.COORDINATE_SYSTEM_VIEW_REFERENCED, ContextCompat.getMainExecutor(ctx)) { result ->
                val code = result.getValue(scanner)?.firstOrNull()?.rawValue
                if (!code.isNullOrBlank() && !done[0]) { done[0] = true; onCode(code) }
            },
        )
        controller.bindToLifecycle(owner)
        onDispose { controller.unbind(); scanner.close() }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                AndroidView({ PreviewView(it).apply { this.controller = controller } }, Modifier.fillMaxSize())
                Surface(Modifier.align(Alignment.TopCenter).padding(24.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), shape = MaterialTheme.shapes.medium) {
                    Text("Visez le code-barres", Modifier.padding(12.dp))
                }
                Button(onClick = onDismiss, modifier = Modifier.align(Alignment.BottomCenter).padding(32.dp)) { Text("Annuler") }
            }
        }
    }
}
