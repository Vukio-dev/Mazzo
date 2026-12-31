package com.vukio.mazzo

import com.vukio.mazzo.resources.Res
import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.result.PostgrestResult
import io.ktor.client.plugins.HttpResponseValidator
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** What the build wrote about the hosted server. All of it is public. */
@Serializable
internal class ServerConfig(val url: String, val publishableKey: String, val googleClientId: String)

internal suspend fun serverConfig() =
    Json.decodeFromString<ServerConfig>(Res.readBytes("files/server.json").decodeToString())

/** The hosted server, whose functions are in `supabase/migrations`. Those without `_v2` are for the versions before 1.1.0. */
@OptIn(SupabaseInternal::class) // For `httpConfig`.
internal class SupabaseServer(scope: CoroutineScope) : Server {
    private val connecting = scope.async(start = CoroutineStart.LAZY) {
        val config = serverConfig()
        createSupabaseClient(config.url, config.publishableKey) {
            install(Auth)
            install(Postgrest)
            httpConfig {
                // Supabase answers 540 when paused, and the SDK would take that for a revoked session and forget it.
                HttpResponseValidator {
                    validateResponse { check(it.status.value < 500) { "The server answered ${it.status}" } }
                }
            }
        }
    }

    /** Knows nothing of the account, because the server refuses even public calls that carry an old session. */
    private val anonymous = scope.async(start = CoroutineStart.LAZY) {
        val config = serverConfig()
        createSupabaseClient(config.url, config.publishableKey) { install(Postgrest) }
    }

    override suspend fun signIn(token: GoogleToken): SignedIn {
        val auth = connecting.await().auth
        auth.signInWith(IDToken) {
            provider = Google
            idToken = token.idToken
            nonce = token.nonce
        }
        val user = checkNotNull(auth.currentUserOrNull())
        return SignedIn(user.id, user.userMetadata?.get("full_name")?.jsonPrimitive?.contentOrNull)
    }

    override suspend fun registerPhone(player: String, phone: String, signIn: String) {
        call(player, "register_phone_v2", "fid" to phone, "sign_in" to signIn)
    }

    override suspend fun removePhone(player: String, signIn: String) {
        call(player, "remove_phone_v2", "sign_in" to signIn)
    }

    override suspend fun missingTerms(player: String): Int? = call(player, "missing_terms_v2").orNull()?.decodeAs()

    override suspend fun acceptTerms(player: String, version: Int) {
        rpc(player, "accept_terms_v2", buildJsonObject { put("seen", version) })
    }

    override suspend fun accountExists(player: String): Boolean =
        anonymous.await().postgrest.rpc("account_exists", buildJsonObject { put("account", player) }).decodeAs()

    override suspend fun signOut() = connecting.await().auth.clearSession()

    override suspend fun changeName(player: String, name: String) {
        rpc(player, "change_name_v2", buildJsonObject { put("new_name", name) })
    }

    override suspend fun deleteAccount(player: String) {
        call(player, "delete_account_v2")
    }

    override suspend fun sync(
        player: String,
        changes: List<PendingChange>,
        marks: List<PendingMark>,
        decks: List<DeckVersion>,
        trades: List<NewTrade>,
        since: Long,
        isJoining: Boolean,
        onTheWay: List<PendingChange>,
    ): Download {
        val parameters = buildJsonObject {
            put("new_changes", Json.encodeToJsonElement(changes))
            put("new_on_the_way", Json.encodeToJsonElement(onTheWay))
            put("new_marks", Json.encodeToJsonElement(marks))
            put("new_decks", Json.encodeToJsonElement(decks))
            put("new_trades", Json.encodeToJsonElement(trades))
            put("since", since)
            put("joining", isJoining)
        }
        return rpc(player, "sync_account_v2", parameters).decodeAs()
    }

    override suspend fun proposeTrade(player: String, trade: NewTrade): ProposeResult =
        rpc(player, "propose_trade_v2", buildJsonObject { put("new_trade", Json.encodeToJsonElement(trade)) }).decodeAs()

    override suspend fun changeTrade(player: String, trade: String, version: Int, copies: List<NewTradeCopies>): ProposeResult {
        val parameters = buildJsonObject {
            put("trade", trade)
            put("seen", version)
            put("new_copies", Json.encodeToJsonElement(copies))
        }
        return rpc(player, "change_trade_v2", parameters).decodeAs()
    }

    override suspend fun checkTrade(player: String, trade: String, version: Int): List<DownloadedProblem>? =
        rpc(player, "check_trade_v2", seen(trade, version)).orNull()?.decodeAs()

    override suspend fun agreeTrade(player: String, trade: String, version: Int): Boolean =
        rpc(player, "agree_trade_v2", seen(trade, version)).decodeAs()

    private fun seen(trade: String, version: Int) = buildJsonObject {
        put("trade", trade)
        put("seen", version)
    }

    override suspend fun answerTrade(player: String, trade: String, version: Int, isAccepting: Boolean): Boolean =
        act(player, "answer_trade_v2", trade, "accepting" to isAccepting, version)

    override suspend fun removeTrade(player: String, trade: String, version: Int, isDeclined: Boolean): Boolean =
        act(player, "remove_trade_v2", trade, "declined" to isDeclined, version)

    override suspend fun requestUndo(player: String, trade: String): Boolean = call(player, "request_undo_v2", "trade" to trade).decodeAs()

    override suspend fun withdrawUndo(player: String, trade: String): Boolean = call(player, "withdraw_undo_v2", "trade" to trade).decodeAs()

    override suspend fun answerUndo(player: String, trade: String, isAccepting: Boolean): Boolean =
        act(player, "answer_undo_v2", trade, "accepting" to isAccepting)

    override suspend fun deleteUndoneTrade(player: String, trade: String): Boolean =
        call(player, "delete_undone_trade_v2", "trade" to trade).decodeAs()

    override suspend fun prices(cards: Set<String>): Map<String, Int> {
        val parameters = buildJsonObject { put("cards", Json.encodeToJsonElement(cards)) }
        return anonymous.await().postgrest.rpc("get_prices_v2", parameters).decodeAs()
    }

    override suspend fun notices(): Notices = anonymous.await().postgrest.rpc("get_notices").decodeAs()

    override suspend fun friends(player: String): Friends = call(player, "get_friends_v2").decodeAs()

    override suspend fun findPlayer(player: String, code: String): CodeOwner? =
        call(player, "find_code_owner_v2", "typed_code" to code).orNull()?.decodeAs()

    override suspend fun requestFriend(player: String, code: String): Friends? =
        call(player, "request_friend_v2", "typed_code" to code).orNull()?.decodeAs()

    override suspend fun requestMember(player: String, other: String): Friends? =
        call(player, "request_member_v2", "other" to other).orNull()?.decodeAs()

    override suspend fun acceptRequest(player: String, sender: String): Friends =
        call(player, "accept_request_v2", "sender" to sender).decodeAs()

    override suspend fun declineRequest(player: String, sender: String): Friends =
        call(player, "decline_request_v2", "sender" to sender).decodeAs()

    override suspend fun cancelRequest(player: String, receiver: String): Friends =
        call(player, "cancel_request_v2", "receiver" to receiver).decodeAs()

    override suspend fun endFriendship(player: String, friend: String): Friends =
        call(player, "end_friendship_v2", "friend" to friend).decodeAs()

    override suspend fun blockPlayer(player: String, other: String): Friends =
        call(player, "block_player_v2", "other" to other).decodeAs()

    override suspend fun unblockPlayer(player: String, other: String): Friends =
        call(player, "unblock_player_v2", "other" to other).decodeAs()

    override suspend fun reportPlayer(player: String, other: String, reason: ReportReason, text: String): ReportResult =
        call(player, "report_player_v2", "other" to other, "reason" to reason.name, "explanation" to text).decodeAs()

    override suspend fun reportCommunity(player: String, community: String, reason: ReportReason, text: String): ReportResult =
        call(player, "report_community_v2", "community" to community, "reason" to reason.name, "explanation" to text).decodeAs()

    override suspend fun reportOutcomes(player: String): List<ReportOutcome> = call(player, "get_report_outcomes_v2").decodeAs()

    override suspend fun seeReportOutcomes(player: String, ids: Set<Long>) {
        rpc(player, "see_report_outcomes_v2", buildJsonObject { put("ids", Json.encodeToJsonElement(ids)) })
    }

    override suspend fun replaceCode(player: String): Friends = call(player, "replace_code_v2").decodeAs()

    override suspend fun friendCollections(player: String, versions: Map<String, Long>): List<DownloadedFriend> {
        val parameters = buildJsonObject { put("versions", Json.encodeToJsonElement(versions)) }
        return rpc(player, "get_friend_collections_v2", parameters).decodeAs()
    }

    override suspend fun communities(player: String): Communities = call(player, "get_communities_v2").decodeAs()

    override suspend fun spares(player: String, versions: Map<String, Long>): List<DownloadedMember> {
        val parameters = buildJsonObject { put("versions", Json.encodeToJsonElement(versions)) }
        return rpc(player, "get_spares_v2", parameters).decodeAs()
    }

    override suspend fun findCommunity(player: String, code: String): FoundCommunity? =
        call(player, "find_community_v2", "typed_code" to code).orNull()?.decodeAs()

    override suspend fun createCommunity(player: String, id: String, name: String): CommunityResult =
        call(player, "create_community_v2", "new_id" to id, "new_name" to name).decodeAs()

    override suspend fun askToJoin(player: String, code: String): CommunityResult? =
        call(player, "ask_to_join_v2", "typed_code" to code).orNull()?.decodeAs()

    override suspend fun cancelJoinRequest(player: String, community: String) {
        call(player, "cancel_join_request_v2", "community" to community)
    }

    override suspend fun answerJoinRequest(player: String, community: String, other: String, isAccepting: Boolean): CommunityResult {
        val parameters = buildJsonObject {
            put("community", community)
            put("other", other)
            put("accepting", isAccepting)
        }
        return rpc(player, "answer_join_request_v2", parameters).decodeAs()
    }

    override suspend fun leaveCommunity(player: String, community: String) {
        call(player, "leave_community_v2", "community" to community)
    }

    override suspend fun expelMember(player: String, community: String, other: String): CommunityResult =
        call(player, "expel_member_v2", "community" to community, "other" to other).decodeAs()

    override suspend fun setAdmin(player: String, community: String, other: String, isAdmin: Boolean): CommunityResult {
        val parameters = buildJsonObject {
            put("community", community)
            put("other", other)
            put("is_admin", isAdmin)
        }
        return rpc(player, "set_admin_v2", parameters).decodeAs()
    }

    override suspend fun renameCommunity(player: String, community: String, name: String): CommunityResult =
        call(player, "rename_community_v2", "community" to community, "new_name" to name).decodeAs()

    override suspend fun replaceCommunityCode(player: String, community: String): CommunityResult =
        call(player, "replace_community_code_v2", "community" to community).decodeAs()

    override suspend fun deleteCommunity(player: String, community: String): CommunityResult =
        call(player, "delete_community_v2", "community" to community).decodeAs()

    private suspend fun call(player: String, function: String, vararg parameters: Pair<String, String>) =
        rpc(player, function, buildJsonObject { parameters.forEach { (name, value) -> put(name, value) } })

    private suspend fun act(player: String, function: String, trade: String, choice: Pair<String, Boolean>, seen: Int? = null): Boolean {
        val parameters = buildJsonObject {
            put("trade", trade)
            put(choice.first, choice.second)
            if (seen != null) put("seen", seen)
        }
        return rpc(player, function, parameters).decodeAs()
    }

    private suspend fun rpc(player: String, function: String, parameters: JsonObject): PostgrestResult = try {
        clientOf(player).postgrest.rpc(function, parameters)
    } catch (e: RestException) {
        throw when (e.statusCode) {
            // What `missing_terms_v2` answers for an account that is gone.
            410 -> AccountDeleted()
            // What `check_name` answers.
            422 -> NameNotAllowed()
            // What `require_terms` answers.
            428 -> TermsNotAccepted()
            // What `limit_tries` answers.
            429 -> TooManyTries()
            else -> e
        }
    }

    private fun PostgrestResult.orNull() = takeIf { it.data != "null" }

    /** The client, once its session is that of [player] and is fresh. */
    private suspend fun clientOf(player: String) = connecting.await().also { client ->
        // An old session is renewed first, which the SDK keeps trying without a connection.
        val status = withTimeoutOrNull(15.seconds) {
            client.auth.sessionStatus.first { it is SessionStatus.Authenticated || it is SessionStatus.NotAuthenticated }
        }
        checkNotNull(status) { "The session could not be renewed" }
        if ((status as? SessionStatus.Authenticated)?.session?.user?.id != player) throw SessionExpired()
    }
}
