package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Reporting a player and learning what came of it, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReportsTest {
    private val server = SimulatedServer()
    private val luis = OtherPlayer("luis", "Luis")

    @Test
    fun aReportReachesTheMaintainerAndChangesNothingBetweenThem() = reportsTest { ana, phoneOfLuis ->
        ana.requestFriend(phoneOfLuis.friends.value!!.code)
        phoneOfLuis.requestFriend(ana.friends.value!!.code)
        ana.refreshFriends()
        val before = ana.friends.value to phoneOfLuis.friends.value

        assertEquals(ReportResult.Done, ana.report(luis, ReportReason.Cheating, " He never gave me the Nami.\n"))

        assertEquals(listOf("ana reports Luis for Cheating: He never gave me the Nami."), server.reports())
        ana.refreshFriends()
        phoneOfLuis.refreshFriends()
        assertEquals(before, ana.friends.value to phoneOfLuis.friends.value)
        open(phoneOfLuis)
        assertEquals(emptyList(), phoneOfLuis.reportOutcomes.value)
    }

    @Test
    fun somethingElseNeedsAText() = reportsTest { ana, _ ->
        assertEquals(listOf(ReportReason.SomethingElse), ReportReason.entries.filter { it.needsText })
        assertEquals(ReportResult.Failed, ana.report(luis, ReportReason.SomethingElse, " "))
        assertEquals(ReportResult.Done, ana.report(luis, ReportReason.SomethingElse, "He sells fake cards"))
    }

    @Test
    fun aSecondOneWaitsForTheReviewOfTheFirst() = reportsTest { ana, _ ->
        ana.report(luis, ReportReason.Harassment, "")
        assertEquals(ReportResult.AlreadyReported, ana.report(luis, ReportReason.Cheating, ""))

        server.closeReports(tookAction = false)
        assertEquals(ReportResult.Done, ana.report(luis, ReportReason.Cheating, ""))
    }

    @Test
    fun thereAreTenADay() = reportsTest { ana, _ ->
        repeat(10) {
            assertEquals(ReportResult.Done, ana.report(luis, ReportReason.Harassment, ""))
            server.closeReports(tookAction = false)
        }
        assertEquals(ReportResult.TooMany, ana.report(luis, ReportReason.Harassment, ""))
    }

    @Test
    fun itNeedsAConnection() = reportsTest { ana, _ ->
        server.isReachable = false
        assertEquals(ReportResult.Failed, ana.report(luis, ReportReason.Harassment, ""))
        assertEquals(emptyList(), server.reports())
    }

    @Test
    fun theOutcomeShowsOnceTheNextTimeThatMazzoOpens() = reportsTest { ana, _ ->
        ana.report(luis, ReportReason.Harassment, "")
        open(ana)
        assertEquals(emptyList(), ana.reportOutcomes.value)

        server.closeReports(tookAction = true)
        ana.sync()
        assertEquals(emptyList(), ana.reportOutcomes.value)
        open(ana)
        assertEquals(listOf(true), ana.reportOutcomes.value.map { it.tookAction })

        ana.closeReportOutcomes()
        runCurrent()
        assertEquals(emptyList(), ana.reportOutcomes.value)
        open(ana)
        assertEquals(emptyList(), ana.reportOutcomes.value)
        // Nor on another phone.
        val database = testDatabase()
        val other = signedIn(database, "Ana", server.device())
        open(other)
        assertEquals(emptyList(), other.reportOutcomes.value)
        database.close()
    }

    @Test
    fun anOutcomeClosedWithoutAConnectionDoesNotComeBackEither() = reportsTest { ana, _ ->
        ana.report(luis, ReportReason.Harassment, "")
        server.closeReports(tookAction = false)
        open(ana)
        server.isReachable = false
        ana.closeReportOutcomes()
        runCurrent()

        server.isReachable = true
        open(ana)

        assertEquals(emptyList(), ana.reportOutcomes.value)
    }

    @Test
    fun anOutcomeIsNotForWhoeverUsesThePhoneNext() = reportsTest { ana, _ ->
        ana.report(luis, ReportReason.Harassment, "")
        server.closeReports(tookAction = true)
        open(ana)

        ana.signOut()
        assertEquals(emptyList(), ana.reportOutcomes.value)
        signIn(ana, "Eva")
        open(ana)
        assertEquals(emptyList(), ana.reportOutcomes.value)
    }

    @Test
    fun aReportStaysWithoutItsReporterAndGoesWithTheReportedPlayer() = reportsTest { ana, phoneOfLuis ->
        ana.report(luis, ReportReason.OffensiveName, "")
        ana.deleteAccount()
        assertEquals(listOf("null reports Luis for OffensiveName: "), server.reports())

        phoneOfLuis.deleteAccount()
        assertEquals(emptyList(), server.reports())
    }

    /** The player opens Mazzo and leaves it. */
    private fun TestScope.open(mazzo: Mazzo) {
        mazzo.opened()
        runCurrent()
        mazzo.closed()
    }

    /** Ana and Luis, each one on their phone. */
    private fun reportsTest(test: suspend TestScope.(ana: Mazzo, luis: Mazzo) -> Unit) = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device()) }
        test(ana, luis)
        databases.forEach { it.close() }
    }
}
