package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Creating a Deck from a text that another app wrote, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportedDeckTest {
    @Test
    fun aListBecomesANewDeckThatOpensAndStays() = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database)
        put(mazzo, create(mazzo, "Red Zoro"), "OP01-040" to 1)

        val read = ready(mazzo, "1xOP01-001\n4xOP01-016\n2xOP01-025")
        assertEquals("Roronoa Zoro, OP01-001, 6/50", "${read.leader?.name}, ${read.picture?.printing?.id}, ${read.counter}")
        // Nothing is stored until the player says so.
        assertEquals(1, decks(mazzo).size)
        // A second tap creates no other Deck.
        repeat(2) { mazzo.createImported(" Red Zoro ") }

        assertEquals(null, mazzo.importing.value)
        assertEquals(listOf("OP01-040 x1"), content(decks(mazzo).single { it.leader == null }))
        val created = decks(mazzo).single { it.leader != null }
        assertEquals(OpenDeck(created.id), mazzo.navigation.value.screen)
        assertEquals("Red Zoro, Standard", "${created.name}, ${created.format}")
        val expected = listOf("OP01-001 x1", "OP01-016 x4", "OP01-025 x2")
        assertEquals(expected, content(decks(mazzo(database)).single { it.id == created.id }))
        database.close()
    }

    @Test
    fun aLineIsReadHoweverItIsWritten() = mazzoTest { mazzo ->
        val written = listOf(
            "4xOP01-016", "4x OP01-016", "4 OP01-016 Nami", "4 X op01-016", "  4XOp01-016  ", "4xOP01-016_p1", "4 OP01-016_p2 Nami",
            "4xOP01-016 (Nami)",
        )
        for (line in written) assertEquals(listOf("OP01-016 x4"), imported(mazzo, line), line)

        for (ending in listOf("\n", "\r\n", "\r")) {
            assertEquals(listOf("OP01-016 x4", "OP01-025 x2"), imported(mazzo, "4xOP01-016${ending}2xOP01-025$ending"))
        }
    }

    @Test
    fun aLineWithABulletOrTheQuantityAfterTheNumberIsRead() = mazzoTest { mazzo ->
        val written = listOf("- 4x OP01-016", "-4 OP01-016 Nami", "OP01-016 x4", "  op01-016_p1 X4 ", "- OP01-016 x4")
        for (line in written) assertEquals(listOf("OP01-016 x4"), imported(mazzo, line), line)
    }

    @Test
    fun theOtherLinesWithACardNumberAreNamed() = mazzoTest { mazzo ->
        val unread = listOf("OP01-025", "0xOP01-025", "Nami OP01-016", "OP01-016 x0", "P-001 (promo)")
        val read = ready(mazzo, (listOf("Leader", "  ${unread[0]}  ") + unread.drop(1) + "4xOP01-016" + "4xOP01-0251").joinToString("\n"))

        assertEquals(unread, read.unread)
        assertEquals("4/50", read.counter)
    }

    @Test
    fun theTextCanBeEditedAndReadAgain() = mazzoTest { mazzo ->
        val text = "4xOP01-016\nOP01-025"
        val read = ready(mazzo, text)

        mazzo.editDeckText(read.text)
        assertEquals(DeckImport.Editing(text), mazzo.importing.value)

        assertEquals("6/50", ready(mazzo, "$text x2").counter)
        assertEquals(emptyList(), decks(mazzo))
    }

    @Test
    fun anyOtherLineIsIgnored() = mazzoTest { mazzo ->
        val others = listOf(
            "Leader", "", "// 50 cards", "OP01-025", "See you at 18:00", "0xOP01-025", "99999999999xOP01-025", "4xOP01-0251", "4xOP01",
        )
        assertEquals(listOf("OP01-016 x4"), imported(mazzo, (others + "4xOP01-016" + others).joinToString("\n")))
    }

    @Test
    fun theSameCardOnSeveralLinesAddsUp() = mazzoTest { mazzo ->
        assertEquals(
            listOf("OP01-016 x5", "OP01-025 x1"),
            imported(mazzo, "2xOP01-016\n1xOP01-025\n1xOP01-016_p1\n2xop01-016"),
        )
    }

    @Test
    fun anUnfinishedOrIllegalDeckIsImportedAsItIs() = mazzoTest { mazzo ->
        val read = ready(mazzo, "60xOP01-016")
        assertEquals(null, read.leader)
        assertEquals("60/50", read.counter)

        assertEquals(listOf("OP01-016 x60"), imported(mazzo, "60xOP01-016"))
    }

    @Test
    fun onlyTheFirstLeaderStaysWithOneCopy() = mazzoTest { mazzo ->
        val list = "4xOP01-016\n2xOP03-022\n1xOP01-001\n1xOP03-022"

        assertEquals(listOf("Roronoa Zoro"), ready(mazzo, list).otherLeaders.map { it.name })
        assertEquals(listOf("OP01-016 x4", "OP03-022 x1"), imported(mazzo, list))
    }

    @Test
    fun aNewerCatalogueIsLookedForWhenACardIsUnknown() = runTest {
        val database = testDatabase()
        val published = CompletableDeferred<String>()
        val mazzo = mazzo(database, download = { published.await() })

        mazzo.importDeck("4xOP01-016\n4xOP99-001\n2xOP99-002_p1\n1xOP99-002")
        runCurrent()
        assertEquals(DeckImport.LookingForCards, mazzo.importing.value)

        published.complete(
            testCatalogue.replaceFirst("{", """{"published": "2026-12-24",""").replace(
                """"cards": [""",
                """"cards": [{"number": "OP99-001", "name": "Shiki", "category": "Leader", "colors": ["Blue"], "cost": 9, "copyLimit": 1},""",
            ),
        )
        runCurrent()
        val read = assertIs<DeckImport.Ready>(mazzo.importing.value)
        assertEquals("Shiki", read.leader?.name)
        assertEquals(mapOf("OP99-002" to 3), read.unknown)

        mazzo.createImported("Shiki")
        assertEquals(listOf("OP01-016 x4", "OP99-001 x1"), content(decks(mazzo).single()))
        database.close()
    }

    @Test
    fun withoutAConnectionTheUnknownCardsAreLeftOut() = mazzoTest { mazzo ->
        val read = ready(mazzo, "4xOP01-016\n4xOP99-001")

        assertEquals(mapOf("OP99-001" to 4), read.unknown)
        assertEquals("4/50", read.counter)
    }

    /** It stands in for one that a Friend has, and nothing says what it is. */
    @Test
    fun aCardOfWhichOnlyTheNumberIsKnownIsUnknown() = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database)
        database.copies().changeOwned("en", "OP99-001_p1", 1)
        runCurrent()

        assertEquals(mapOf("OP99-001" to 4), ready(mazzo, "4xOP99-001").unknown)
        database.close()
    }

    @Test
    fun closingWhileLookingForCardsImportsNothing() = runTest {
        val database = testDatabase()
        val published = CompletableDeferred<String>()
        val mazzo = mazzo(database, download = { published.await() })
        mazzo.importDeck("4xOP99-001")
        runCurrent()

        mazzo.closeImport()
        published.complete(testCatalogue)
        runCurrent()

        assertEquals(null, mazzo.importing.value)
        database.close()
    }

    @Test
    fun aTextWithoutADeckSaysSo() = mazzoTest { mazzo ->
        val list = "4xOP01-016\n"
        val longest = list + " ".repeat(16_384 - list.length)
        for (text in listOf("", "See you at 18:00 at the shop?", "$longest ")) {
            mazzo.importDeck(text)
            runCurrent()
            // The text stays, cut past what is read, so that the player can correct it.
            assertEquals(DeckImport.Editing(text.take(16_385), DeckImport.Reason.NoDeck), mazzo.importing.value)
        }
        assertEquals("4/50", ready(mazzo, longest).counter)

        mazzo.closeImport()
        assertEquals(null, mazzo.importing.value)
        assertEquals(emptyList(), decks(mazzo))
    }

    @Test
    fun theDeckNeedsAName() = mazzoTest { mazzo ->
        ready(mazzo, "4xOP01-016")
        mazzo.createImported(" ")

        assertIs<DeckImport.Ready>(mazzo.importing.value)
        assertEquals(emptyList(), decks(mazzo))
    }

    @Test
    fun theDeckOpensFromAnyScreenAndATradeHalfFilledInStays() = runTest {
        val database = testDatabase()
        val server = SimulatedServer()
        val mazzo = signedIn(database, "Ana", server.device())
        val otherDatabase = testDatabase()
        val luis = signedIn(otherDatabase, "Luis", server.device())
        mazzo.requestFriend(luis.friends.value!!.code)
        luis.requestFriend(mazzo.friends.value!!.code)
        mazzo.sync()
        runCurrent()
        mazzo.selectTab(Tab.Friends)
        val card = mazzo.search("OP01-016").first()
        mazzo.startTrade(mazzo.friendList.value.single(), card.printing)
        mazzo.startAdding()
        mazzo.enlarge(card.printing)

        ready(mazzo, "4xOP01-016")
        mazzo.createImported("Nami")

        assertEquals(OpenDeck(decks(mazzo).single().id), mazzo.navigation.value.screen)
        assertEquals(false, mazzo.navigation.value.isAdding)
        assertEquals(null, mazzo.large.value)
        mazzo.selectTab(Tab.Friends)
        assertIs<OpenTrade>(mazzo.navigation.value.screen)
        assertEquals(1, mazzo.tradeDraft.value?.received?.size)
        database.close()
        otherDatabase.close()
    }

    private fun TestScope.ready(mazzo: Mazzo, text: String): DeckImport.Ready {
        mazzo.importDeck(text)
        runCurrent()
        return assertIs<DeckImport.Ready>(mazzo.importing.value, text)
    }

    /** What the Deck created from [text] has, by number. */
    private fun TestScope.imported(mazzo: Mazzo, text: String): List<String> {
        ready(mazzo, text)
        mazzo.createImported("Imported")
        val deck = decks(mazzo).single { OpenDeck(it.id) == mazzo.navigation.value.screen }
        mazzo.deleteDeck(deck.id)
        runCurrent()
        return content(deck)
    }

    private fun content(deck: Deck) =
        (deck.leaderRows + deck.main).map { "${it.card.number} x${it.quantity}" }.sorted()
}
