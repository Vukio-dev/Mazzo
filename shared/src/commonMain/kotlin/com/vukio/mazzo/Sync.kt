package com.vukio.mazzo

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** The accounts and Collections. Without an answer, every call fails. */
interface Server {
    suspend fun signIn(token: GoogleToken): SignedIn

    /** Forgets the session on this phone. */
    suspend fun signOut()

    suspend fun changeName(player: String, name: String)

    /**
     * Counts the [changes] not counted before and returns what changed after the version [since]. If [isJoining], these
     * are all the Copies on a phone that is not part of the account yet, and an account with Copies refuses them.
     *
     * Fails with [SessionExpired] if [player] is not the one signed in.
     */
    suspend fun sync(player: String, changes: List<PendingChange>, since: Long, isJoining: Boolean): Download
}

/** What Google gives to prove who the player is, with the [nonce] that it was asked for. */
data class GoogleToken(val idToken: String, val nonce: String)

/** The [player] is Mazzo's own id. */
data class SignedIn(val player: String, val googleName: String?)

@Serializable
data class Download(val refused: Boolean, val name: String?, val version: Long, val owned: List<OwnedPrinting>)

class SessionExpired : Exception("The session expired")

enum class SignInResult { Done, Cancelled, Failed, OtherAccount }

/** How the last sync went. [Refused] is when both this phone and the account had Copies, so neither changes. */
enum class SyncState { Synced, Unreachable, Expired, Refused }

/** Keeps the Collection on this phone and the one in the account the same. */
internal class Sync(
    database: MazzoDatabase,
    private val scope: CoroutineScope,
    private val server: Server,
    /** Whether the phone has a connection, starting with how it is now. */
    private val connection: Flow<Boolean>,
) {
    private val dao = database.copies()

    val account = dao.account().stateIn(scope, SharingStarted.Eagerly, null)

    /** Null until the first sync since the app started. */
    val state = MutableStateFlow<SyncState?>(null)

    /** Whether the player is looking at the app. */
    val isInFront = MutableStateFlow(false)

    private val syncing = Mutex()

    init {
        scope.launch {
            isInFront.collectLatest { isInFront ->
                if (!isInFront) return@collectLatest
                // Apart, so that leaving the app does not interrupt it.
                scope.launch { sync() }
                connection.distinctUntilChanged().dropWhile { it }.filter { it }.collect { scope.launch { sync() } }
            }
        }
        scope.launch {
            dao.lastPending().distinctUntilChanged().collectLatest { last ->
                if (last == null) return@collectLatest
                // So that several taps in a row travel together.
                delay(1.seconds)
                scope.launch {
                    // Another sync may have taken them while this one waited.
                    syncing.withLock { if (dao.readPending().isNotEmpty()) exchange() }
                }
            }
        }
    }

    /** Sends the pending changes and downloads what other phones changed. Without an account it does nothing. */
    suspend fun sync() = syncing.withLock { exchange() }

    private suspend fun exchange() {
        val (account, changes) = dao.startSync() ?: return
        state.value = try {
            val download = server.sync(account.player, changes, account.version, isJoining = account.stage == Stage.Joining)
            dao.finishSync(changes, download)
            if (download.refused) SyncState.Refused else SyncState.Synced
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpired) {
            SyncState.Expired
        } catch (_: Exception) {
            // A paused or broken server too. The changes wait for the next sync.
            SyncState.Unreachable
        }
    }

    suspend fun signIn(token: GoogleToken): SignInResult {
        val (player, googleName) = try {
            server.signIn(token)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return SignInResult.Failed
        }
        if (dao.signIn(Account(player, googleName)) != player) {
            server.signOut()
            return SignInResult.OtherAccount
        }
        sync()
        return SignInResult.Done
    }

    /** Says whether it worked, because it needs a connection. */
    suspend fun changeName(name: String): Boolean = syncing.withLock {
        val player = account.value?.player ?: return false
        // Never during a sync, whose answer could bring the old name back.
        try {
            server.changeName(player, name.trim())
            dao.saveName(name.trim())
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}
