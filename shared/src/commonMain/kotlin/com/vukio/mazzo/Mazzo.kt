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
import kotlinx.coroutines.flow.combine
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
        emitAll(database.copies().owned().map(catalogue::ownedCards))
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Copies waiting to be added, by card number, which do not count as owned yet. */
    val tray: StateFlow<List<TrayRow>> = flow {
        val catalogue = catalogue.await()
        emitAll(combine(database.copies().tray(), database.copies().owned(), catalogue::trayRows))
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _justAdded = MutableStateFlow<AddedBatch?>(null)

    /** The last tray added, while it can still be undone. */
    val justAdded: StateFlow<AddedBatch?> = _justAdded.asStateFlow()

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

    /** Puts one Copy of [cardPrinting] in the tray. */
    fun putInTray(cardPrinting: CardPrinting) = changeTray(cardPrinting.card, cardPrinting.printing, 1)

    /** Puts one Copy of [card] in the tray. The player chooses its Printing later, unless there is only one. */
    fun putInTray(card: Card) {
        scope.launch {
            val printings = catalogue.await().offered(card)
            if (printings.isNotEmpty()) changeTray(card, printings.singleOrNull(), 1)
        }
    }

    fun addOne(row: TrayRow) = changeTray(row.card, row.printing, 1)

    /** Takes one Copy out of [row], which goes when it has none left. */
    fun removeOne(row: TrayRow) = changeTray(row.card, row.printing, -1)

    private fun changeTray(card: Card, printing: Printing?, change: Int) {
        scope.launch {
            database.copies().changeTray(card.number, printing?.language.orEmpty(), printing?.id.orEmpty(), change)
        }
    }

    /** Adds to [row] the Copies that its Card's Playset still lacks. */
    fun completePlayset(row: TrayRow) {
        scope.launch { database.copies().fillTray(row.toWaitingCopies(), row.cardCopiesInTray + row.lacking) }
    }

    /** Says that [copies] of the Copies in [row] are of [printing]. The others stay as they are. */
    fun choose(row: TrayRow, printing: Printing, copies: Int) {
        scope.launch { database.copies().moveInTray(row.toWaitingCopies(), printing.language, printing.id, copies) }
    }

    /** What "I'm not sure" does. */
    fun chooseOriginal(row: TrayRow, copies: Int) = choose(row, row.printings.first(), copies)

    fun discardTray() {
        scope.launch { database.copies().clearTray() }
    }

    /** Moves the whole tray to the Collection and closes the add screen, if every row has its Printing. */
    fun addTray() {
        scope.launch {
            val added = database.copies().addTrayToOwned()
            // Empty on a second tap, which must not replace what Undo brings back.
            if (added.isEmpty()) return@launch
            _justAdded.value = AddedBatch(added)
            _navigation.update { it.copy(isAdding = false) }
        }
    }

    /** Takes the last tray added out of the Collection and puts it back in the tray. */
    fun undoAdding() {
        val batch = _justAdded.getAndUpdate { null } ?: return
        scope.launch { database.copies().returnToTray(batch.rows) }
    }

    /** The time to undo is over. */
    fun forgetJustAdded() = _justAdded.update { null }
}

/** A tray that was added. Not a data class: two equal ones in a row are still two. */
class AddedBatch(internal val rows: List<WaitingCopies>) {
    val copies = rows.sumOf { it.quantity }
}

private fun TrayRow.toWaitingCopies() =
    WaitingCopies(card.number, printing?.language.orEmpty(), printing?.id.orEmpty(), quantity)

/** The real app, with the player's data in [database] and the Catalogue that the build shipped. */
internal fun openMazzo(database: RoomDatabase.Builder<MazzoDatabase>) =
    Mazzo(database.open(Dispatchers.IO), CoroutineScope(SupervisorJob() + Dispatchers.Default)) {
        parseCatalogue(Res.readBytes("files/catalogue.json").decodeToString())
    }
