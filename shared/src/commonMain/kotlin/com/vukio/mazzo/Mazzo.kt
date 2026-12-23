package com.vukio.mazzo

import androidx.room3.RoomDatabase
import com.vukio.mazzo.resources.Res
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the screens can show and do. Screens and tests both go through this. */
class Mazzo(
    private val database: MazzoDatabase,
    private val scope: CoroutineScope,
    loadCatalogue: suspend () -> Catalogue,
) {
    private val catalogue = scope.async { loadCatalogue() }

    /** The player's Cards by number, or null until they are read from the phone. */
    val collection: StateFlow<List<OwnedCard>?> = flow {
        val catalogue = catalogue.await()
        emitAll(database.owned().all().map(catalogue::ownedCards))
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private val _tray = MutableStateFlow(emptyMap<CardPrinting, Int>())

    /** Copies waiting to be added, which do not count as owned yet. */
    val tray: StateFlow<Map<CardPrinting, Int>> = _tray.asStateFlow()

    private val _navigation = MutableStateFlow(Navigation())
    val navigation: StateFlow<Navigation> = _navigation.asStateFlow()

    /** Goes to where the player was in [tab], or to its first screen if they are already in it. */
    fun selectTab(tab: Tab) = _navigation.update { it.select(tab) }

    /** Opens [screen] inside the current tab. */
    fun open(screen: Screen) = _navigation.update { it.open(screen) }

    /** What the + does. */
    fun startAdding() = _navigation.update { it.copy(isAdding = true) }

    /** Closes the add screen, or else the last screen opened in the current tab. */
    fun goBack() = _navigation.update { it.back() }

    /** The Printings that match a name, a number or both, loosely written. */
    suspend fun search(query: String): List<CardPrinting> =
        withContext(Dispatchers.Default) { catalogue.await().search(query) }

    /** Puts one Copy of [printing] in the tray. */
    fun putInTray(printing: CardPrinting) = _tray.update { it + (printing to (it[printing] ?: 0) + 1) }

    fun discardTray() = _tray.update { emptyMap() }

    /** Moves the whole tray to the Collection and closes the add screen. */
    fun addTray() {
        // Emptied at once, so that a second tap cannot add it twice.
        val added = _tray.getAndUpdate { emptyMap() }
        scope.launch {
            database.owned().add(added.map { (added, quantity) ->
                OwnedPrinting(added.printing.language, added.printing.id, quantity)
            })
        }
        _navigation.update { it.copy(isAdding = false) }
    }
}

/** The real app, with the player's data in [database] and the Catalogue that the build shipped. */
internal fun openMazzo(database: RoomDatabase.Builder<MazzoDatabase>) =
    Mazzo(database.open(Dispatchers.IO), CoroutineScope(SupervisorJob() + Dispatchers.Default)) {
        parseCatalogue(Res.readBytes("files/catalogue.json").decodeToString())
    }
