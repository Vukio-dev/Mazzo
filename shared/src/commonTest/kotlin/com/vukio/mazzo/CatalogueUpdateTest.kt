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
        mazzo.checkCatalogue()
        open(database)
        assertEquals(1, downloads)

        now += 24.hours
        mazzo.checkCatalogue()
        runCurrent()
        assertEquals(2, downloads)
    }

    @Test
    fun aCheckWithoutAConnectionDoesNotUseUpTheDay() = updateTest { database ->
        val mazzo = open(database)
        published = catalogue("2026-12-23", newCard)
        mazzo.checkCatalogue()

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
        mazzo.checkCatalogue()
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
        mazzo.checkCatalogue()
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
        mazzo.checkCatalogue()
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
        mazzo.checkCatalogue()
        runCurrent()
        see(1_000)
        see(1_500)
        assertEquals("Bellemere 1", mazzo.tray.value.single().let { "${it.card.name} ${it.quantity}" })
    }

    @Test
    fun notBeingSureChangesNothingOnceEveryPrintingIsRetired() = updateTest { database ->
        val mazzo = open(database)
        // Without a Printing chosen, as the camera leaves a Card with several.
        database.copies().changeTray("OP01-025", "", "", 1)
        published = catalogue("2026-12-23").replace(
            """OP01-025.png", "retired": false""", """OP01-025.png", "retired": true""",
        )
        mazzo.checkCatalogue()
        runCurrent()

        mazzo.chooseOriginal(mazzo.tray.value.single(), 1)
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
        mazzo.checkCatalogue()
        runCurrent()

        assertEquals(listOf("Nami 3/4: OP01-016 OP01-016_p1"), rows(mazzo))
        assertEquals(listOf("OP01-016"), found(mazzo, "nami"))
        // Still open, with its data changed.
        assertEquals("OP01-016", mazzo.large.value?.previous?.id)
    }

    private fun updateTest(test: suspend TestScope.(MazzoDatabase) -> Unit) = runTest {
        val database = testDatabase()
        test(database)
        database.close()
    }

    private fun TestScope.open(database: MazzoDatabase, shipped: String = testCatalogue): Mazzo {
        val mazzo = mazzo(database, parseCatalogue(shipped), clock) {
            published?.also { downloads++ } ?: error("No connection")
        }
        mazzo.checkCatalogue()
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

    /** The test Catalogue as published on [date], perhaps with one more Card. */
    private fun catalogue(date: String, more: Pair<String, String>? = null) = testCatalogue
        .replaceFirst("{", """{"published": "$date",""")
        .let { if (more == null) it else it.replace(""""cards": [""", """"cards": [${more.first},""") }
        .let { if (more == null) it else it.replace(""""printings": [""", """"printings": [${more.second},""") }

    private val newCard = Pair(
        """{"number": "OP99-001", "name": "Shiki", "category": "Character", "colors": ["Blue"], "cost": 9, "copyLimit": 4}""",
        listOf("OP99-001" to false, "OP99-001_p1" to true).joinToString { (id, isRetired) ->
            """{"language": "en", "id": "$id", "card": "OP99-001", "product": "NEW", "rarity": "Rare", "picture": "", "retired": $isRetired}"""
        },
    )
}
