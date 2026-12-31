package dev.vukio.mazzo

import androidx.compose.runtime.saveable.listSaver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What the server says: the personal [code] of the player, their [friends], the requests [received] and [sent] that have no
 * answer yet, and those that the player [blocked].
 */
@Serializable
data class Friends(
    val code: String,
    val friends: List<OtherPlayer>,
    val received: List<OtherPlayer>,
    val sent: List<OtherPlayer>,
    val blocked: List<OtherPlayer>,
)

/** A Friend, or someone with a request, a Trade or Blocked. The [player] is Mazzo's own id. */
@Serializable
data class OtherPlayer(val player: String, val name: String)

/** So that Android can restore the one that a dialog is about. */
val otherPlayerSaver = listSaver<OtherPlayer?, String>(
    save = { listOfNotNull(it?.player, it?.name) },
    restore = { if (it.isEmpty()) null else OtherPlayer(it[0], it[1]) },
)

/** The Collection of the Friend with that [player]. */
data class OpenFriend(val player: String) : Screen

/** Those that the player blocked. */
data object OpenBlocked : Screen

/**
 * The [code] of a Friend link or a Community link, which [isWaiting] until the player has signed in and has a name. The
 * [opening] is only there so that the same link opened twice is two, and the second one asks again.
 */
data class OpenedLink(val code: String, val isWaiting: Boolean, private val opening: Opening.Link) {
    val isOfCommunity = code.startsWith("MC-")
}

/** Whose a code is. */
sealed interface FoundPlayer {
    /** No player has it. */
    data object Nobody : FoundPlayer

    data object Unreachable : FoundPlayer

    /** The player tried too many codes that nobody has, and the server answers none for a while. */
    data object TooManyTries : FoundPlayer
}

/** Who has a code and how they are related to the player, as the server says it. */
@Serializable
sealed interface CodeOwner : FoundPlayer {
    /** It is the player's own code. */
    @Serializable
    @SerialName("self")
    data object Self : CodeOwner

    @Serializable
    @SerialName("friend")
    data class AlreadyFriend(val player: OtherPlayer) : CodeOwner

    /** The player already sent them a request. */
    @Serializable
    @SerialName("sent")
    data class Asked(val player: OtherPlayer) : CodeOwner

    /** They already sent the player a request. */
    @Serializable
    @SerialName("received")
    data class HasAsked(val player: OtherPlayer) : CodeOwner

    /** The player blocked them. If it was the other way round, nobody has the code. */
    @Serializable
    @SerialName("blocked")
    data class Blocked(val player: OtherPlayer) : CodeOwner

    /** There is nothing between them yet. */
    @Serializable
    @SerialName("none")
    data class Stranger(val name: String) : CodeOwner
}

enum class RequestResult { Done, Nobody, TooManyTries, Failed }

/** What the player has not answered or seen. */
data class FriendNews(
    /** Those without an answer, seen or not. */
    val requests: Int = 0,
    val newRequests: Int = 0,
    /** Requests of the player that became friendships. */
    val accepted: Int = 0,
    /** Those that wait for the player's answer, seen or not, and the others with something new. */
    val trades: Int = 0,
    /** Those where a Friend did something that the player has not seen. */
    val newTrades: Int = 0,
    /** Requests to join a Community that the player can answer. */
    val joinRequests: Int = 0,
) {
    /** What the badge of the tab says. */
    val badge = requests + trades + joinRequests

    /** Whether there is anything that the player has not seen. */
    val hasUnseen = newRequests + accepted + newTrades > 0
}

/** The code of the player, and how they become Friends with others. Everything needs a connection. */
internal class Friendships(
    scope: CoroutineScope,
    private val account: StateFlow<Account?>,
    private val server: Server,
    private val dao: SyncDao,
    /** The Friends on the phone are no longer those that the server says, or have another name. */
    private val onChanged: () -> Unit,
    private val onPlayerNeeded: (player: String, reason: PlayerNeeded) -> Unit,
) {
    /** What the server last said, and to which player. */
    private val latest = MutableStateFlow<Pair<String, Friends>?>(null)

    /** Null until the server says it, and without an account. */
    val friends = combine(account, latest) { account, latest ->
        latest?.takeIf { (player) -> player == account?.player }?.second
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** So that an older answer never replaces a newer one. */
    private val asking = Mutex()

    /** Says whether [action] worked, and keeps the answer. */
    suspend fun update(action: suspend Server.(player: String) -> Friends): Boolean = request { action(it) } == RequestResult.Done

    /** Like [update], for when there may be nobody with the code. */
    suspend fun request(action: suspend Server.(player: String) -> Friends?): RequestResult = asking.withLock {
        ask(ifFailed = RequestResult.Failed, ifTooMany = RequestResult.TooManyTries) { player ->
            val answer = action(player) ?: return@ask RequestResult.Nobody
            latest.value = player to answer
            dao.saveRequests(player, answer)
            if (dao.readFriends().map { OtherPlayer(it.player, it.name) }.toSet() != answer.friends.toSet()) onChanged()
            RequestResult.Done
        }
    }

    suspend fun report(action: suspend Server.(player: String) -> ReportResult): ReportResult =
        ask(ifFailed = ReportResult.Failed, ifTooMany = ReportResult.Failed, action)

    suspend fun find(code: String): FoundPlayer = ask(ifFailed = FoundPlayer.Unreachable, ifTooMany = FoundPlayer.TooManyTries) { player ->
        findPlayer(player, code) ?: FoundPlayer.Nobody
    }

    suspend fun findCommunity(code: String): CommunitySearch =
        ask(ifFailed = CommunitySearch.Unreachable, ifTooMany = CommunitySearch.TooManyTries) { player ->
            findCommunity(player, code) ?: CommunitySearch.Nobody
        }

    private suspend fun <T> ask(ifFailed: T, ifTooMany: T, action: suspend Server.(player: String) -> T): T {
        val player = account.value?.player ?: return ifFailed
        return try {
            server.action(player)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayerNeeded) {
            onPlayerNeeded(player, e)
            ifFailed
        } catch (_: TooManyTries) {
            ifTooMany
        } catch (_: Exception) {
            ifFailed
        }
    }
}
