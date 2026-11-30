package fr.caisse.cafe

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import fr.caisse.cafe.data.ADMIN_PIN_LENGTH
import fr.caisse.cafe.data.Client
import fr.caisse.cafe.data.PIN_LENGTH
import fr.caisse.cafe.ui.AdminScreen
import fr.caisse.cafe.ui.CaisseTheme
import fr.caisse.cafe.ui.HomeScreen
import fr.caisse.cafe.ui.OrderScreen
import fr.caisse.cafe.ui.PinDialog

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // La tablette reste allumée sur la caisse.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { CaisseTheme { App(vm) } }
    }
}

private sealed interface Screen {
    data object Home : Screen
    data class Order(val clientId: Long) : Screen
    data object Admin : Screen
}

private sealed interface PinTarget {
    data class ForClient(val client: Client) : PinTarget
    data object ForAdmin : PinTarget
}

@Composable
private fun App(vm: AppViewModel) {
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var pinTarget by remember { mutableStateOf<PinTarget?>(null) }
    val clients by vm.clients.collectAsState()
    val appearance by vm.appearance.collectAsState()

    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

    when (val s = screen) {
        Screen.Home -> HomeScreen(
            clients = clients,
            appearance = appearance,
            onClient = { pinTarget = PinTarget.ForClient(it) },
            onAdmin = { pinTarget = PinTarget.ForAdmin },
        )
        is Screen.Order -> OrderScreen(vm, s.clientId, onExit = { screen = Screen.Home })
        Screen.Admin -> AdminScreen(vm, onExit = { screen = Screen.Home })
    }

    pinTarget?.let { t ->
        PinDialog(
            title = when (t) {
                is PinTarget.ForClient -> t.client.name
                PinTarget.ForAdmin -> "Administration"
            },
            subtitle = when (t) {
                is PinTarget.ForClient -> "Entrez votre code"
                PinTarget.ForAdmin -> "Code administrateur ($ADMIN_PIN_LENGTH chiffres)"
            },
            length = if (t is PinTarget.ForAdmin) ADMIN_PIN_LENGTH else PIN_LENGTH,
            onDismiss = { pinTarget = null },
            initialStatus = {
                vm.read { pinStatus(if (t is PinTarget.ForClient) "client:${t.client.id}" else "admin") }
            },
            check = { pin ->
                vm.read {
                    when (t) {
                        is PinTarget.ForClient -> tryClientPin(t.client.id, pin)
                        PinTarget.ForAdmin -> tryAdminPin(pin)
                    }
                }
            },
            onSuccess = {
                pinTarget = null
                screen = when (t) {
                    is PinTarget.ForClient -> Screen.Order(t.client.id)
                    PinTarget.ForAdmin -> Screen.Admin
                }
            },
        )
    }
}
