package dev.vukio.mazzo

import kotlinx.serialization.Serializable

/** The [communities] of the player, and those that they [asked] to join. */
@Serializable
data class Communities(val communities: List<Community> = emptyList(), val asked: List<AskedCommunity> = emptyList())

/**
 * A Community of the player, with its [members] in the order in which they joined, and the [requests] to join that the player
 * can answer.
 */
@Serializable
data class Community(
    val id: String,
    val name: String,
    val code: String,
    val members: List<CommunityMember>,
    val requests: List<OtherPlayer>,
) {
    /** Null if [player] is not in it. */
    fun roleOf(player: String?) = members.find { it.player == player }?.role

    /** Whether [player] may expel the [other] one, who is in it. */
    fun canExpel(player: String?, other: String) =
        roleOf(player).let { it == CommunityRole.Owner || it == CommunityRole.Admin } && other != player &&
            roleOf(other).let { it != null && it != CommunityRole.Owner }

    /** Who becomes the Owner when the one that there is leaves: the first Admin or else the first member, or null if nobody is left. */
    val nextOwner get() = members.find { it.role == CommunityRole.Admin } ?: members.find { it.role == CommunityRole.Member }
}

@Serializable
data class CommunityMember(val player: String, val name: String, val role: CommunityRole)

/** The server sends these names. */
enum class CommunityRole { Owner, Admin, Member }

/** One that the player asked to join and has no answer yet. */
@Serializable
data class AskedCommunity(val id: String, val name: String)

/** The Community of the player with that [id]. */
data class OpenCommunity(val id: String) : Screen

/** The Spares of the member with that [player], who is not a Friend. */
data class OpenMember(val player: String) : Screen

/** Which Community has a code. */
sealed interface CommunitySearch {
    data object Nobody : CommunitySearch

    data object Unreachable : CommunitySearch

    /** The player tried too many codes that nobody has, and the server answers none for a while. */
    data object TooManyTries : CommunitySearch
}

/**
 * All that a player knows of a Community before joining: its [name], how many [members] it has, and whether they are in or asked.
 * The [id] is to report it.
 */
@Serializable
data class FoundCommunity(val id: String, val name: String, val members: Int, val isMember: Boolean, val hasAsked: Boolean) : CommunitySearch

/** How something that the player did in a Community went. The server sends some of these names. */
enum class CommunityResult {
    Done,

    /** No Community has the code. */
    Nobody,
    TooManyTries,

    /** The player is in as many as they can, counting the requests to join. */
    TooMany,

    /** No other member fits. */
    Full,

    /** Someone else was faster: what it was about is no longer there, or the player may no longer do it. */
    Changed,
    NameNotAllowed,
    Failed,
}
