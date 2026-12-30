package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Replacing the Catalogue on the phone, at the app seam, with a simulated server and a controlled clock. */
@OptIn(ExperimentalCoroutinesApi::class)
class CatalogueUpdateTest {
    private var now = Instant.parse("2026-12-23T10:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }

    /** What the server answers, or null without a connection. */
    private var published: String? = null
    private var downloads = 0

    @Test
    fun aNewerCatalogueArrivesAndStaysWithoutAConnection() = updateTest { database ->
        published = catalogue("2026-12-23", newCard)
        val mazzo = open(database)
        assertEquals(listOf("OP99-001"), found(mazzo, "shiki"))

        published = null
        assertEquals(listOf("OP99-001"), found(open(database), "shiki"))
    }

    @Test
    fun theAppChecksWhenItOpensAtMostOnceADay() = updateTest { database ->
        published = catalogue("2026-12-23")
        val mazzo = open(database)
        now += 5.hours
        mazzo.opened()
        open(database)
        assertEquals(1, downloads)

        now += 24.hours
        mazzo.opened()
        runCurrent()
        assertEquals(2, downloads)
    }

    @Test
    fun aCheckWithoutAConnectionDoesNotUseUpTheDay() = updateTest { database ->
        val mazzo = open(database)
        published = catalogue("2026-12-23", newCard)
        mazzo.opened()

        assertEquals(listOf("OP99-001"), found(mazzo, "shiki"))
    }

    @Test
    fun aBadDownloadKeepsTheCurrentCatalogue() = updateTest { database ->
        published = catalogue("2026-12-23", newCard)
        open(database)
        val good = catalogue("2026-12-25")
        val bad = mapOf(
            "an error page" to "<html>",
            "a partial file" to good.dropLast(100),
            "no Printings" to """{"published": "2026-12-25", "cards": [], "printings": []}""",
            "a Printing without its Card" to good.replace(""""number": "OP01-016"""", """"number": "OP01-017""""),
            "an older file" to catalogue("2026-12-22"),
            "a file without a date" to testCatalogue,
        )
        for ((what, file) in bad) {
            published = file
            now += 24.hours
            val before = downloads
            assertEquals(listOf("OP99-001"), found(open(database), "shiki"), what)
            assertEquals(before + 1, downloads, what)
            assertEquals(listOf("OP99-001"), found(open(database), "shiki"), "$what, after closing the app")
        }
    }

    @Test
    fun afterAnAppUpdateTheNewerCatalogueIsUsed() = updateTest { database ->
        published = catalogue("2026-12-23", newCard)
        open(database)
        published = null

        assertEquals(listOf("OP99-001"), found(open(database, shipped = catalogue("2026-12-22")), "shiki"))
        assertEquals(emptyList(), found(open(database, shipped = catalogue("2026-12-24")), "shiki"))
    }

    @Test
    fun anUnknownPrintingShowsItsNumberUntilACheckResolvesIt() = updateTest { database ->
        published = catalogue("2026-12-22")
        val mazzo = open(database)
        own(mazzo, "OP01-016" to 1)
        assertEquals(1, downloads)

        // Such as one that arrives from another device.
        database.copies().changeOwned("en", "OP99-001_p1", 2)
        published = null
        database.copies().changeOwned("en", "OP01-016_p9", 3)
        runCurrent()
        assertEquals(listOf("Nami 4/4: OP01-016 OP01-016_p9", "OP99-001 2: OP99-001_p1"), rows(mazzo))

        // It cannot be added, and it can be corrected like any other.
        assertEquals(emptyList(), found(mazzo, "op99"))
        val copies = mazzo.collection.value!!.last().copiesByPrinting.single()
        mazzo.removeOne(copies)
        mazzo.removeOne(copies)
        runCurrent()
        assertEquals("OP99-001 0: OP99-001_p1", rows(mazzo).last())
        mazzo.undoRemoving(copies)
        runCurrent()

        published = catalogue("2026-12-23", newCard)
        mazzo.opened()
        runCurrent()
        assertEquals("Shiki 1/4: OP99-001_p1", rows(mazzo).last())
    }

    @Test
    fun anUnknownPrintingIsLookedForAtOnceButNotAgainAndAgain() = updateTest { database ->
        published = catalogue("2026-12-22")
        val mazzo = open(database)
        published = catalogue("2026-12-23", newCard)

        database.copies().changeOwned("en", "OP99-001_p1", 1)
        runCurrent()
        assertEquals(listOf("Shiki 1/4: OP99-001_p1"), rows(mazzo))
        assertEquals(2, downloads)

        // The published file lacks this one.
        database.copies().changeOwned("en", "OP99-002", 1)
        runCurrent()
        database.copies().changeOwned("en", "OP99-002", 1)
        mazzo.opened()
        runCurrent()
        assertEquals(3, downloads)
    }

    @Test
    fun anUnknownPrintingIsLookedForAgainAfterABadDownload() = updateTest { database ->
        published = "<html>"
        val mazzo = open(database)
        database.copies().changeOwned("en", "OP99-001_p1", 1)
        runCurrent()

        published = catalogue("2026-12-23", newCard)
        mazzo.opened()
        runCurrent()
        assertEquals(listOf("Shiki 1/4: OP99-001_p1"), rows(mazzo))
    }

    @Test
    fun aCardInViewIsNotCountedAgainWhenItsDataChanges() = updateTest { database ->
        val mazzo = open(database)
        fun see(time: Long) {
            mazzo.read("Bell-mère OP03-053", time)
            runCurrent()
        }
        see(0)
        see(500)
        assertEquals(1, mazzo.tray.value.single().quantity)

        published = catalogue("2026-12-23").replace(""""name": "Bell-mère"""", """"name": "Bellemere"""")
        mazzo.opened()
        runCurrent()
        see(1_000)
        see(1_500)
        assertEquals("Bellemere 1", mazzo.tray.value.single().let { "${it.card.name} ${it.quantity}" })
    }

    @Test
    fun noPrintingIsOfferedOnceEveryOneIsRetired() = updateTest { database ->
        val mazzo = open(database)
        // Without a Printing chosen, as the camera leaves a Card with several.
        database.copies().changeTray("OP01-025", "", "", 1)
        published = catalogue("2026-12-23").replace(
            """OP01-025.png", "retired": false""", """OP01-025.png", "retired": true""",
        )
        mazzo.opened()
        runCurrent()

        mazzo.addTray()
        assertEquals(emptyList(), mazzo.choosing.value?.current?.row?.printings)
        mazzo.stopChoosing()
        runCurrent()
        assertEquals(null, mazzo.tray.value.single().printing)
    }

    @Test
    fun anUnknownPrintingInTheTrayIsShownToo() = updateTest { database ->
        val mazzo = open(database)
        database.copies().changeTray("OP99-001", "en", "OP99-001_p1", 2)
        runCurrent()

        val row = mazzo.tray.value.single()
        assertEquals("OP99-001 OP99-001_p1 2", "${row.card.name} ${row.printing?.id} ${row.total}")
    }

    @Test
    fun copiesOfAPrintingThatIsRetiredStayAndCount() = updateTest { database ->
        val mazzo = open(database)
        own(mazzo, "OP01-016" to 1, "OP01-016_p1" to 2)
        mazzo.enlarge(mazzo.collection.value!!.single().copiesByPrinting.last().printing)

        published = catalogue("2026-12-23").replace(
            """OP01-016_p1.png", "retired": false""", """OP01-016_p1.png", "retired": true""",
        )
        mazzo.opened()
        runCurrent()

        assertEquals(listOf("Nami 3/4: OP01-016 OP01-016_p1"), rows(mazzo))
        assertEquals(listOf("OP01-016"), found(mazzo, "nami"))
        // Still open, with its data changed.
        assertEquals("OP01-016", mazzo.large.value?.previous?.id)
    }

    @Test
    fun aCardOfADeckThatLeavesTheCatalogueStaysAsAProblemUntilItComesBack() = updateTest { database ->
        published = catalogue("2026-12-23", newCard)
        val mazzo = open(database)
        val deck = create(mazzo, "Shiki")
        put(mazzo, deck, "OP01-001" to 1, "OP01-016" to 4, "OP99-001" to 2)
        // Too few Copies for both.
        put(mazzo, create(mazzo, "Another"), "OP99-001" to 4)
        fun shown() = decks(mazzo).single { it.id == deck }

        published = catalogue("2026-12-24")
        now += 24.hours
        mazzo.opened()

        val row = shown().main.last()
        assertEquals("OP99-001 x2, also in []", "${row.card.name} x${row.quantity}, also in ${row.alsoIn}")
        assertEquals("6/50", shown().counter)
        for (format in Format.entries) {
            mazzo.changeFormat(deck, format)
            assertEquals(listOf("OP99-001 Gone"), shown().problems.map { "${it.card?.number} ${it.reason}" }, "$format")
            assertEquals(shown().problems, shown().main.last().problems, "$format")
        }
        // Nobody can get it.
        assertEquals(5, shown().missing)
        assertEquals(listOf("OP01-001", "OP01-016"), shown().toBuy.map { it.card.number })
        assertEquals("1xOP01-001\n4xOP01-016\n2xOP99-001", shown().list)

        published = catalogue("2026-12-25", newCard)
        now += 24.hours
        mazzo.opened()

        assertEquals("Shiki x2", shown().main.last().let { "${it.card.name} x${it.quantity}" })
        assertEquals(listOf("Colour"), shown().problems.map { "${it.reason}" })
        assertEquals(7, shown().missing)
    }

    @Test
    fun aCardThatLeftTheCatalogueCanBeTakenOutOfADeck() = updateTest { database ->
        published = catalogue("2026-12-23", newCard)
        val mazzo = open(database)
        val deck = create(mazzo, "Shiki")
        put(mazzo, deck, "OP01-016" to 1, "OP99-001" to 2)
        published = catalogue("2026-12-24")
        now += 24.hours
        mazzo.opened()
        fun main() = decks(mazzo).single().main.map { "${it.card.number} x${it.quantity}" }

        repeat(2) { mazzo.takeFromDeck(deck, decks(mazzo).single().main.last().card) }

        // Until the player leaves the screen, like any other.
        assertEquals(listOf("OP01-016 x1", "OP99-001 x0"), main())
        assertEquals(emptyList(), decks(mazzo).single().problems)
        mazzo.putInDeck(deck, decks(mazzo).single().main.last().card)
        assertEquals(listOf("OP01-016 x1", "OP99-001 x1"), main())
        mazzo.takeFromDeck(deck, decks(mazzo).single().main.last().card)
        mazzo.goBack()
        assertEquals(listOf("OP01-016 x1"), main())
    }

    @Test
    fun aLeaderThatLeftTheCatalogueStaysTheLeader() = updateTest { database ->
        val newLeader = newCard.copy(first = newCard.first.replace("Character", "Leader"))
        published = catalogue("2026-12-23", newLeader)
        val mazzo = open(database)
        // Its Copy has a stand-in, which does not know that it is a Leader.
        own(mazzo, "OP99-001" to 1)
        val deck = create(mazzo, "Shiki")
        put(mazzo, deck, "OP99-001" to 1, "OP01-016" to 4)
        published = catalogue("2026-12-24")
        now += 24.hours
        mazzo.opened()

        val shown = decks(mazzo).single()
        assertEquals("OP99-001, 4/50", "${shown.leader?.card?.number}, ${shown.counter}")
        // Nothing about colours that nobody knows.
        assertEquals(listOf("OP99-001 Gone"), shown.problems.map { "${it.card?.number} ${it.reason}" })

        mazzo.takeFromDeck(deck, shown.leader!!.card)
        assertEquals(null, decks(mazzo).single().leader)
        put(mazzo, deck, "OP01-001" to 1)
        assertEquals("OP01-001", decks(mazzo).single().leader?.card?.number)
    }

    @Test
    fun aCardThatLeavesIsToldOnceWithItsDecks() = updateTest { database ->
        published = catalogue("2026-12-23", newCard, otherCard)
        val mazzo = open(database)
        val zoro = create(mazzo, "Zoro")
        put(mazzo, zoro, "OP99-001" to 4, "OP99-002" to 1)
        put(mazzo, create(mazzo, "Shiki"), "OP99-001" to 2)

        published = catalogue("2026-12-24", otherCard)
        now += 24.hours
        mazzo.opened()

        assertEquals(listOf("OP99-001: Shiki, Zoro"), told(mazzo))
        // The day's check, and no other for what that file already lacks.
        assertEquals(2, downloads)
        fun inZoro() = decks(mazzo).single { it.id == zoro }.main.map { "${it.card.number} x${it.quantity}" }
        assertEquals(listOf("OP99-001 x4", "OP99-002 x1"), inZoro())

        mazzo.closeGoneNews()
        assertEquals(emptyList(), told(mazzo))
        assertEquals(listOf("OP99-001 x4", "OP99-002 x1"), inZoro())
        val again = open(database)
        assertEquals(emptyList(), told(again))
        // Once for this start of the app.
        assertEquals(3, downloads)

        published = catalogue("2026-12-25")
        now += 24.hours
        again.opened()
        assertEquals(listOf("OP99-002: Zoro"), told(again))
        assertEquals(4, downloads)
    }

    @Test
    fun aCardOfADeckThatThisPhoneDoesNotKnowYetIsLookedForAtOnce() = updateTest { database ->
        published = catalogue("2026-12-22")
        val mazzo = open(database)
        val deck = create(mazzo, "Shiki")
        published = catalogue("2026-12-23", newCard)

        // As a Deck from a phone with a newer Catalogue arrives.
        database.decks().changeCard(deck, Section.Main, "OP99-001", 2)

        assertEquals(emptyList(), told(mazzo))
        assertEquals("Shiki", decks(mazzo).single().main.single().card.name)
        assertEquals(2, downloads)
    }

    @Test
    fun aGoneCardIsOnlyToldAfterAFileThatCouldBeRead() = updateTest { database ->
        published = catalogue("2026-12-22")
        val mazzo = open(database)
        val deck = create(mazzo, "Shiki")
        published = null
        database.decks().changeCard(deck, Section.Main, "OP99-001", 2)
        assertEquals(emptyList(), told(mazzo))

        published = "<html>"
        mazzo.opened()
        assertEquals(emptyList(), told(mazzo))
        assertEquals(2, downloads)

        published = catalogue("2026-12-23")
        mazzo.opened()
        assertEquals(listOf("OP99-001: Shiki"), told(mazzo))
        mazzo.opened()
        runCurrent()
        assertEquals(3, downloads)

        // It comes back while the player has not closed it.
        published = catalogue("2026-12-24", newCard)
        now += 24.hours
        mazzo.opened()
        assertEquals(emptyList(), told(mazzo))
    }

    @Test
    fun anOwnedPrintingThatLeavesIsToldAsInTheCollection() = updateTest { database ->
        published = catalogue("2026-12-23", newCard)
        val mazzo = open(database)
        database.copies().changeOwned("en", "OP99-001_p1", 2)
        // Neither the tray nor a Friend's Copies are in the Collection.
        database.copies().changeTray("OP99-001", "en", "OP99-001", 1)

        published = catalogue("2026-12-24")
        now += 24.hours
        mazzo.opened()

        assertEquals(listOf("OP99-001_p1: Collection"), told(mazzo))
        assertEquals(listOf("OP99-001 2: OP99-001_p1"), rows(mazzo))
        mazzo.closeGoneNews()
        assertEquals(emptyList(), told(open(database)))
        assertEquals(listOf("OP99-001 2: OP99-001_p1"), rows(mazzo))
    }

    @Test
    fun goneCardsAreToldAfterWhatsNew() = updateTest { database ->
        database.versions().noteFirst(SeenVersion("1.0.13"))
        database.decks().create(SavedDeck("deck", "Shiki"), listOf(SavedDeckCard("deck", Section.Main, "OP99-001", 2)))
        published = catalogue("2026-12-23")
        val mazzo = open(database, changelog = listOf(VersionNews("1.1.0", "", ""), VersionNews("1.0.13", "", "")))

        assertEquals(listOf("1.1.0"), mazzo.whatsNew.value.map { it.version })
        assertEquals(emptyList(), told(mazzo))

        mazzo.closeWhatsNew()
        assertEquals(listOf("OP99-001: Shiki"), told(mazzo))
    }

    @Test
    fun goneCardsAreToldAfterTheTerms() = updateTest { database ->
        published = catalogue("2026-12-23")
        val server = SimulatedServer().also { it.requiredTerms = 0 }
        val mazzo = signIn(open(database, server = server.device()), "Ana")
        server.requiredTerms = 1
        mazzo.sync()
        val deck = create(mazzo, "Shiki")
        database.decks().changeCard(deck, Section.Main, "OP99-001", 2)

        assertEquals(1, mazzo.termsToAccept.value)
        assertEquals(emptyList(), told(mazzo))

        mazzo.acceptTerms()
        assertEquals(listOf("OP99-001: Shiki"), told(mazzo))
    }

    private fun updateTest(test: suspend TestScope.(MazzoDatabase) -> Unit) = runTest {
        val database = testDatabase()
        test(database)
        database.close()
    }

    private fun TestScope.told(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.goneNews.value.map { "${it.id}: ${it.decks.joinToString().ifEmpty { "Collection" }}" }
    }

    private fun TestScope.open(
        database: MazzoDatabase,
        shipped: String = testCatalogue,
        server: Server = SimulatedServer().device(),
        changelog: List<VersionNews> = listOf(VersionNews("1.1.0", es = "", en = "")),
    ): Mazzo {
        val mazzo = mazzo(database, parseCatalogue(shipped), clock, server, changelog = changelog) {
            published?.also { downloads++ } ?: error("No connection")
        }
        mazzo.opened()
        runCurrent()
        return mazzo
    }

    private suspend fun TestScope.found(mazzo: Mazzo, query: String): List<String> {
        runCurrent()
        return mazzo.search(query).map { it.printing.id }
    }

    private fun rows(mazzo: Mazzo) = mazzo.collection.value.orEmpty().map { row ->
        "${row.card.name} ${row.total}: ${row.copiesByPrinting.joinToString(" ") { it.printing.id }}"
    }

    /** The test Catalogue as published on [date], perhaps with [more] Cards. */
    private fun catalogue(date: String, vararg more: Pair<String, String>) = testCatalogue
        .replaceFirst("{", """{"published": "$date",""")
        .let { file -> more.fold(file) { all, card -> all.replace(""""cards": [""", """"cards": [${card.first},""") } }
        .let { file -> more.fold(file) { all, card -> all.replace(""""printings": [""", """"printings": [${card.second},""") } }

    private val newCard = Pair(
        """{"number": "OP99-001", "name": "Shiki", "category": "Character", "colors": ["Blue"], "cost": 9, "copyLimit": 4}""",
        listOf("OP99-001" to false, "OP99-001_p1" to true).joinToString { (id, isRetired) ->
            """{"language": "en", "id": "$id", "card": "OP99-001", "product": "NEW", "rarity": "Rare", "picture": "", "retired": $isRetired}"""
        },
    )

    private val otherCard = Pair(
        """{"number": "OP99-002", "name": "Kaido", "category": "Character", "colors": ["Blue"], "cost": 10, "copyLimit": 4}""",
        """{"language": "en", "id": "OP99-002", "card": "OP99-002", "product": "NEW", "rarity": "Rare", "picture": "", "retired": false}""",
    )
}
