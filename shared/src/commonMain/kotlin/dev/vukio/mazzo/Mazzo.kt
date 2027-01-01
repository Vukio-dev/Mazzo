package dev.vukio.mazzo

import androidx.room3.RoomDatabase
import dev.vukio.mazzo.resources.Res
import io.ktor.client.HttpClient
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlin.time.Clock
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Everything the screens can show and do. Screens and tests both go through this. */
class Mazzo(
    private val database: MazzoDatabase,
    private val scope: CoroutineScope,
    /** Gives the text of the published Catalogue, or fails. */
    downloadCatalogue: suspend () -> String,
    /** Gives the text of the published Tournament Decks, or null if there is no file, or fails. */
    private val downloadTournamentDecks: suspend () -> String?,
    /** Gives the text of the published Values, or fails. */
    private val downloadValues: suspend () -> String,
    private val server: Server,
    /** Starting with how it is now. */
    connection: Flow<Connection>,
    /** Null on a phone or in a build without them. */
    private val notifications: Notifications?,
    private val clock: Clock = Clock.System,
    /** Whether Google Play installed Mazzo, and so updates it. */
    private val isFromGooglePlay: Boolean,
    /** What each version brings, newest first. The first one is this version. */
    loadChangelog: suspend () -> List<VersionNews>,
    loadShippedCatalogue: suspend () -> Catalogue,
) {
    private val connectionReturns = connection.returns()
    private val latestCatalogue = LatestCatalogue(database, scope, loadShippedCatalogue, downloadCatalogue, clock)
    private val catalogue = latestCatalogue.shown

    // shortcut: a rule that starts while the app is in front waits until it comes back there. Use a timer if that matters.
    /** Decides which Deck rules apply. */
    private val now = MutableStateFlow(clock.now())

    // The answers to requests arrive with a sync, so that the player notices them from any screen.
    private val sync = Sync(database, scope, server, connection, clock, notifications, onSynced = { scope.launch { refreshFriends() } })

    /** Two for a moment when a shortcut starts the activity again, because Android stops the old one after starting the new one. */
    private var activitiesInFront = 0

    /**
     * The app came to the front. Applies the Deck rules of the day, syncs, and looks for a newer Catalogue at most once a
     * day.
     */
    fun opened() {
        now.value = clock.now()
        activitiesInFront++
        sync.isInFront.value = true
        scope.launch { latestCatalogue.check(isOpening = true) }
        scope.launch { downloadNotices() }
        scope.launch { downloadTodaysValues() }
        scope.launch { sync.downloadReportOutcomes() }
        registerOrRemovePhone()
    }

    /** The app is no longer in front. */
    fun closed() {
        activitiesInFront--
        sync.isInFront.value = activitiesInFront > 0
        // shortcut: changing the theme or the language also recreates the activity, so it counts as a normal opening too.
        if (activitiesInFront == 0) hasNormalOpening.value = true
    }

    private val changelog = MutableStateFlow(emptyList<VersionNews>())
    private val isAskingWhatsNew = MutableStateFlow(false)

    /** False from when something other than its icon opens Mazzo until it is no longer in front. */
    private val hasNormalOpening = MutableStateFlow(true)

    /**
     * The versions to tell the player about, newest first: those missed since the last one seen, or all if they ask. The terms
     * of use go first.
     */
    val whatsNew: StateFlow<List<VersionNews>> = combine(
        changelog, database.versions().seen(), isAskingWhatsNew, hasNormalOpening, sync.hasNoTermsPending,
    ) { changelog, seen, isAsking, hasNormalOpening, hasNoTermsPending ->
        when {
            isAsking -> changelog
            seen == null || !hasNormalOpening || !hasNoTermsPending -> emptyList()
            else -> changelog.takeWhile { it.version != seen }
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Whether nothing that goes before the news of the Catalogue is showing. */
    private val isCatalogueNewsTurn =
        combine(whatsNew, sync.hasNoTermsPending) { news, hasNoTermsPending -> news.isEmpty() && hasNoTermsPending }

    /**
     * The Cards of the player's Decks and the Printings of their Collection that Mazzo no longer has, by number, until
     * [closeGoneNews]. The terms of use and What's new go first.
     */
    val goneNews: StateFlow<List<GoneNews>> = combine(
        latestCatalogue.gone,
        combine(database.copies().owned(), database.copies().onTheWay()) { owned, onTheWay ->
            (owned.filter { it.quantity > 0 }.map { it.identity } + onTheWay.map { it.identity }).distinct()
        },
        database.decks().decks(), database.versions().closedGone(),
        isCatalogueNewsTurn,
    ) { gone, owned, decks, closed, isItsTurn ->
        if (!isItsTurn) return@combine emptyList()
        val inDecks = decks.flatMap { (deck, cards) ->
            cards.filter { it.quantity > 0 && it.card in gone.cards }.map { it.card }.toSet().map { it to deck.name }
        }.groupBy({ it.first }, { it.second }).map { (number, names) -> GoneNews("", number, names) }
        val inCollection = owned.filter { it in gone.printings }.map { GoneNews(it.language, it.id, emptyList()) }
        (inDecks + inCollection).filter { ClosedGone(it.language, it.id) !in closed }.sortedBy { it.id }
    }.combine(catalogue) { news, catalogue ->
        news.map { it.copy(printing = catalogue.printing(PrintingId(it.language, it.id))) }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The player has seen them, and this phone does not tell them again. */
    fun closeGoneNews() {
        val seen = goneNews.value.map { ClosedGone(it.language, it.id) }
        scope.launch { database.versions().close(seen) }
    }

    /**
     * The Unreleased cards of the player that were published as another Card, until [closeTurnedNews]. [goneNews] goes
     * first.
     */
    val turnedNews: StateFlow<List<TurnedNews>> = combine(
        database.catalogue().turned(), catalogue, goneNews, isCatalogueNewsTurn,
    ) { turned, catalogue, gone, isItsTurn ->
        if (!isItsTurn || gone.isNotEmpty()) return@combine emptyList()
        // Without those that left Mazzo since.
        turned.mapNotNull { old ->
            catalogue.card(old.number)?.takeUnless { it.isGone }?.let { TurnedNews(old.number, old.name, it.name) }
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The player has seen them, and this phone does not tell them again. */
    fun closeTurnedNews() {
        val seen = turnedNews.value.map { it.number }
        scope.launch { database.catalogue().closeTurned(seen) }
    }

    init {
        scope.launch {
            val all = loadChangelog()
            database.versions().noteFirst(SeenVersion(all.first().version))
            changelog.value = all
        }
    }

    /** Shows what every version brought. */
    fun showWhatsNew() {
        isAskingWhatsNew.value = true
    }

    fun closeWhatsNew() {
        isAskingWhatsNew.value = false
        val newest = changelog.value.firstOrNull() ?: return
        scope.launch { database.versions().see(SeenVersion(newest.version)) }
    }

    /** Null without a connection. */
    private val notices = MutableStateFlow<Notices?>(null)

    /** Those with "Update" that the player closed, which return when Mazzo opens from scratch. */
    private val closedForNow = MutableStateFlow(emptySet<Long>())

    // shortcut: a Notice that ends while the app is in front stays until it comes back there. Use a timer if that matters.
    private suspend fun downloadNotices() {
        notices.value = try {
            server.notices()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** What the maintainer tells the player at the top of the first screen, or null if there is nothing. */
    val notice: StateFlow<Notice?> = combine(
        notices, changelog, database.versions().closedNotices(), closedForNow,
    ) { notices, changelog, closed, closedForNow ->
        val installed = changelog.firstOrNull()?.version ?: return@combine null
        notices?.notices?.firstOrNull { it.isFor(installed) && it.id !in if (it.hasUpdate) closedForNow else closed }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    fun closeNotice(notice: Notice) {
        if (notice.hasUpdate) closedForNow.update { it + notice.id }
        else scope.launch { database.versions().close(ClosedNotice(notice.id)) }
    }

    /** A version newer than this one to tell the player about, or null if there is none. Google Play updates its own. */
    val newVersion: StateFlow<String?> = combine(
        notices, changelog, database.versions().closedVersion(), notice,
    ) { notices, changelog, closed, notice ->
        val installed = changelog.firstOrNull()?.version ?: return@combine null
        notices?.latestVersion?.takeIf {
            !isFromGooglePlay && notice?.hasUpdate != true && it != closed && compareVersions(it, installed) > 0
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Says nothing more about new versions until one after [version]. */
    fun closeNewVersion(version: String) {
        scope.launch { database.versions().close(ClosedVersion(version)) }
    }

    /** Where the player gets the latest version, which is where they got this one. */
    val updateAddress =
        if (isFromGooglePlay) "https://play.google.com/store/apps/details?id=dev.vukio.mazzo"
        else "https://github.com/Vukio-dev/Mazzo/releases/latest"

    /** The account of the player, or null without one. */
    val account: StateFlow<Account?> = sync.account

    /** How the last sync went, or null if there was none since the app started. */
    val syncState: StateFlow<SyncState?> = sync.state.asStateFlow()

    /** What pulling to refresh does. Returns when it is over. */
    suspend fun sync() = scope.launch { sync.sync() }.join()

    /** Whether the player signed in, or did something that notifications can follow, since the app started. */
    private val expectsNotifications = MutableStateFlow(false)

    /** Signs in with the token that [askGoogle] returns, or null if the player cancels. */
    suspend fun signIn(askGoogle: suspend () -> GoogleToken?): SignInResult {
        val token = try {
            askGoogle() ?: return SignInResult.Cancelled
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return SignInResult.Failed
        }
        // Before it ends, so that it never undoes what [changeName] does meanwhile.
        expectsNotifications.value = true
        // Outside the caller's scope, so that rotating the phone does not leave it half done.
        return scope.async { sync.signIn(token).also { if (it == SignInResult.Done) registerOrRemovePhone() } }.await()
    }

    /** Whether there is any reason to ask the player to allow notifications. */
    val hasNotifications = notifications != null

    /** So that deleting the id of this phone, which takes a while, never takes away one asked for meanwhile. */
    private val registering = Mutex()

    /**
     * Asks for the id of this phone, which [registerPhone] sends, if someone is signed in, accepted the terms and allows
     * notifications. If they do not allow them, the server stops sending. Every time that the app opens, because the id can
     * change, the server forgets those that fail, and the player can turn them off outside the app.
     */
    fun registerOrRemovePhone() {
        if (notifications == null) return
        scope.launch {
            registering.withLock {
                if (!notifications.areAllowed) {
                    sync.removePhone()
                    // For a phone that the server has from an earlier sign-in, which it forgets once Firebase does not know the id.
                    notifications.unregister()
                } else if (sync.hasAcceptedTerms()) {
                    notifications.register()
                }
            }
        }
    }

    /** Lets the server send pushes to this phone, by its [id]. Returns when it is over, as Android may close the app then. */
    suspend fun registerPhone(id: String) = sync.registerPhone(id)

    /**
     * Shows what a push says, or syncs to bring it if the player is looking at the app. Nothing if it is for an account that
     * left this phone or it comes from a newer server.
     */
    suspend fun receive(push: Map<String, String>) {
        val account = database.sync().readAccount() ?: return
        if (push["signIn"] != account.signIn) return
        val kind = PushKind.entries.find { it.name == push["kind"] } ?: return
        // A sync brings no Report.
        if (sync.isInFront.value && kind != PushKind.Report) return sync()
        if (notifications == null) return
        val name = push["name"].orEmpty()
        val id = push["id"]
        val tag = when {
            // A server from before 1.1.0 sends no id. Then, and about Friends, there is one for each kind and player.
            id == null -> "$kind $name"
            // One for each Trade, with its latest news.
            kind.part == FriendsPart.Trades -> "trade $id"
            else -> "$kind $id"
        }
        notifications.show(tag, kind, name, push["community"].orEmpty(), isRepeated = notifications.shown(tag) == kind)
        // A sign-out meanwhile may have cleared them just before. Waiting for its turn could take as long as a slow sync.
        if (database.sync().readAccount()?.signIn != account.signIn) notifications.clear(setOf(kind))
    }

    /** What to show when both the phone and the account have data, or null when there is nothing to choose. */
    val joinChoice: StateFlow<JoinChoice?> = sync.joinChoice

    /** Whether the account was deleted on another phone and the player has yet to say what stays on this one. */
    val isAccountDeleted: StateFlow<Boolean> = sync.isAccountDeleted

    /** Leaves the phone without an account, with its Copies and Decks. */
    fun keepAfterDeletion() {
        scope.launch { sync.closeDeletedAccount(isKeeping = true) }
    }

    /** Removes the Copies and Decks, and the tray, as signing out does. */
    fun removeAfterDeletion() {
        leaveNothingToUndo()
        scope.launch { sync.closeDeletedAccount(isKeeping = false) }
    }

    /** Adds the Copies and Decks on this phone to those in the account. */
    fun addToAccount() {
        scope.launch { sync.join(isAdding = true) }
    }

    /** Deletes the Copies and Decks on this phone and brings those in the account. */
    fun keepOnlyAccount() {
        leaveNothingToUndo()
        scope.launch { sync.join(isAdding = false) }
    }

    /**
     * The version of the terms of use that the player has to accept before anything else, or null if there is none. Without a
     * connection there is none either.
     */
    val termsToAccept: StateFlow<Int?> = sync.termsToAccept

    /** Accepts the terms, and uploads what waited for it. If it fails without a connection, they wait for the next one. */
    suspend fun acceptTerms() = scope.launch {
        if (termsToAccept.value == null) return@launch
        sync.acceptTerms()
        registerOrRemovePhone()
    }.join()

    /** Leaves the phone as it was before signing in, with its Copies and Decks. Nothing if it is part of the account already. */
    fun cancelSignIn() {
        scope.launch { sync.cancelSignIn() }
    }

    /** Whether signing out now would lose changes that have not reached the account. */
    val hasUnsyncedChanges: StateFlow<Boolean> = sync.hasUnsyncedChanges

    /**
     * Signs out, and removes the player's data from this phone, tray included, unless it never became part of the account.
     * Cancelling works while it waits for a sync to end.
     */
    suspend fun signOut() {
        leaveNothingToUndo()
        sync.signOut()
    }

    /**
     * Deletes the account for good, and removes the player's data from this phone, tray included, unless it never became part
     * of the account. False if it failed, because it needs a connection. Leaving the screen does not stop it.
     */
    suspend fun deleteAccount(): Boolean = scope.async {
        sync.deleteAccount().also { if (it) leaveNothingToUndo() }
    }.await()

    /** For when what undoing would change is no longer on the phone. */
    private fun leaveNothingToUndo() {
        forgetJustEmptied()
        corrected.value = emptyMap()
    }

    /** Changes the name that other players see. False if it failed, because it needs a connection. */
    suspend fun changeName(name: String): NameResult = scope.async {
        // Choosing the first name is no reason to ask for notifications. Before the call, which saves the name before it returns.
        if (account.value?.name == null) expectsNotifications.value = false
        sync.changeName(name)
    }.await()

    private val friendships = Friendships(
        scope, sync.account, server, database.sync(), onChanged = { scope.launch { sync.sync() } }, onPlayerNeeded = sync::stop,
    )

    /** The Friends on this phone by name, also without a connection. Their Collections are as each one was last downloaded. */
    val friendList: StateFlow<List<Friend>> = database.friends().friends().stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _friendBrowsing = MutableStateFlow(Browsing())

    /** What the player looks for in the Friend's Collection or the member's Spares that are open. */
    val friendBrowsing: StateFlow<Browsing> = _friendBrowsing.asStateFlow()

    /** Opens the Collection of [friend] over whatever is open, with nothing filtered but [card], if any. */
    fun openFriend(friend: Friend, card: Card? = null) {
        _friendBrowsing.value = Browsing(text = card?.number.orEmpty())
        closeLarge()
        closeImport()
        if (askForName()) return
        val screen = OpenFriend(friend.player)
        navigate { now -> now.copy(isAdding = false, isNamingDeck = false).let { if (it.screen == screen) it else it.open(screen) } }
    }

    fun browseFriend(browsing: Browsing) {
        _friendBrowsing.value = browsing
    }

    /** The Cards of the Friend with that [player] that match [friendBrowsing]. */
    fun friendCollection(player: String): Flow<List<OwnedCard>> = combine(
        catalogue, database.friends().ownedBy(player), database.friends().keptBy(player), database.copies().owned(),
        combine(_friendBrowsing, recentValues, ::Pair),
    ) { catalogue, ofFriend, kept, owned, (browsing, values) ->
        values.sorted(catalogue.browseFriend(ofFriend, kept, owned, browsing), browsing.order)
    }.flowOn(Dispatchers.Default)

    /** How many Cards each Friend has that the player still needs, by [Friend.player]: as many as that filter shows. */
    val neededFromFriends: Flow<Map<String, Int>> =
        combine(catalogue, database.friends().friendsWithCopies(), database.copies().owned()) { catalogue, friends, owned ->
            friends.associate { (friend, copies) ->
                val ofFriend = copies.map { OwnedPrinting(it.language, it.printing, it.quantity) }
                friend.player to catalogue.browseFriend(ofFriend, emptyList(), owned, Browsing(playset = PlaysetFilter.Incomplete)).size
            }
        }.flowOn(Dispatchers.Default)

    /** The Traits and Sets in the Collection of the Friend with that [player]. */
    fun friendFilters(player: String): Flow<List<FilterOption>> = filtersOf(database.friends().ownedBy(player))

    /** The player's code and requests, or null until [refreshFriends] brings them. To show the Friends there is [friendList]. */
    val friends: StateFlow<Friends?> = friendships.friends

    /** What to tell the player about their Friends, also without a connection. */
    val friendNews: StateFlow<FriendNews> = combine(
        database.sync().requests(), database.trades().tradesToCount(), database.trades().unseenTrades(),
        database.communities().communities(),
    ) { requests, trades, newTrades, communities ->
        val unseen = requests.filter { it.isUnseen }
        FriendNews(
            requests = requests.count { it.state == RequestState.Received },
            newRequests = unseen.count { it.state == RequestState.Received },
            accepted = unseen.count { it.state == RequestState.Accepted },
            trades = trades,
            newTrades = newTrades,
            joinRequests = communities.sumOf { it.requests.size },
        )
    }.stateIn(scope, SharingStarted.Eagerly, FriendNews())

    /** The player is looking at their Friends and requests. */
    fun seeRequests() {
        clearNotifications(FriendsPart.Friends)
        scope.launch { database.sync().seeRequests() }
    }

    /** The player is looking at the history of Trades. */
    fun seeTrades() {
        clearNotifications(FriendsPart.Trades)
        scope.launch { database.trades().seeTrades() }
    }

    /** The player is looking at their Communities. */
    fun seeCommunities() = clearNotifications(FriendsPart.Communities)

    private fun clearNotifications(part: FriendsPart) {
        notifications?.clear(PushKind.entries.filter { it.part == part }.toSet())
    }

    /** Asks for [friends] again. Everything about Friends needs a connection, and false means that it failed. */
    suspend fun refreshFriends(): Boolean = updateFriends { friends(it) }

    /** Whose [code] it is, which the player may have written loosely. */
    suspend fun findPlayer(code: String): FoundPlayer = friendships.find(friendCodeIn(code)).also { found ->
        // They accepted since the last time that the phone asked, so their Collection is not on it yet.
        if (found is CodeOwner.AlreadyFriend && friendList.value.none { it.player == found.player.player }) scope.launch { refreshFriends() }
    }

    // Forgotten when the app closes.
    private val openedLink = MutableStateFlow<Opening.Link?>(null)

    /** The Friend link or Community link that the player opened, until [closeLink], or null. */
    val link: StateFlow<OpenedLink?> =
        combine(openedLink, database.sync().account(), sync.account, sync.state) { link, saved, account, state ->
            // While the app opens, the account may not have been read yet.
            if (link?.code == null || saved?.player != account?.player) return@combine null
            OpenedLink(link.code, isWaiting = account?.canHaveFriends != true || state.needsPlayer, link)
        }.stateIn(scope, SharingStarted.Eagerly, null)

    /** The player has answered what the link asks, or does not want to. */
    fun closeLink() {
        openedLink.value = null
    }

    /** Asks the player with that [code]. They become Friends at once if the other one had asked too. */
    suspend fun requestFriend(code: String): RequestResult =
        scope.async { friendships.request { requestFriend(it, friendCodeIn(code)) }.also(::expectAnswer) }.await()

    /** Asks a [member] of a Community of the player without their code. It is [RequestResult.Nobody] if they share none any more. */
    suspend fun requestFriend(member: OtherPlayer): RequestResult =
        scope.async { friendships.request { requestMember(it, member.player) }.also(::expectAnswer) }.await()

    private fun expectAnswer(result: RequestResult) {
        if (result == RequestResult.Done) expectsNotifications.value = true
    }

    suspend fun acceptRequest(from: OtherPlayer): Boolean =
        updateFriends { player -> acceptRequest(player, from.player).also { expectsNotifications.value = true } }

    /** The other player is not told. */
    suspend fun declineRequest(from: OtherPlayer): Boolean = updateFriends { declineRequest(it, from.player) }

    suspend fun cancelRequest(to: OtherPlayer): Boolean = updateFriends { cancelRequest(it, to.player) }

    /**
     * Takes effect on the server at once, and the sync that follows removes the Collection of [friend] and the Trades with
     * them that waited for an answer. They are not told.
     */
    suspend fun endFriendship(friend: Friend): Boolean = updateFriends { endFriendship(it, friend.player) }

    /**
     * From now on neither of the two sees, finds or sends anything to the other, who is not told. It also does what
     * [endFriendship] does, and removes the requests between them.
     */
    suspend fun block(other: OtherPlayer): Boolean = updateBlocked { blockPlayer(it, other.player) }

    /** As [block], but first expels the [other] player from the [communities], and does not block them if that does not work. */
    suspend fun expelAndBlock(other: OtherPlayer, communities: List<Community>): CommunityResult = scope.async {
        for (community in communities) {
            val result = changeCommunities { expelMember(it, community.id, other.player) }
            if (result != CommunityResult.Done) return@async result
        }
        if (block(other)) CommunityResult.Done else CommunityResult.Failed
    }.await()

    /** What blocking removed does not come back. */
    suspend fun unblock(other: OtherPlayer): Boolean = updateBlocked { unblockPlayer(it, other.player) }

    /** The Communities change too: who shows in them, what they offer and who asks to join. */
    private suspend fun updateBlocked(ask: suspend Server.(player: String) -> Friends) =
        updateFriends(ask).also { if (it) scope.launch { sync.sync() } }

    /**
     * Tells the maintainer that the [other] player goes against the terms of use, with a [text] that some reasons need. It
     * changes nothing between the two, and the other one is not told.
     */
    suspend fun report(other: OtherPlayer, reason: ReportReason, text: String): ReportResult =
        scope.async { friendships.report { reportPlayer(it, other.player, reason, text.trim()) } }.await()

    /** As [report], about the Community with that [id], where nobody is told. */
    suspend fun reportCommunity(id: String, reason: ReportReason, text: String): ReportResult =
        scope.async { friendships.report { reportCommunity(it, id, reason, text.trim()) } }.await()

    /** What came of the player's Reports, each time that Mazzo opens until [closeReportOutcomes]. */
    val reportOutcomes: StateFlow<List<ReportOutcome>> = sync.reportOutcomes.asStateFlow()

    /** The player has seen them, and no phone of theirs shows them again. */
    fun closeReportOutcomes() {
        scope.launch { sync.closeReportOutcomes() }
    }

    /** Shows those that the player blocked. */
    fun openBlocked() = open(OpenBlocked)

    /** Gives the player another code. The old one stops working, and nothing else changes. */
    suspend fun replaceCode(): Boolean = updateFriends { replaceCode(it) }

    /** Outside the caller's scope, so that rotating the phone does not lose the answer. */
    private suspend fun updateFriends(ask: suspend Server.(player: String) -> Friends) =
        scope.async { friendships.update(ask) }.await()

    /** Those of the player and those that they asked to join, as last downloaded, or null until they are read from the phone. */
    val communities: StateFlow<Communities?> =
        database.communities().communities().map { it.toCommunities() }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Those whose Spares the player sees, by [SavedMember.player], as last downloaded. */
    private val members: Flow<Map<String, MemberWithSpares>> =
        database.communities().members().map { all -> all.associateBy { it.member.player } }

    /**
     * How many Spares each member of the player's Communities offers, by [CommunityMember.player], with the player and the Friends.
     * Whoever may not show theirs is not there.
     */
    val sparesOffered: Flow<Map<String, Int>> = combine(
        catalogue, members, database.friends().friendsWithCopies(), combine(database.copies().owned(), database.copies().kept(), ::Pair), account,
    ) { catalogue, members, friends, (owned, kept), account ->
        members.mapValues { it.value.offered } +
            friends.associate { (friend, copies, marks) ->
                val ofFriend = copies.map { OwnedPrinting(it.language, it.printing, it.quantity) }
                friend.player to catalogue.sparesToGive(ofFriend, marks.map { it.identity })
            } + listOfNotNull(account?.let { it.player to catalogue.sparesToGive(owned, kept) })
    }.flowOn(Dispatchers.Default)

    /** Opens the Spares of a [member] with nothing filtered, or the whole Collection if they are a Friend. */
    fun openMember(member: CommunityMember) {
        friendList.value.find { it.player == member.player }?.let { return openFriend(it) }
        _friendBrowsing.value = Browsing()
        open(OpenMember(member.player))
    }

    /** The Cards that the member with that [player] offers and match [friendBrowsing]. */
    fun memberSpares(player: String): Flow<List<OwnedCard>> = combine(
        catalogue, sparesOf(player), database.copies().owned(), combine(_friendBrowsing, recentValues, ::Pair),
    ) { catalogue, spares, owned, (browsing, values) ->
        values.sorted(catalogue.browseSpares(spares, owned, browsing), browsing.order)
    }.flowOn(Dispatchers.Default)

    /** When this phone last downloaded the Spares of the member with that [player], or null if it has none. */
    fun sparesUpdated(player: String): Flow<Long?> = database.communities().member(player).map { it?.member?.updated }

    /** The Traits and Sets in the Spares of the member with that [player]. */
    fun memberFilters(player: String): Flow<List<FilterOption>> =
        filtersOf(sparesOf(player).map { all -> all.map { OwnedPrinting(it.language, it.printing, it.most) } })

    private fun sparesOf(player: String) = database.communities().member(player).map { it?.spares.orEmpty() }

    /** The Community with that [code], which the player may have written loosely. */
    suspend fun findCommunity(code: String): CommunitySearch = friendships.findCommunity(communityCodeIn(code))

    // All of these need a connection, and then sync.

    /** Trying again with the same [id] after a lost answer creates no other one. */
    suspend fun createCommunity(id: String, name: String) = changeCommunities { createCommunity(it, id, name.trim()) }

    /** Whoever runs the Community with that [code] has to accept, and until then nobody there sees more than the name and the Avatar. */
    suspend fun askToJoin(code: String) = changeCommunities { player ->
        val result = askToJoin(player, communityCodeIn(code)) ?: CommunityResult.Nobody
        result.also { if (it == CommunityResult.Done) expectsNotifications.value = true }
    }

    suspend fun cancelJoinRequest(community: AskedCommunity) = changeCommunities {
        cancelJoinRequest(it, community.id)
        CommunityResult.Done
    }

    /** Declining is not told to the [other] player, who can ask again. */
    suspend fun answerJoinRequest(community: Community, other: OtherPlayer, isAccepting: Boolean) =
        changeCommunities { answerJoinRequest(it, community.id, other.player, isAccepting) }

    /** If the player is its Owner, it passes to [Community.nextOwner]. Without one, it is deleted. */
    suspend fun leaveCommunity(community: Community) = changeCommunities(leaving = community) {
        leaveCommunity(it, community.id)
        CommunityResult.Done
    }

    // For its Owner and its Admins, who can do nothing of this to the Owner.

    /** They are told that they are no longer in it, without who or why, and can ask to join again. */
    suspend fun expel(community: Community, member: CommunityMember) = changeCommunities { expelMember(it, community.id, member.player) }

    suspend fun setAdmin(community: Community, member: CommunityMember, isAdmin: Boolean) =
        changeCommunities { setAdmin(it, community.id, member.player, isAdmin) }

    suspend fun renameCommunity(community: Community, name: String) = changeCommunities { renameCommunity(it, community.id, name.trim()) }

    /** The one before stops working. */
    suspend fun replaceCommunityCode(community: Community) = changeCommunities { replaceCommunityCode(it, community.id) }

    /** Only for its Owner. */
    suspend fun deleteCommunity(community: Community) = changeCommunities(leaving = community) { deleteCommunity(it, community.id) }

    /** What happened to the player in their Communities since [closeCommunityNews], as the syncs found it. */
    val communityNews: StateFlow<List<CommunityNews>> =
        database.communities().news().stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The player has seen them. */
    fun closeCommunityNews() {
        val seen = communityNews.value
        scope.launch { database.communities().deleteNews(seen) }
    }

    /** Outside the caller's scope, so that rotating the phone does not lose the answer. */
    private suspend fun changeCommunities(leaving: Community? = null, action: suspend Server.(player: String) -> CommunityResult) =
        scope.async { sync.changeCommunities(leaving, action) }.await()

    private val myCopies = combine(database.copies().owned(), database.copies().onTheWay()) { owned, onTheWay ->
        MyCopies(owned.associate { it.identity to it.quantity }, onTheWay.associate { it.identity to it.quantity })
    }

    /** The history, the last Trade first and without those rejected, or null until it is read from the phone. */
    val trades: StateFlow<List<Trade>?> = savedTrades { it.isSent || !it.isRejected }.stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * A Trade that the server rejected or, if it [Trade.isSent], whose undo it rejected to an older version: its Friend no
     * longer is one.
     * Null if there is none, and the next one after [closeRejection].
     */
    val rejection: StateFlow<Trade?> =
        savedTrades { it.isRejected }.map { it.firstOrNull() }.stateIn(scope, SharingStarted.Eagerly, null)

    private fun savedTrades(which: (SavedTrade) -> Boolean) = combine(
        combine(catalogue, myCopies, ::Pair), database.trades().trades(), database.friends().friends(), members, communities,
    ) { (catalogue, mine), trades, friends, members, communities ->
        val shared = members.mapValues { (player) -> communities.with(player).map { it.name } }
        catalogue.trades(trades.filter { which(it.trade) }, friends, shared, mine)
    }

    /** The Communities of the player where [player] is a member too. */
    private fun Communities?.with(player: String) = this?.communities.orEmpty().filter { it.roleOf(player) != null }

    /**
     * How many pending Trades of the player go if they are no longer in [community]: those with its members who are not Friends and
     * share no other one with the player.
     */
    fun tradesLostWithout(community: Community): Flow<Int> = combine(trades, communities, friendList) { trades, communities, friends ->
        val others = communities?.communities.orEmpty().filter { it.id != community.id }
        trades.orEmpty().count { trade ->
            trade.state == TradeState.Pending && community.roleOf(trade.friend) != null &&
                friends.none { it.player == trade.friend } && others.none { it.roleOf(trade.friend) != null }
        }
    }

    // shortcut: forgotten when the app closes or the player goes back. Store it if that bothers anyone.
    private val entries = MutableStateFlow<TradeEntries?>(null)

    /** The Trade that the player is filling in, or null. Only while its Friend is one, or a member still shares a Community. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val tradeDraft: StateFlow<TradeDraft?> = entries.flatMapLatest { entries ->
        if (entries == null) return@flatMapLatest flowOf(null)
        combine(
            catalogue, traderOf(entries), ofGiver(entries, isGiven = true), ofGiver(entries, isGiven = false),
            database.friends().inDecksOf(entries.friend),
        ) { catalogue, trader, owned, ofFriend, inDecks ->
            trader?.let { (friend, offered) ->
                TradeDraft(
                    friend, entries.isProposed,
                    catalogue.traded(entries.of(isGiven = true), owned, entries.before(isGiven = true)),
                    catalogue.traded(entries.of(isGiven = false), ofFriend, entries.before(isGiven = false)),
                    inDecks.associate { it.card to it.canGive }, offered, entries.changing,
                ) to entries
            }
        }
    }.combine(myCopies) { filledIn, mine ->
        filledIn?.let { (draft, entries) ->
            val given = entries.of(isGiven = true)
            val received = entries.of(isGiven = false)
            draft.copy(
                given = mine.mark(draft.given, isGiven = true, given, received),
                received = mine.mark(draft.received, isGiven = false, given, received),
            )
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Who the Trade in [entries] is with and, for a member, how many Copies of each Card they offer. Null if they are neither. */
    private fun traderOf(entries: TradeEntries): Flow<Pair<OtherPlayer, Map<String, Int>?>?> =
        combine(friendList, members, communities) { friends, members, communities ->
            friends.find { it.player == entries.friend }?.let { return@combine OtherPlayer(it.player, it.name) to null }
            val spares = members[entries.friend]?.spares ?: return@combine null
            val member = communities?.communities.orEmpty().flatMap { it.members }.find { it.player == entries.friend } ?: return@combine null
            OtherPlayer(member.player, member.name) to spares.associate { it.card to it.offered }
        }

    /**
     * What there is on one side of the Trade being filled in. A proposal cannot ask for what the Friend keeps, except for what
     * they had left themselves in the version before, and of a member there is only what they offer.
     */
    private fun ofGiver(entries: TradeEntries, isGiven: Boolean): Flow<List<OwnedPrinting>> {
        if (isGiven) return database.copies().owned()
        val ofFriend = database.friends().ownedBy(entries.friend)
        if (!entries.isProposed) return ofFriend
        val left = entries.before(isGiven = false).orEmpty()
        return combine(ofFriend, database.friends().keptBy(entries.friend), sparesOf(entries.friend)) { owned, kept, spares ->
            // Nobody has both.
            owned.map { if (it.identity in kept) it.copy(quantity = minOf(it.quantity, left[it.identity] ?: 0)) else it }.filter { it.quantity > 0 } +
                spares.map { OwnedPrinting(it.language, it.printing, it.most) }
        }
    }

    /** Starts recording a Trade with [friend], or a proposal if [isProposed], who gives a Copy of [printing] if there is one. */
    fun startTrade(friend: Friend, printing: Printing? = null, isProposed: Boolean = false) = startTrade(friend.player, printing, isProposed)

    /** Starts a proposal to a [member] of a Community, who gives a Copy of [printing] if there is one. */
    fun startTrade(member: OtherPlayer, printing: Printing? = null) = startTrade(member.player, printing, isProposed = true)

    private fun startTrade(player: String, printing: Printing?, isProposed: Boolean) {
        val empty = TradeEntries(player, isProposed)
        startTrade(if (printing == null) empty else empty.change(isGiven = false, printing, 1))
    }

    /** Starts the first of the [tradesToPropose], from a Deck. Sending each one starts the next, and closing one leaves out the rest. */
    fun proposeTrades(tradesToPropose: List<TradeToPropose>) {
        entriesOf(tradesToPropose)?.let(::startTrade)
    }

    /** It takes the place of the one being filled in, if any. */
    private fun startTrade(new: TradeEntries) {
        if (askForName()) return
        _sendProblem.value = null
        entries.value = new
        navigate { it.startTrade(OpenTrade(new.friend)) }
    }

    /** Starts changing a [trade] where it is the player's turn. */
    fun startChange(trade: Trade) {
        if (!trade.waitsForPlayer) return
        startTrade(TradeEntries(trade.friend, trade.isProposed, trade.quantities(), changing = trade))
    }

    /** What can be put in the Trade being filled in, on the side that the player gives or on the other one. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun searchForTrade(query: String, isGiven: Boolean): Flow<List<TradedCopies>> = entries.filterNotNull().flatMapLatest { entries ->
        combine(catalogue, ofGiver(entries, isGiven), myCopies) { catalogue, ofGiver, mine ->
            val found = catalogue.searchForTrade(query, entries.of(isGiven), ofGiver, isOnlyOwned = entries.isProposed, entries.before(isGiven))
            mine.mark(found, isGiven, entries.of(isGiven = true), entries.of(isGiven = false))
        }
    }.flowOn(Dispatchers.Default)

    /** Adds [change] Copies of [printing] to the Trade being filled in, or takes them away if negative. */
    fun changeTrade(isGiven: Boolean, printing: Printing, change: Int) =
        entries.update { it?.change(isGiven, printing, change) }

    /**
     * Records the Trade being filled in and closes it. It changes no Collection until the Friend accepts it. Without a Copy
     * it does nothing.
     */
    fun recordTrade() {
        // It may lag behind the last tap, even with another Friend.
        val friend = tradeDraft.value?.other ?: return
        fun isReady(entries: TradeEntries?) =
            entries?.friend == friend.player && !entries.isProposed && entries.changing == null && entries.quantities.isNotEmpty()
        // Null on a second tap.
        val entries = entries.getAndUpdate { if (isReady(it)) null else it }?.takeIf(::isReady) ?: return
        _navigation.update { it.close(OpenTrade(entries.friend)) }
        scope.launch {
            database.trades().record(friend, entries.of(isGiven = true), entries.of(isGiven = false), clock.now().toEpochMilliseconds())
        }
    }

    private val _isSending = MutableStateFlow(false)

    /** Whether [proposeTrade] is running, during which the Trade being filled in must not change. */
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _sendProblem = MutableStateFlow<ProposeResult?>(null)

    /** Why the last [proposeTrade] failed, or null. Here because the screen that called it may be gone by then. */
    val sendProblem: StateFlow<ProposeResult?> = _sendProblem.asStateFlow()

    /**
     * Sends the proposal being filled in, or the change of any Trade. If it worked, it closes it or goes on to the next one of
     * [proposeTrades]. It needs a connection. Outside the caller's scope, so that rotating the phone does not leave it open
     * after sending it. Calling it again meanwhile sends nothing.
     */
    suspend fun proposeTrade(): ProposeResult {
        if (!_isSending.compareAndSet(expect = false, update = true)) return ProposeResult.Failed
        _sendProblem.value = null
        return scope.async {
            try {
                val sent = entries.value?.takeIf { (it.isProposed || it.changing != null) && it.quantities.isNotEmpty() }
                    ?: return@async ProposeResult.Failed
                send(sent).also { if (it != ProposeResult.Done && entries.value == sent) _sendProblem.value = it }
            } finally {
                _isSending.value = false
            }
        }.await()
    }

    private suspend fun send(sent: TradeEntries): ProposeResult {
        val result =
            if (sent.changing != null) sync.change(sent.changing, sent.copies())
            else sync.propose(sent.toNewTrade(clock.now().toEpochMilliseconds()))
        if (result != ProposeResult.Done) return result
        // Someone may not be a Friend or a member any more.
        val related = friendList.value.map { it.player } + database.communities().readMembers().map { it.player }
        val next = entriesOf(sent.next.filter { it.giver.player in related })
        // The player may have left it and be filling in another one.
        if (entries.compareAndSet(sent, next)) {
            _navigation.update {
                if (next == null) it.close(OpenTrade(sent.friend)) else it.replaceTrade(OpenTrade(sent.friend), OpenTrade(next.friend))
            }
        }
        return result
    }

    /** Whether the Trade with that [id], which was in the history, is not there any more. */
    fun isCancelled(id: String) = trades.value?.none { it.id == id } == true

    /** The Trades that may be the same as [trade], which the player is about to accept. */
    fun duplicatesOf(trade: Trade): List<Trade> {
        val now = clock.now().toEpochMilliseconds()
        return trades.value.orEmpty().filter { it.mayBeTheSameAs(trade, now) }
    }

    /**
     * Which Copies in a [trade] that waits for the player their giver lacks, or keeps since after its version was written. To ask
     * before accepting it or saying "Sounds good".
     */
    suspend fun checkTrade(trade: Trade): TradeCheck = scope.async { sync.check(trade) }.await()

    /**
     * Accepting a [trade], or to undo it, changes both Collections. So does asking to undo it if the Friend had asked too.
     * Nothing else changes any: "Sounds good" only makes a Trade Agreed, after declining one, only the Friend still sees it, and
     * after cancelling or deleting it, nobody does. An undone one goes only for the player who deletes it. Outside the caller's
     * scope, so that rotating the phone does not lose the answer.
     */
    suspend fun act(trade: Trade, action: TradeAction): AnswerResult = scope.async { sync.act(trade, action) }.await()

    /** Deletes a Trade that was not sent yet. If it did reach the server, a sync brings it back. */
    fun deleteTrade(trade: Trade) {
        scope.launch { database.trades().deleteUnsent(trade.id) }
    }

    /** The player has seen that [trade], or its undo, was rejected. */
    fun closeRejection(trade: Trade) {
        scope.launch { database.trades().closeRejection(trade.id) }
    }

    private val _browsing = MutableStateFlow(Browsing())

    /** What the player looks for in their Collection. */
    val browsing: StateFlow<Browsing> = _browsing.asStateFlow()

    /** The identities of the Printings corrected since the list last changed, with the quantity each one had. */
    private val corrected = MutableStateFlow(emptyMap<PrintingId, Int>())

    /** What the Friends have, or nothing while the player does not ask for it. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val shownOfFriends = _browsing.map { it.withFriends }.distinctUntilChanged().flatMapLatest { isShown ->
        if (isShown) database.friends().friendsWithCopies().map(::copiesOfFriends) else flowOf(emptyMap())
    }

    init {
        // Without Friends the filter is not there to be turned off.
        scope.launch {
            friendList.collect { friends -> if (friends.isEmpty()) _browsing.update { it.copy(withFriends = false) } }
        }
    }

    /** Never stored on the phone, or null while none has arrived. */
    private val values = MutableStateFlow<Values?>(null)

    /** The day of the last download, counted from 1970. */
    private var valuesDownloadedOn: Long? = null

    /** Downloads them whole, so that the server does not learn what the player has. If it fails, the next opening tries again. */
    private suspend fun downloadTodaysValues() {
        val today = clock.now().epochSeconds / (24 * 60 * 60)
        if (valuesDownloadedOn == today) return
        try {
            values.value = parseValues(downloadValues())
            valuesDownloadedOn = today
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Those of before stay.
        }
    }

    /** Those that still say something today. */
    private val recentValues = combine(values, now) { values, now -> values?.takeIf { it.isRecent(now) } }

    /** Whether there is no order by Value, because that needs a connection. */
    val lacksValues: Flow<Boolean> = recentValues.map { it == null }

    init {
        scope.launch { connectionReturns.collect { downloadTodaysValues() } }
    }

    /** The player's Cards that match [browsing], or null until they are read from the phone. */
    val collection: StateFlow<List<OwnedCard>?> = combine(
        catalogue, database.copies().owned(), database.copies().kept(), corrected,
        combine(_browsing, shownOfFriends, recentValues, ::Triple),
    ) { catalogue, owned, kept, corrected, (browsing, ofFriends, values) ->
        values.sorted(catalogue.browse(owned, kept, corrected, browsing, ofFriends), browsing.order, corrected)
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** What the Copies in [collection] roughly sell for, or null without a figure. */
    val collectionValue: StateFlow<CollectionValue?> = combine(collection, _browsing, recentValues) { collection, browsing, values ->
        values?.of(collection.orEmpty(), browsing)
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Whether the player keeps any Printing, even without Copies. */
    val hasKept: Flow<Boolean> = database.copies().kept().map { it.isNotEmpty() }

    /** The Traits and Sets in the Collection, whatever [browsing] says, except that it can add those of the Friends. */
    val ownedFilters: Flow<List<FilterOption>> = filtersOf(
        combine(database.copies().owned(), shownOfFriends) { owned, ofFriends ->
            owned + ofFriends.keys.map { OwnedPrinting(it.language, it.id, 0) }
        },
    )

    private fun filtersOf(owned: Flow<List<OwnedPrinting>>) = combine(catalogue, owned) { catalogue, owned ->
        catalogue.filterOptions(catalogue.ownedCards(owned).map { it.card })
    }

    /** The Traits and Sets of the whole Catalogue, to search cards for a Deck. */
    val catalogueFilters: Flow<List<FilterOption>> = catalogue.map { it.allFilters }.flowOn(Dispatchers.Default)

    /** The Cards that the player took a Copy of since they last moved to another screen, by the id of the Deck. */
    private val takenFromDecks = MutableStateFlow(emptySet<Pair<String, Card>>())

    /** The members of the player's Communities with what each one offers, the Friends among them too for a moment. */
    private val offering = combine(members, communities) { members, communities ->
        members.values.mapNotNull { (member, spares) ->
            val shared = communities.with(member.player)
            val name = shared.firstOrNull()?.members?.find { it.player == member.player }?.name ?: return@mapNotNull null
            Member(member.player, name, member.updated, shared.map { it.name }) to spares
        }
    }

    private val holdings = combine(
        catalogue, combine(database.copies().owned(), database.copies().onTheWay(), ::Pair),
        database.friends().friendsWithCopies(), trades.filterNotNull(), offering,
    ) { catalogue, (owned, onTheWay), friends, trades, members -> catalogue.holdings(owned, onTheWay, friends, trades, members) }

    /** The player's Decks by name, or null until they are read from the phone. */
    val decks: StateFlow<List<Deck>?> =
        combine(catalogue, database.decks().decks(), holdings, takenFromDecks, now, Catalogue::decks)
            .stateIn(scope, SharingStarted.Eagerly, null)

    /** The prices that order the Decks by cost, or null with another order. They are asked for only while the list is shown. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val deckPrices: StateFlow<BuyPrices?> = database.decks().order().distinctUntilChanged().flatMapLatest { order ->
        if (order != DeckOrder.Cheapest) return@flatMapLatest flowOf(null)
        // The cost of a Deck with empty places is not known, so its Cards need no price.
        val toBuy = decks.filterNotNull()
            .map { all -> all.filter { it.emptyPlaces == 0 }.flatMap { it.toBuy }.map { it.card.number }.toSet() }
            .distinctUntilChanged()
        askPrices(toBuy, mutableMapOf())
    }.stateIn(scope, SharingStarted.WhileSubscribed(), null)

    /** The Decks as their tab shows them, or null until they are read from the phone. */
    val deckList: StateFlow<DeckList?> = combine(decks.filterNotNull(), database.decks().order(), deckPrices) { decks, stored, prices ->
        val order = stored ?: DeckOrder.Name
        val isUnpriced = order == DeckOrder.Cheapest && (prices == null || prices.isUnreachable)
        DeckList(
            sortDecks(decks, if (isUnpriced) DeckOrder.Name else order, prices?.byNumber.orEmpty()),
            order,
            lacksPrices = order == DeckOrder.Cheapest && prices?.isUnreachable == true,
        )
    }.stateIn(scope, SharingStarted.WhileSubscribed(), null)

    fun orderDecks(order: DeckOrder) {
        scope.launch { database.decks().chooseOrder(ChosenDeckOrder(order)) }
    }

    /** The boosters and starter decks that can bring what is left to buy for a [deck], as it changes. */
    fun productsToBuy(deck: String): Flow<ProductsToBuy> =
        combine(catalogue, decks) { catalogue, decks -> catalogue.productsToBuy(decks?.find { it.id == deck }?.toBuy.orEmpty()) }
            .flowOn(Dispatchers.Default)

    /**
     * The Cards that match the text and the filters of [browsing], the released ones and then the Unreleased, with what each
     * one has in [deck] as it changes. Once the Deck has a Leader, the other Leaders and those that would not be Legal in it,
     * for more than being Unreleased, are there only [withIllegal].
     */
    fun searchForDeck(deck: String, browsing: Browsing, withIllegal: Boolean = false): Flow<List<DeckCard>> =
        combine(catalogue, database.decks().decks(), holdings, now) { catalogue, decks, holdings, now ->
            catalogue.searchForDeck(browsing, withIllegal, deck, decks, holdings, now)
        }.flowOn(Dispatchers.Default)

    /** Goes to Decks and asks for the name of a new one, which [createDeck] creates. */
    fun nameNewDeck() = navigate { it.nameDeck() }

    /** The player has given the name of the new Deck, or does not want it. */
    fun stopNamingDeck() = navigate { it.copy(isNamingDeck = false) }

    /** Creates an empty Deck and opens it, unless [name] is blank. */
    fun createDeck(name: String) {
        if (name.isBlank()) return
        val deck = newDeck(name)
        open(OpenDeck(deck.id))
        scope.launch { database.decks().create(deck) }
    }

    private fun newDeck(name: String) =
        SavedDeck(Uuid.random().toString(), name.trim(), created = clock.now().toEpochMilliseconds())

    private val _importing = MutableStateFlow<DeckImport?>(null)

    /** The Deck that the player is about to create from a text, or null. */
    val importing: StateFlow<DeckImport?> = _importing.asStateFlow()

    private var reading: Job? = null

    /** Puts [text] in a box, where the player can correct it before [importDeck]. */
    fun editDeckText(text: String) {
        closeImport()
        // A longer one is not read, and too much of it cannot be kept when Android saves the screen.
        _importing.value = DeckImport.Editing(text.take(LONGEST_TEXT + 1))
    }

    /** Looks for a Deck in a [text] that the player brought, which takes the place of the one before in [importing]. */
    fun importDeck(text: String) {
        closeImport()
        reading = scope.launch {
            val quantities = readDeck(text)
            if (quantities.isNullOrEmpty()) {
                val reason = if (quantities == null) DeckImport.Reason.UnreadableLink else DeckImport.Reason.NoDeck
                _importing.value = DeckImport.Editing(text.take(LONGEST_TEXT + 1), reason)
                return@launch
            }
            if (!latestCatalogue.newest().hasCards(quantities.keys)) {
                _importing.value = DeckImport.LookingForCards
                latestCatalogue.check(isOpening = false, cards = quantities.keys)
            }
            val read = latestCatalogue.newest().import(quantities).copy(text = text, unread = unreadLines(text))
            // The player may have closed it meanwhile.
            ensureActive()
            _importing.value = read
        }
    }

    fun closeImport() {
        reading?.cancel()
        _importing.value = null
    }

    /** Creates the Deck in [importing] and opens it over whatever is open, unless [name] is blank. */
    fun createImported(name: String) {
        if (name.isBlank()) return
        // Null on a second tap.
        val read = _importing.getAndUpdate { null } as? DeckImport.Ready ?: return
        val deck = newDeck(name)
        val leader = listOfNotNull(read.leader).map { SavedDeckCard(deck.id, Section.Leader, it.number, 1) }
        val main = read.main.map { (number, quantity) -> SavedDeckCard(deck.id, Section.Main, number, quantity) }
        closeLarge()
        navigate { it.copy(tab = Tab.Decks, isAdding = false).open(OpenDeck(deck.id)) }
        scope.launch { database.decks().create(deck, leader + main) }
    }

    /** The Tournament Decks and their prices as the last download left them, or null while there is none. Never stored on the phone. */
    private val downloaded = MutableStateFlow<Result<Pair<TournamentFile, Map<String, Int>>>?>(null)

    private var downloading: Job? = null

    private val _tournamentBrowsing = MutableStateFlow(TournamentBrowsing())

    /** What the player looks for in the Tournament Decks. */
    val tournamentBrowsing: StateFlow<TournamentBrowsing> = _tournamentBrowsing.asStateFlow()

    /** The Tournament Decks that the player is closest to. They are worked out only while a screen shows them. */
    val tournamentDecks: StateFlow<TournamentDecks> = combine(downloaded, holdings, now, _tournamentBrowsing) { file, holdings, now, browsing ->
        when {
            file == null -> TournamentDecks.Loading
            file.isFailure -> TournamentDecks.Unreachable
            else -> {
                val (published, prices) = file.getOrThrow()
                val (source, decks) = published
                val isCollectionEmpty = holdings.owned.isEmpty()
                val order = when {
                    prices.isEmpty() -> TournamentOrder.FewestLacking
                    else -> browsing.order ?: if (isCollectionEmpty) TournamentOrder.Cheapest else TournamentOrder.FewestLacking
                }
                // The Catalogue shown has Cards that only stand in for those it does not know.
                val leaders = latestCatalogue.newest().tournamentDecks(decks, prices, order, holdings, now)
                if (source == null || leaders.isEmpty()) return@combine TournamentDecks.None
                val ofColour = leaders.filter { lists ->
                    browsing.colours.isEmpty() || lists.first().leader.colours.any(browsing.colours::contains)
                }
                TournamentDecks.Ready(source, ofColour, order, prices, isCollectionEmpty)
            }
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(), TournamentDecks.Loading)

    fun browseTournamentDecks(browsing: TournamentBrowsing) {
        _tournamentBrowsing.value = browsing
    }

    /** Opens the Tournament Decks, all of them and in the order they start with, and downloads them. */
    fun openTournamentDecks() {
        browseTournamentDecks(TournamentBrowsing())
        downloadTournamentDecksAgain()
        open(OpenTournamentDecks)
    }

    fun downloadTournamentDecksAgain() {
        downloading?.cancel()
        downloaded.value = null
        downloading = scope.launch {
            downloaded.value = try {
                val file = downloadTournamentDecks()?.let(::parseTournamentDecks) ?: TournamentFile()
                Result.success(file to pricesOf(file.decks))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    /** The prices of every Card in [decks], so that asking says nothing about what the player has, or none if they do not arrive. */
    private suspend fun pricesOf(decks: List<TournamentDeck>): Map<String, Int> {
        val cards = decks.flatMap { it.cards.keys + it.leader }.toSet()
        return try {
            if (cards.isEmpty()) emptyMap() else server.prices(cards)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /** The whole list of a Tournament Deck, as a Deck that is not saved, with what each Card needs. */
    fun tournamentDeck(deck: TournamentDeck): Flow<Deck> =
        combine(holdings, now) { holdings, now -> latestCatalogue.newest().tournamentDeck(deck, holdings, now) }
            .flowOn(Dispatchers.Default)

    /** Creates an ordinary Deck with the Cards of [deck] and opens it, unless [name] is blank. */
    fun saveTournamentDeck(deck: TournamentDeck, name: String) {
        if (name.isBlank()) return
        val new = deck.toSave(newDeck(name))
        open(OpenDeck(new.deck.id))
        scope.launch { database.decks().create(new.deck, new.cards) }
    }

    /** Does nothing if [name] is blank. */
    fun renameDeck(deck: String, name: String) {
        if (name.isBlank()) return
        scope.launch { database.decks().rename(deck, name.trim()) }
    }

    fun changeFormat(deck: String, format: Format) {
        scope.launch { database.decks().changeFormat(deck, format) }
    }

    /** Deletes a Deck and closes it if it is open. */
    fun deleteDeck(deck: String) {
        _navigation.update { it.close(OpenDeck(deck)) }
        scope.launch { database.decks().delete(deck) }
    }

    /** Puts one more Copy of [card] in a Deck. A Leader takes the place of the one before. */
    fun putInDeck(deck: String, card: Card) {
        scope.launch {
            when (card.section) {
                Section.Leader -> database.decks().replaceSection(deck, card.section, card.number)
                Section.Main -> database.decks().changeCard(deck, card.section, card.number, 1)
            }
        }
    }

    /** Takes one Copy of [card] out of a Deck. At 0 its row stays until the player leaves the screen. */
    fun takeFromDeck(deck: String, card: Card) {
        takenFromDecks.update { it + (deck to card) }
        scope.launch { database.decks().changeCard(deck, card.section, card.number, -1) }
    }

    /** Asks the Friend or the member [to] for the Copies that a Deck counts on another one for, which are [asked]. Only in that Deck. */
    fun switchGiver(deck: String, asked: AskedCard, to: Giver) {
        // The rest who are asked for the Card go right after, or else one of them could leave instead.
        val others = asked.row.asked.map { it.giver } - asked.copies.giver
        val friends = (listOf(to) + others).map { it.player }.distinct()
        // Any Friend goes before a member, so whoever could cover those Copies has to leave.
        val refused = if (to !is Member) emptyList() else {
            (listOf(asked.copies.giver) + asked.row.otherFriends).filter { it is Friend && it !in others }.map { it.player }
        }
        scope.launch { database.decks().chooseFriends(deck, asked.row.card.number, friends, refused) }
    }

    /** Counts on a [member] of a Community for these [cards] of a Deck, as far as they offer them. [buyInstead] undoes it. */
    fun chooseMember(deck: String, member: Member, cards: List<Card>) {
        scope.launch { database.decks().chooseMember(deck, member.player, cards.map { it.number }) }
    }

    /** Stops counting on a [friend] for a [card] of a Deck. Another Friend may cover it. */
    fun buyInstead(deck: String, card: Card, friend: Giver) = refuse(deck, card, friend, isRefused = true)

    /** Undoes [buyInstead]. */
    fun askAgain(deck: String, card: Card, friend: Friend) = refuse(deck, card, friend, isRefused = false)

    private fun refuse(deck: String, card: Card, friend: Giver, isRefused: Boolean) {
        scope.launch { database.decks().refuseFriend(deck, card.number, friend.player, isRefused) }
    }

    /**
     * What the Cards on the shopping list of [deck] cost. It asks for them when the list opens, for any Card that joins it
     * later, and for those still missing when the connection returns. They are forgotten once nothing shows them, so they
     * last from the summary of a Deck to its page and back.
     */
    fun buyPrices(deck: String): Flow<BuyPrices> = flow {
        val shown = shownPrices.getOrPut(deck) { ShownPrices() }
        val prices = shown.prices
        shown.readers++
        try {
            if (prices.isNotEmpty()) emit(BuyPrices(prices.toMap()))
            val toBuy = decks.map { all -> all?.find { it.id == deck }?.toBuy.orEmpty().map { it.card.number }.toSet() }
                .distinctUntilChanged()
            emitAll(askPrices(toBuy, prices))
        } finally {
            if (--shown.readers == 0) shownPrices.remove(deck)
        }
    }

    /**
     * Adds to [prices] those of the Cards [toBuy], which it asks for as they join and again when the connection returns while
     * some are missing.
     */
    private fun askPrices(toBuy: Flow<Set<String>>, prices: MutableMap<String, Int?>): Flow<BuyPrices> =
        combine(toBuy, connectionReturns.map {}.onStart { emit(Unit) }) { cards, _ -> cards }.map { cards ->
            val new = cards - prices.keys
            var isUnreachable = false
            if (new.isNotEmpty()) {
                try {
                    val found = server.prices(new)
                    prices += new.associateWith { found[it] }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    isUnreachable = true
                }
            }
            // Also with nothing new, because another reader may have asked.
            BuyPrices(prices.toMap(), isUnreachable)
        }

    private class ShownPrices(val prices: MutableMap<String, Int?> = mutableMapOf(), var readers: Int = 0)

    /** By Deck. Only the screens read them, all in the same thread. */
    private val shownPrices = mutableMapOf<String, ShownPrices>()

    /** What "Got it" does: adds [copies] of a [printing] on a shopping list to the Collection. */
    fun addBought(printing: Printing, copies: Int) {
        scope.launch { database.copies().changeOwned(printing.language, printing.id, copies) }
    }

    /** The Cards with Printings on the way, whose quantities are those, not Copies. */
    val onTheWay: StateFlow<List<OwnedCard>> = combine(catalogue, database.copies().onTheWay()) { catalogue, rows ->
        catalogue.ownedCards(rows.map { OwnedPrinting(it.language, it.printing, it.quantity) })
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Adds [change] to what is on the way of a [printing], or takes it away if negative. */
    fun changeOnTheWay(printing: Printing, change: Int) {
        scope.launch { database.copies().changeOnTheWay(printing.language, printing.id, change) }
    }

    /** As many as [copies] of those on the way arrived. */
    fun arrive(printing: Printing, copies: Int) {
        scope.launch { database.copies().arrive(printing.language, printing.id, copies) }
    }

    fun arriveAll() {
        scope.launch { database.copies().arriveAll() }
    }

    // shortcut: forgotten when the app closes, which leaves the tray by number. Store it if that bothers anyone.
    /** The numbers of the Cards put in the tray, the last one first. */
    private val lastPut = MutableStateFlow(emptyList<String>())

    /** Copies waiting to be added, the last Card put there first, which do not count as owned yet. */
    val tray: StateFlow<List<TrayRow>> = combine(
        combine(catalogue, database.copies().tray(), database.copies().owned(), Catalogue::trayRows),
        lastPut,
    ) { all, last ->
        // Those put there before the app opened go last, by number.
        all.sortedBy { row -> last.indexOf(row.card.number).let { if (it < 0) last.size else it } }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val enlarged = MutableStateFlow<Printing?>(null)

    /** The card open at full width, or null. */
    val large: StateFlow<LargeCard?> =
        combine(catalogue, enlarged, database.copies().owned(), database.copies().onTheWay()) { catalogue, printing, owned, onTheWay ->
            printing?.let { catalogue.large(it, owned, onTheWay) }
        }.stateIn(scope, SharingStarted.Eagerly, null)

    private val _justEmptied = MutableStateFlow<EmptiedTray?>(null)

    /** The last tray added or discarded, while it can still be undone. */
    val justEmptied: StateFlow<EmptiedTray?> = _justEmptied.asStateFlow()

    private val _navigation = MutableStateFlow(Navigation())
    val navigation: StateFlow<Navigation> = _navigation.asStateFlow()

    /**
     * Whether to ask the player to allow notifications now: they signed in, did something that notifications can follow or are
     * looking at Friends, and none of the dialogs that come by themselves is showing. Still true once they were asked.
     */
    val isTimeForNotifications: StateFlow<Boolean> = combine(
        combine(sync.account, sync.state) { account, state -> account?.canHaveFriends == true && state != null && !state.needsPlayer },
        combine(expectsNotifications, navigation) { expects, now -> expects || now.screen == Tab.Friends && !now.isAdding },
        // Not [link], because it is null for a moment while the account is read.
        combine(openedLink, rejection) { link, rejection -> link != null || rejection != null },
        combine(whatsNew, goneNews, turnedNews, reportOutcomes, communityNews) { new, gone, turned, reports, communities ->
            listOf(new, gone, turned, reports, communities).any { it.isNotEmpty() }
        },
    ) { canBeAsked, isWanted, hasQuestion, hasNews -> hasNotifications && canBeAsked && isWanted && !hasQuestion && !hasNews }
        .stateIn(scope, SharingStarted.Eagerly, false)

    init {
        // A sync or a sign-out can take away a Deck or a Friend that is open, and any choice can empty a part of a Deck.
        closeGone(decks.map { all -> all.orEmpty().flatMap { it.screens } })
        closeGone(onTheWay.map { cards -> listOfNotNull(OpenOnTheWay.takeIf { cards.isNotEmpty() }) })
        scope.launch {
            link.collect { link ->
                if (link?.isWaiting != true) return@collect
                closeLarge()
                closeImport()
                navigate { it.openFriendsOverTrade(if (link.isOfCommunity) FriendsPart.Communities else FriendsPart.Friends) }
            }
        }
        closeGone(
            combine(friendList, communities, members, account) { friends, communities, members, account ->
                if (account?.canHaveFriends != true) return@combine emptyList()
                friends.map { OpenFriend(it.player) } + (friends.map { it.player } + members.keys).map(::OpenTrade) +
                    communities?.communities.orEmpty().map { OpenCommunity(it.id) } + members.keys.map(::OpenMember)
            },
        )
    }

    /** Goes to where a player whose name was removed chooses another, which they need for anything with a Friend. False if they have one. */
    private fun askForName(): Boolean {
        if (account.value?.isNameRemoved != true) return false
        navigate { it.openFriends(FriendsPart.Friends) }
        return true
    }

    private fun closeGone(screens: Flow<List<Screen>>) {
        scope.launch {
            var before = emptySet<Screen>()
            screens.collect { all ->
                val now = all.toSet()
                (before - now).forEach { gone -> _navigation.update { it.close(gone) } }
                before = now
            }
        }
    }

    /** Does what [opening] asks for, whether Mazzo was closed or open. Call it once for each time that something opens Mazzo. */
    fun handle(opening: Opening) {
        hasNormalOpening.value = false
        isAskingWhatsNew.value = false
        // They would cover what opens now, but the question of a link goes over them.
        if (opening !is Opening.Link) {
            closeLarge()
            closeImport()
            if (link.value?.isWaiting == false) closeLink()
        }
        when (opening) {
            Opening.AddCards -> startAdding()
            Opening.NewDeck -> nameNewDeck()
            Opening.Friends -> navigate { it.openFriendsOverTrade(FriendsPart.Friends) }
            Opening.Trades -> navigate { it.openFriendsOverTrade(FriendsPart.Trades) }
            Opening.Communities -> navigate { it.openFriendsOverTrade(FriendsPart.Communities) }
            is Opening.Link -> if (opening.code != null) openedLink.value = opening
            is Opening.SharedDeck -> {
                stopNamingDeck()
                importDeck(opening.text)
            }
        }
    }

    /** Goes to where the player was in [tab], or to its first screen if they are already in it. */
    fun selectTab(tab: Tab) = navigate { it.select(tab) }

    /** Goes to the part of Friends that has what is new. With news in both, the badge of Trades says the rest. */
    fun openFriends() {
        val news = friendNews.value
        navigate { it.openFriends(if (news.newRequests + news.accepted == 0) FriendsPart.Trades else FriendsPart.Friends) }
    }

    /** Moves to that [part] of Friends. */
    fun showInFriends(part: FriendsPart) = navigate { it.copy(friendsPart = part) }

    /** Opens [screen] inside the current tab. */
    fun open(screen: Screen) = navigate { it.open(screen) }

    /** What the + does. */
    fun startAdding() = navigate { it.copy(isAdding = true) }

    private fun navigate(move: (Navigation) -> Navigation) {
        val now = _navigation.updateAndGet(move)
        if (now.isAdding || now.screen != Tab.Collection) {
            corrected.value = emptyMap()
            stopChoosingToKeep()
        }
        takenFromDecks.value = emptySet()
    }

    /** Closes the add screen, or else the last screen opened in the current tab. While choosing what to keep, it only stops that. */
    fun goBack() = if (chosenToKeep.value != null) stopChoosingToKeep() else navigate { it.back() }

    /** Opens [printing] at full width, or moves to it from another one. */
    fun enlarge(printing: Printing) {
        enlarged.value = printing
    }

    fun closeLarge() {
        enlarged.value = null
    }

    fun browse(browsing: Browsing) {
        val before = _browsing.getAndUpdate { browsing }
        if (browsing == before) return
        val isSameList = browsing.copy(order = before.order) == before
        val kept = collection.value.orEmpty()
            .filter { card -> card.copiesByPrinting.any { it.quantity == 0 && !it.isOnlyOfFriends } }
            .flatMap { card -> card.copiesByPrinting.map { it.printing.identity } }.toSet()
        // Another order keeps the rows at 0, which only leave with another search or filter.
        corrected.update { all -> if (isSameList) all.filterKeys { it in kept } else emptyMap() }
    }

    fun addOne(copies: PrintingCopies) = correct(copies, 1)

    /** Takes one Copy away. At 0 the row stays until the player leaves the screen or changes the search or a filter. */
    fun removeOne(copies: PrintingCopies) = correct(copies, -1)

    /** Adds one Copy of a Printing that is not in the Collection yet. */
    fun addPrinting(printing: Printing) = correct(PrintingCopies(printing, 0), 1)

    private fun correct(copies: PrintingCopies, change: Int) {
        val (printing, quantity) = copies
        corrected.update { if (printing.identity in it) it else it + (printing.identity to quantity) }
        scope.launch { database.copies().changeOwned(printing.language, printing.id, change) }
    }

    /** Brings back the last Copy taken from a row at 0. */
    fun undoRemoving(copies: PrintingCopies) {
        scope.launch { database.copies().returnLastCopy(copies.printing.language, copies.printing.id) }
    }

    /** Marks the [printings] as Kept, or no longer. Those that show stay there as in [removeOne], also with only the Kept ones. */
    fun keep(printings: Set<PrintingId>, isKept: Boolean) {
        val shown = collection.value.orEmpty().flatMap { it.copiesByPrinting }.filter { it.printing.identity in printings }
        corrected.update { all -> shown.associate { it.printing.identity to it.quantity } + all }
        scope.launch { database.copies().keep(printings, isKept) }
    }

    private val _chosenToKeep = MutableStateFlow<Set<PrintingId>?>(null)

    /**
     * The Printings chosen so far to [keepChosen], or null while the player is not choosing. They stay chosen when the search
     * or the filters hide them, until the player leaves the screen.
     */
    val chosenToKeep: StateFlow<Set<PrintingId>?> = _chosenToKeep.asStateFlow()

    fun startChoosingToKeep() {
        _chosenToKeep.value = emptySet()
    }

    /** Chooses [printing], or no longer. */
    fun chooseToKeep(printing: PrintingId) = _chosenToKeep.update { it?.let { all -> if (printing in all) all - printing else all + printing } }

    /** Does [keep] with every Printing chosen, and ends. */
    fun keepChosen(isKept: Boolean) {
        keep(_chosenToKeep.getAndUpdate { null } ?: return, isKept)
    }

    fun stopChoosingToKeep() {
        _chosenToKeep.value = null
    }

    /** The Printings that match a name, a number or both, loosely written. */
    suspend fun search(query: String): List<CardPrinting> =
        withContext(Dispatchers.Default) { catalogue.first().search(query) }

    /** Puts one Copy of [cardPrinting] in the tray. */
    fun putInTray(cardPrinting: CardPrinting) {
        moveToTop(cardPrinting.card)
        changeTray(cardPrinting.card, cardPrinting.printing, 1)
    }

    /** Puts one Copy of [card] in the tray. The player chooses its Printing later, unless there is only one. */
    fun putInTray(card: Card) {
        scope.launch {
            val printings = catalogue.first().offered(card)
            if (printings.isEmpty()) return@launch
            moveToTop(card)
            changeTray(card, printings.singleOrNull(), 1)
        }
    }

    private fun moveToTop(card: Card) = lastPut.update { listOf(card.number) + (it - card.number) }

    /** What the camera read, compared with the Catalogue one by one and in order. */
    private val readings = Channel<Reading>(Channel.UNLIMITED)

    private val _counted = MutableSharedFlow<Card>()

    /** Each Card that the camera puts in the tray, as it happens. */
    val counted: SharedFlow<Card> = _counted.asSharedFlow()

    private val _isUnreadable = MutableStateFlow(false)

    /** Whether the card in front of the camera is not recognised, so the player has to type it. */
    val isUnreadable: StateFlow<Boolean> = _isUnreadable.asStateFlow()

    init {
        scope.launch {
            val appearances = Appearances()
            val unreadable = Unreadable()
            for ((text, time) in readings) {
                val card = catalogue.first().recognise(text)
                _isUnreadable.value = unreadable.check(card, text, time)
                if (!appearances.count(card, time) || card == null) continue
                putInTray(card)
                _counted.emit(card)
            }
        }
    }

    /** Takes all the [text] that the camera saw at [time], in milliseconds. A Card seen for long enough goes to the tray. */
    fun read(text: String, time: Long) {
        readings.trySend(Reading(text, time))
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

    // shortcut: what is chosen is lost if the app is killed halfway, but the tray is not. Store it if that bothers anyone.
    private val _choosing = MutableStateFlow<Choosing?>(null)

    /** The rows of the tray whose Printings the player is choosing, or null. */
    val choosing: StateFlow<Choosing?> = _choosing.asStateFlow()

    /** Chooses the Printings of [row] alone. */
    fun startChoosing(row: TrayRow) {
        _choosing.value = Choosing(listOf(ChoosingRow(row)), adding = null)
    }

    /**
     * Says that [copies] more of the Copies in [row] are of [printing]. A single Copy goes on to the next row at once.
     * Like the others below, it does nothing if [row] is no longer the current one, as when tapping fast.
     */
    fun choose(row: ChoosingRow, printing: Printing, copies: Int) {
        val now = choosingNow(row) ?: return
        val next = now.withCurrent(row.give(printing, copies))
        if (row.isSingle) goOn(next) else _choosing.value = next
    }

    /** Forgets how the Copies in [row] were split. */
    fun startAgain(row: ChoosingRow) {
        _choosing.value = choosingNow(row)?.withCurrent(ChoosingRow(row.row)) ?: return
    }

    fun previousRow(row: ChoosingRow) {
        val now = choosingNow(row) ?: return
        if (now.position > 0) _choosing.value = now.copy(position = now.position - 1)
    }

    /** Goes to the next row, or ends after the last one. */
    fun nextRow(row: ChoosingRow) {
        val now = choosingNow(row) ?: return
        if (row.canGoOn) goOn(now)
    }

    /** Leaves halfway. The rows with every Copy given keep what was chosen, and nothing goes to the Collection. */
    fun stopChoosing() {
        val now = _choosing.getAndUpdate { null } ?: return
        scope.launch { save(now.rows.filter { it.left == 0 }) }
    }

    private fun choosingNow(row: ChoosingRow) = _choosing.value?.takeIf { it.current == row }

    private fun goOn(now: Choosing) {
        if (!now.isLast) {
            _choosing.value = now.copy(position = now.position + 1)
            return
        }
        _choosing.value = null
        scope.launch {
            save(now.rows)
            now.adding?.let { addChosenTray(it) }
        }
    }

    private suspend fun save(rows: List<ChoosingRow>) = rows.forEach { (row, given) ->
        given.forEach { (printing, copies) ->
            database.copies().moveInTray(row.toWaitingCopies(), row.card.number, printing.language, printing.id, copies)
        }
    }

    /** What "Wrong card" does: every Copy in [row] becomes one of [right]. */
    fun replace(row: TrayRow, right: CardPrinting) {
        val (card, printing) = right
        moveToTop(card)
        scope.launch {
            // All that the row has by now, which may be more than the screen shows.
            database.copies().moveInTray(row.toWaitingCopies(), card.number, printing.language, printing.id, Int.MAX_VALUE)
        }
    }

    fun discardTray() {
        scope.launch {
            val discarded = database.copies().discardTray()
            // Empty on a second tap, which must not replace what Undo brings back.
            if (discarded.isNotEmpty()) _justEmptied.value = EmptiedTray(discarded, Emptying.Discarded)
        }
    }

    /** Adds the whole tray to the Collection, once the player has chosen the Printings that are not known yet. */
    fun addTray() = empty(Emptying.Added)

    /** Like [addTray], but to what is on the way. */
    fun sendTrayOnTheWay() = empty(Emptying.OnTheWay)

    private fun empty(to: Emptying) {
        val undecided = tray.value.filter { it.printing == null }
        if (undecided.isEmpty()) scope.launch { addChosenTray(to) }
        else _choosing.value = Choosing(undecided.map { ChoosingRow(it) }, adding = to)
    }

    /** Moves the whole tray to the Collection, or on the way, and closes the add screen, if every row has its Printing. */
    private suspend fun addChosenTray(to: Emptying) {
        val added = database.copies().emptyTray(onTheWay = to == Emptying.OnTheWay)
        // Empty on a second tap, which must not replace what Undo brings back.
        if (added.isEmpty()) return
        _justEmptied.value = EmptiedTray(added, to)
        _navigation.update { it.copy(isAdding = false) }
    }

    /** Puts the last tray added or discarded back, and takes it out of where it was added. */
    fun undoEmptying() {
        val batch = _justEmptied.getAndUpdate { null } ?: return
        scope.launch {
            if (batch.how == Emptying.Discarded) database.copies().putBackInTray(batch.rows)
            else database.copies().returnToTray(batch.rows, onTheWay = batch.how == Emptying.OnTheWay)
        }
    }

    /** The time to undo is over. */
    fun forgetJustEmptied() = _justEmptied.update { null }
}

private data class Reading(val text: String, val time: Long)

/** How a tray was emptied: added to the Collection, discarded, or sent on the way. */
enum class Emptying { Added, Discarded, OnTheWay }

/** A tray that was emptied. Not a data class: two equal ones in a row are still two. */
class EmptiedTray(internal val rows: List<WaitingCopies>, val how: Emptying) {
    val copies = rows.sumOf { it.quantity }
}

private fun TrayRow.toWaitingCopies() =
    WaitingCopies(card.number, printing?.language.orEmpty(), printing?.id.orEmpty(), quantity)

/** The address of the public file with this [name], which the daily jobs publish beside the Catalogue. */
private suspend fun publishedFile(name: String) =
    Res.readBytes("files/catalogue-url.txt").decodeToString().substringBeforeLast("/") + "/$name"

/** The real app, with the player's data in [database] and the Catalogue that the build shipped or a newer one. */
internal fun openMazzo(
    database: RoomDatabase.Builder<MazzoDatabase>,
    connection: Flow<Connection>,
    notifications: Notifications?,
    isFromGooglePlay: Boolean,
): Mazzo {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val internet = HttpClient { expectSuccess = true }
    return Mazzo(
        database.open(Dispatchers.IO),
        scope,
        server = SupabaseServer(scope),
        connection = connection,
        notifications = notifications,
        isFromGooglePlay = isFromGooglePlay,
        downloadCatalogue = { internet.get(publishedFile("catalogue.json")).bodyAsText() },
        downloadTournamentDecks = {
            try {
                internet.get(publishedFile("tournaments.json")).bodyAsText()
            } catch (_: ClientRequestException) {
                // Storage answers 400 for a file that does not exist.
                null
            }
        },
        downloadValues = { internet.get(publishedFile("values.json")).bodyAsText() },
        loadChangelog = { Json.decodeFromString(Res.readBytes("files/changelog.json").decodeToString()) },
    ) {
        parseCatalogue(Res.readBytes("files/catalogue.json").decodeToString())
    }
}
