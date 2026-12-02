package fr.caisse.cafe

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.caisse.cafe.data.Appearance
import fr.caisse.cafe.data.Badge
import fr.caisse.cafe.data.Client
import fr.caisse.cafe.data.Product
import fr.caisse.cafe.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)

    private val _clients = MutableStateFlow<List<Client>>(emptyList())
    private val _allClients = MutableStateFlow<List<Client>>(emptyList())
    private val _products = MutableStateFlow<List<Product>>(emptyList())
    private val _allProducts = MutableStateFlow<List<Product>>(emptyList())
    private val _overdraft = MutableStateFlow(0L)
    private val _version = MutableStateFlow(0)
    private val _appearance = MutableStateFlow(Appearance())
    private val _badges = MutableStateFlow<List<Badge>>(emptyList())

    /** Comptes actifs (affichés sur la tablette). */
    val clients: StateFlow<List<Client>> = _clients
    /** Tous les comptes, y compris supprimés (pour filtrer l'historique). */
    val allClients: StateFlow<List<Client>> = _allClients
    val products: StateFlow<List<Product>> = _products
    val allProducts: StateFlow<List<Product>> = _allProducts
    val overdraftLimit: StateFlow<Long> = _overdraft
    /** Incrémenté après chaque écriture : sert à recharger historique et bilan. */
    val version: StateFlow<Int> = _version
    /** Nom, icône et fond d'écran de la caisse. */
    val appearance: StateFlow<Appearance> = _appearance
    val badges: StateFlow<List<Badge>> = _badges

    /** Les écritures et la sauvegarde automatique ne se croisent jamais (ex. pas de sauvegarde pendant un import). */
    private val writeLock = Mutex()

    init {
        viewModelScope.launch { reload() }
        // Sauvegarde automatique : vérifiée au lancement puis chaque minute (18 h, ou dès le lancement si 18 h a été manqué).
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val wait = try {
                    if (writeLock.withLock { repo.autoBackupIfDue() }) reload()
                    60_000L
                } catch (e: Exception) {
                    30 * 60_000L // échec (stockage plein…) : nouvel essai dans 30 min, sans remplir le journal
                }
                delay(wait)
            }
        }
    }

    private suspend fun reload() = withContext(Dispatchers.IO) {
        _clients.value = repo.clients()
        _allClients.value = repo.clients(includeInactive = true)
        _products.value = repo.products()
        _allProducts.value = repo.products(includeInactive = true)
        _overdraft.value = repo.overdraftLimit
        _appearance.value = repo.appearance()
        _badges.value = repo.badges()
        _version.update { it + 1 }
    }

    /** Lecture en base (hors thread UI). */
    suspend fun <T> read(block: Repository.() -> T): T = withContext(Dispatchers.IO) { repo.block() }

    /** Écriture en base puis rafraîchissement de l'écran. */
    suspend fun <T> write(block: Repository.() -> T): T {
        val r = writeLock.withLock { read(block) }
        reload()
        return r
    }
}
