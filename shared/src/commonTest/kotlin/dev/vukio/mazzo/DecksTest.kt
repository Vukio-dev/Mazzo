package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Building Decks and comparing them with the Collection, at the app seam. */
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

        suspend fun found(query: String) = mazzo.searchForDeck(deck, Browsing(query)).first()
            .map { "${it.card.number} x${it.quantity}, owned ${it.owned}, ${it.picture?.printing?.id} ${it.alsoIn}" }

        assertEquals(listOf("OP01-016 x2, owned 1, OP01-016 []"), found("nami"))
        // A Card that is not in this Deck does not compete with the others.
        assertEquals(listOf("OP01-025 x0, owned 0, OP01-025 []"), found("op1 25"))
        assertEquals(emptyList(), found(" "))
    }

    @Test
    fun everyMissingCardIsToBuyWithoutAnAccount() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016" to 1, "OP01-025" to 2)
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-016" to 4, "OP01-025" to 2, "OP01-075" to 1, "OP03-022" to 1)
        mazzo.takeFromDeck(deck, decks(mazzo).single().main.last().card)

        // The Leader first. Neither what the player owns nor what they just took out.
        assertEquals(listOf("OP03-022 x1", "OP01-016 x3"), toBuy(mazzo))
        assertEquals("1x Arlong (OP03-022)\n3x Nami (OP01-016)", decks(mazzo).single().shoppingText)
    }

    @Test
    fun theListForCardmarketHasNoBracketsAndTellsTheTotalsToExpect() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016" to 1)
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-016" to 4, "OP01-075" to 2, "OP03-022" to 1)

        val bought = decks(mazzo).single()
        assertEquals("1x Arlong OP03-022\n3x Nami OP01-016\n2x Mr.1 Daz.Bonez OP01-075", bought.cardmarketText)
        assertEquals("3 Wants - 6 Cards", "${bought.toBuy.size} Wants - ${bought.copiesToBuy} Cards")
    }

    @Test
    fun aDeckIsCopiedWithItsLeaderFirstEvenIfItIsNotLegal() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016" to 1)
        val deck = create(mazzo, "Zoro")
        // Unfinished, over the limit and of another colour.
        put(mazzo, deck, "OP01-016" to 5, "OP01-025" to 2, "OP01-075" to 1)
        assertEquals("5xOP01-016\n2xOP01-025\n1xOP01-075", decks(mazzo).single().list)

        put(mazzo, deck, "OP03-022" to 1)
        mazzo.takeFromDeck(deck, decks(mazzo).single().main.last().card)

        // Whatever the player owns, and not what they just took out.
        assertEquals("1xOP03-022\n5xOP01-016\n2xOP01-025", decks(mazzo).single().list)
    }

    @Test
    fun aCopiedDeckNeverHasAQuantityOfTwoDigits() = mazzoTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-016" to 9, "OP01-025" to 19, "OP01-075" to 10)
        val list = "9xOP01-016\n9xOP01-025\n9xOP01-025\n1xOP01-025\n9xOP01-075\n1xOP01-075"
        assertEquals(list, decks(mazzo).single().list)
    }

    @Test
    fun aDeckIsReadyOnlyWithItsLeaderAllItsCardsAndNoneMissing() = mazzoTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        own(mazzo, "OP01-001" to 1, "OP01-016" to 50)
        fun isReady() = decks(mazzo).single().isReady
        assertEquals(false, isReady())

        put(mazzo, deck, "OP01-016" to 50)
        // Without a Leader.
        assertEquals(false, isReady())
        put(mazzo, deck, "OP01-001" to 1)
        assertEquals(true, isReady())

        mazzo.takeFromDeck(deck, decks(mazzo).single().main.single().card)
        assertEquals(false, isReady())
        put(mazzo, deck, "OP01-025" to 1)
        // Finished, but its OP01-025 is missing.
        assertEquals(false, isReady())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aCardLeavesTheShoppingListOnceItsCopiesAreInTheCollection() = mazzoTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-016" to 4)
        val nami = decks(mazzo).single().toBuy.single()
        // Not the retired one.
        assertEquals(listOf("OP01-016", "OP01-016_p1"), nami.printings.map { it.id })

        mazzo.addBought(nami.printings.last(), 3)
        assertEquals(listOf("OP01-016 x1"), toBuy(mazzo))
        mazzo.addBought(nami.printings.first(), 1)
        assertEquals(emptyList(), toBuy(mazzo))

        mazzo.selectTab(Tab.Collection)
        runCurrent()
        assertEquals(
            listOf("OP01-016 x1", "OP01-016_p1 x3"),
            mazzo.collection.value!!.single().copiesByPrinting.map { "${it.printing.id} x${it.quantity}" },
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun cardsOnTheWayCountAfterTheCopiesForEveryDeckThatLacksThem() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016" to 1)
        // Two Printings of the Card, and more than any one Deck lacks.
        sendOnTheWay(mazzo, "OP01-016" to 1, "OP01-016_p1" to 1)
        val (zoro, other) = listOf("Zoro", "Other").map { name -> create(mazzo, name).also { put(mazzo, it, "OP01-016" to 4) } }

        for (id in listOf(zoro, other)) {
            val deck = decks(mazzo).single { it.id == id }
            val nami = deck.main.single()
            assertEquals(listOf(3, 2, 1), listOf(nami.missing, nami.coming, nami.toBuy))
            assertEquals(listOf("OP01-016 x1", "OP01-016_p1 x1"), nami.onTheWay.map { "${it.printing.id} x${it.quantity}" })
            assertEquals(2, deck.copiesOnTheWay)
            assertEquals("1x Nami (OP01-016)", deck.shoppingText)
            assertEquals("1x Nami OP01-016", deck.cardmarketText)
            assertEquals(listOf(OpenDeckOnTheWay(id), OpenBuy(id)), deck.parts)
        }
        assertEquals(2, mazzo.searchForDeck(zoro, Browsing("nami")).first().single().coming)

        sendOnTheWay(mazzo, "OP01-016" to 5)
        val nami = decks(mazzo).first().main.single()
        assertEquals(listOf(3, 3, 0), listOf(nami.missing, nami.coming, nami.toBuy))
        assertEquals(listOf(OpenDeckOnTheWay(decks(mazzo).first().id)), decks(mazzo).first().parts)
        assertEquals(emptyList(), mazzo.productsToBuy(zoro).first().run { starterDecks + boosters })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aDeckThatOnlyWaitsForCardsIsNotReadyUntilTheyArrive() = mazzoTest { mazzo ->
        val numbers = listOf("OP01-016", "OP01-025", "OP02-024", "OP10-016", "P-001")
        own(mazzo, "OP01-001" to 1, "OP01-075" to 30)
        sendOnTheWay(mazzo, *numbers.map { it to 4 }.toTypedArray())
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-001" to 1, "OP01-075" to 30, *numbers.map { it to 4 }.toTypedArray())
        assertEquals(false, decks(mazzo).single().isReady)
        assertEquals(20, decks(mazzo).single().copiesOnTheWay)

        mazzo.open(OpenDeckOnTheWay(deck))
        mazzo.arriveAll()
        runCurrent()

        assertEquals(true, decks(mazzo).single().isReady)
        // The page of what is on the way has nothing left.
        assertEquals(OpenDeck(deck), mazzo.navigation.value.screen)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aCardMarkedAsOnTheWayLeavesTheShoppingList() = mazzoTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-016" to 4)
        val nami = decks(mazzo).single().toBuy.single()

        mazzo.changeOnTheWay(nami.printings.last(), 4)

        assertEquals(emptyList(), toBuy(mazzo))
        assertEquals(listOf("OP01-016_p1 x4"), onTheWay(mazzo))
        assertEquals(4, decks(mazzo).single().missing)
    }

    private fun TestScope.toBuy(mazzo: Mazzo) = decks(mazzo).single().toBuy.map { "${it.card.number} x${it.missing}" }

    private fun TestScope.sharing(mazzo: Mazzo, deck: String) =
        decks(mazzo).single { it.id == deck }.main.map { "${it.card.number} ${it.alsoIn}" }

    private fun TestScope.main(mazzo: Mazzo, deck: String) =
        decks(mazzo).single { it.id == deck }.main.map { "${it.card.number} x${it.quantity}" }
}
