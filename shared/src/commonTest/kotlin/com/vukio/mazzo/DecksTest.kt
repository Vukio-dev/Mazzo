package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Building Decks and comparing them with the Collection, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class DecksTest {
    @Test
    fun aNewDeckOpensAndStaysAfterClosingTheApp() = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database)
        mazzo.selectTab(Tab.Decks)

        mazzo.createDeck(" Red Zoro ")

        val deck = decks(mazzo).single()
        assertEquals(OpenDeck(deck.id), mazzo.navigation.value.screen)
        assertEquals("Red Zoro, Standard", decks(mazzo(database)).single().let { "${it.name}, ${it.format}" })
        database.close()
    }

    @Test
    fun aDeckCanBeRenamedButNeverWithoutAName() = mazzoTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        create(mazzo, "nami")

        mazzo.renameDeck(deck, "Pirates ")
        mazzo.renameDeck(deck, " ")
        mazzo.createDeck(" ")

        // By name, whatever the case.
        assertEquals(listOf("nami", "Pirates"), decks(mazzo).map { it.name })
    }

    @Test
    fun deletingAnOpenDeckReturnsToTheList() = mazzoTest { mazzo ->
        create(mazzo, "Nami")
        val deck = create(mazzo, "Zoro")

        mazzo.deleteDeck(deck)

        assertEquals(listOf("Nami"), decks(mazzo).map { it.name })
        assertEquals(Tab.Decks, mazzo.navigation.value.screen)
    }

    @Test
    fun cardsGoToTheirSectionAndTheLeaderDoesNotCountInMain() = mazzoTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        assertEquals("0/50", decks(mazzo).single().counter)

        put(mazzo, deck, "OP01-025" to 4, "OP01-001" to 1, "OP01-016" to 2)

        assertEquals("OP01-001", decks(mazzo).single().leader?.card?.number)
        assertEquals(listOf("OP01-016 x2", "OP01-025 x4"), main(mazzo, deck))
        assertEquals("6/50", decks(mazzo).single().counter)
    }

    @Test
    fun anotherLeaderTakesThePlaceOfTheFirst() = mazzoTest { mazzo ->
        val deck = create(mazzo, "Zoro")

        put(mazzo, deck, "OP01-001" to 2)
        put(mazzo, deck, "OP03-022" to 1)
        assertEquals("OP03-022 x1", decks(mazzo).single().leader?.let { "${it.card.number} x${it.quantity}" })

        mazzo.takeFromDeck(deck, decks(mazzo).single().leader!!.card)
        assertEquals(null, decks(mazzo).single().leader)
    }

    @Test
    fun aCardWithoutCopiesKeepsItsRowUntilThePlayerLeavesTheDeck() = mazzoTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        // More than a Playset, which is never blocked.
        put(mazzo, deck, "OP01-016" to 1, "OP01-025" to 5)

        // One tap more than there are, as when tapping fast.
        val nami = decks(mazzo).single().main.first().card
        repeat(2) { mazzo.takeFromDeck(deck, nami) }
        assertEquals(listOf("OP01-016 x0", "OP01-025 x5"), main(mazzo, deck))

        mazzo.goBack()
        assertEquals(listOf("OP01-025 x5"), main(mazzo, deck))
    }

    @Test
    fun everyPrintingOwnedCountsAndTheRestIsMissing() = mazzoTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-001" to 1, "OP01-016" to 4, "OP01-025" to 2)
        assertEquals(7, decks(mazzo).single().missing)

        own(mazzo, "OP01-016" to 1, "OP01-016_p1" to 2, "OP01-025" to 3)

        assertEquals(
            listOf("OP01-016 owned 3, missing 1", "OP01-025 owned 3, missing 0"),
            decks(mazzo).single().main.map { "${it.card.number} owned ${it.owned}, missing ${it.missing}" },
        )
        // The Leader too.
        assertEquals(2, decks(mazzo).single().missing)
    }

    @Test
    fun aCardNamesTheOtherDecksOnlyWhenThereAreTooFewCopiesForAll() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016" to 3, "OP01-016_p1" to 2, "OP01-025" to 1)
        val red = create(mazzo, "Red")
        val blue = create(mazzo, "Blue")
        put(mazzo, red, "OP01-016" to 3, "OP01-025" to 2)
        put(mazzo, blue, "OP01-016" to 2)
        // Enough Nami for both, and too few Zoro for the only Deck that has it.
        assertEquals(listOf("OP01-016 []", "OP01-025 []"), sharing(mazzo, red))

        put(mazzo, blue, "OP01-016" to 1)
        assertEquals(listOf("OP01-016 [Blue]", "OP01-025 []"), sharing(mazzo, red))
        assertEquals(listOf("OP01-016 [Red]"), sharing(mazzo, blue))

        mazzo.deleteDeck(blue)
        assertEquals(listOf("OP01-016 []", "OP01-025 []"), sharing(mazzo, red))
    }

    @Test
    fun theSearchOfADeckHasEachCardOnceWithItsCopiesInTheDeck() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016_p1" to 1)
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-016" to 2)
        put(mazzo, create(mazzo, "Another"), "OP01-025" to 1)

        suspend fun found(query: String) = mazzo.searchForDeck(deck, query).first()
            .map { "${it.card.number} x${it.quantity}, owned ${it.owned}, ${it.picture?.printing?.id} ${it.alsoIn}" }

        assertEquals(listOf("OP01-016 x2, owned 1, OP01-016 []"), found("nami"))
        // A Card that is not in this Deck does not compete with the others.
        assertEquals(listOf("OP01-025 x0, owned 0, OP01-025 []"), found("op1 25"))
        assertEquals(emptyList(), found(" "))
    }

    private fun TestScope.sharing(mazzo: Mazzo, deck: String) =
        decks(mazzo).single { it.id == deck }.main.map { "${it.card.number} ${it.alsoIn}" }

    private suspend fun TestScope.put(mazzo: Mazzo, deck: String, vararg quantities: Pair<String, Int>) {
        for ((number, quantity) in quantities) {
            val card = mazzo.search(number).first().card
            repeat(quantity) { mazzo.putInDeck(deck, card) }
        }
    }

    private fun TestScope.main(mazzo: Mazzo, deck: String) =
        decks(mazzo).single { it.id == deck }.main.map { "${it.card.number} x${it.quantity}" }

    private fun TestScope.decks(mazzo: Mazzo): List<Deck> {
        runCurrent()
        return mazzo.decks.value!!
    }

    /** Leaves the new Deck open and returns its id. */
    private fun TestScope.create(mazzo: Mazzo, name: String): String {
        mazzo.selectTab(Tab.Decks)
        // A second tap, in case another Deck was open.
        mazzo.selectTab(Tab.Decks)
        mazzo.createDeck(name)
        return decks(mazzo).single { it.name == name }.id
    }
}
