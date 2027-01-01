"""The server seam: several players call the real functions and access rules of a local Supabase.

Start it first with `npx supabase@3.8.0 start`.
"""

import hmac
import json
import os
import subprocess
import threading
import time
import unittest
import urllib.error
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

STATUS = json.loads(
    subprocess.run(
        ["npx", "--yes", "supabase@3.8.0", "status", "--output", "json"],
        cwd=Path(__file__).parent.parent, check=True, capture_output=True, text=True,
    ).stdout
)
URL = STATUS["API_URL"]


def request(method, path, body=None, key=STATUS["ANON_KEY"], token=None, prefer="return=representation"):
    """Returns the status and the parsed body."""
    call = urllib.request.Request(
        URL + path,
        method=method,
        data=None if body is None else json.dumps(body).encode(),
        headers={
            "apikey": key,
            "Authorization": f"Bearer {token or key}",
            "Content-Type": "application/json",
            "Prefer": prefer,
        },
    )
    try:
        with urllib.request.urlopen(call) as response:
            status, text = response.status, response.read()
    except urllib.error.HTTPError as error:
        with error:
            status, text = error.code, error.read()
    return status, json.loads(text) if text else None


def change(printing, copies, id=None):
    return {"id": id or str(uuid.uuid4()), "language": "en", "printing": printing, "change": copies}


def arrival(printing, copies):
    return {**change(printing, copies), "isArrival": True}


def coming(answer):
    """What an answer says is on the way, by Printing."""
    return {row["printing"]: row["quantity"] for row in answer["onTheWay"]}


def mark(printing, kept, id=None):
    """Whether that Printing is Kept from now on."""
    return {"id": id or str(uuid.uuid4()), "language": "en", "printing": printing, "isKept": kept}


def kept(answer):
    """The marks in an answer, by Printing."""
    return {row["printing"]: row["isKept"] for row in answer["kept"]}


def deck(name, id, change=None):
    """A version of the Deck with that `id`. Without a name, its deletion."""
    content = name and {"name": name, "format": "Standard", "cards": [{"section": "Main", "card": "OP01-016", "quantity": 4}]}
    return {"id": change or str(uuid.uuid4()), "deck": id, "content": content}


def trade(friend, gives=None, gets=None, id=None, recorded=None):
    """A Trade with that `friend`, as the app sends it."""
    recorded = recorded or datetime.now(timezone.utc) - timedelta(hours=1)
    copies = [
        {"isGiven": is_given, "language": "en", "printing": printing, "quantity": quantity}
        for is_given, side in ((True, gives), (False, gets)) for printing, quantity in (side or {}).items()
    ]
    return {"id": id or str(uuid.uuid4()), "friend": friend.id, "date": int(recorded.timestamp() * 1000), "copies": copies}


def old_undo(sent):
    """The changes that undid a Trade made by the function above, in a version from before the acceptance."""
    return [{**change(row["printing"], 0), "trade": sent["id"], "isUndo": True} for row in sent["copies"]]


def old_trade(sent):
    """The same Trade as a version from before the acceptance sent it: the Trade and the changes to the recorder's Collection."""
    changes = [{**change(row["printing"], row["quantity"] * (-1 if row["isGiven"] else 1)), "trade": sent["id"]} for row in sent["copies"]]
    return {"id": sent["id"], "friend": sent["friend"], "date": sent["date"], "toldApart": []}, changes


def sql(text):
    """Runs it as the maintainer or a restore would, with no player signed in."""
    done = subprocess.run(
        ["docker", "exec", "-i", "supabase_db_Mazzo", "psql", "-U", "postgres", "-qAt", "-v", "ON_ERROR_STOP=1", "--single-transaction"],
        input=text, capture_output=True, text=True,
    )
    assert done.returncode == 0, done.stderr
    return done.stdout.strip()


# How many codes that nobody has a player can try in an hour.
LIMIT_OF_TRIES = 20
# No code has a U.
NOBODYS_CODE = "MZ-UUUUU"
NO_COMMUNITYS_CODE = "MC-UUUUUUUU"


class Player:
    """Someone with an account, or without one if there is no token."""

    def __init__(self, token=None, id=None):
        self.token = token
        self.id = id

    def call(self, function, **parameters):
        return request("POST", f"/rest/v1/rpc/{function}", parameters, token=self.token)

    def sync(self, *changes, decks=(), trades=(), marks=(), since=0, joining=False, on_the_way=None):
        """Without `on_the_way`, as 1.1.0 calls it."""
        extra = {} if on_the_way is None else {"new_on_the_way": list(on_the_way)}
        status, body = self.call(
            "sync_account_v2", new_changes=list(changes), new_decks=list(decks), new_trades=list(trades), new_marks=list(marks),
            since=since, joining=joining, **extra,
        )
        assert status == 200, body
        return body

    def old_sync(self, *changes, decks=(), trades=(), since=0, joining=False, function="sync_collection"):
        """As the versions from before a Trade had to be accepted."""
        status, body = self.call(
            function, new_changes=list(changes), new_decks=list(decks), new_trades=list(trades), since=since,
            joining=joining,
        )
        assert status == 200, body
        return body

    def sync_1_0(self, *changes, **rest):
        """As the last versions before 1.1.0."""
        return self.old_sync(*changes, **rest, function="sync_account")

    def propose(self, sent):
        """How it went."""
        status, body = self.call("propose_trade_v2", new_trade=sent)
        assert status == 200, body
        return body

    def answer(self, sent, accepting, seen=1):
        """Whether the Trade ended as this answer says."""
        status, body = self.call("answer_trade_v2", trade=sent["id"], seen=seen, accepting=accepting)
        assert status == 200, body
        return body

    def accept(self, sent, seen=1):
        return self.answer(sent, True, seen)

    def decline(self, sent):
        return self.answer(sent, False)

    def remove(self, sent, declined, seen=1):
        """Whether the Trade is gone."""
        status, body = self.call("remove_trade_v2", trade=sent["id"], seen=seen, declined=declined)
        assert status == 200, body
        return body

    def cancel(self, sent, seen=1):
        return self.remove(sent, False, seen)

    def change(self, sent, gives={}, gets={}, seen=1):
        """How it went."""
        status, body = self.call("change_trade_v2", trade=sent["id"], seen=seen, new_copies=trade(self, gives, gets)["copies"])
        assert status == 200, body
        return body

    def agree(self, sent, seen=1):
        """Whether the Trade is Agreed."""
        status, body = self.call("agree_trade_v2", trade=sent["id"], seen=seen)
        assert status == 200, body
        return body

    def check(self, sent, seen=1):
        """What is wrong now with the Copies in it, as (whether the player gives it, Printing, lacks Copies, is Kept), or None."""
        status, body = self.call("check_trade_v2", trade=sent["id"], seen=seen)
        assert status == 200, body
        return body if body is None else [(row["isGiven"], row["printing"], row["lacksCopies"], row["isKept"]) for row in body]

    def undo(self, function, sent, **parameters):
        """Whether the undo is as this call wants it."""
        status, body = self.call(function, trade=sent["id"], **parameters)
        assert status == 200, body
        return body

    def ask_undo(self, sent):
        return self.undo("request_undo_v2", sent)

    def withdraw_undo(self, sent):
        return self.undo("withdraw_undo_v2", sent)

    def answer_undo(self, sent, accepting):
        return self.undo("answer_undo_v2", sent, accepting=accepting)

    def delete_undone(self, sent):
        """Whether the Trade is gone from their history."""
        return self.undo("delete_undone_trade_v2", sent)

    def trades(self):
        return self.sync()["trades"]

    def collection(self):
        return {row["printing"]: row["quantity"] for row in self.sync()["owned"] if row["quantity"]}

    def decks(self):
        return {row["deck"]: row["content"]["name"] for row in self.sync()["decks"] if row["content"]}

    def friends(self):
        """The names in each part of what the player sees."""
        status, body = self.call("get_friends_v2")
        assert status == 200, body
        return {part: [row["name"] for row in body[part]] for part in ("friends", "received", "sent")}

    def code(self):
        return self.call("get_friends_v2")[1]["code"]

    def block(self, other):
        status, body = self.call("block_player_v2", other=other.id)
        assert status == 200, body
        return body

    def unblock(self, other):
        status, body = self.call("unblock_player_v2", other=other.id)
        assert status == 200, body
        return body

    def blocked(self):
        """The names of those that the player blocked."""
        return [row["name"] for row in self.call("get_friends_v2")[1]["blocked"]]

    def ok(self, function, **parameters):
        """The answer of a function that has to work."""
        status, body = self.call(function, **parameters)
        assert status in (200, 204), body
        return body

    def communities(self):
        """Those that the player is in, by name."""
        return {community["name"]: community for community in self.ok("get_communities_v2")["communities"]}

    def create_community(self, name):
        """The new Community, as its Owner sees it."""
        assert self.ok("create_community_v2", new_id=str(uuid.uuid4()), new_name=name) == "Done"
        return self.communities()[name]

    def find_community(self, community):
        return self.ok("find_community_v2", typed_code=community["code"])

    def ask_to_join(self, community):
        return self.ok("ask_to_join_v2", typed_code=community["code"])

    def answer_join(self, community, other, accepting=True):
        return self.ok("answer_join_request_v2", community=community["id"], other=other.id, accepting=accepting)

    def request_member(self, other):
        """The Friends and requests of the player, or None if nobody can be asked with that id."""
        return self.ok("request_member_v2", other=other.id)

    def leave(self, community):
        self.ok("leave_community_v2", community=community["id"])

    def spares(self, **versions):
        """The raw answer with what the other members offer, by the id of each one, having the `versions` by id."""
        answer = self.ok("get_spares_v2", versions=versions)
        assert len(answer) == len({row["player"] for row in answer}), answer
        return {row["player"]: row for row in answer}

    def expel(self, community, other):
        return self.ok("expel_member_v2", community=community["id"], other=other.id)

    def set_admin(self, community, other, is_admin=True):
        return self.ok("set_admin_v2", community=community["id"], other=other.id, is_admin=is_admin)

    def rename(self, community, name):
        return self.ok("rename_community_v2", community=community["id"], new_name=name)

    def replace_community_code(self, community):
        return self.ok("replace_community_code_v2", community=community["id"])

    def delete_community(self, community):
        return self.ok("delete_community_v2", community=community["id"])

    def report(self, other, reason="OffensiveName", explanation=""):
        """How it went."""
        status, body = self.call("report_player_v2", other=other.id, reason=reason, explanation=explanation)
        assert status == 200, body
        return body

    def report_community(self, community, reason="OffensiveName", explanation=""):
        """How it went."""
        return self.ok("report_community_v2", community=community["id"], reason=reason, explanation=explanation)

    def report_outcomes(self):
        """What the player has yet to see of the Reports that were reviewed."""
        status, body = self.call("get_report_outcomes_v2")
        assert status == 200, body
        return body

    def register(self, fid, sign_in="now"):
        """Lets the phone with that id get this player's notifications."""
        status, body = self.call("register_phone_v2", fid=fid, sign_in=sign_in)
        assert status == 204, body

    def remove_phone(self, sign_in):
        """What signing out does, with the value that the phone had registered."""
        status, body = self.call("remove_phone_v2", sign_in=sign_in)
        assert status == 204, body

    def missing_terms(self):
        """The version of the terms to accept, or None."""
        status, body = self.call("missing_terms_v2")
        assert status == 200, body
        return body

    def accept_terms(self, seen=1):
        status, body = self.call("accept_terms_v2", seen=seen)
        assert status == 204, body

    def friend_collections(self, **versions):
        """What the player downloads of each Friend, by name, having the `versions` by id."""
        status, body = self.call("get_friend_collections_v2", versions=versions)
        assert status == 200, body
        return {friend["name"]: friend for friend in body}


def suspend(player, reason="Insults"):
    sql(f"select public.suspend_player('{player.id}', '{reason}')")


def lift(player):
    sql(f"select public.lift_suspension('{player.id}')")


def remove_name(player):
    sql(f"select public.remove_name('{player.id}')")


def named_player(name):
    player = new_player()
    assert player.call("change_name_v2", new_name=name)[0] == 204
    return player


def make_friends(one, other):
    one.call("request_friend_v2", typed_code=other.code())
    other.call("request_friend_v2", typed_code=one.code())


def join(owner, community, *players):
    """Each of the `players` asks and is accepted, in that order."""
    for player in players:
        assert (player.ask_to_join(community), owner.answer_join(community, player)) == ("Done", "Done")


def store_copy_limits(**limits):
    """As the daily job of the Catalogue."""
    status, body = request("POST", "/rest/v1/rpc/store_copy_limits", {"limits": limits}, key=STATUS["SERVICE_ROLE_KEY"])
    assert status == 204, body


def new_player(has_accepted=True):
    """Without having accepted the terms, the server only knows what Google said."""
    email, password = f"{uuid.uuid4()}@example.com", str(uuid.uuid4())
    status, user = request("POST", "/auth/v1/signup", {
        "email": email, "password": password, "data": {"full_name": "Google Name", "avatar_url": "https://example.com/me.png"},
    })
    assert status == 200, user
    player = Player(user["access_token"], user["user"]["id"])
    if has_accepted:
        player.accept_terms()
    return player


class SyncTest(unittest.TestCase):
    def setUp(self):
        self.ana = new_player()

    def test_two_devices_add_up(self):
        self.ana.sync(change("OP01-016", 2))
        self.ana.sync(change("OP01-016", 1), change("OP01-025", 1))

        self.assertEqual({"OP01-016": 3, "OP01-025": 1}, self.ana.collection())

    def test_a_retry_never_counts_twice(self):
        first, second = change("OP01-016", 2), change("OP01-016", 1)
        self.ana.sync(first)

        # The answer got lost, and the player added another one before trying again.
        answer = self.ana.sync(first, second)

        self.assertEqual([{"language": "en", "printing": "OP01-016", "quantity": 3}], answer["owned"])

    def test_retries_at_the_same_time_count_once(self):
        same = [change("OP01-016", 1), change("OP01-025", 1)]

        with ThreadPoolExecutor(8) as pool:
            list(pool.map(lambda _: self.ana.sync(*same), range(8)))

        self.assertEqual({"OP01-016": 1, "OP01-025": 1}, self.ana.collection())

    def test_no_quantity_drops_below_0(self):
        self.ana.sync(change("OP01-016", 1))
        self.ana.sync(change("OP01-016", -1))

        # Another device took the same Copy away while offline, and then added one.
        self.ana.sync(change("OP01-016", -1), change("OP01-016", 1), change("OP01-025", -1))

        self.assertEqual({"OP01-016": 1}, self.ana.collection())

    def test_only_what_changed_is_downloaded(self):
        before = self.ana.sync(change("OP01-016", 1), change("OP01-025", 1))

        after = self.ana.sync(change("OP01-025", -1), since=before["version"])

        self.assertEqual([{"language": "en", "printing": "OP01-025", "quantity": 0}], after["owned"])
        self.assertEqual([], self.ana.sync(since=after["version"])["owned"])

    def test_a_collection_is_not_cut_short(self):
        self.ana.sync(*(change(f"OP01-{number}", 1) for number in range(1500)))

        self.assertEqual(1500, len(self.ana.collection()))

    def test_a_device_joins_an_empty_account(self):
        first = change("OP01-016", 2)
        self.assertFalse(self.ana.sync(first, joining=True)["refused"])

        # The answer got lost, so it asks to join an account that by now has its own Copies.
        retry = self.ana.sync(first, change("OP01-016", 1), joining=True)

        self.assertFalse(retry["refused"])
        self.assertEqual({"OP01-016": 3}, self.ana.collection())

    def test_a_device_with_copies_does_not_join_an_account_with_copies(self):
        self.ana.sync(change("OP01-016", 2))

        self.assertTrue(self.ana.sync(change("OP01-025", 1), joining=True)["refused"])

        self.assertEqual({"OP01-016": 2}, self.ana.collection())

    def test_a_refused_device_can_add_its_copies_once(self):
        self.ana.sync(change("OP01-016", 2))
        copies = [change("OP01-016", 1), change("OP01-025", 3)]
        self.assertTrue(self.ana.sync(*copies, joining=True)["refused"])

        # The player chose to add them, and the first answer got lost.
        self.ana.sync(*copies)
        answer = self.ana.sync(*copies)

        self.assertEqual({"OP01-016": 3, "OP01-025": 3}, {row["printing"]: row["quantity"] for row in answer["owned"]})

    def test_a_device_without_copies_joins_any_account(self):
        self.ana.sync(change("OP01-016", 2))

        answer = self.ana.sync(joining=True)

        self.assertFalse(answer["refused"])
        self.assertEqual([{"language": "en", "printing": "OP01-016", "quantity": 2}], answer["owned"])

    def test_the_display_name_is_the_one_the_player_chooses(self):
        self.assertIsNone(self.ana.sync()["name"])

        self.assertEqual(204, self.ana.call("change_name_v2", new_name="  Ana ")[0])
        self.assertEqual("Ana", self.ana.sync()["name"])

        for name in ("  ", "a" * 41):
            self.assertEqual(400, self.ana.call("change_name_v2", new_name=name)[0])
        self.assertEqual("Ana", self.ana.sync()["name"])

    def test_the_name_can_be_chosen_before_the_first_sync(self):
        self.assertEqual(204, self.ana.call("change_name_v2", new_name="Ana")[0])

        self.assertEqual("Ana", self.ana.sync()["name"])


class DecksTest(unittest.TestCase):
    def setUp(self):
        self.ana = new_player()
        self.id = str(uuid.uuid4())

    def test_a_deck_comes_back_whole(self):
        sent = deck("Zoro", self.id)

        answer = self.ana.sync(decks=[sent])

        self.assertEqual([{"deck": self.id, "content": sent["content"]}], answer["decks"])
        self.assertEqual([], self.ana.sync(since=answer["version"])["decks"])

    def test_the_last_version_to_arrive_wins(self):
        first = deck("Zoro", self.id)
        self.ana.sync(decks=[first])
        self.ana.sync(decks=[deck("Nami", self.id)])

        # A retry is not a later version.
        answer = self.ana.sync(decks=[first])

        self.assertEqual(["Nami"], [row["content"]["name"] for row in answer["decks"]])

    def test_a_deletion_beats_an_edit(self):
        before = self.ana.sync(decks=[deck("Zoro", self.id)])
        self.ana.sync(decks=[deck(None, self.id)])

        answer = self.ana.sync(decks=[deck("Nami", self.id)], since=before["version"])

        self.assertEqual([{"deck": self.id, "content": None}], answer["decks"])

    def test_a_device_with_decks_joins_only_an_account_without_data(self):
        first = deck("Zoro", self.id)
        self.assertFalse(self.ana.sync(decks=[first], joining=True)["refused"])
        # The answer got lost and the player edited the Deck, so both changes travel with what it is now.
        retry = [deck("Nami", self.id, change=first["id"]), deck("Nami", self.id)]
        self.assertFalse(self.ana.sync(decks=retry, joining=True)["refused"])

        other = deck("Luffy", str(uuid.uuid4()))
        self.assertTrue(self.ana.sync(decks=[other], joining=True)["refused"])
        self.assertTrue(self.ana.sync(change("OP01-016", 1), joining=True)["refused"])
        # Nor one whose data was copied from another device, with the same Deck.
        self.assertTrue(self.ana.sync(decks=[deck("Old", self.id)], joining=True)["refused"])
        self.assertEqual({self.id: "Nami"}, self.ana.decks())

        # The player chose to add it, and the first answer got lost.
        for _ in range(2):
            self.ana.sync(decks=[other])
        self.assertEqual({self.id: "Nami", other["deck"]: "Luffy"}, self.ana.decks())

    def test_deleted_decks_do_not_count_as_data(self):
        self.ana.sync(decks=[deck("Zoro", self.id), deck(None, self.id)])
        other = str(uuid.uuid4())

        self.assertFalse(self.ana.sync(decks=[deck("Nami", other)], joining=True)["refused"])
        # Nor on the device.
        self.assertFalse(self.ana.sync(decks=[deck(None, str(uuid.uuid4()))], joining=True)["refused"])

        self.assertEqual({other: "Nami"}, self.ana.decks())

    def test_an_app_from_before_decks_still_syncs(self):
        status, answer = self.ana.call("sync_collection", new_changes=[change("OP01-016", 1)], since=0, joining=True)

        self.assertEqual((200, 1), (status, len(answer["owned"])))


def seen(friends=(), received=(), sent=()):
    return {"friends": list(friends), "received": list(received), "sent": list(sent)}


class KeptTest(unittest.TestCase):
    def setUp(self):
        self.ana = named_player("Ana")

    def test_a_mark_stays_whatever_the_quantity_until_it_is_removed(self):
        self.ana.sync(change("OP01-016", 1), marks=[mark("OP01-016", True), mark("OP01-025", True)])
        self.ana.sync(change("OP01-016", -1))

        self.assertEqual({"OP01-016": True, "OP01-025": True}, kept(self.ana.sync()))
        self.assertEqual({"OP01-016": False, "OP01-025": True}, kept(self.ana.sync(marks=[mark("OP01-016", False)])))

    def test_the_last_mark_to_arrive_wins_and_a_retry_does_not_arrive_again(self):
        first = mark("OP01-016", True)
        self.ana.sync(marks=[first])
        self.ana.sync(marks=[mark("OP01-016", False)])

        self.assertEqual({"OP01-016": False}, kept(self.ana.sync(marks=[first])))
        self.assertEqual({"OP01-016": True}, kept(self.ana.sync(marks=[mark("OP01-016", True)])))

    def test_only_what_changed_is_downloaded(self):
        before = self.ana.sync(marks=[mark("OP01-016", True)])
        after = self.ana.sync(marks=[mark("OP01-025", True)], since=before["version"])

        self.assertEqual({"OP01-025": True}, kept(after))
        self.assertEqual({}, kept(self.ana.sync(since=after["version"])))

    def test_marks_alone_never_refuse_a_device(self):
        self.ana.sync(marks=[mark("OP01-016", True)])
        # The account has only marks, and then only the device does.
        answer = self.ana.sync(change("OP01-016", 1), marks=[mark("OP01-025", True)], joining=True)
        self.assertEqual((False, {"OP01-016": True, "OP01-025": True}), (answer["refused"], kept(answer)))
        answer = self.ana.sync(marks=[mark("OP01-001", True)], joining=True)
        self.assertEqual((False, {"OP01-016", "OP01-025", "OP01-001"}), (answer["refused"], set(kept(answer))))

        # With Copies in both, the marks do not count either.
        refused = self.ana.sync(change("OP01-016", 1), marks=[mark("OP01-040", True)], joining=True)
        self.assertEqual((True, {}), (refused["refused"], kept(refused)))
        self.assertNotIn("OP01-040", kept(self.ana.sync()))

    def test_only_friends_see_the_marks_and_only_those_that_changed(self):
        luis, eve = named_player("Luis"), named_player("Eve")
        make_friends(self.ana, luis)
        self.ana.sync(change("OP01-016", 2), marks=[mark("OP01-016", True)])

        ana = luis.friend_collections()["Ana"]
        self.assertEqual({"OP01-016": True}, kept(ana))
        self.assertEqual({}, eve.friend_collections())
        self.ana.sync(marks=[mark("OP01-016", False), mark("OP01-025", True)])
        changed = luis.friend_collections(**{self.ana.id: ana["version"]})["Ana"]
        self.assertEqual(({"OP01-016": False, "OP01-025": True}, []), (kept(changed), changed["owned"]))
        self.assertEqual({}, kept(luis.friend_collections(**{self.ana.id: changed["version"]})["Ana"]))
        self.assertEqual({}, kept(luis.sync()))


class FriendsTest(unittest.TestCase):
    def setUp(self):
        self.ana, self.luis = named_player("Ana"), named_player("Luis")

    def request(self, sender, receiver):
        status, answer = sender.call("request_friend_v2", typed_code=receiver.code())
        self.assertEqual(200, status, answer)
        self.assertIsNotNone(answer)

    def assert_seen(self, ana, luis):
        self.assertEqual((ana, luis), (self.ana.friends(), self.luis.friends()))

    def test_each_player_has_a_code_that_stays(self):
        code = self.ana.code()

        self.assertRegex(code, "^MZ-[0-9A-HJKMNP-TV-Z]{5}$")
        self.assertEqual(code, self.ana.code())
        self.assertNotEqual(code, self.luis.code())

    def test_a_code_gives_the_name_however_it_is_written(self):
        code = self.ana.code()
        plain = code.replace("-", "")
        misread = "MZ" + plain[2:].replace("0", "o").replace("1", "l")

        for typed in (code, f" {code.lower()} ", plain, plain[2:], misread, f"My code: {code}", f"Add me: https://mazzo.vukio.dev/add/{code}"):
            with self.subTest(typed=typed):
                self.assertEqual((200, "Ana"), self.luis.call("find_player", typed_code=typed))
                self.assertEqual((200, {"type": "none", "name": "Ana"}), self.luis.call("find_code_owner_v2", typed_code=typed))
                self.assertEqual((200, {"type": "self"}), self.ana.call("find_code_owner_v2", typed_code=typed))
        # Looking is not asking.
        self.assert_seen(seen(), seen())

    def test_a_code_of_nobody_else_gives_nothing(self):
        unnamed = new_player()
        for typed in ("", "%", "MZ-_____", self.ana.code()[:-1], self.luis.code(), unnamed.code()):
            for function in ("find_player", "request_friend_v2"):
                with self.subTest(typed=typed, function=function):
                    self.assertEqual((200, None), self.luis.call(function, typed_code=typed))
            if typed != self.luis.code():
                with self.subTest(typed=typed, function="find_code_owner_v2"):
                    self.assertEqual((200, None), self.luis.call("find_code_owner_v2", typed_code=typed))

    def test_a_code_says_how_its_owner_is_related_and_gives_the_id_only_with_a_request(self):
        eva = named_player("Eva")

        def assert_owners(of_luis, of_ana):
            """What Ana gets with the code of Luis, and Luis with hers."""
            for caller, owner, name, type in ((self.ana, self.luis, "Luis", of_luis), (self.luis, self.ana, "Ana", of_ana)):
                rest = {"name": name} if type == "none" else {"player": {"player": owner.id, "name": name}}
                self.assertEqual((200, {"type": type, **rest}), caller.call("find_code_owner_v2", typed_code=owner.code()))
                # Whatever there is between them, nobody else learns it.
                self.assertEqual((200, {"type": "none", "name": name}), eva.call("find_code_owner_v2", typed_code=owner.code()))

        assert_owners("none", "none")
        self.request(self.ana, self.luis)
        assert_owners("sent", "received")
        self.luis.call("accept_request_v2", sender=self.ana.id)
        assert_owners("friend", "friend")
        self.luis.call("end_friendship_v2", friend=self.ana.id)
        assert_owners("none", "none")

    def test_an_accepted_request_makes_them_friends(self):
        self.request(self.ana, self.luis)
        self.assert_seen(seen(sent=["Luis"]), seen(received=["Ana"]))

        for _ in range(2):
            self.assertEqual(200, self.luis.call("accept_request_v2", sender=self.ana.id)[0])
        self.assert_seen(seen(friends=["Luis"]), seen(friends=["Ana"]))

        # Too late for any of these.
        self.request(self.ana, self.luis)
        self.luis.call("decline_request_v2", sender=self.ana.id)
        self.ana.call("cancel_request_v2", receiver=self.luis.id)
        self.assert_seen(seen(friends=["Luis"]), seen(friends=["Ana"]))

    def test_crossed_requests_make_them_friends(self):
        self.request(self.ana, self.luis)
        self.request(self.luis, self.ana)

        self.assert_seen(seen(friends=["Luis"]), seen(friends=["Ana"]))

    def test_requests_crossed_at_the_same_time_make_them_friends(self):
        for _ in range(5):
            self.setUp()
            calls = [(self.ana, self.luis.code()), (self.luis, self.ana.code())]
            with ThreadPoolExecutor(2) as pool:
                list(pool.map(lambda call: call[0].call("request_friend_v2", typed_code=call[1]), calls))

            self.assert_seen(seen(friends=["Luis"]), seen(friends=["Ana"]))

    def test_accepting_while_the_other_one_cancels_never_turns_the_request_around(self):
        for _ in range(30):
            self.request(self.ana, self.luis)
            calls = [(self.luis, "accept_request_v2", {"sender": self.ana.id}), (self.ana, "cancel_request_v2", {"receiver": self.luis.id})]
            with ThreadPoolExecutor(2) as pool:
                list(pool.map(lambda call: call[0].call(call[1], **call[2]), calls))

            if self.ana.friends()["friends"]:
                self.assert_seen(seen(friends=["Luis"]), seen(friends=["Ana"]))
                self.ana, self.luis = named_player("Ana"), named_player("Luis")
            else:
                self.assert_seen(seen(), seen())

    def test_a_declined_or_cancelled_request_disappears_and_can_be_sent_again(self):
        for player, function, parameters in (
            (self.luis, "decline_request_v2", {"sender": self.ana.id}),
            (self.ana, "cancel_request_v2", {"receiver": self.luis.id}),
        ):
            with self.subTest(function=function):
                self.request(self.ana, self.luis)
                self.assertEqual(200, player.call(function, **parameters)[0])
                self.assert_seen(seen(), seen())

                self.luis.call("accept_request_v2", sender=self.ana.id)
                self.assert_seen(seen(), seen())

    def test_a_new_code_stops_the_old_one_and_keeps_friends_and_requests(self):
        eva = named_player("Eva")
        self.request(self.ana, self.luis)
        self.luis.call("accept_request_v2", sender=self.ana.id)
        self.request(eva, self.ana)
        old = self.ana.code()

        status, answer = self.ana.call("replace_code_v2")

        self.assertEqual((200, self.ana.code()), (status, answer["code"]))
        self.assertNotEqual(old, answer["code"])
        self.assertEqual((200, None), eva.call("find_player", typed_code=old))
        self.assertEqual((200, None), eva.call("find_code_owner_v2", typed_code=old))
        self.assertEqual((200, None), eva.call("request_friend_v2", typed_code=old))
        self.assertEqual((200, "Ana"), eva.call("find_player", typed_code=answer["code"]))
        self.assert_seen(seen(friends=["Luis"], received=["Eva"]), seen(friends=["Ana"]))

    def test_a_player_without_a_name_cannot_ask(self):
        self.assertEqual(400, new_player().call("request_friend_v2", typed_code=self.ana.code())[0])

        self.assertEqual(seen(), self.ana.friends())

    def test_past_the_limit_of_failed_tries_no_function_says_anything_until_an_hour_passes(self):
        code, functions = self.ana.code(), ("find_player", "find_code_owner_v2", "request_friend_v2", "find_code_owner")
        for number in range(LIMIT_OF_TRIES):
            # A code that somebody has never counts.
            self.assertEqual((200, "Ana"), self.luis.call("find_player", typed_code=code))
            self.assertEqual((200, None), self.luis.call(functions[number % 4], typed_code=NOBODYS_CODE))

        for function in functions:
            for typed in (code, NOBODYS_CODE, self.luis.code()):
                with self.subTest(function=function, typed=typed):
                    status, answer = self.luis.call(function, typed_code=typed)
                    # The apps before 1.1.0 show any of these as having no connection, except 401.
                    self.assertEqual((429, "Too many failed tries of a code"), (status, answer["message"]))
        self.assert_seen(seen(), seen())
        # Each player has a count of their own.
        self.assertEqual((200, "Luis"), self.ana.call("find_player", typed_code=self.luis.code()))

        self.wait(self.luis, "59 minutes")
        self.assertEqual(429, self.luis.call("find_player", typed_code=code)[0])
        self.wait(self.luis, "1 minute")
        for _ in range(LIMIT_OF_TRIES):
            self.assertEqual((200, None), self.luis.call("find_code_owner_v2", typed_code=NOBODYS_CODE))
        self.assertEqual(429, self.luis.call("find_code_owner_v2", typed_code=code)[0])

    def test_failed_tries_at_the_same_time_do_not_pass_the_limit(self):
        with ThreadPoolExecutor(8) as pool:
            tries = pool.map(lambda _: self.luis.call("find_code_owner_v2", typed_code=NOBODYS_CODE)[0], range(LIMIT_OF_TRIES + 10))
            self.assertEqual([200] * LIMIT_OF_TRIES + [429] * 10, sorted(tries))

    def test_a_player_of_an_older_version_who_never_synced_can_try_a_code(self):
        self.assertEqual((200, None), new_player(has_accepted=False).call("find_player", typed_code=NOBODYS_CODE))

    def wait(self, player, time):
        """As if that `time` had passed since the first failed try of the player."""
        sql(f"update public.failed_tries set since = since - interval '{time}' where player = '{player.id}'")

    def test_a_stranger_cannot_answer_a_request_for_someone_else(self):
        self.request(self.ana, self.luis)
        eve = named_player("Eve")

        for function, parameter in (
            ("accept_request_v2", "sender"), ("decline_request_v2", "sender"), ("cancel_request_v2", "receiver"),
        ):
            for player in (self.ana, self.luis):
                with self.subTest(function=function):
                    self.assertEqual(200, eve.call(function, **{parameter: player.id})[0])
        # Nor can Ana accept her own.
        self.ana.call("accept_request_v2", sender=self.luis.id)

        self.assertEqual(seen(), eve.friends())
        self.assert_seen(seen(sent=["Luis"]), seen(received=["Ana"]))


class FriendCollectionsTest(unittest.TestCase):
    def setUp(self):
        self.ana, self.luis = named_player("Ana"), named_player("Luis")
        self.ana.sync(change("OP01-016", 2), change("OP01-025", 1))

    def copies(self, player, **versions):
        """The quantities that the player downloads of each Friend."""
        return {
            name: {row["printing"]: row["quantity"] for row in friend["owned"]}
            for name, friend in player.friend_collections(**versions).items()
        }

    def test_friends_read_the_whole_collection_of_each_other(self):
        self.luis.sync(change("OP01-001", 1))
        make_friends(self.ana, self.luis)

        self.assertEqual({"Ana": {"OP01-016": 2, "OP01-025": 1}}, self.copies(self.luis))
        self.assertEqual({"Luis": {"OP01-001": 1}}, self.copies(self.ana))
        self.assertEqual(self.ana.id, self.luis.friend_collections()["Ana"]["player"])

    def test_nobody_else_reads_it(self):
        make_friends(self.ana, self.luis)
        # A Friend of a Friend, and someone whose request has no answer, in either direction.
        eve, sender, receiver = named_player("Eve"), named_player("Sender"), named_player("Receiver")
        make_friends(eve, self.luis)
        sender.call("request_friend_v2", typed_code=self.ana.code())
        self.ana.call("request_friend_v2", typed_code=receiver.code())

        self.assertEqual({"Luis": {}}, self.copies(eve))
        # Not even by naming her.
        for player in (sender, receiver):
            self.assertEqual({}, self.copies(player, **{self.ana.id: 0}))

    def test_only_what_changed_is_downloaded(self):
        make_friends(self.ana, self.luis)
        before = self.luis.friend_collections()["Ana"]["version"]
        self.ana.sync(change("OP01-016", -2), change("OP01-001", 1))

        self.assertEqual({"Ana": {"OP01-016": 0, "OP01-001": 1}}, self.copies(self.luis, **{self.ana.id: before}))

        now = self.luis.friend_collections()["Ana"]["version"]
        self.assertEqual({"Ana": {}}, self.copies(self.luis, **{self.ana.id: now}))

    def test_a_changed_name_reaches_friends(self):
        make_friends(self.ana, self.luis)
        self.ana.call("change_name_v2", new_name="Anita")

        self.assertEqual(["Anita"], list(self.luis.friend_collections()))

    def test_after_a_friendship_ends_neither_reads_anything_new(self):
        make_friends(self.ana, self.luis)
        before = self.luis.friend_collections()["Ana"]["version"]

        # Ana ends it alone.
        status, answer = self.ana.call("end_friendship_v2", friend=self.luis.id)

        self.assertEqual((200, []), (status, answer["friends"]))
        self.ana.sync(change("OP01-001", 1))
        self.ana.call("change_name_v2", new_name="Anita")
        self.assertEqual({}, self.copies(self.luis, **{self.ana.id: before}))
        self.assertEqual({}, self.copies(self.luis))
        self.assertEqual({}, self.copies(self.ana))
        # Nor is there any notice, or a request left over.
        self.assertEqual(seen(), self.luis.friends())
        self.assertEqual(seen(), self.ana.friends())

    def test_becoming_friends_again_takes_a_new_request(self):
        make_friends(self.ana, self.luis)
        self.ana.call("end_friendship_v2", friend=self.luis.id)

        # The answer to the old request is worth nothing.
        self.luis.call("accept_request_v2", sender=self.ana.id)
        self.assertEqual({}, self.copies(self.luis))
        self.luis.call("request_friend_v2", typed_code=self.ana.code())
        self.assertEqual(seen(received=["Luis"]), self.ana.friends())
        self.assertEqual({}, self.copies(self.luis))

        self.ana.call("accept_request_v2", sender=self.luis.id)
        self.assertEqual({"Ana": {"OP01-016": 2, "OP01-025": 1}}, self.copies(self.luis))

    def test_ending_a_friendship_touches_no_request_and_no_other_friendship(self):
        make_friends(self.ana, self.luis)
        eva = named_player("Eva")
        make_friends(self.ana, eva)
        sender = named_player("Sender")
        sender.call("request_friend_v2", typed_code=self.ana.code())

        # Neither from a stranger, nor when there is only a request, nor twice, nor with oneself.
        self.assertEqual(200, self.ana.call("end_friendship_v2", friend=self.ana.id)[0])
        self.assertEqual(200, sender.call("end_friendship_v2", friend=self.luis.id)[0])
        for player, other in ((sender, self.ana), (self.ana, sender), (self.ana, eva), (self.ana, eva)):
            self.assertEqual(200, player.call("end_friendship_v2", friend=other.id)[0])

        self.assertEqual(seen(friends=["Luis"], received=["Sender"]), self.ana.friends())
        self.assertEqual(seen(sent=["Ana"]), sender.friends())

    def test_a_deck_is_never_part_of_it(self):
        make_friends(self.ana, self.luis)
        self.ana.sync(decks=[deck("Zoro", str(uuid.uuid4()))])

        ana = self.luis.friend_collections()["Ana"]
        self.assertEqual({"player", "name", "version", "owned", "kept", "hasAcceptedTerms", "inDecks"}, set(ana))
        self.assertNotIn("Zoro", json.dumps(ana))
        self.assertEqual([{"card", "canGive"}], [set(row) for row in ana["inDecks"]])

    def in_decks(self, **versions):
        """How many Copies of each Card Ana can give without leaving a Deck short, as Luis downloads it."""
        rows = self.luis.friend_collections(**versions)["Ana"]["inDecks"]
        return rows and {row["card"]: row["canGive"] for row in rows}

    def test_the_deck_that_uses_the_most_says_how_many_copies_can_be_given(self):
        make_friends(self.ana, self.luis)
        self.assertEqual([], self.in_decks())

        def using(copies, card="OP01-016", section="Main"):
            return {"section": section, "card": card, "quantity": copies}

        def save(id, *cards):
            content = {"name": "Zoro", "format": "Standard", "cards": cards}
            return self.ana.sync(decks=[{"id": str(uuid.uuid4()), "deck": id, "content": content}])

        # 8 Copies, some of them Kept and in another language.
        japanese = {**change("OP01-016", 2), "language": "ja"}
        self.ana.sync(change("OP01-016_p1", 4), japanese, marks=[mark("OP01-016_p1", True)])
        first, second = str(uuid.uuid4()), str(uuid.uuid4())
        # A Card that she does not own does not travel.
        save(first, using(4), using(1, "OP01-001", "Leader"))
        self.assertEqual({"OP01-016": 4}, self.in_decks())
        save(second, using(3), using(2, "OP01-025"))
        self.assertEqual({"OP01-016": 4, "OP01-025": 0}, self.in_decks())

        # Nor one whose Copies are gone.
        self.ana.sync(change("OP01-025", -1))
        self.assertEqual({"OP01-016": 4}, self.in_decks())
        # They all travel when anything changes, and nothing does otherwise.
        before = self.luis.friend_collections()["Ana"]["version"]
        self.assertIsNone(self.in_decks(**{self.ana.id: before}))
        self.ana.sync(decks=[deck(None, first)])
        self.assertEqual({"OP01-016": 5}, self.in_decks(**{self.ana.id: before}))

    def test_a_deck_that_the_app_did_not_write_stops_nobody(self):
        make_friends(self.ana, self.luis)
        wrong = [3, {}, {"card": "OP01-016"}, {"card": "OP01-016", "quantity": "a"}, {"card": "OP01-016", "quantity": 10**30}]
        for cards, expected in ((7, []), ("a", []), (wrong, [{"card": "OP01-016", "canGive": 0}])):
            content = {"name": "Zoro", "format": "Standard", "cards": cards}
            self.ana.sync(decks=[{"id": str(uuid.uuid4()), "deck": str(uuid.uuid4()), "content": content}])
            self.assertEqual(expected, self.luis.friend_collections()["Ana"]["inDecks"])


def moved(*copies):
    """What a Trade moves, as (whether the player gives it, Printing, quantity, how many the giver lost)."""
    return sorted((row["isGiven"], row["printing"], row["quantity"], row["removed"]) for row in copies)


class TradesCase(unittest.TestCase):
    """Two Friends. Ana has 3 Copies of OP01-016 and Luis 2 of OP01-025."""

    def setUp(self):
        self.ana, self.luis = named_player("Ana"), named_player("Luis")
        make_friends(self.ana, self.luis)
        self.ana.sync(change("OP01-016", 3))
        self.luis.sync(change("OP01-025", 2))

    def assert_collections(self, ana, luis):
        self.assertEqual((ana, luis), (self.ana.collection(), self.luis.collection()))

    def assert_states(self, ana, luis):
        """The state of each Trade that each of them sees."""
        self.assertEqual((ana, luis), tuple([row["state"] for row in who.trades()] for who in (self.ana, self.luis)))

    def record(self, *trades):
        """Ana records them, and each has to be new."""
        self.assertEqual([], self.ana.sync(trades=trades)["rejected"])

    def apply(self, sent):
        self.record(sent)
        self.assertTrue(self.luis.accept(sent))


class TradesTest(TradesCase):
    def test_a_recorded_trade_waits_and_changes_neither_collection(self):
        before = self.luis.sync()["version"]
        answer = self.ana.sync(trades=[trade(self.luis, gives={"OP01-016": 2}, gets={"OP01-025": 1})])

        self.assertEqual([], answer["rejected"])
        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})
        seen = self.luis.sync(since=before)
        self.assertEqual([], seen["owned"])
        (hers,), (his,) = answer["trades"], seen["trades"]
        self.assertEqual(("Pending", "Pending"), (hers["state"], his["state"]))
        self.assertEqual((self.luis.id, "Luis", True), (hers["friend"], hers["friendName"], hers["isMine"]))
        self.assertEqual((self.ana.id, "Ana", False), (his["friend"], his["friendName"], his["isMine"]))
        self.assertEqual((hers["id"], hers["date"]), (his["id"], his["date"]))
        self.assertEqual([(False, "OP01-025", 1, None), (True, "OP01-016", 2, None)], moved(*hers["copies"]))
        self.assertEqual([(False, "OP01-016", 2, None), (True, "OP01-025", 1, None)], moved(*his["copies"]))

    def test_accepting_changes_both_collections_and_both_download_it(self):
        sent = trade(self.luis, gives={"OP01-016": 2}, gets={"OP01-025": 1})
        self.record(sent)
        ana, luis = self.ana.sync()["version"], self.luis.sync()["version"]

        self.assertTrue(self.luis.accept(sent))

        self.assert_collections({"OP01-016": 1, "OP01-025": 1}, {"OP01-016": 2, "OP01-025": 1})
        for answer in (self.ana.sync(since=ana), self.luis.sync(since=luis)):
            self.assertEqual([(sent["id"], "Accepted")], [(row["id"], row["state"]) for row in answer["trades"]])
            self.assertEqual({"OP01-016", "OP01-025"}, {row["printing"] for row in answer["owned"]})
            self.assertEqual([], answer["removed"])

    def test_declining_changes_nothing_and_only_the_recorder_still_sees_it(self):
        sent = trade(self.luis, gives={"OP01-016": 2}, gets={"OP01-025": 1})
        self.record(sent)
        ana, luis = self.ana.sync()["version"], self.luis.sync()["version"]

        self.assertTrue(self.luis.decline(sent))

        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})
        self.assert_states(["Declined"], [])
        self.assertEqual(["Declined"], [row["state"] for row in self.ana.sync(since=ana)["trades"]])
        # Every phone of Luis has to remove it.
        self.assertEqual([sent["id"]], self.luis.sync(since=luis)["removed"])
        self.assertEqual([], self.ana.sync()["removed"])

    def test_the_first_answer_wins_and_repeating_it_is_not_an_error(self):
        for first, state in ((True, "Accepted"), (False, "Declined")):
            with self.subTest(state):
                self.setUp()
                sent = trade(self.luis, gives={"OP01-016": 1})
                self.record(sent)

                self.assertTrue(self.luis.answer(sent, first))
                self.assertTrue(self.luis.answer(sent, first))
                self.assertFalse(self.luis.answer(sent, not first))

                self.assertEqual([state], [row["state"] for row in self.ana.trades()])
                self.assertEqual(2 if first else 3, self.ana.collection()["OP01-016"])

    def test_answers_at_the_same_time_apply_once(self):
        for _ in range(5):
            self.setUp()
            sent = trade(self.luis, gives={"OP01-016": 1}, gets={"OP01-025": 1})
            self.record(sent)

            with ThreadPoolExecutor(8) as pool:
                answers = list(pool.map(lambda accepting: self.luis.answer(sent, accepting), [True, False] * 4))

            is_accepted = answers[0]
            self.assertEqual([is_accepted, not is_accepted] * 4, answers)
            if is_accepted:
                self.assert_collections({"OP01-016": 2, "OP01-025": 1}, {"OP01-016": 1, "OP01-025": 1})
            else:
                self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

    def test_nobody_else_can_answer_not_even_the_recorder(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.record(sent)
        eve = named_player("Eve")
        make_friends(eve, self.ana)
        make_friends(eve, self.luis)

        for who in (self.ana, eve):
            for accepting in (True, False):
                self.assertFalse(who.answer(sent, accepting))
        self.assertFalse(self.luis.accept({"id": str(uuid.uuid4())}))

        self.assert_states(["Pending"], ["Pending"])
        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})
        self.assertEqual([], eve.trades())

    def test_cancelling_removes_a_pending_trade_for_both(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.record(sent)
        ana, luis = self.ana.sync()["version"], self.luis.sync()["version"]

        self.assertTrue(self.ana.cancel(sent))
        # The first one may not have been confirmed.
        self.assertTrue(self.ana.cancel(sent))

        for answer in (self.ana.sync(since=ana), self.luis.sync(since=luis)):
            self.assertEqual(([], [sent["id"]]), (answer["trades"], answer["removed"]))
        self.assertFalse(self.luis.accept(sent))
        self.assertFalse(self.luis.decline(sent))
        # Nor does a late retry bring it back.
        self.record(sent)
        self.assert_states([], [])
        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

    def test_a_declined_trade_can_be_deleted(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.record(sent)
        self.assertFalse(self.ana.remove(sent, True))
        self.luis.decline(sent)
        ana = self.ana.sync()["version"]

        # Someone who cancels it has to know that it was declined.
        self.assertFalse(self.ana.cancel(sent))
        self.assert_states(["Declined"], [])
        self.assertTrue(self.ana.remove(sent, True))
        self.assertTrue(self.ana.remove(sent, True))

        self.assertEqual([sent["id"]], self.ana.sync(since=ana)["removed"])
        self.assert_states([], [])

    def test_an_accepted_trade_cannot_be_removed(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.apply(sent)

        for declined in (False, True):
            self.assertFalse(self.ana.remove(sent, declined))

        self.assert_states(["Accepted"], ["Accepted"])
        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})

    def test_nobody_but_the_recorder_can_remove_it(self):
        waiting, declined = trade(self.luis, gives={"OP01-016": 1}), trade(self.luis, gives={"OP01-016": 1})
        self.record(waiting, declined)
        self.luis.decline(declined)
        eve = named_player("Eve")
        make_friends(eve, self.ana)

        for who in (self.luis, eve):
            self.assertFalse(who.cancel(waiting))
            self.assertFalse(who.remove(declined, True))
        self.assertFalse(self.ana.cancel({"id": str(uuid.uuid4())}))

        self.assertCountEqual(["Pending", "Declined"], [row["state"] for row in self.ana.trades()])

    def test_an_answer_and_a_cancellation_at_the_same_time_leave_only_one(self):
        for accepting in (True, False) * 5:
            self.setUp()
            sent = trade(self.luis, gives={"OP01-016": 1})
            self.record(sent)

            with ThreadPoolExecutor(2) as pool:
                cancelled = pool.submit(self.ana.cancel, sent)
                answered = pool.submit(self.luis.answer, sent, accepting)

            self.assertNotEqual(cancelled.result(), answered.result())
            if cancelled.result():
                self.assert_states([], [])
            elif accepting:
                self.assert_states(["Accepted"], ["Accepted"])
            else:
                self.assert_states(["Declined"], [])
            self.assertEqual(2 if answered.result() and accepting else 3, self.ana.collection()["OP01-016"])

    def test_ending_a_friendship_removes_only_its_pending_trades(self):
        eva = named_player("Eva")
        make_friends(self.ana, eva)
        waiting, accepted, declined = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(3))
        with_eva = trade(eva, gives={"OP01-016": 1})
        self.record(waiting, accepted, declined, with_eva)
        from_luis = trade(self.ana, gives={"OP01-025": 1})
        self.luis.sync(trades=[from_luis])
        self.luis.accept(accepted)
        self.luis.decline(declined)
        ana, luis = self.ana.sync()["version"], self.luis.sync()["version"]

        self.ana.call("end_friendship_v2", friend=self.luis.id)

        for answer in (self.ana.sync(since=ana), self.luis.sync(since=luis)):
            self.assertCountEqual([waiting["id"], from_luis["id"]], answer["removed"])
        self.assertCountEqual(["Accepted", "Declined", "Pending"], [row["state"] for row in self.ana.trades()])
        self.assertEqual(["Accepted"], [row["state"] for row in self.luis.trades()])
        self.assertEqual(["Pending"], [row["state"] for row in eva.trades()])
        self.assertFalse(self.luis.accept(waiting))
        # Not even once they are Friends again.
        make_friends(self.ana, self.luis)
        self.assertFalse(self.luis.accept(waiting))
        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})

    def test_nothing_is_left_waiting_when_the_friendship_ends_at_the_same_time(self):
        for _ in range(5):
            self.setUp()
            sent, late = trade(self.luis, gives={"OP01-016": 1}), trade(self.luis, gives={"OP01-016": 1})
            self.record(sent)

            with ThreadPoolExecutor(3) as pool:
                ended = pool.submit(self.luis.call, "end_friendship_v2", friend=self.ana.id)
                accepted = pool.submit(self.luis.accept, sent)
                recorded = pool.submit(self.ana.sync, trades=[late])

            self.assertEqual(200, ended.result()[0])
            recorded.result()
            states = ["Accepted"] if accepted.result() else []
            self.assert_states(states, states)

    def test_a_retry_is_recorded_once_and_is_never_rejected(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.record(sent, sent)
        self.record(sent)
        self.assert_states(["Pending"], ["Pending"])

        self.luis.accept(sent)
        self.record(sent)
        # Not even once they are no longer Friends.
        self.ana.call("end_friendship_v2", friend=self.luis.id)
        self.record(sent)

        self.assert_states(["Accepted"], ["Accepted"])
        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})

    def test_retries_at_the_same_time_record_it_once(self):
        sent = trade(self.luis, gives={"OP01-016": 1})

        with ThreadPoolExecutor(8) as pool:
            list(pool.map(lambda _: self.ana.sync(trades=[sent]), range(8)))

        self.assert_states(["Pending"], ["Pending"])

    def test_trades_crossed_at_the_same_time_are_all_recorded_and_accepted(self):
        pairs = [(self.ana, self.luis), (self.luis, self.ana)] * 8
        sent = [(who, other, trade(other, gives={"OP09-001": 1})) for who, other in pairs]

        with ThreadPoolExecutor(8) as pool:
            list(pool.map(lambda row: row[0].sync(trades=[row[2]]), sent))
            answers = list(pool.map(lambda row: row[1].accept(row[2]), sent))

        self.assertEqual([True] * 16, answers)
        self.assert_states(["Accepted"] * 16, ["Accepted"] * 16)

    def test_the_receiver_gets_all_and_the_giver_stops_at_0(self):
        self.apply(trade(self.luis, gives={"OP01-016": 4, "OP01-001": 1}, gets={"OP01-025": 5}))

        self.assert_collections({"OP01-025": 5}, {"OP01-016": 4, "OP01-001": 1})
        self.assertEqual(
            [(False, "OP01-025", 5, 2), (True, "OP01-001", 1, 0), (True, "OP01-016", 4, 3)], moved(*self.ana.trades()[0]["copies"]),
        )

    def test_what_was_removed_is_worked_out_when_accepting(self):
        sent = trade(self.luis, gives={"OP01-016": 3})
        self.record(sent)
        self.ana.sync(change("OP01-016", -2))

        self.luis.accept(sent)

        self.assertEqual([(True, "OP01-016", 3, 1)], moved(*self.ana.trades()[0]["copies"]))
        self.assert_collections({}, {"OP01-016": 3, "OP01-025": 2})

    def test_only_new_trades_are_downloaded(self):
        self.record(trade(self.luis, gives={"OP01-016": 1}))
        before = self.luis.sync()["version"]
        sent = trade(self.luis, gets={"OP01-025": 1})
        self.record(sent)

        answer = self.luis.sync(since=before)

        self.assertEqual([sent["id"]], [row["id"] for row in answer["trades"]])
        self.assertEqual([], self.luis.sync(since=answer["version"])["trades"])

    def test_a_trade_between_players_who_are_not_friends_is_rejected_and_the_rest_counts(self):
        former, asked, stranger = named_player("Former"), named_player("Asked"), named_player("Stranger")
        make_friends(self.ana, former)
        self.ana.call("end_friendship_v2", friend=former.id)
        self.ana.call("request_friend_v2", typed_code=asked.code())

        for other in (former, asked, stranger, self.ana):
            with self.subTest(other=other.friends()):
                sent = trade(other, gives={"OP01-016": 1})
                answer = self.ana.sync(change("OP01-040", 1), trades=[sent])
                self.assertEqual([sent["id"]], answer["rejected"])
        self.assertEqual({"OP01-016": 3, "OP01-040": 4}, self.ana.collection())
        self.assertEqual([[], [], [], []], [who.trades() for who in (self.ana, former, asked, stranger)])

    def test_the_trade_of_another_player_cannot_be_changed_or_taken(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.record(sent)
        # Nor can its recorder change it later.
        self.record(trade(self.luis, gives={"OP01-016": 3}, id=sent["id"]))

        again = trade(self.ana, gives={"OP01-025": 1}, id=sent["id"])
        self.assertEqual([sent["id"]], self.luis.sync(trades=[again])["rejected"])

        self.assertEqual([(True, "OP01-016", 1, None)], moved(*self.ana.trades()[0]["copies"]))

    def test_a_trade_moves_at_least_one_copy(self):
        self.assertEqual(1, len(self.ana.sync(trades=[trade(self.luis)])["rejected"]))
        for quantity in (0, -1, 10001):
            status, _ = self.ana.call(
                "sync_account_v2", new_changes=[], new_decks=[], new_trades=[trade(self.luis, gives={"OP01-016": quantity})], since=0,
                joining=False,
            )
            self.assertEqual(400, status)

        self.assert_states([], [])

    def test_a_trade_that_the_app_cannot_read_is_never_recorded(self):
        whole = trade(self.luis, gives={"OP01-016": 1})
        (copies,) = whole["copies"]
        broken = [{key: value for key, value in whole.items() if key != "copies"}]
        broken += [{**whole, "copies": value} for value in (None, 1, "", {}, [None], [1], [[]], [copies, None])]
        for key in copies:
            broken.append({**whole, "copies": [{**copies, key: None}]})
            broken.append({**whole, "copies": [{name: value for name, value in copies.items() if name != key}]})

        for fields in broken:
            # Another id, because one already recorded would only be a retry.
            sent = {**fields, "id": str(uuid.uuid4())}
            with self.subTest(sent=sent):
                status, body = self.ana.call("sync_account_v2", new_changes=[], new_decks=[], new_trades=[sent], since=0, joining=False)
                self.assertTrue(status == 400 or body["rejected"] == [sent["id"]], (status, body))
                self.assert_states([], [])

    def test_a_trade_is_never_from_the_future(self):
        self.record(trade(self.luis, gives={"OP01-016": 1}, recorded=datetime.now(timezone.utc) + timedelta(days=9)))

        self.assertLess(self.ana.trades()[0]["date"], (datetime.now(timezone.utc) + timedelta(days=1)).timestamp() * 1000)

    def test_a_name_changed_after_the_friendship_does_not_reach_the_history(self):
        self.apply(trade(self.luis, gives={"OP01-016": 1}))
        self.ana.call("end_friendship_v2", friend=self.luis.id)
        self.ana.call("change_name_v2", new_name="Anita")

        self.assertEqual(["Ana"], [row["friendName"] for row in self.luis.trades()])


class ProposalsTest(TradesCase):
    """What a Trade that is proposed before it happens does in another way."""

    def propose(self, **options):
        """Ana proposes it."""
        sent = trade(self.luis, **options)
        self.assertEqual("Done", self.ana.propose(sent))
        return sent

    def test_a_proposal_waits_and_changes_neither_collection(self):
        ana, luis = self.ana.sync()["version"], self.luis.sync()["version"]
        sent = trade(self.luis, gives={"OP01-016": 2}, gets={"OP01-025": 1})

        # The second one is a retry.
        for _ in range(2):
            self.assertEqual("Done", self.ana.propose(sent))

        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})
        (hers,), (his,) = self.ana.sync(since=ana)["trades"], self.luis.sync(since=luis)["trades"]
        shared = {"state": "Pending", "isProposed": True, "isAgreed": False, "version": 1, "previous": [], "undo": None, "date": sent["date"]}
        for row, own in ((hers, {"isMine": True, "isTurn": False}), (his, {"isMine": False, "isTurn": True})):
            self.assertEqual({**shared, **own}, {key: row[key] for key in {**shared, **own}})
        self.assertEqual([(False, "OP01-016", 2, None), (True, "OP01-025", 1, None)], moved(*his["copies"]))

    def test_accepting_changes_both_collections_and_the_date(self):
        sent = self.propose(gives={"OP01-016": 2}, gets={"OP01-025": 1}, recorded=datetime.now(timezone.utc) - timedelta(days=9))
        before = time.time()

        for _ in range(2):
            self.assertTrue(self.luis.accept(sent))

        self.assert_collections({"OP01-016": 1, "OP01-025": 1}, {"OP01-016": 2, "OP01-025": 1})
        self.assert_states(["Accepted"], ["Accepted"])
        for who in (self.ana, self.luis):
            self.assertAlmostEqual(before, who.trades()[0]["date"] / 1000, delta=60)

        recorded = trade(self.luis, gives={"OP01-016": 1})
        self.apply(recorded)
        self.assertIn(recorded["date"], [row["date"] for row in self.ana.trades()])

    def test_only_who_has_the_turn_answers_and_only_the_other_one_cancels(self):
        sent, eve = self.propose(gives={"OP01-016": 1}), named_player("Eve")
        for who in (self.ana, eve):
            self.assertFalse(who.accept(sent))
            self.assertFalse(who.decline(sent))
        for who in (self.luis, eve):
            self.assertFalse(who.cancel(sent))
        self.assert_states(["Pending"], ["Pending"])

        self.assertTrue(self.luis.decline(sent))
        self.assert_states(["Declined"], [])
        self.assertFalse(self.luis.remove(sent, True))
        self.assertTrue(self.ana.remove(sent, True))
        self.assert_states([], [])

        other = self.propose(gives={"OP01-016": 1})
        for _ in range(2):
            self.assertTrue(self.ana.cancel(other))
        self.assertFalse(self.luis.accept(other))
        self.assert_states([], [])
        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

    def test_an_answer_to_another_version_does_nothing(self):
        proposed, recorded, declined = self.propose(gives={"OP01-016": 1}), *(trade(self.luis, gives={"OP01-016": 1}) for _ in range(2))
        self.record(recorded, declined)
        self.luis.decline(declined)
        for seen in (0, 2, None):
            for sent in (proposed, recorded):
                self.assertFalse(self.luis.accept(sent, seen))
                self.assertFalse(self.luis.answer(sent, False, seen))
                self.assertFalse(self.ana.cancel(sent, seen))
            self.assertFalse(self.ana.remove(declined, True, seen))
        self.assertCountEqual(["Pending", "Pending", "Declined"], [row["state"] for row in self.ana.trades()])
        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

    def test_it_asks_only_for_copies_that_the_friend_has_and_does_not_keep(self):
        self.luis.sync(change("OP01-040", 1), marks=[mark("OP01-040", True)])
        for gets in ({"OP01-025": 3}, {"OP01-001": 1}, {"OP01-040": 1}, {"OP01-025": 1, "OP01-040": 1}):
            with self.subTest(gets=gets):
                self.assertEqual("Unavailable", self.ana.propose(trade(self.luis, gets=gets)))
        # In another language it is another Printing.
        japanese = trade(self.luis, gets={"OP01-025": 1})
        japanese["copies"][0]["language"] = "ja"
        self.assertEqual("Unavailable", self.ana.propose(japanese))
        self.assert_states([], [])

        # Those that she keeps can be offered.
        self.ana.sync(marks=[mark("OP01-016", True)])
        self.propose(gives={"OP01-016": 3}, gets={"OP01-025": 2})
        self.luis.sync(marks=[mark("OP01-040", False)])
        self.propose(gets={"OP01-040": 1})

    def test_at_most_5_are_pending_from_one_player_to_the_same_other_one(self):
        eva = named_player("Eva")
        make_friends(self.ana, eva)
        first, *_ = [self.propose(gives={"OP01-016": 1}) for _ in range(5)]
        late = trade(self.luis, gives={"OP01-016": 1})
        self.assertEqual("TooMany", self.ana.propose(late))
        # A retry of one of them is not another one.
        self.assertEqual("Done", self.ana.propose(first))

        # Neither those of someone else, nor those to someone else, nor those recorded count.
        self.assertEqual("Done", self.luis.propose(trade(self.ana, gives={"OP01-025": 1})))
        self.assertEqual("Done", self.ana.propose(trade(eva, gives={"OP01-016": 1})))
        self.record(trade(self.luis, gives={"OP01-016": 1}))

        self.luis.decline(first)
        self.assertEqual("Done", self.ana.propose(late))

    def test_a_printing_is_asked_for_in_only_one_pending_proposal(self):
        first = self.propose(gets={"OP01-025": 1})
        again = trade(self.luis, gives={"OP01-016": 1}, gets={"OP01-025": 1})
        self.assertEqual("AlreadyAsked", self.ana.propose(again))

        # Offering it in several is fine, and so is that both ask for it.
        self.luis.sync(change("OP01-016", 1))
        self.propose(gives={"OP01-016": 1})
        self.propose(gives={"OP01-016": 1})
        self.assertEqual("Done", self.luis.propose(trade(self.ana, gives={"OP01-025": 1}, gets={"OP01-016": 1})))

        self.ana.cancel(first)
        self.assertEqual("Done", self.ana.propose(again))

    def test_the_limits_hold_for_proposals_at_the_same_time(self):
        with ThreadPoolExecutor(8) as pool:
            asked = list(pool.map(lambda _: self.ana.propose(trade(self.luis, gets={"OP01-025": 1})), range(8)))
            offered = list(pool.map(lambda _: self.ana.propose(trade(self.luis, gives={"OP01-016": 1})), range(8)))

        self.assertEqual(["AlreadyAsked"] * 7 + ["Done"], sorted(asked))
        self.assertEqual(["Done"] * 4 + ["TooMany"] * 4, sorted(offered))

    def test_an_answer_and_a_cancellation_at_the_same_time_leave_only_one(self):
        for accepting in (True, False) * 3:
            self.setUp()
            sent = self.propose(gives={"OP01-016": 1})

            with ThreadPoolExecutor(2) as pool:
                cancelled = pool.submit(self.ana.cancel, sent)
                answered = pool.submit(self.luis.answer, sent, accepting)

            self.assertNotEqual(cancelled.result(), answered.result())
            self.assertEqual(2 if answered.result() and accepting else 3, self.ana.collection()["OP01-016"])

    def test_it_is_only_for_a_friend_and_goes_with_the_friendship(self):
        self.assertEqual("NotRelated", self.ana.propose(trade(named_player("Eva"), gives={"OP01-016": 1})))
        self.assertEqual("NotRelated", self.ana.propose(trade(self.ana, gives={"OP01-016": 1})))
        sent = self.propose(gives={"OP01-016": 1})

        self.luis.call("end_friendship_v2", friend=self.ana.id)

        self.assert_states([], [])
        self.assertFalse(self.luis.accept(sent))
        self.assertEqual("NotRelated", self.ana.propose(trade(self.luis, gives={"OP01-016": 1})))

    def test_one_that_the_app_cannot_read_is_never_stored(self):
        theirs = trade(self.ana, gives={"OP01-025": 1})
        self.luis.propose(theirs)
        whole = trade(self.luis, gives={"OP01-016": 1})
        twice = whole["copies"] * 2
        for broken in (
            {**whole, "copies": []}, {**whole, "copies": None}, {**whole, "copies": 1}, {**whole, "copies": twice},
            {**whole, "copies": [{**whole["copies"][0], "quantity": 0}]}, {**whole, "copies": [{**whole["copies"][0], "isGiven": None}]},
            {**whole, "id": theirs["id"]}, {},
        ):
            with self.subTest(broken=broken):
                status, body = self.ana.call("propose_trade_v2", new_trade=broken)
                self.assertTrue(status in (400, 409) or body == "NotRelated", (status, body))
        self.assert_states(["Pending"], ["Pending"])

    def test_a_friend_says_whether_they_can_answer(self):
        self.assertEqual({"Luis": True}, {name: row["hasAcceptedTerms"] for name, row in self.ana.friend_collections().items()})

        sql(f"update public.players set terms_version = null where id = '{self.luis.id}'")

        # Without anything else of his having changed.
        version = int(sql(f"select version from public.players where id = '{self.luis.id}'"))
        self.assertFalse(self.ana.friend_collections(**{self.luis.id: version})["Luis"]["hasAcceptedTerms"])
        self.luis.accept_terms()
        self.assertTrue(self.ana.friend_collections(**{self.luis.id: version})["Luis"]["hasAcceptedTerms"])

    def test_the_versions_before_1_1_get_it_only_once_it_is_accepted(self):
        before = self.luis.sync_1_0()["version"]
        sent = self.propose(gives={"OP01-016": 1})
        for who in (self.ana, self.luis):
            self.assertEqual([], who.sync_1_0()["trades"])

        self.luis.accept(sent)

        (row,) = self.luis.sync_1_0(since=before)["trades"]
        self.assertEqual({"id", "friend", "friendName", "isMine", "state", "undo", "date", "copies"}, set(row))
        self.assertEqual((sent["id"], "Accepted"), (row["id"], row["state"]))

    def test_the_copies_of_the_version_before_go_with_the_account(self):
        sent = self.propose(gives={"OP01-016": 1})
        copies = [{"isGiven": True, "language": "en", "printing": "OP01-016", "quantity": 2}]
        sql(f"update public.trades set previous_copies = '{json.dumps(copies)}' where id = '{sent['id']}'")
        self.assertEqual(copies, self.ana.trades()[0]["previous"])
        self.assertEqual([{**copies[0], "isGiven": False}], self.luis.trades()[0]["previous"])

        self.ana.call("delete_account_v2")

        self.assertEqual("Removed|", sql(f"select state, previous_copies from public.trades where id = '{sent['id']}'"))


class ChangesTest(TradesCase):
    """Changing a Trade in turns, whether Ana proposed it or recorded it."""

    def start(self, proposed, **options):
        sent = trade(self.luis, **options)
        if proposed:
            self.assertEqual("Done", self.ana.propose(sent))
        else:
            self.record(sent)
        return sent

    def seen_by(self, who):
        (row,) = who.trades()
        return row

    def test_a_change_passes_the_turn_and_keeps_the_copies_of_the_version_before(self):
        for proposed in (True, False):
            with self.subTest(proposed=proposed):
                self.setUp()
                sent = self.start(proposed, gives={"OP01-016": 2})
                ana, luis = self.ana.sync()["version"], self.luis.sync()["version"]

                self.assertEqual("Done", self.luis.change(sent, gives={"OP01-025": 1}, gets={"OP01-016": 1}))

                (hers,), (his,) = self.ana.sync(since=ana)["trades"], self.luis.sync(since=luis)["trades"]
                shared = {"state": "Pending", "isProposed": proposed, "isAgreed": False, "version": 2, "date": sent["date"]}
                for row, own in ((hers, {"isMine": True, "isTurn": True}), (his, {"isMine": False, "isTurn": False})):
                    self.assertEqual({**shared, **own}, {key: row[key] for key in {**shared, **own}})
                self.assertCountEqual([(True, "OP01-016", 1, None), (False, "OP01-025", 1, None)], moved(*hers["copies"]))
                self.assertCountEqual([(False, "OP01-016", 1, None), (True, "OP01-025", 1, None)], moved(*his["copies"]))
                before = {"language": "en", "printing": "OP01-016", "quantity": 2}
                self.assertEqual(([{**before, "isGiven": True}], [{**before, "isGiven": False}]), (hers["previous"], his["previous"]))

                # Only the version before is kept.
                self.assertEqual("Done", self.ana.change(sent, gives={"OP01-016": 3}, seen=2))
                row = self.seen_by(self.luis)
                self.assertEqual((3, True, 2), (row["version"], row["isTurn"], len(row["previous"])))
                self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

                self.assertTrue(self.luis.accept(sent, seen=3))
                self.assert_collections({}, {"OP01-016": 3, "OP01-025": 2})

    def test_only_who_has_the_turn_changes_answers_and_the_other_one_cancels(self):
        for proposed in (True, False):
            with self.subTest(proposed=proposed):
                self.setUp()
                eve = named_player("Eve")
                sent = self.start(proposed, gives={"OP01-016": 1})
                for who in (self.ana, eve):
                    self.assertEqual("Changed", who.change(sent, gives={"OP01-016": 2}))
                self.assertEqual("Done", self.luis.change(sent, gets={"OP01-016": 2}))
                for who in (self.luis, eve):
                    self.assertEqual("Changed", who.change(sent, gets={"OP01-016": 3}, seen=2))
                    self.assertFalse(who.accept(sent, 2))
                    self.assertFalse(who.answer(sent, False, 2))
                self.assertFalse(self.ana.cancel(sent, 2))
                self.assertEqual(2, self.seen_by(self.ana)["version"])

                self.assertTrue(self.luis.cancel(sent, 2))
                self.assertEqual("Changed", self.ana.change(sent, gives={"OP01-016": 1}, seen=2))
                self.assert_states([], [])

                other = self.start(proposed, gives={"OP01-016": 1})
                self.luis.change(other, gets={"OP01-016": 2})
                self.assertTrue(self.ana.answer(other, False, 2))
                # Now it is the Friend who sees it as declined.
                self.assert_states([], ["Declined"])
                self.assertEqual("Changed", self.ana.change(other, gives={"OP01-016": 1}, seen=2))
                self.assertTrue(self.luis.remove(other, True, 2))

    def test_a_change_to_another_version_does_nothing(self):
        sent = self.start(True, gives={"OP01-016": 1})
        self.luis.change(sent, gets={"OP01-016": 2})
        self.ana.change(sent, gives={"OP01-016": 3}, seen=2)

        for seen in (0, 1, 2, 4, None):
            self.assertEqual("Changed", self.luis.change(sent, gets={"OP01-016": 1}, seen=seen))
            self.assertFalse(self.luis.accept(sent, seen))
            self.assertFalse(self.ana.cancel(sent, seen))
        self.assertEqual((3, True), (self.seen_by(self.luis)["version"], self.seen_by(self.luis)["isTurn"]))

    def test_repeating_a_change_is_not_an_error(self):
        sent = self.start(True, gives={"OP01-016": 1})
        copies = {"gives": {"OP01-025": 1}, "gets": {"OP01-016": 2}}
        for _ in range(2):
            self.assertEqual("Done", self.luis.change(sent, **copies))
        self.assertEqual(2, self.seen_by(self.ana)["version"])
        # In another order it is the same.
        turned = list(reversed(trade(self.ana, **copies)["copies"]))
        self.assertEqual((200, "Done"), self.luis.call("change_trade_v2", trade=sent["id"], seen=1, new_copies=turned))
        self.assertEqual("Changed", self.luis.change(sent, gets={"OP01-016": 3}))

        # Also once the Friend has answered it.
        self.ana.accept(sent, 2)
        self.assertEqual("Done", self.luis.change(sent, **copies))
        self.assert_collections({"OP01-016": 1, "OP01-025": 1}, {"OP01-016": 2, "OP01-025": 1})

    def test_it_checks_what_a_new_version_asks_for_except_what_the_other_one_had_left(self):
        sent = self.start(True, gives={"OP01-016": 3}, gets={"OP01-025": 1})
        # Ana offered them, and then she had fewer and keeps them.
        self.ana.sync(change("OP01-016", -2), change("OP01-040", 1), marks=[mark("OP01-016", True), mark("OP01-040", True)])

        for gets in ({"OP01-016": 4}, {"OP01-040": 1}, {"OP01-016": 3, "OP01-001": 1}):
            with self.subTest(gets=gets):
                self.assertEqual("Unavailable", self.luis.change(sent, gets=gets))
        self.assertEqual(1, self.seen_by(self.ana)["version"])
        # Fewer is fine, and he can offer any Copy.
        self.assertEqual("Done", self.luis.change(sent, gives={"OP01-025": 9}, gets={"OP01-016": 2}))
        # What she had asked for in an older version is not in the one before.
        self.assertEqual("Done", self.ana.change(sent, gives={"OP01-016": 2}, seen=2))
        self.assertEqual("Done", self.luis.change(sent, gives={"OP01-025": 9}, gets={"OP01-016": 1}, seen=3))
        self.assertEqual("Done", self.ana.change(sent, gets={"OP01-025": 8}, seen=4))

    def test_a_recorded_trade_is_not_checked(self):
        self.ana.sync(marks=[mark("OP01-016", True)])
        sent = self.start(False, gives={"OP01-016": 1})
        self.assertEqual("Done", self.luis.change(sent, gets={"OP01-016": 9, "OP01-001": 1}))

    def test_a_change_asks_for_no_printing_of_another_proposal(self):
        self.start(True, gets={"OP01-025": 1})
        sent = self.start(True, gives={"OP01-016": 1})
        self.luis.change(sent, gets={"OP01-016": 2})
        self.assertEqual("AlreadyAsked", self.ana.change(sent, gives={"OP01-016": 2}, gets={"OP01-025": 1}, seen=2))
        # Unless the Friend offers it.
        self.ana.change(sent, gives={"OP01-016": 1}, seen=2)
        self.luis.change(sent, gives={"OP01-025": 1}, gets={"OP01-016": 1}, seen=3)
        self.assertEqual("Done", self.ana.change(sent, gives={"OP01-016": 2}, gets={"OP01-025": 1}, seen=4))

    def test_one_that_the_app_cannot_read_or_without_anything_different_changes_nothing(self):
        sent = self.start(True, gives={"OP01-016": 1})
        (copies,) = trade(self.ana, gets={"OP01-016": 2})["copies"]
        for broken in (
            [], None, 1, [copies] * 2, [{**copies, "quantity": 0}], [{**copies, "isGiven": None}], [{**copies, "quantity": 1}],
        ):
            with self.subTest(broken=broken):
                status, body = self.luis.call("change_trade_v2", trade=sent["id"], seen=1, new_copies=broken)
                self.assertIn(status, (400, 409), body)
        self.assertEqual(1, self.seen_by(self.ana)["version"])

    def test_changes_and_answers_at_the_same_time_leave_only_one(self):
        rivals = {
            "another change": lambda sent: self.luis.change(sent, gets={"OP01-016": 3}) == "Done",
            "an acceptance": lambda sent: self.luis.accept(sent),
            "a decline": lambda sent: self.luis.decline(sent),
            "a cancellation": lambda sent: self.ana.cancel(sent),
        }
        for name, rival in rivals.items():
            for _ in range(3):
                with self.subTest(rival=name):
                    self.setUp()
                    sent = self.start(True, gives={"OP01-016": 1})
                    with ThreadPoolExecutor(2) as pool:
                        changed = pool.submit(self.luis.change, sent, gets={"OP01-016": 2})
                        other = pool.submit(rival, sent)
                    self.assertNotEqual(changed.result() == "Done", other.result())
                    if changed.result() == "Done":
                        row = self.seen_by(self.ana)
                        self.assertEqual((2, "Pending", 2), (row["version"], row["state"], row["copies"][0]["quantity"]))
                    self.assertEqual(2 if other.result() and name == "an acceptance" else 3, self.ana.collection()["OP01-016"])


class AgreedTest(TradesCase):
    """Saying "Sounds good" to a Trade, and what is wrong with it before that and before accepting it."""

    def propose(self, **options):
        """Ana proposes it."""
        sent = trade(self.luis, **options)
        self.assertEqual("Done", self.ana.propose(sent))
        return sent

    def seen_by(self, who):
        (row,) = who.trades()
        return row["state"], row["isAgreed"], row["isTurn"], row["version"]

    def test_it_makes_the_trade_agreed_and_the_turn_stays(self):
        sent = self.propose(gives={"OP01-016": 2}, gets={"OP01-025": 1})
        ana, luis = self.ana.sync()["version"], self.luis.sync()["version"]

        # The second one is a retry.
        for _ in range(2):
            self.assertTrue(self.luis.agree(sent))

        for who, since in ((self.ana, ana), (self.luis, luis)):
            self.assertEqual([True], [row["isAgreed"] for row in who.sync(since=since)["trades"]])
        self.assertEqual((("Pending", True, False, 1), ("Pending", True, True, 1)), (self.seen_by(self.ana), self.seen_by(self.luis)))
        # It reserves nothing.
        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

        self.assertFalse(self.ana.accept(sent))
        self.assertTrue(self.luis.accept(sent))
        self.assert_collections({"OP01-016": 1, "OP01-025": 1}, {"OP01-016": 2, "OP01-025": 1})

    def test_an_agreed_trade_can_be_declined_cancelled_or_changed_which_ends_the_agreement(self):
        declined, cancelled = (self.propose(gives={"OP01-016": 1}) for _ in range(2))
        for sent in (declined, cancelled):
            self.luis.agree(sent)
        self.assertFalse(self.luis.cancel(cancelled))
        self.assertTrue(self.ana.cancel(cancelled))
        self.assertTrue(self.luis.decline(declined))
        self.assertTrue(self.ana.remove(declined, True))
        self.assert_states([], [])

        sent = self.propose(gives={"OP01-016": 1})
        self.luis.agree(sent)
        self.assertEqual("Done", self.luis.change(sent, gets={"OP01-016": 2}))
        self.assertEqual(("Pending", False, True, 2), self.seen_by(self.ana))
        # Now it is the other one who can agree.
        self.assertFalse(self.luis.agree(sent, 2))
        self.assertTrue(self.ana.agree(sent, 2))
        self.assertEqual(("Pending", True, False, 2), self.seen_by(self.luis))

    def test_only_who_has_the_turn_agrees_to_the_version_that_they_saw(self):
        sent, eve = self.propose(gives={"OP01-016": 1}), named_player("Eve")
        for who in (self.ana, eve):
            self.assertFalse(who.agree(sent))
        for seen in (0, 2, None):
            self.assertFalse(self.luis.agree(sent, seen))
        self.assertEqual(("Pending", False, True, 1), self.seen_by(self.luis))

        self.luis.accept(sent)
        self.assertFalse(self.luis.agree(sent))

    def test_a_recorded_trade_is_never_agreed(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.record(sent)
        self.assertFalse(self.luis.agree(sent))
        self.assertEqual(("Pending", False, True, 1), self.seen_by(self.luis))

    def test_an_agreement_and_a_cancellation_at_the_same_time_leave_it_gone(self):
        for _ in range(3):
            sent = self.propose(gives={"OP01-016": 1})
            with ThreadPoolExecutor(2) as pool:
                pool.submit(self.luis.agree, sent)
                cancelled = pool.submit(self.ana.cancel, sent)
            self.assertTrue(cancelled.result())
            self.assert_states([], [])

    def test_the_check_names_the_printings_that_lack_copies_on_either_side(self):
        sent = self.propose(gives={"OP01-016": 3, "OP01-001": 1}, gets={"OP01-025": 2})
        # What someone offers is not checked when proposing it.
        self.assertEqual([(False, "OP01-001", True, False)], self.luis.check(sent))

        self.ana.sync(change("OP01-001", 1), change("OP01-016", -1))
        self.luis.sync(change("OP01-025", -2))
        self.assertCountEqual([(False, "OP01-016", True, False), (True, "OP01-025", True, False)], self.luis.check(sent))

        # He can go on, and each giver stops at 0.
        self.assertTrue(self.luis.agree(sent))
        self.assertTrue(self.luis.accept(sent))
        self.assert_collections({"OP01-025": 2}, {"OP01-016": 3, "OP01-001": 1})

    def test_the_check_names_what_is_kept_now_and_was_not_when_the_version_was_written(self):
        self.ana.sync(change("OP01-001", 1), marks=[mark("OP01-001", True)])
        sent = self.propose(gives={"OP01-016": 1, "OP01-001": 1}, gets={"OP01-025": 1})
        self.assertEqual([], self.luis.check(sent))

        self.ana.sync(marks=[mark("OP01-016", True)])
        self.luis.sync(marks=[mark("OP01-025", True)])
        self.assertCountEqual([(False, "OP01-016", False, True), (True, "OP01-025", False, True)], self.luis.check(sent))
        self.luis.sync(marks=[mark("OP01-025", False)])
        self.assertEqual([(False, "OP01-016", False, True)], self.luis.check(sent))

        # Another version is written knowing it.
        self.luis.change(sent, gives={"OP01-025": 2}, gets={"OP01-016": 1})
        self.assertEqual([], self.ana.check(sent, 2))
        self.luis.sync(change("OP01-025", -1), marks=[mark("OP01-025", True)])
        self.assertEqual([(False, "OP01-025", True, True)], self.ana.check(sent, 2))

    def test_a_recorded_trade_is_checked_too(self):
        sent = trade(self.luis, gives={"OP01-016": 4})
        self.record(sent)
        self.ana.sync(marks=[mark("OP01-016", True)])
        self.assertEqual([(False, "OP01-016", True, True)], self.luis.check(sent))

    def test_only_who_has_the_turn_checks_the_version_that_they_saw(self):
        sent, eve = self.propose(gives={"OP01-001": 1}), named_player("Eve")
        for who in (self.ana, eve):
            self.assertIsNone(who.check(sent))
        for seen in (0, 2, None):
            self.assertIsNone(self.luis.check(sent, seen))
        self.luis.agree(sent)
        self.assertEqual(1, len(self.luis.check(sent)))
        self.luis.decline(sent)
        self.assertIsNone(self.luis.check(sent))


class UndoTest(TradesCase):
    def setUp(self):
        super().setUp()
        self.sent = trade(self.luis, gives={"OP01-016": 2}, gets={"OP01-025": 1})
        self.apply(self.sent)

    def assert_undo(self, ana, luis):
        """How each of them sees the undo of the only Trade, which is accepted anyway."""
        self.assert_states(["Accepted"], ["Accepted"])
        self.assertEqual(([ana], [luis]), tuple([row["undo"] for row in who.trades()] for who in (self.ana, self.luis)))

    def assert_applied(self):
        self.assert_collections({"OP01-016": 1, "OP01-025": 1}, {"OP01-016": 2, "OP01-025": 1})

    def assert_reversed(self):
        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

    def test_a_requested_undo_waits_and_changes_neither_collection(self):
        self.assert_undo(None, None)
        ana, luis = self.ana.sync()["version"], self.luis.sync()["version"]

        self.assertTrue(self.ana.ask_undo(self.sent))

        self.assert_undo("AskedByPlayer", "AskedByFriend")
        self.assert_applied()
        for answer in (self.ana.sync(since=ana), self.luis.sync(since=luis)):
            self.assertEqual(([self.sent["id"]], []), ([row["id"] for row in answer["trades"]], answer["owned"]))

    def test_accepting_undoes_it_for_both_whoever_asked(self):
        for is_ana in (True, False):
            with self.subTest(recorder=is_ana):
                self.setUp()
                asking, answering = (self.ana, self.luis) if is_ana else (self.luis, self.ana)
                asking.ask_undo(self.sent)
                versions = asking.sync()["version"], answering.sync()["version"]

                self.assertTrue(answering.answer_undo(self.sent, True))

                for who, since, undo in zip((asking, answering), versions, ("ByPlayer", "ByFriend")):
                    answer = who.sync(since=since)
                    self.assertEqual([(self.sent["id"], undo)], [(row["id"], row["undo"]) for row in answer["trades"]])
                    self.assertEqual({"OP01-016", "OP01-025"}, {row["printing"] for row in answer["owned"]})
                self.assert_reversed()

    def test_a_declined_undo_changes_nothing_and_either_can_ask_again(self):
        for again in (self.ana, self.luis):
            self.assertTrue(self.ana.ask_undo(self.sent))
            ana = self.ana.sync()["version"]
            self.assertTrue(self.luis.answer_undo(self.sent, False))

            self.assertEqual(["Declined"], [row["undo"] for row in self.ana.sync(since=ana)["trades"]])
            self.assert_undo("Declined", None)
            self.assert_applied()

            self.assertTrue(again.ask_undo(self.sent))
            if again is self.ana:
                self.assert_undo("AskedByPlayer", "AskedByFriend")
            else:
                self.assert_undo("AskedByFriend", "AskedByPlayer")
            again.withdraw_undo(self.sent)

    def test_a_withdrawn_undo_changes_nothing_and_can_be_asked_for_again(self):
        self.ana.ask_undo(self.sent)
        luis = self.luis.sync()["version"]

        self.assertTrue(self.ana.withdraw_undo(self.sent))

        self.assertEqual([None], [row["undo"] for row in self.luis.sync(since=luis)["trades"]])
        self.assert_undo(None, None)
        self.assert_applied()
        for accepting in (True, False):
            self.assertFalse(self.luis.answer_undo(self.sent, accepting))
        self.assertTrue(self.ana.ask_undo(self.sent))
        self.assert_undo("AskedByPlayer", "AskedByFriend")

    def test_it_is_undone_if_both_ask(self):
        self.luis.ask_undo(self.sent)
        self.assertTrue(self.ana.ask_undo(self.sent))

        self.assert_undo("ByFriend", "ByPlayer")
        self.assert_reversed()

    def test_the_first_answer_wins_and_repeating_any_call_is_not_an_error(self):
        for accepting in (True, False):
            with self.subTest(accepting=accepting):
                self.setUp()
                for _ in range(2):
                    self.assertTrue(self.ana.ask_undo(self.sent))
                for _ in range(2):
                    self.assertTrue(self.luis.answer_undo(self.sent, accepting))
                self.assertFalse(self.luis.answer_undo(self.sent, not accepting))
                self.assertFalse(self.ana.withdraw_undo(self.sent))
                if accepting:
                    # Its confirmation may arrive after the answer.
                    self.assertTrue(self.ana.ask_undo(self.sent))
                    self.assert_undo("ByPlayer", "ByFriend")
                    self.assert_reversed()
                else:
                    self.assert_undo("Declined", None)
                    self.assert_applied()
                    self.ana.ask_undo(self.sent)
                    for _ in range(2):
                        self.assertTrue(self.ana.withdraw_undo(self.sent))
                    self.assert_undo(None, None)

    def test_requests_at_the_same_time_undo_it_once(self):
        for _ in range(5):
            self.setUp()
            with ThreadPoolExecutor(8) as pool:
                answers = list(pool.map(lambda who: who.ask_undo(self.sent), [self.ana, self.luis] * 4))

            self.assertEqual([True] * 8, answers)
            self.assert_reversed()

    def test_an_answer_and_a_withdrawal_at_the_same_time_leave_only_one(self):
        for accepting in (True, False) * 5:
            self.setUp()
            self.ana.ask_undo(self.sent)
            with ThreadPoolExecutor(2) as pool:
                withdrawn = pool.submit(self.ana.withdraw_undo, self.sent)
                answered = pool.submit(self.luis.answer_undo, self.sent, accepting)

            self.assertNotEqual(withdrawn.result(), answered.result())
            if answered.result() and accepting:
                self.assert_undo("ByPlayer", "ByFriend")
                self.assert_reversed()
            else:
                self.assert_undo("Declined" if answered.result() else None, None)
                self.assert_applied()

    def test_only_an_accepted_trade_can_be_undone(self):
        waiting, declined, cancelled = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(3))
        self.record(waiting, declined, cancelled)
        self.luis.decline(declined)
        self.ana.cancel(cancelled)

        for sent in (waiting, declined, cancelled, {"id": str(uuid.uuid4())}):
            for who in (self.ana, self.luis):
                self.assertFalse(who.ask_undo(sent))

        self.assert_applied()
        self.assertEqual({None}, {row["undo"] for who in (self.ana, self.luis) for row in who.trades()})

    def test_nobody_else_can_ask_or_answer_not_even_who_asked(self):
        eve = named_player("Eve")
        make_friends(eve, self.ana)
        make_friends(eve, self.luis)
        self.assertFalse(eve.ask_undo(self.sent))
        self.ana.ask_undo(self.sent)

        for who in (self.ana, eve):
            for accepting in (True, False):
                self.assertFalse(who.answer_undo(self.sent, accepting))
        self.assertFalse(eve.ask_undo(self.sent))
        self.assertFalse(eve.withdraw_undo(self.sent))
        # It is not his to withdraw.
        self.luis.withdraw_undo(self.sent)

        self.assertEqual(({}, []), (eve.collection(), eve.trades()))
        self.assert_undo("AskedByPlayer", "AskedByFriend")
        self.assert_applied()

    def undo(self, sent):
        self.ana.ask_undo(sent)
        self.assertTrue(self.luis.answer_undo(sent, True))

    def test_it_gives_back_only_what_was_removed(self):
        sent = trade(self.luis, gives={"OP01-016": 5}, gets={"OP01-025": 4})
        self.apply(sent)
        self.undo(sent)

        self.assert_applied()

    def test_the_giver_gets_it_back_even_if_the_receiver_passed_it_on(self):
        self.luis.sync(change("OP01-016", -1))
        self.undo(self.sent)

        self.assert_reversed()

    def test_the_same_printing_in_both_directions(self):
        self.undo(self.sent)
        sent = trade(self.luis, gives={"OP01-016": 2}, gets={"OP01-016": 1})
        self.apply(sent)
        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})
        self.undo(sent)

        self.assert_reversed()

    def test_ending_the_friendship_removes_the_request_and_the_trade_stays(self):
        for asking in (self.ana, self.luis):
            asking.ask_undo(self.sent)
            ana, luis = self.ana.sync()["version"], self.luis.sync()["version"]
            self.ana.call("end_friendship_v2", friend=self.luis.id)

            for answer in (self.ana.sync(since=ana), self.luis.sync(since=luis)):
                self.assertEqual((["Ended"], []), ([row["undo"] for row in answer["trades"]], answer["removed"]))
            self.assert_undo("Ended", "Ended")
            for who in (self.ana, self.luis):
                self.assertFalse(who.ask_undo(self.sent))
                self.assertFalse(who.answer_undo(self.sent, True))
            self.assert_applied()
            # They have to ask again, once they are Friends again.
            make_friends(self.ana, self.luis)
            self.assert_undo("Ended", "Ended")

        self.undo(self.sent)
        self.ana.call("end_friendship_v2", friend=self.luis.id)
        self.assertTrue(self.ana.ask_undo(self.sent))
        self.assertTrue(self.luis.answer_undo(self.sent, True))
        self.assert_undo("ByPlayer", "ByFriend")
        self.assert_reversed()

    def test_deleting_an_undone_trade_removes_it_only_for_who_deletes_it(self):
        self.undo(self.sent)
        for deleting, other in ((self.ana, self.luis), (self.luis, None)):
            with self.subTest(recorder=deleting is self.ana):
                since = deleting.sync()["version"]
                kept = other and other.sync()

                self.assertTrue(deleting.delete_undone(self.sent))

                # Any phone of that player, also one that downloads everything, and one with 1.0.x.
                for answer in (deleting.sync(since=since), deleting.sync(), deleting.sync_1_0(since=since)):
                    self.assertEqual(([], [self.sent["id"]]), (answer["trades"], answer["removed"]))
                self.assertEqual([], deleting.sync(since=since)["owned"])
                if other:
                    self.assertEqual(kept, other.sync())
                # Its confirmation may have been lost.
                self.assertTrue(deleting.delete_undone(self.sent))
        self.assert_reversed()

    def test_both_can_delete_an_undone_trade_at_the_same_time(self):
        for _ in range(5):
            self.setUp()
            self.undo(self.sent)
            with ThreadPoolExecutor(8) as pool:
                answers = list(pool.map(lambda who: who.delete_undone(self.sent), [self.ana, self.luis] * 4))

            self.assertEqual([True] * 8, answers)
            self.assertEqual(([], []), (self.ana.trades(), self.luis.trades()))

    def test_only_an_undone_trade_of_the_player_can_be_deleted(self):
        waiting, declined, asked, refused = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(4))
        self.record(waiting, declined, asked, refused)
        self.luis.decline(declined)
        for one in (asked, refused):
            self.luis.accept(one)
            self.ana.ask_undo(one)
        self.luis.answer_undo(refused, False)
        before = self.ana.sync(), self.luis.sync()

        for sent in (self.sent, waiting, declined, asked, refused, {"id": str(uuid.uuid4())}):
            for who in (self.ana, self.luis):
                self.assertFalse(who.delete_undone(sent))

        self.undo(self.sent)
        undone = self.ana.sync(), self.luis.sync()
        eve = named_player("Eve")
        make_friends(eve, self.ana)
        self.assertFalse(eve.delete_undone(self.sent))
        self.assertEqual(before[0]["version"] + 2, undone[0]["version"])
        self.assertEqual(undone, (self.ana.sync(), self.luis.sync()))

    def test_no_request_is_left_when_the_friendship_ends_at_the_same_time(self):
        for _ in range(5):
            self.setUp()
            with ThreadPoolExecutor(2) as pool:
                ended = pool.submit(self.luis.call, "end_friendship_v2", friend=self.ana.id)
                pool.submit(self.ana.ask_undo, self.sent).result()

            self.assertEqual(200, ended.result()[0])
            self.assert_undo("Ended", "Ended")


class BlockTest(TradesCase):
    """Ana and Luis are Friends, and one of them blocks the other."""

    def find(self, caller, owner, function="find_code_owner_v2"):
        status, answer = caller.call(function, typed_code=owner.code())
        self.assertEqual(200, status, answer)
        return answer

    def test_it_ends_the_friendship_and_only_whoever_blocked_knows(self):
        eva = named_player("Eva")
        make_friends(self.ana, eva)

        # The second one is a retry.
        for _ in range(2):
            answer = self.ana.block(self.luis)

        self.assertEqual([{"player": self.luis.id, "name": "Luis"}], answer["blocked"])
        self.assertEqual((seen(friends=["Eva"]), seen()), (self.ana.friends(), self.luis.friends()))
        self.assertEqual(([], []), (self.luis.blocked(), eva.blocked()))
        self.assertEqual((["Eva"], []), (list(self.ana.friend_collections()), list(self.luis.friend_collections())))

    def test_it_removes_requests_in_both_directions(self):
        for sender, receiver in ((0, 1), (1, 0)):
            players = named_player("Eva"), named_player("Leo")
            players[sender].call("request_friend_v2", typed_code=players[receiver].code())

            players[0].block(players[1])

            self.assertEqual((seen(), seen()), tuple(player.friends() for player in players))
            # Too late to accept it.
            players[receiver].call("accept_request_v2", sender=players[sender].id)
            self.assertEqual((seen(), seen()), tuple(player.friends() for player in players))

    def test_what_waits_goes_and_accepted_trades_stay_and_cannot_be_undone(self):
        for blocker in ("ana", "luis"):
            with self.subTest(blocker=blocker):
                self.setUp()
                waiting, other_way, accepted, asked = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(4))
                other_way["friend"] = self.ana.id
                self.record(waiting, accepted, asked)
                self.luis.sync(trades=[other_way])
                self.luis.accept(accepted)
                self.luis.accept(asked)
                self.ana.ask_undo(asked)
                before = {who: who.sync()["version"] for who in (self.ana, self.luis)}
                collections = self.ana.collection(), self.luis.collection()

                one, other = (self.ana, self.luis) if blocker == "ana" else (self.luis, self.ana)
                one.block(other)

                for who, version in before.items():
                    answer = who.sync(since=version)
                    self.assertEqual({waiting["id"], other_way["id"]}, set(answer["removed"]))
                    self.assertCountEqual(
                        [(accepted["id"], "Ended"), (asked["id"], "Ended")], [(row["id"], row["undo"]) for row in answer["trades"]],
                    )
                    self.assertEqual({accepted["id"], asked["id"]}, {row["id"] for row in who.trades()})
                    self.assertFalse(who.ask_undo(accepted))
                self.assertFalse(self.luis.accept(waiting))
                self.assertFalse(self.luis.answer_undo(asked, True))
                self.assertEqual(collections, (self.ana.collection(), self.luis.collection()))

    def test_it_ends_a_pending_proposal_and_neither_can_send_another(self):
        for proposer, other in ((0, 1), (1, 0)):
            with self.subTest(proposer=proposer):
                self.setUp()
                players = self.ana, self.luis
                sent = trade(players[other], gives={("OP01-016", "OP01-025")[proposer]: 1})
                self.assertEqual("Done", players[proposer].propose(sent))
                versions = [player.sync()["version"] for player in players]

                self.ana.block(self.luis)

                for player, version in zip(players, versions):
                    self.assertEqual([sent["id"]], player.sync(since=version)["removed"])
                self.assertFalse(players[other].accept(sent))
                self.assertFalse(players[other].decline(sent))
                self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})
                self.assertEqual("NotRelated", self.luis.propose(trade(self.ana, gives={"OP01-025": 1})))
                self.assertEqual("NotRelated", self.ana.propose(trade(self.luis, gives={"OP01-016": 1})))
                self.assert_states([], [])

    def test_to_the_blocked_player_the_code_is_one_that_nobody_has(self):
        self.ana.block(self.luis)

        for function in ("find_code_owner_v2", "request_friend_v2", "find_player", "find_code_owner"):
            self.assertIsNone(self.find(self.luis, self.ana, function), function)
        self.assertEqual((seen(), seen()), (self.ana.friends(), self.luis.friends()))
        # It also counts as a failed try, or the limit would tell them apart.
        for _ in range(LIMIT_OF_TRIES - 4):
            self.assertIsNone(self.find(self.luis, self.ana))
        self.assertEqual(429, self.luis.call("find_code_owner_v2", typed_code=self.ana.code())[0])

    def test_the_code_of_someone_blocked_says_so_and_is_no_failed_try(self):
        self.ana.block(self.luis)

        for _ in range(LIMIT_OF_TRIES + 1):
            self.assertEqual({"type": "blocked", "player": {"player": self.luis.id, "name": "Luis"}}, self.find(self.ana, self.luis))
        self.assertIsNone(self.find(self.ana, self.luis, "request_friend_v2"))
        self.assertEqual((seen(), seen()), (self.ana.friends(), self.luis.friends()))

    def test_the_versions_before_1_1_respect_it(self):
        self.ana.block(self.luis)

        for caller, owner in ((self.ana, self.luis), (self.luis, self.ana)):
            for function in ("find_player", "find_code_owner"):
                self.assertIsNone(self.find(caller, owner, function), function)
            answer = caller.call("get_friends")[1]
            self.assertEqual({"code": caller.code(), "friends": [], "received": [], "sent": []}, answer)
            self.assertEqual((200, []), caller.call("get_friend_collections", versions={owner.id: 0}))
            sent = trade(owner, gives={"OP01-016": 1})
            for sync in (caller.sync, caller.sync_1_0):
                self.assertEqual([sent["id"]], sync(trades=[sent])["rejected"])

    def test_unblocking_restores_nothing_and_lets_them_start_again(self):
        waiting = trade(self.luis, gives={"OP01-016": 1})
        self.record(waiting)
        self.ana.block(self.luis)

        # Only whoever blocked can take it back.
        self.luis.unblock(self.ana)
        self.assertEqual(["Luis"], self.ana.blocked())
        for _ in range(2):
            self.assertEqual([], self.ana.unblock(self.luis)["blocked"])

        self.assertEqual((seen(), seen()), (self.ana.friends(), self.luis.friends()))
        self.assert_states([], [])
        self.assertEqual({"type": "none", "name": "Ana"}, self.find(self.luis, self.ana))
        make_friends(self.ana, self.luis)
        self.assertEqual((seen(friends=["Luis"]), seen(friends=["Ana"])), (self.ana.friends(), self.luis.friends()))

    def test_both_can_block_each_other_and_each_takes_back_their_own(self):
        self.ana.block(self.luis)
        self.luis.block(self.ana)

        self.ana.unblock(self.luis)

        self.assertEqual(([], ["Ana"]), (self.ana.blocked(), self.luis.blocked()))
        self.assertIsNone(self.find(self.ana, self.luis))

    def test_nobody_blocks_themselves_or_someone_who_is_gone(self):
        gone = named_player("Eva")
        gone.call("delete_account_v2")

        for other in (self.ana, gone):
            self.assertEqual([], self.ana.block(other)["blocked"])
        self.assertEqual(seen(friends=["Luis"]), self.ana.friends())

    def test_nothing_is_left_between_them_whatever_happens_at_the_same_time(self):
        for _ in range(10):
            self.setUp()
            eva = named_player("Eva")
            sent, code = trade(self.ana, gives={"OP01-025": 1}), self.ana.code()
            with ThreadPoolExecutor(4) as pool:
                calls = [
                    pool.submit(self.ana.block, self.luis), pool.submit(self.luis.sync, trades=[sent]),
                    pool.submit(self.ana.block, eva), pool.submit(eva.call, "request_friend_v2", typed_code=code),
                ]
                for call in calls:
                    call.result()

            self.assertEqual((seen(), seen(), seen()), (self.ana.friends(), self.luis.friends(), eva.friends()))
            self.assert_states([], [])

    def test_deleting_either_account_deletes_it(self):
        for deleted in (0, 1):
            players = named_player("Eva"), named_player("Leo")
            players[0].block(players[1])

            self.assertEqual(204, players[deleted].call("delete_account_v2")[0])

            ids = ", ".join(f"'{player.id}'" for player in players)
            self.assertEqual("0", sql(f"select count(*) from public.blocks where player in ({ids}) or blocked in ({ids})"))
        # What was left of it is not on the list either.
        self.assertEqual([], self.ana.blocked())


class CommunitiesTest(unittest.TestCase):
    """Ana is the Owner of a Community, and Luis and Eva have a name and are in none."""

    def setUp(self):
        self.ana, self.luis, self.eva = (named_player(name) for name in ("Ana", "Luis", "Eva"))
        self.shop = self.ana.create_community("Shop")

    def members(self, player):
        return [(member["name"], member["role"]) for member in player.communities()["Shop"]["members"]]

    def asked(self, player):
        return [community["name"] for community in player.ok("get_communities_v2")["asked"]]

    def fill(self, members):
        """Adds players until the Community has that many `members`, without an account that could be used."""
        sql(f"""
            with added as (
                insert into auth.users (id) select gen_random_uuid() from generate_series(1, {members} - (
                    select count(*) from public.community_members where community = '{self.shop["id"]}'
                )) returning id
            ), players as (insert into public.players (id, name) select id, 'Someone' from added returning id)
            select count(*) from players;
            insert into public.community_members (community, player)
            select '{self.shop["id"]}', id from public.players where name = 'Someone'
                and not exists (select from public.community_members where player = id);
        """)

    def test_whoever_creates_it_is_its_owner(self):
        self.assertRegex(self.shop["code"], "^MC-[0-9A-HJKMNP-TV-Z]{8}$")
        self.assertEqual(
            {"id": self.shop["id"], "name": "Shop", "code": self.shop["code"], "requests": [],
             "members": [{"player": self.ana.id, "name": "Ana", "role": "Owner"}]},
            self.shop,
        )

    def test_a_retry_creates_no_other_one_and_gives_it_the_last_name(self):
        new_id = str(uuid.uuid4())
        create = lambda name: self.luis.ok("create_community_v2", new_id=new_id, new_name=name)
        with ThreadPoolExecutor(2) as pool:
            self.assertEqual(["Done", "Done"], list(pool.map(create, ("Club", "Club"))))
        self.assertEqual(["Club"], list(self.luis.communities()))

        self.assertEqual("Done", create(" School "))

        self.assertEqual(["School"], list(self.luis.communities()))
        self.assertEqual(new_id, self.luis.communities()["School"]["id"])

    def test_retrying_the_10th_one_is_not_too_many(self):
        for number in range(9):
            self.luis.create_community(f"Club {number}")
        new_id = str(uuid.uuid4())

        for _ in range(2):
            self.assertEqual("Done", self.luis.ok("create_community_v2", new_id=new_id, new_name="Last"))

        self.assertEqual(10, len(self.luis.communities()))

    def test_the_id_of_the_community_of_someone_else_changes_nothing_there(self):
        join(self.ana, self.shop, self.luis)

        for player in (self.luis, self.eva):
            self.assertEqual(409, player.call("create_community_v2", new_id=self.shop["id"], new_name="Mine")[0])

        self.assertEqual(["Shop"], list(self.ana.communities()))
        self.assertEqual([("Ana", "Owner"), ("Luis", "Member")], self.members(self.ana))
        self.assertEqual({}, self.eva.communities())

    def test_two_can_have_the_same_name_and_never_the_same_code(self):
        self.luis.create_community("Shop")
        self.assertNotEqual(self.shop["code"], self.luis.communities()["Shop"]["code"])

    def test_a_name_has_between_1_and_40_characters(self):
        self.assertEqual("Done", self.ana.ok("create_community_v2", new_id=str(uuid.uuid4()), new_name=f" {'a' * 40} "))
        self.assertIn("a" * 40, self.ana.communities())
        for name in ("", "  ", "a" * 41):
            with self.subTest(name=name):
                self.assertEqual(400, self.ana.call("create_community_v2", new_id=str(uuid.uuid4()), new_name=name)[0])

    def test_a_player_without_a_name_can_neither_create_nor_join(self):
        nameless = new_player()
        self.assertEqual(400, nameless.call("create_community_v2", new_id=str(uuid.uuid4()), new_name="Club")[0])
        self.assertEqual(400, nameless.call("ask_to_join_v2", typed_code=self.shop["code"])[0])
        self.assertEqual({"communities": [], "asked": []}, nameless.ok("get_communities_v2"))

    def test_before_joining_a_code_gives_only_the_name_the_number_and_whether_the_player_is_in_or_asked(self):
        code = self.shop["code"]
        # The random id is only to report it.
        seen = {"id": self.shop["id"], "name": "Shop", "members": 1, "isMember": False, "hasAsked": False}
        for typed in (code, code.lower(), code[3:], f"Join Shop in Mazzo: https://mazzo.vukio.dev/join/{code}", code.replace("0", "o").replace("1", "l")):
            with self.subTest(typed=typed):
                self.assertEqual(seen, self.luis.ok("find_community_v2", typed_code=typed))

        self.luis.ask_to_join(self.shop)
        self.assertEqual({**seen, "hasAsked": True}, self.luis.find_community(self.shop))
        self.assertEqual({"communities": [], "asked": [{"id": self.shop["id"], "name": "Shop"}]}, self.luis.ok("get_communities_v2"))

        self.ana.answer_join(self.shop, self.luis)
        self.assertEqual({**seen, "members": 2, "isMember": True}, self.luis.find_community(self.shop))

    def test_a_code_of_no_community_shares_the_count_of_failed_tries(self):
        tries = (
            ("find_community_v2", NO_COMMUNITYS_CODE), ("ask_to_join_v2", NO_COMMUNITYS_CODE), ("find_code_owner_v2", NOBODYS_CODE),
            # The code of a player is of no Community.
            ("find_community_v2", self.ana.code()),
        )
        for number in range(LIMIT_OF_TRIES):
            function, code = tries[number % len(tries)]
            # A code that some Community has never counts.
            self.assertEqual("Shop", self.luis.find_community(self.shop)["name"])
            self.assertEqual((200, None), self.luis.call(function, typed_code=code))

        for function in ("find_community_v2", "ask_to_join_v2"):
            self.assertEqual(429, self.luis.call(function, typed_code=self.shop["code"])[0])
        self.assertEqual(429, self.luis.call("find_code_owner_v2", typed_code=self.ana.code())[0])
        self.assertEqual([], self.asked(self.luis))

    def test_accepting_a_request_lets_them_in_and_all_members_see_one_another(self):
        self.assertEqual("Done", self.luis.ask_to_join(self.shop))
        # Asking again is not an error.
        self.assertEqual("Done", self.luis.ask_to_join(self.shop))
        self.assertEqual([{"player": self.luis.id, "name": "Luis"}], self.ana.communities()["Shop"]["requests"])
        self.assertEqual([("Ana", "Owner")], self.members(self.ana))

        # The second one is a retry.
        for _ in range(2):
            self.assertEqual("Done", self.ana.answer_join(self.shop, self.luis))

        for player in (self.ana, self.luis):
            self.assertEqual([("Ana", "Owner"), ("Luis", "Member")], self.members(player))
        self.assertEqual([], self.ana.communities()["Shop"]["requests"])
        self.assertEqual([], self.asked(self.luis))
        # Asking to join where they already are changes nothing.
        self.assertEqual("Done", self.luis.ask_to_join(self.shop))
        self.assertEqual([], self.ana.communities()["Shop"]["requests"])

    def test_a_declined_or_cancelled_request_disappears_and_can_be_sent_again(self):
        self.luis.ask_to_join(self.shop)
        self.assertEqual("Done", self.ana.answer_join(self.shop, self.luis, accepting=False))
        self.assertEqual([], self.asked(self.luis))
        self.assertEqual("Changed", self.ana.answer_join(self.shop, self.luis))

        self.assertEqual("Done", self.luis.ask_to_join(self.shop))
        self.luis.ok("cancel_join_request_v2", community=self.shop["id"])
        self.assertEqual([], self.ana.communities()["Shop"]["requests"])
        self.assertEqual("Changed", self.ana.answer_join(self.shop, self.luis))
        self.assertEqual([("Ana", "Owner")], self.members(self.ana))

    def test_who_does_not_run_it_neither_sees_nor_answers_requests(self):
        join(self.ana, self.shop, self.luis)
        self.eva.ask_to_join(self.shop)

        self.assertEqual([], self.luis.communities()["Shop"]["requests"])
        for player in (self.luis, self.eva):
            for accepting in (True, False):
                self.assertEqual("Changed", player.answer_join(self.shop, self.eva, accepting))
        # Nobody gets in without asking.
        self.assertEqual("Changed", self.ana.answer_join(self.shop, new_player()))
        self.assertEqual(["Eva"], [request["name"] for request in self.ana.communities()["Shop"]["requests"]])

    def test_a_full_community_accepts_nobody_until_someone_leaves(self):
        join(self.ana, self.shop, self.luis)
        self.fill(50)
        self.assertEqual("Done", self.eva.ask_to_join(self.shop))

        self.assertEqual("Full", self.ana.answer_join(self.shop, self.eva))
        self.assertEqual(["Shop"], self.asked(self.eva))

        self.luis.leave(self.shop)
        self.assertEqual("Done", self.ana.answer_join(self.shop, self.eva))
        self.assertEqual(50, self.eva.find_community(self.shop)["members"])

    def test_two_acceptances_at_the_same_time_do_not_pass_the_limit(self):
        self.fill(49)
        for player in (self.luis, self.eva):
            player.ask_to_join(self.shop)

        with ThreadPoolExecutor(2) as pool:
            answers = pool.map(lambda player: self.ana.answer_join(self.shop, player), (self.luis, self.eva))
            self.assertEqual(["Done", "Full"], sorted(answers))
        self.assertEqual(50, len(self.members(self.ana)))

    def test_a_player_has_at_most_10_with_those_that_they_asked_to_join(self):
        for number in range(8):
            self.luis.create_community(f"Club {number}")
        self.luis.ask_to_join(self.shop)
        other = self.eva.create_community("Other")
        third = self.eva.create_community("Third")

        with ThreadPoolExecutor(2) as pool:
            self.assertEqual(["Done", "TooMany"], sorted(pool.map(self.luis.ask_to_join, (other, third))))
        self.assertEqual("TooMany", self.luis.ok("create_community_v2", new_id=str(uuid.uuid4()), new_name="One more"))
        # Being accepted takes the place of the request.
        self.assertEqual("Done", self.ana.answer_join(self.shop, self.luis))
        self.assertEqual("TooMany", self.luis.ok("create_community_v2", new_id=str(uuid.uuid4()), new_name="One more"))

        self.luis.leave(self.shop)
        self.assertEqual("Done", self.luis.ok("create_community_v2", new_id=str(uuid.uuid4()), new_name="One more"))

    def test_whoever_leaves_sees_nothing_more_and_can_ask_again(self):
        join(self.ana, self.shop, self.luis)

        # The second one is a retry.
        for _ in range(2):
            self.luis.leave(self.shop)

        self.assertEqual({}, self.luis.communities())
        self.assertEqual([("Ana", "Owner")], self.members(self.ana))
        self.assertEqual("Done", self.luis.ask_to_join(self.shop))

    def test_when_the_owner_leaves_it_passes_to_whoever_joined_first(self):
        # Neither by name nor by when they asked.
        self.eva.ask_to_join(self.shop)
        join(self.ana, self.shop, self.luis, self.eva)

        self.ana.leave(self.shop)

        self.assertEqual([("Luis", "Owner"), ("Eva", "Member")], self.members(self.eva))
        # And they can answer from now on.
        join(self.luis, self.shop, self.ana)
        self.assertEqual([("Luis", "Owner"), ("Eva", "Member"), ("Ana", "Member")], self.members(self.ana))

    def test_when_the_last_member_leaves_it_goes_with_its_requests(self):
        self.luis.ask_to_join(self.shop)

        self.ana.leave(self.shop)

        self.assertEqual([], self.asked(self.luis))
        self.assertIsNone(self.luis.find_community(self.shop))

    def test_it_goes_with_the_owner_when_only_suspended_members_are_left(self):
        for go in ("leave", "delete_account"):
            with self.subTest(go=go):
                self.setUp()
                join(self.ana, self.shop, self.luis, self.eva)
                self.assertEqual("Done", self.ana.set_admin(self.shop, self.luis))
                for one, other in ((self.ana, self.luis), (self.luis, self.eva)):
                    self.assertEqual("Done", one.propose(trade(other, gives={"OP01-016": 1})))
                suspend(self.luis)
                suspend(self.eva)

                self.ana.leave(self.shop) if go == "leave" else self.ana.ok("delete_account_v2")

                self.assertEqual("0", sql(f"select count(*) from public.communities where id = '{self.shop['id']}'"))
                for player in (self.luis, self.eva):
                    lift(player)
                    self.assertEqual({}, player.communities())
                    self.assertEqual([], player.trades())

    def test_deleting_the_account_passes_it_on_and_deletes_memberships_and_requests(self):
        join(self.ana, self.shop, self.luis)
        alone, club = self.ana.create_community("Alone"), self.eva.create_community("Club")
        self.ana.ask_to_join(club)

        self.ana.ok("delete_account_v2")

        self.assertEqual([("Luis", "Owner")], self.members(self.luis))
        self.assertIsNone(self.luis.find_community(alone))
        self.assertEqual([], self.eva.communities()["Club"]["requests"])
        for table in ("community_members", "join_requests"):
            self.assertEqual("0", sql(f"select count(*) from public.{table} where player = '{self.ana.id}'"))

    def test_members_who_go_at_the_same_time_leave_an_owner_or_nothing(self):
        for _ in range(5):
            players = [named_player(name) for name in ("One", "Two", "Three")]
            community = players[0].create_community("Brief")
            join(players[0], community, *players[1:])
            # One deletes the account, another one leaves, and the third one does either.
            goes = [lambda: players[0].ok("delete_account_v2"), lambda: players[1].leave(community)]
            with ThreadPoolExecutor(2) as pool:
                list(pool.map(lambda go: go(), goes))
            self.assertEqual(["Owner"], [member["role"] for member in players[2].communities()["Brief"]["members"]])

            with ThreadPoolExecutor(2) as pool:
                list(pool.map(lambda go: go(), [lambda: players[2].leave(community), lambda: players[1].ask_to_join(community)]))
            self.assertEqual("0", sql(f"select count(*) from public.communities where id = '{community['id']}'"))

    def test_a_request_accepted_while_its_player_deletes_the_account_leaves_nothing(self):
        for _ in range(5):
            leaving = named_player("Leo")
            leaving.ask_to_join(self.shop)
            with ThreadPoolExecutor(2) as pool:
                list(pool.map(lambda go: go(), [
                    lambda: leaving.ok("delete_account_v2"), lambda: self.ana.answer_join(self.shop, leaving),
                ]))
            self.assertEqual([("Ana", "Owner")], self.members(self.ana))

    def test_a_member_receives_nothing_else_of_the_others(self):
        join(self.ana, self.shop, self.luis)
        self.ana.sync(change("OP01-016", 6), marks=[mark("OP01-016", True)], decks=[deck("Zoro", str(uuid.uuid4()))])
        email = sql(f"select email from auth.users where id = '{self.ana.id}'")

        answer = self.luis.ok("get_communities_v2")

        # The exact form: whatever is added here has to be something that every member may see.
        self.assertEqual({"communities", "asked"}, set(answer))
        self.assertEqual({"id", "name", "code", "members", "requests"}, set(answer["communities"][0]))
        self.assertEqual({"player": self.ana.id, "name": "Ana", "role": "Owner"}, answer["communities"][0]["members"][0])
        for secret in (email, self.ana.code(), "OP01-016", "Zoro"):
            self.assertNotIn(secret, json.dumps(answer))
        self.assertEqual({}, self.luis.friend_collections())

    def test_blocked_members_do_not_see_each_other_and_the_owner_still_sees_them(self):
        join(self.ana, self.shop, self.luis, self.eva)
        self.luis.block(self.eva)
        self.eva.block(self.ana)

        self.assertEqual(["Ana", "Luis"], [name for name, _ in self.members(self.luis)])
        self.assertEqual(["Eva"], [name for name, _ in self.members(self.eva)])
        self.assertEqual(["Ana", "Luis", "Eva"], [name for name, _ in self.members(self.ana)])
        self.assertEqual([3, 2, 1], [player.find_community(self.shop)["members"] for player in (self.ana, self.luis, self.eva)])

    def test_the_request_of_a_blocked_player_reaches_nobody_who_blocked_them(self):
        self.ana.block(self.luis)
        self.assertEqual("Done", self.luis.ask_to_join(self.shop))

        self.assertEqual([], self.ana.communities()["Shop"]["requests"])
        self.assertEqual("Changed", self.ana.answer_join(self.shop, self.luis))

    def test_blocking_someone_who_asked_declines_it_and_later_ones_reach_the_others_who_can_answer(self):
        join(self.ana, self.shop, self.eva)
        self.ana.set_admin(self.shop, self.eva)
        club = named_player("Leo").create_community("Club")
        for community in (self.shop, club):
            self.luis.ask_to_join(community)
        requests = lambda player: [asked["name"] for asked in player.communities()["Shop"]["requests"]]
        self.assertEqual((["Luis"], ["Luis"]), (requests(self.ana), requests(self.eva)))

        self.ana.block(self.luis)
        self.assertEqual(([], []), (requests(self.ana), requests(self.eva)))
        # Ana does not run the other one.
        self.assertEqual(["Club"], self.asked(self.luis))

        self.luis.ask_to_join(self.shop)
        self.assertEqual(([], ["Luis"]), (requests(self.ana), requests(self.eva)))
        self.assertEqual("Done", self.eva.answer_join(self.shop, self.luis))
        self.assertEqual(["Ana", "Eva", "Luis"], [name for name, _ in self.members(self.ana)])
        self.assertEqual(["Eva", "Luis"], [name for name, _ in self.members(self.luis)])

    def test_a_member_who_does_not_run_it_declines_nothing_by_blocking(self):
        join(self.ana, self.shop, self.eva)
        self.luis.ask_to_join(self.shop)

        self.eva.block(self.luis)

        self.assertEqual(["Shop"], self.asked(self.luis))

    def test_the_limit_of_members_counts_those_that_a_player_cannot_see(self):
        self.fill(49)
        hidden = Player(id=sql(f"select player from public.community_members where community = '{self.shop['id']}' and role = 'Member' limit 1"))
        self.luis.block(hidden)
        self.assertEqual(48, self.luis.find_community(self.shop)["members"])
        suspend(hidden)
        self.assertEqual(48, len(self.members(self.ana)))

        join(self.ana, self.shop, self.luis)
        self.eva.ask_to_join(self.shop)
        self.assertEqual("Full", self.ana.answer_join(self.shop, self.eva))


class SparesTest(unittest.TestCase):
    """Ana sees what Luis offers in the Community that they share. Eva is in none."""

    LIMITS = {"OP01-001": 1, "OP01-016": 4, "OP01-025": 4}

    def setUp(self):
        store_copy_limits(**self.LIMITS)
        self.ana, self.luis, self.eva = (named_player(name) for name in ("Ana", "Luis", "Eva"))
        self.shop = self.ana.create_community("Shop")
        join(self.ana, self.shop, self.luis)

    def offered(self, player, by):
        """How many Copies of its Card and at most how many of it `by` offers to `player`, by Printing."""
        return {row["printing"]: (row["offered"], row["most"]) for row in player.spares()[by.id]["spares"]}

    def test_a_suspended_member_offers_nothing_and_sees_no_spares_until_it_is_lifted(self):
        before = [player.spares() for player in (self.ana, self.luis)]
        self.assertEqual([{self.luis.id}, {self.ana.id}], [set(spares) for spares in before])

        suspend(self.luis)
        self.assertEqual([{}, {}], [player.spares() for player in (self.ana, self.luis)])

        lift(self.luis)
        self.assertEqual([{self.luis.id}, {self.ana.id}], [set(player.spares()) for player in (self.ana, self.luis)])

    def test_a_member_offers_what_exceeds_the_playset_and_never_a_kept_copy(self):
        for owned, marked, offered in (
            ({"OP01-016": 4, "OP01-016_p1": 2}, ["OP01-016_p1"], {"OP01-016": (2, 2)}),
            ({"OP01-016": 1, "OP01-016_p1": 5}, ["OP01-016_p1"], {"OP01-016": (1, 1)}),
            ({"OP01-016": 3, "OP01-016_p1": 3}, [], {"OP01-016": (2, 2), "OP01-016_p1": (2, 2)}),
            ({"OP01-016": 9, "OP01-016_p1": 1}, [], {"OP01-016": (6, 6), "OP01-016_p1": (6, 1)}),
            ({"OP01-016": 4}, [], {}),
            ({"OP01-016": 7}, ["OP01-016"], {}),
            # Each Card counts apart, and the Playset of a Leader is 1.
            ({"OP01-001": 2, "OP01-016": 3, "OP01-025": 5}, [], {"OP01-001": (1, 1), "OP01-025": (1, 1)}),
            # Without a Playset, unknown to the Catalogue, and malformed.
            ({"OP01-075": 9, "OP99-001": 9, "_": 9}, [], {}),
        ):
            with self.subTest(owned=owned, marked=marked):
                member = named_player("Leo")
                join(self.ana, self.shop, member)
                member.sync(*(change(*row) for row in owned.items()), marks=[mark(printing, True) for printing in marked])

                self.assertEqual(offered, self.offered(self.ana, member))

                self.ana.block(member)

    def test_an_unreleased_card_is_offered_given_received_and_kept_by_the_printing_that_the_app_makes_up(self):
        store_copy_limits(**self.LIMITS, **{"EB06-004": 4})
        self.luis.sync(change("EB06-004", 7))
        self.assertEqual({"EB06-004": (3, 3)}, self.offered(self.ana, self.luis))

        sent = trade(self.luis, gets={"EB06-004": 1})
        self.assertEqual("Done", self.ana.propose(sent))
        self.assertTrue(self.luis.accept(sent))
        given = trade(self.luis, gives={"EB06-004": 1})
        self.assertEqual("Done", self.ana.propose(given))
        self.assertTrue(self.luis.accept(given))
        self.luis.sync(change("EB06-004", -1))

        self.assertEqual({"EB06-004": (2, 2)}, self.offered(self.ana, self.luis))
        self.luis.sync(marks=[mark("EB06-004", True)])
        self.assertEqual({}, self.offered(self.ana, self.luis))

    def test_a_mark_counts_only_in_its_language_and_the_playset_in_all_of_them(self):
        self.luis.sync(change("OP01-016", 3), {**change("OP01-016", 3), "language": "ja"}, marks=[mark("OP01-016", True)])

        self.assertEqual(
            [{"language": "ja", "printing": "OP01-016", "offered": 2, "most": 2}], self.ana.spares()[self.luis.id]["spares"],
        )

    def test_a_member_never_receives_the_collection_the_marks_the_decks_the_email_or_the_friend_code(self):
        self.luis.sync(
            change("OP01-016", 77), change("OP01-016_p1", 88), change("OP01-025", 3), marks=[mark("OP01-016_p1", True)],
            decks=[deck("Zoro", str(uuid.uuid4()))],
        )
        version = self.luis.sync()["version"]

        answer = self.ana.ok("get_spares_v2", versions={})

        # The exact form: whatever is added here has to be something that every member may see.
        self.assertEqual(
            [{"player": self.luis.id, "version": version, "spares": [{"language": "en", "printing": "OP01-016", "offered": 77, "most": 77}]}],
            answer,
        )
        email = sql(f"select email from auth.users where id = '{self.luis.id}'")
        everything = json.dumps([answer, self.ana.ok("get_communities_v2"), self.ana.ok("get_friend_collections_v2", versions={})])
        # They are random, so they can have one of the numbers by chance.
        for random in (self.luis.id, self.ana.id, self.shop["id"], self.shop["code"]):
            everything = everything.replace(random, "")
        for secret in (email, self.luis.code(), "OP01-016_p1", "88", "165", "161", "OP01-025", "Zoro", "ept"):
            self.assertNotIn(secret, everything)

    def test_how_many_are_owned_does_not_show_when_kept_copies_make_up_the_playset(self):
        # The Playset and 96 more are Kept, which nobody can tell from these 2 alone.
        self.luis.sync(change("OP01-016", 2), change("OP01-016_p1", 100), marks=[mark("OP01-016_p1", True)])

        self.assertEqual({"OP01-016": (2, 2)}, self.offered(self.ana, self.luis))

    def test_they_show_only_between_members_and_go_at_once(self):
        for player in (self.ana, self.luis, self.eva):
            player.sync(change("OP01-016", 5))
        self.eva.ask_to_join(self.shop)

        # Asking shows them to nobody, nor lets her see any.
        self.assertEqual({self.luis.id}, set(self.ana.spares()))
        self.assertEqual({}, self.eva.spares())

        self.ana.answer_join(self.shop, self.eva)
        self.assertEqual({"OP01-016": (1, 1)}, self.offered(self.luis, self.eva))
        self.assertEqual({self.ana.id, self.luis.id}, set(self.eva.spares()))

        self.eva.leave(self.shop)
        self.assertEqual({self.luis.id}, set(self.ana.spares()))
        self.assertEqual({}, self.eva.spares())

        join(self.ana, self.shop, self.eva)
        self.assertEqual("Done", self.ana.expel(self.shop, self.eva))
        self.assertEqual({self.luis.id}, set(self.ana.spares()))
        self.assertEqual({}, self.eva.spares())

        self.assertEqual(204, self.luis.call("delete_account_v2")[0])
        self.assertEqual({}, self.ana.spares())

    def test_whoever_shares_two_communities_comes_once(self):
        club = self.luis.create_community("Club")
        join(self.luis, club, self.ana)
        self.luis.sync(change("OP01-016", 5))

        self.assertEqual({self.luis.id}, set(self.ana.spares()))
        self.ana.leave(self.shop)
        self.assertEqual({"OP01-016": (1, 1)}, self.offered(self.ana, self.luis))

    def test_a_friend_comes_without_spares_until_the_friendship_ends(self):
        self.luis.sync(change("OP01-016", 5))
        make_friends(self.ana, self.luis)
        self.assertEqual({}, self.ana.spares())

        self.ana.call("end_friendship_v2", friend=self.luis.id)

        self.assertEqual({"OP01-016": (1, 1)}, self.offered(self.ana, self.luis))

    def test_neither_of_two_who_blocked_one_another_gets_spares_not_even_the_owner(self):
        for player in (self.ana, self.luis):
            player.sync(change("OP01-016", 5))
        self.luis.block(self.ana)

        self.assertEqual(["Ana", "Luis"], [member["name"] for member in self.ana.communities()["Shop"]["members"]])
        self.assertEqual({}, self.ana.spares())
        self.assertEqual({}, self.luis.spares())

    def test_spares_come_only_if_something_changed_since_the_version_of_the_phone(self):
        self.luis.sync(change("OP01-016", 5))
        version = self.ana.spares()[self.luis.id]["version"]

        same = {"player": self.luis.id, "version": version, "spares": None}
        self.assertEqual({self.luis.id: same}, self.ana.spares(**{self.luis.id: version}))

        self.luis.sync(marks=[mark("OP01-016", True)])
        after = self.ana.spares(**{self.luis.id: version})[self.luis.id]
        self.assertGreater(after["version"], version)
        self.assertEqual([], after["spares"])

    def test_a_new_copy_limit_reaches_the_phones_that_had_the_spares_and_the_same_one_changes_nothing(self):
        self.luis.sync(change("OP01-016", 5), change("OP02-001", 6))
        version = self.ana.spares()[self.luis.id]["version"]

        store_copy_limits(**self.LIMITS)
        self.assertIsNone(self.ana.spares(**{self.luis.id: version})[self.luis.id]["spares"])

        # One arrives, another one changes and another one goes.
        for limits, offered in (
            ({**self.LIMITS, "OP02-001": 4}, {"OP01-016": (1, 1), "OP02-001": (2, 2)}),
            ({**self.LIMITS, "OP01-016": 3, "OP02-001": 4}, {"OP01-016": (2, 2), "OP02-001": (2, 2)}),
            ({"OP02-001": 4}, {"OP02-001": (2, 2)}),
        ):
            with self.subTest(limits=limits):
                store_copy_limits(**limits)
                answer = self.ana.spares(**{self.luis.id: version})[self.luis.id]
                self.assertEqual(offered, {row["printing"]: (row["offered"], row["most"]) for row in answer["spares"]})
                version = answer["version"]

    def test_no_limits_at_all_are_a_mistake(self):
        self.luis.sync(change("OP01-016", 5))
        self.assertEqual(400, request("POST", "/rest/v1/rpc/store_copy_limits", {"limits": {}}, key=STATUS["SERVICE_ROLE_KEY"])[0])
        self.assertEqual({"OP01-016": (1, 1)}, self.offered(self.ana, self.luis))


class MemberTradesTest(unittest.TestCase):
    """Ana and Luis share a Community, of which she is the Owner, and are not Friends. Each one has 6 Copies of OP01-016, and so
    offers 2, and Luis has 3 of OP01-025, which are not Spares."""

    def setUp(self):
        store_copy_limits(**SparesTest.LIMITS)
        self.ana, self.luis = named_player("Ana"), named_player("Luis")
        self.shop = self.ana.create_community("Shop")
        join(self.ana, self.shop, self.luis)
        self.ana.sync(change("OP01-016", 6))
        self.luis.sync(change("OP01-016", 4), change("OP01-016_p1", 2), change("OP01-025", 3))

    def end_friendship(self, one, other):
        one.ok("end_friendship_v2", friend=other.id)

    def proposed(self, **options):
        """Ana proposes it."""
        sent = trade(self.luis, **options)
        self.assertEqual("Done", self.ana.propose(sent))
        return sent

    def accepted(self):
        sent = self.proposed(gives={"OP01-016": 1})
        self.assertTrue(self.luis.accept(sent))
        return sent

    def states(self, player):
        return {row["id"]: (row["state"], row["undo"]) for row in player.trades()}

    def test_what_each_player_can_do_with_another_one_goes_by_what_they_are_to_each_other(self):
        def end_and_leave():
            make_friends(self.ana, self.luis)
            self.luis.leave(self.shop)
            self.end_friendship(self.ana, self.luis)

        relations = {
            "member": (lambda: None, True, False),
            "Friend": (lambda: (make_friends(self.ana, self.luis), self.luis.leave(self.shop)), True, True),
            "Friend and member": (lambda: make_friends(self.ana, self.luis), True, True),
            "former member": (lambda: self.luis.leave(self.shop), False, False),
            "former Friend and member": (end_and_leave, False, False),
            "who Ana blocked": (lambda: self.ana.block(self.luis), False, False),
            "who blocked Ana": (lambda: self.luis.block(self.ana), False, False),
        }
        for relation, (become, can_trade, can_record) in relations.items():
            with self.subTest(relation=relation):
                self.setUp()
                done, asked, asked_and_answered = self.accepted(), self.accepted(), self.accepted()
                waiting = [self.proposed(gives={"OP01-016": 1}) for _ in range(4)]
                to_change, to_agree, to_decline, to_cancel = waiting
                to_accept = trade(self.ana, gives={"OP01-025": 1})
                self.assertEqual("Done", self.luis.propose(to_accept))
                for sent in (asked, asked_and_answered):
                    self.luis.ask_undo(sent)
                before = self.ana.collection(), self.luis.collection()

                become()

                self.assertEqual([], [] if can_trade else [row for who in (self.ana, self.luis) for row in who.trades() if row["state"] != "Accepted"])
                # Those who answer.
                self.assertEqual([] if can_trade else None, self.luis.check(to_change))
                self.assertEqual("Done" if can_trade else "Changed", self.luis.change(to_change, gives={"OP01-025": 1}))
                self.assertEqual(can_trade, self.luis.agree(to_agree))
                self.assertEqual(can_trade, self.luis.decline(to_decline))
                # Repeating it when the Trade is gone is not an error.
                self.assertTrue(self.ana.cancel(to_cancel))
                self.assertEqual(can_trade, self.ana.accept(to_accept))
                self.assertEqual(can_trade, self.ana.answer_undo(asked, False))
                self.assertEqual(can_trade, self.ana.answer_undo(asked_and_answered, True))
                self.assertEqual(can_trade, self.ana.ask_undo(done))
                self.assertEqual(before != (self.ana.collection(), self.luis.collection()), can_trade)
                # Those who start one.
                for one, other in ((self.ana, self.luis), (self.luis, self.ana)):
                    self.assertEqual("Done" if can_trade else "NotRelated", one.propose(trade(other, gives={"OP01-016": 1})))
                    recorded = trade(other, gives={"OP01-016": 1})
                    self.assertEqual([] if can_record else [recorded["id"]], one.sync(trades=[recorded])["rejected"])

    def test_nothing_happens_with_a_suspended_member_and_all_of_it_returns(self):
        done, asked = self.accepted(), self.accepted()
        self.ana.ask_undo(asked)
        to_ana = trade(self.ana, gives={"OP01-016": 1})
        self.luis.propose(to_ana)
        to_luis = self.proposed(gives={"OP01-016": 1})
        before = self.states(self.ana), self.states(self.luis)
        for one, other in ((self.ana, self.luis), (self.luis, self.ana)):
            with self.subTest(suspended="Luis" if other is self.luis else "Ana"):
                suspend(other)
                for who, waiting, sent in ((self.ana, to_ana, to_luis), (self.luis, to_luis, to_ana)):
                    self.assertEqual({done["id"]: ("Accepted", None), asked["id"]: ("Accepted", None)}, self.states(who))
                    self.assertIsNone(who.check(waiting))
                    self.assertEqual("NotRelated", who.change(waiting, gives={"OP01-016": 2}))
                    for answer in (who.agree, who.accept, who.decline):
                        self.assertFalse(answer(waiting))
                    self.assertFalse(who.cancel(sent))
                    self.assertFalse(who.ask_undo(done))
                    self.assertFalse(who.answer_undo(asked, True))
                self.assertEqual("NotRelated", one.propose(trade(other, gives={"OP01-016": 1})))
                self.assertIsNone(one.request_member(other))
                lift(other)
                self.assertEqual(before, (self.states(self.ana), self.states(self.luis)))
        self.assertTrue(self.luis.accept(to_luis))

    def test_a_stranger_can_do_nothing(self):
        eva = named_player("Eva")
        waiting, done = self.proposed(gives={"OP01-016": 1}), self.accepted()
        for stranger, other in ((eva, self.ana), (self.luis, eva), (self.luis, self.luis)):
            self.assertEqual("NotRelated", stranger.propose(trade(other, gives={"OP01-016": 1})))
            recorded = trade(other, gives={"OP01-016": 1})
            self.assertEqual([recorded["id"]], stranger.sync(trades=[recorded])["rejected"])

        # Nor in a Community of her own, or with a request to join this one.
        eva.create_community("Club")
        eva.ask_to_join(self.shop)
        self.assertEqual("NotRelated", eva.propose(trade(self.ana, gives={"OP01-016": 1})))
        # Not even in the Trades of others, once they share the Community.
        join(self.ana, self.shop, eva)
        self.assertIsNone(eva.check(waiting))
        self.assertEqual("Changed", eva.change(waiting, gives={"OP01-016": 1}))
        for answer in (eva.agree, eva.accept, eva.decline, eva.cancel):
            self.assertFalse(answer(waiting))
        self.assertFalse(eva.ask_undo(done))
        self.assertFalse(eva.answer_undo(done, True))

    def test_a_member_is_asked_only_for_what_they_offer(self):
        for gets in (
            {"OP01-016": 3}, {"OP01-016_p1": 3}, {"OP01-025": 1}, {"OP01-040": 1}, {"OP01-016": 1, "OP01-025": 1},
            # Two in total, of any Printing.
            {"OP01-016": 2, "OP01-016_p1": 1}, {"OP01-016": 1, "OP01-016_p1": 2},
        ):
            with self.subTest(gets=gets):
                self.assertEqual("Unavailable", self.ana.propose(trade(self.luis, gets=gets)))
        self.luis.sync(marks=[mark("OP01-016_p1", True)])
        self.assertEqual("Unavailable", self.ana.propose(trade(self.luis, gets={"OP01-016_p1": 1})))
        self.luis.sync(marks=[mark("OP01-016_p1", False)])
        japanese = trade(self.luis, gets={"OP01-016": 1})
        japanese["copies"][0]["language"] = "ja"
        self.assertEqual("Unavailable", self.ana.propose(japanese))

        # What a player gives can be any Copy, and what a Friend is asked for too.
        self.proposed(gives={"OP01-016": 6}, gets={"OP01-016": 1, "OP01-016_p1": 1})
        make_friends(self.ana, self.luis)
        self.proposed(gets={"OP01-025": 3})

    def test_a_change_asks_for_nothing_else_that_is_not_offered(self):
        sent = self.proposed(gives={"OP01-016": 1}, gets={"OP01-016": 2})
        # Luis asks for what Ana did not offer, and for more than that.
        for gets in ({"OP01-016": 3}, {"OP01-025": 1}):
            self.assertEqual("Unavailable", self.luis.change(sent, gives={"OP01-016": 2}, gets=gets))
        self.assertEqual("Done", self.luis.change(sent, gives={"OP01-016": 2}, gets={"OP01-016": 2}))

        # Now nothing of Luis is a Spare. What he left can stay or be less, and nothing else of that Card can be asked for.
        self.luis.sync(change("OP01-016", -2))
        for gets in ({"OP01-016": 3}, {"OP01-016": 2, "OP01-016_p1": 1}, {"OP01-016": 1, "OP01-016_p1": 1}):
            self.assertEqual("Unavailable", self.ana.change(sent, gives={"OP01-016": 1}, gets=gets, seen=2))
        self.assertEqual("Done", self.ana.change(sent, gives={"OP01-016": 1}, gets={"OP01-016": 1}, seen=2))

    def test_copies_that_are_no_longer_spares_can_still_change_hands_without_a_warning(self):
        sent = self.proposed(gets={"OP01-016": 2})
        self.luis.sync(change("OP01-016", -2))
        self.assertEqual([None], [row["spares"] or None for row in self.ana.spares().values()])

        self.assertEqual([], self.luis.check(sent))
        self.assertTrue(self.luis.agree(sent))
        self.assertTrue(self.luis.accept(sent))
        self.assertEqual({"OP01-016": 8}, self.ana.collection())

    def test_missing_copies_and_printings_kept_now_still_warn(self):
        sent = self.proposed(gives={"OP01-016": 6}, gets={"OP01-016": 1, "OP01-016_p1": 1})
        self.ana.sync(change("OP01-016", -1))
        self.luis.sync(change("OP01-016", -4), marks=[mark("OP01-016_p1", True)])

        self.assertCountEqual(
            [(False, "OP01-016", True, False), (True, "OP01-016", True, False), (True, "OP01-016_p1", False, True)], self.luis.check(sent),
        )
        self.assertTrue(self.luis.accept(sent))

    def test_whatever_way_they_stop_sharing_the_last_community_ends_what_waits(self):
        ways = {
            "leaving": lambda: self.luis.leave(self.shop),
            "the Owner leaving": lambda: self.ana.leave(self.shop),
            "being expelled": lambda: self.ana.expel(self.shop, self.luis),
            "deleting it": lambda: self.ana.delete_community(self.shop),
            "the maintainer closing it": lambda: sql(f"select public.close_community('{self.shop['id']}')"),
        }
        for way, end in ways.items():
            with self.subTest(way=way):
                self.setUp()
                done, asked, undone = self.accepted(), self.accepted(), self.accepted()
                self.ana.ask_undo(asked)
                self.ana.ask_undo(undone)
                self.luis.answer_undo(undone, True)
                waiting, agreed = self.proposed(gives={"OP01-016": 1}), self.proposed(gives={"OP01-016": 1})
                self.luis.agree(agreed)
                theirs = trade(self.ana, gives={"OP01-025": 1})
                self.luis.propose(theirs)
                # Another member with a Trade with each of them, and a Friend of Luis there.
                eva, leo = named_player("Eva"), named_player("Leo")
                join(self.ana, self.shop, eva, leo)
                make_friends(self.luis, leo)
                with_leo = trade(leo, gives={"OP01-025": 1})
                self.luis.propose(with_leo)
                versions = [who.sync()["version"] for who in (self.ana, self.luis)]
                collections = self.ana.collection(), self.luis.collection()

                end()

                gone = {waiting["id"], agreed["id"], theirs["id"]}
                stay = {done["id"]: ("Accepted", "Ended"), asked["id"]: ("Accepted", "Ended")}
                for who, since in zip((self.ana, self.luis), versions):
                    answer = who.sync(since=since)
                    self.assertEqual(gone, set(answer["removed"]))
                    self.assertEqual(stay, {row["id"]: (row["state"], row["undo"]) for row in answer["trades"]})
                    self.assertFalse(who.ask_undo(done))
                    self.assertFalse(who.answer_undo(asked, True))
                self.assertEqual(("Accepted", "ByPlayer"), self.states(self.ana)[undone["id"]])
                self.assertEqual({with_leo["id"]: ("Pending", None)}, self.states(leo))
                self.assertFalse(self.luis.accept(waiting))
                self.assertEqual(collections, (self.ana.collection(), self.luis.collection()))

    def test_only_the_trades_of_whoever_goes_end(self):
        eva = named_player("Eva")
        join(self.ana, self.shop, eva)
        stays, goes = self.proposed(gives={"OP01-016": 1}), trade(eva, gives={"OP01-016": 1})
        self.assertEqual("Done", self.ana.propose(goes))
        before = self.luis.sync()

        eva.leave(self.shop)

        self.assertEqual({stays["id"]: ("Pending", None)}, self.states(self.ana))
        self.assertEqual({}, self.states(eva))
        self.assertEqual(before, self.luis.sync())

    def test_trades_go_on_while_they_share_another_community_or_are_friends(self):
        sent, done = self.proposed(gives={"OP01-016": 1}), self.accepted()
        club = self.luis.create_community("Club")
        join(self.luis, club, self.ana)
        going_on = {sent["id"]: ("Pending", None), done["id"]: ("Accepted", None)}

        self.ana.delete_community(self.shop)
        self.assertEqual((going_on, going_on), (self.states(self.ana), self.states(self.luis)))

        make_friends(self.ana, self.luis)
        self.ana.leave(club)
        self.assertEqual((going_on, going_on), (self.states(self.ana), self.states(self.luis)))
        self.assertTrue(self.luis.accept(sent))
        self.assertTrue(self.luis.ask_undo(done))

    def test_ending_a_friendship_ends_them_even_if_they_still_share_a_community(self):
        make_friends(self.ana, self.luis)
        sent, done, asked, refused = self.proposed(gets={"OP01-025": 1}), self.accepted(), self.accepted(), self.accepted()
        self.luis.ask_undo(asked)
        self.luis.ask_undo(refused)
        self.ana.answer_undo(refused, False)

        self.end_friendship(self.luis, self.ana)

        ended = {row["id"]: ("Accepted", "Ended") for row in (done, asked, refused)}
        self.assertEqual((ended, ended), (self.states(self.ana), self.states(self.luis)))
        for who in (self.ana, self.luis):
            for row in (done, asked, refused):
                self.assertFalse(who.ask_undo(row))
        self.assertFalse(self.luis.accept(sent))
        # They are members to each other now.
        self.assertEqual("Unavailable", self.ana.propose(trade(self.luis, gets={"OP01-025": 1})))
        again = self.accepted()
        self.assertTrue(self.ana.ask_undo(again))
        # As always, being Friends again lets them.
        make_friends(self.ana, self.luis)
        self.assertTrue(self.ana.ask_undo(done))
        self.assertEqual(("Accepted", "AskedByFriend"), self.states(self.luis)[done["id"]])

    def test_sharing_a_community_again_brings_nothing_back(self):
        sent, done = self.proposed(gives={"OP01-016": 1}), self.accepted()
        self.luis.leave(self.shop)
        join(self.ana, self.shop, self.luis)

        self.assertEqual({done["id"]: ("Accepted", "Ended")}, self.states(self.ana))
        self.assertFalse(self.ana.ask_undo(done))
        self.assertFalse(self.luis.accept(sent))
        self.proposed(gives={"OP01-016": 1})

    def test_nothing_is_left_waiting_when_they_stop_sharing_it_at_the_same_time(self):
        for go in ("leave", "expel", "delete_community", "delete_account"):
            for _ in range(3):
                self.setUp()
                sent, late = self.proposed(gives={"OP01-016": 1}), trade(self.ana, gives={"OP01-025": 1})
                goes = {
                    "leave": lambda: self.luis.leave(self.shop), "expel": lambda: self.ana.expel(self.shop, self.luis),
                    "delete_community": lambda: self.ana.delete_community(self.shop), "delete_account": lambda: self.ana.ok("delete_account_v2"),
                }[go]
                with self.subTest(go=go), ThreadPoolExecutor(3) as pool:
                    gone = pool.submit(goes)
                    accepted = pool.submit(self.luis.accept, sent)
                    pool.submit(self.luis.propose, late).result()
                    gone.result()
                    states = ["Accepted"] if accepted.result() and go != "delete_account" else []

                    self.assertEqual(states, [row["state"] for row in self.luis.trades()])

    def test_all_the_members_can_leave_at_the_same_time_with_trades_among_them(self):
        for _ in range(3):
            self.setUp()
            players = [self.ana, self.luis, *(named_player(name) for name in ("Eva", "Leo"))]
            join(self.ana, self.shop, *players[2:])
            for one in players:
                for other in players:
                    if one is not other:
                        self.assertEqual("Done", one.propose(trade(other, gives={"OP01-016": 1})))

            with ThreadPoolExecutor(4) as pool:
                list(pool.map(lambda player: player.leave(self.shop), players))

            self.assertEqual([[]] * 4, [player.trades() for player in players])

    def test_a_member_is_asked_to_be_a_friend_without_their_code(self):
        self.assertEqual(["Luis"], [row["name"] for row in self.ana.request_member(self.luis)["sent"]])
        self.ana.request_member(self.luis)
        self.assertEqual(seen(received=["Ana"]), self.luis.friends())
        # Both asked.
        self.luis.request_member(self.ana)
        self.assertEqual((seen(friends=["Luis"]), seen(friends=["Ana"])), (self.ana.friends(), self.luis.friends()))

    def test_nobody_else_can_be_asked_without_a_code(self):
        eva = named_player("Eva")
        eva.ask_to_join(self.shop)
        self.assertIsNone(self.ana.request_member(eva))
        self.assertIsNone(self.ana.request_member(self.ana))
        self.luis.block(self.ana)
        # Though she runs the Community and still sees him.
        self.assertIsNone(self.ana.request_member(self.luis))
        self.assertIsNone(self.luis.request_member(self.ana))
        self.luis.unblock(self.ana)
        self.luis.leave(self.shop)
        self.assertIsNone(self.ana.request_member(self.luis))
        self.assertEqual((seen(), seen(), seen()), (self.ana.friends(), self.luis.friends(), eva.friends()))

    def test_a_version_from_before_sees_only_the_accepted_ones(self):
        self.proposed(gives={"OP01-016": 1})
        done = self.accepted()
        self.luis.leave(self.shop)
        for who in (self.ana, self.luis):
            self.assertEqual([(done["id"], None)], [(row["id"], row["undo"]) for row in who.sync_1_0()["trades"]])


class RunCommunityTest(unittest.TestCase):
    """Ana is the Owner of a Community, Luis and Eva are Admins, Leo and Mar are members, and Sol is in none."""

    def setUp(self):
        self.ana, self.luis, self.eva, self.leo, self.mar, self.sol = (
            named_player(name) for name in ("Ana", "Luis", "Eva", "Leo", "Mar", "Sol")
        )
        self.shop = self.ana.create_community("Shop")
        # The Admins joined last.
        join(self.ana, self.shop, self.leo, self.mar, self.luis, self.eva)
        for admin in (self.luis, self.eva):
            self.assertEqual("Done", self.ana.set_admin(self.shop, admin))

    def roles(self, player=None):
        """The members in the order in which they joined, as `Ana Owner, Leo, Luis Admin`."""
        members = (player or self.ana).ok("get_communities_v2")["communities"][0]["members"]
        return ", ".join(f"{member['name']} {member['role']}".removesuffix(" Member") for member in members)

    def test_every_member_sees_who_has_each_role(self):
        for player in (self.ana, self.luis, self.leo):
            self.assertEqual("Ana Owner, Leo, Mar, Luis Admin, Eva Admin", self.roles(player))

    def test_every_member_sees_the_others_shares_the_code_and_leaves(self):
        for player in (self.leo, self.luis, self.ana):
            self.assertEqual(self.shop["code"], player.communities()["Shop"]["code"])
            player.leave(self.shop)
            self.assertEqual({}, player.communities())
        self.assertEqual("Mar, Eva Owner", self.roles(self.eva))

    def test_the_owner_and_the_admins_answer_requests(self):
        for player in (self.ana, self.luis):
            with self.subTest(player=player):
                self.sol.ask_to_join(self.shop)
                self.assertEqual(["Sol"], [request["name"] for request in player.communities()["Shop"]["requests"]])
                self.assertEqual("Done", player.answer_join(self.shop, self.sol, accepting=False))
                self.sol.ask_to_join(self.shop)
                self.assertEqual("Done", player.answer_join(self.shop, self.sol))
                self.sol.leave(self.shop)

    def test_the_first_one_to_answer_a_request_decides(self):
        for _ in range(5):
            self.sol.ask_to_join(self.shop)
            with ThreadPoolExecutor(2) as pool:
                accepted, declined = pool.map(lambda go: go(), [
                    lambda: self.ana.answer_join(self.shop, self.sol), lambda: self.luis.answer_join(self.shop, self.sol, accepting=False),
                ])
            self.assertEqual(["Changed", "Done"], sorted((accepted, declined)))
            self.assertEqual(accepted == "Done", "Shop" in self.sol.communities())
            self.sol.leave(self.shop)

    def test_the_owner_and_the_admins_expel_who_can_then_ask_again(self):
        for player, expelled in ((self.ana, self.leo), (self.luis, self.mar)):
            # The second one is a retry.
            for _ in range(2):
                self.assertEqual("Done", player.expel(self.shop, expelled))
            self.assertEqual({"communities": [], "asked": []}, expelled.ok("get_communities_v2"))
        self.assertEqual("Ana Owner, Luis Admin, Eva Admin", self.roles())

        self.assertEqual("Done", self.leo.ask_to_join(self.shop))
        self.assertEqual("Done", self.luis.answer_join(self.shop, self.leo))
        self.assertEqual("Ana Owner, Luis Admin, Eva Admin, Leo", self.roles())

    def test_an_admin_expelled_comes_back_as_a_member(self):
        self.assertEqual("Done", self.luis.expel(self.shop, self.eva))
        self.assertEqual("Changed", self.eva.expel(self.shop, self.leo))

        join(self.luis, self.shop, self.eva)
        self.assertEqual("Ana Owner, Leo, Mar, Luis Admin, Eva", self.roles())

    def test_the_owner_and_the_admins_expel_a_member_they_cannot_otherwise_see(self):
        self.leo.block(self.luis)
        self.luis.block(self.mar)
        for other in (self.leo, self.mar):
            self.assertEqual("Done", self.luis.expel(self.shop, other))

    def test_the_owner_and_the_admins_make_and_remove_admins(self):
        for player, other in ((self.ana, self.leo), (self.luis, self.mar)):
            for _ in range(2):
                self.assertEqual("Done", player.set_admin(self.shop, other))
        self.assertEqual("Ana Owner, Leo Admin, Mar Admin, Luis Admin, Eva Admin", self.roles())

        for player, other in ((self.ana, self.leo), (self.luis, self.eva)):
            for _ in range(2):
                self.assertEqual("Done", player.set_admin(self.shop, other, False))
        self.assertEqual("Ana Owner, Leo, Mar Admin, Luis Admin, Eva", self.roles())
        self.assertEqual("Changed", self.eva.rename(self.shop, "Eva's"))

        # Only a member can have the role.
        self.assertEqual("Changed", self.ana.set_admin(self.shop, self.sol))

    def test_the_owner_and_the_admins_rename_it(self):
        for player, name in ((self.ana, "Club"), (self.luis, "a" * 40)):
            self.assertEqual("Done", player.rename(self.shop, f" {name} "))
            self.assertEqual([name], list(self.leo.communities()))
        for name in ("", "  ", "a" * 41):
            with self.subTest(name=name):
                self.assertEqual(400, self.ana.call("rename_community_v2", community=self.shop["id"], new_name=name)[0])

    def test_the_owner_and_the_admins_replace_its_code_which_stops_the_old_one(self):
        old = self.shop
        for player in (self.ana, self.luis):
            self.assertEqual("Done", player.replace_community_code(self.shop))
            new = self.leo.communities()["Shop"]
            self.assertRegex(new["code"], "^MC-[0-9A-HJKMNP-TV-Z]{8}$")
            self.assertIsNone(self.sol.find_community(old))
            self.assertIsNone(self.sol.ask_to_join(old))
            self.assertEqual("Shop", self.sol.find_community(new)["name"])
            old = new

    def test_only_the_owner_deletes_it_for_everybody(self):
        self.sol.ask_to_join(self.shop)

        self.assertEqual("Done", self.ana.delete_community(self.shop))

        for player in (self.ana, self.luis, self.leo, self.sol):
            self.assertEqual({"communities": [], "asked": []}, player.ok("get_communities_v2"))
        self.assertIsNone(self.sol.find_community(self.shop))

    def test_nobody_else_can_run_it(self):
        self.sol.ask_to_join(self.shop)
        before = self.ana.ok("get_communities_v2")
        for who, player in {"a member": self.leo, "who asked to join": self.sol, "another player": named_player("Pau")}.items():
            for what, action in {
                "accept": lambda: player.answer_join(self.shop, self.sol),
                "decline": lambda: player.answer_join(self.shop, self.sol, accepting=False),
                "expel": lambda: player.expel(self.shop, self.mar),
                "expel an Admin": lambda: player.expel(self.shop, self.luis),
                "make an Admin": lambda: player.set_admin(self.shop, self.mar),
                "become an Admin": lambda: player.set_admin(self.shop, player),
                "remove an Admin": lambda: player.set_admin(self.shop, self.luis, False),
                "rename": lambda: player.rename(self.shop, "Club"),
                "replace the code": lambda: player.replace_community_code(self.shop),
                "delete": lambda: player.delete_community(self.shop),
            }.items():
                with self.subTest(who=who, what=what):
                    self.assertEqual("Changed", action())
        self.assertEqual("Changed", self.luis.delete_community(self.shop))
        self.assertEqual(before, self.ana.ok("get_communities_v2"))

    def test_nobody_expels_the_owner_or_takes_the_role_away(self):
        for player in (self.luis, self.ana):
            self.assertEqual("Changed", player.expel(self.shop, self.ana))
            for is_admin in (True, False):
                self.assertEqual("Changed", player.set_admin(self.shop, self.ana, is_admin))
        self.assertEqual("Ana Owner, Leo, Mar, Luis Admin, Eva Admin", self.roles())

    def test_the_admin_who_joined_first_takes_over_and_without_admins_the_member_who_did(self):
        self.ana.leave(self.shop)
        self.assertEqual("Leo, Mar, Luis Owner, Eva Admin", self.roles(self.leo))

        self.luis.ok("delete_account_v2")
        self.assertEqual("Leo, Mar, Eva Owner", self.roles(self.leo))

        self.eva.leave(self.shop)
        self.assertEqual("Leo Owner, Mar", self.roles(self.leo))

    def test_who_becomes_the_owner_while_being_expelled_leaves_one_owner(self):
        for _ in range(5):
            players = [named_player(name) for name in ("One", "Two", "Three")]
            community = players[0].create_community("Brief")
            join(players[0], community, *players[1:])
            for admin in players[1:]:
                players[0].set_admin(community, admin)
            with ThreadPoolExecutor(2) as pool:
                list(pool.map(lambda go: go(), [
                    lambda: players[0].leave(community), lambda: players[2].expel(community, players[1]),
                ]))
            members = players[2].communities()["Brief"]["members"]
            self.assertEqual(1, [member["role"] for member in members].count("Owner"))


    def test_a_suspended_owner_or_admin_loses_the_role_and_returns_as_a_member(self):
        suspend(self.luis)
        suspend(self.ana)
        # Luis is an Admin who joined before Eva.
        self.assertEqual("Leo, Mar, Eva Owner", self.roles(self.eva))

        lift(self.ana)
        lift(self.luis)
        for player in (self.ana, self.luis, self.eva):
            self.assertEqual("Ana, Leo, Mar, Luis, Eva Owner", self.roles(player))
        self.assertEqual("Changed", self.ana.delete_community(self.shop))

    def test_a_suspended_owner_keeps_the_role_until_there_is_somebody_else(self):
        club = self.sol.create_community("Club")
        suspend(self.sol)
        lift(self.sol)
        self.assertEqual("Sol Owner", self.roles(self.sol))

        join(self.sol, club, self.leo)
        suspend(self.leo)
        suspend(self.sol)
        lift(self.leo)
        # Otherwise nobody could run it.
        self.assertEqual(["Owner"], [member["role"] for member in self.leo.communities()["Club"]["members"]])
        lift(self.sol)
        self.assertEqual("Sol, Leo Owner", self.roles(self.sol))

    def test_nothing_can_be_done_to_a_suspended_member(self):
        suspend(self.leo)
        self.assertEqual("Changed", self.ana.set_admin(self.shop, self.leo))
        self.ana.expel(self.shop, self.leo)

        lift(self.leo)
        self.assertEqual("Ana Owner, Leo, Mar, Luis Admin, Eva Admin", self.roles())

    def test_suspending_the_owner_while_the_next_one_leaves_leaves_one_owner(self):
        for _ in range(5):
            players = [named_player(name) for name in ("One", "Two", "Three")]
            community = players[0].create_community("Brief")
            join(players[0], community, *players[1:])
            with ThreadPoolExecutor(2) as pool:
                list(pool.map(lambda go: go(), [lambda: suspend(players[0]), lambda: players[1].leave(community)]))
            self.assertEqual([("Three", "Owner")], [(row["name"], row["role"]) for row in players[2].communities()["Brief"]["members"]])

    def test_the_maintainer_removes_its_name_until_somebody_who_runs_it_chooses_another(self):
        self.sol.ask_to_join(self.shop)
        sql(f"select public.remove_community_name('{self.shop['id']}')")

        self.assertEqual([""], list(self.leo.communities()))
        self.assertEqual("", self.sol.find_community(self.shop)["name"])
        self.assertEqual(400, self.ana.call("rename_community_v2", community=self.shop["id"], new_name=" ")[0])
        self.assertEqual("Done", self.luis.rename(self.shop, "Club"))
        self.assertEqual(["Club"], list(self.leo.communities()))
        self.assertEqual(400, self.ana.call("rename_community_v2", community=self.shop["id"], new_name="")[0])

    def test_the_maintainer_closes_it_for_everybody(self):
        self.sol.ask_to_join(self.shop)
        sql(f"select public.close_community('{self.shop['id']}')")

        for player in (self.ana, self.leo, self.sol):
            self.assertEqual({"communities": [], "asked": []}, player.ok("get_communities_v2"))
        self.assertIsNone(self.sol.find_community(self.shop))

        for function in ("close_community", "remove_community_name"):
            with self.assertRaisesRegex(AssertionError, "There is no Community"):
                sql(f"select public.{function}('{self.shop['id']}')")


class ReportTest(TradesCase):
    """Ana reports Luis, her Friend, and the maintainer reviews it."""

    def reports(self, what="reason, name, explanation"):
        """Those that Ana sent, as the maintainer reads them."""
        return sql(f"select {what} from public.reports where reporter = '{self.ana.id}' order by id").splitlines()

    def close(self, took_action, reported=None):
        reported = reported or self.luis
        sql(f"select public.close_report(id, {took_action}) from public.reports where reported = '{reported.id}' and reviewed is null")

    def test_the_maintainer_gets_the_reason_the_text_and_the_name_of_that_moment(self):
        self.assertEqual("Done", self.ana.report(self.luis, "Cheating", "  He never gave me the Nami.\n"))
        self.luis.call("change_name_v2", new_name="Leo")

        self.assertEqual(["Cheating|Luis|He never gave me the Nami."], self.reports())

    def test_it_takes_five_reasons_and_only_something_else_needs_a_text(self):
        reasons = "OffensiveName", "Impersonation", "Harassment", "Cheating"
        for reason in reasons:
            self.assertEqual("Done", self.ana.report(named_player("Eva"), reason))
        for reason, explanation in (("SomethingElse", ""), ("SomethingElse", " \n"), ("Rudeness", "x"), (None, "x"), ("Cheating", "x" * 501)):
            with self.subTest(reason=reason):
                self.assertEqual(400, self.ana.call("report_player_v2", other=self.luis.id, reason=reason, explanation=explanation)[0])
        self.assertEqual("Done", self.ana.report(self.luis, "SomethingElse", "ñ" * 500))

        self.assertEqual([*reasons, "SomethingElse"], self.reports("reason"))

    def test_there_is_one_unreviewed_report_about_the_same_player(self):
        eva = named_player("Eva")
        with ThreadPoolExecutor(4) as pool:
            answers = list(pool.map(lambda _: self.ana.report(self.luis), range(4)))
        self.assertEqual(["AlreadyReported"] * 3 + ["Done"], sorted(answers))
        self.assertEqual(1, len(self.reports()))

        # Those of others and about others are apart.
        self.assertEqual(("Done", "Done"), (eva.report(self.luis), self.ana.report(eva)))
        self.close(True)
        self.assertEqual("Done", self.ana.report(self.luis))

    def test_a_player_sends_ten_a_day_reviewed_or_not(self):
        others = [named_player("Eva") for _ in range(10)]
        for other in others:
            self.assertEqual("Done", self.ana.report(other))
        self.close(False, others[0])

        self.assertEqual("TooMany", self.ana.report(self.luis))
        self.assertEqual("AlreadyReported", self.ana.report(others[1]))
        self.assertEqual("Done", self.luis.report(self.ana))

        sql(f"update public.reports set created = created - interval '1 day' where reporter = '{self.ana.id}' and reported = '{others[1].id}'")
        self.assertEqual("Done", self.ana.report(self.luis))

    def test_it_changes_nothing_between_them_and_the_other_one_is_not_told(self):
        waiting = trade(self.luis, gives={"OP01-016": 1})
        self.record(waiting)

        def seen_by(player):
            return player.sync(), player.call("get_friends_v2"), player.friend_collections(), player.report_outcomes()

        before = seen_by(self.ana), seen_by(self.luis)
        self.ana.report(self.luis)
        self.assertEqual(before, (seen_by(self.ana), seen_by(self.luis)))
        self.close(True)
        self.assertEqual(before[1], seen_by(self.luis))

    def test_whoever_blocked_or_was_blocked_can_report(self):
        self.ana.block(self.luis)

        self.assertEqual(("Done", "Done"), (self.ana.report(self.luis), self.luis.report(self.ana)))

    def test_nobody_reports_themselves_and_one_about_someone_who_is_gone_is_not_kept(self):
        self.assertEqual(400, self.ana.call("report_player_v2", other=self.ana.id, reason="Cheating", explanation="")[0])
        eva = named_player("Eva")
        eva.call("delete_account_v2")

        self.assertEqual("Done", self.ana.report(eva))
        self.assertEqual([], self.reports())

    def test_the_reporter_sees_the_outcome_once(self):
        eva = named_player("Eva")
        self.ana.report(self.luis)
        self.ana.report(eva)
        self.assertEqual([], self.ana.report_outcomes())

        self.close(True)
        self.close(False, eva)

        outcomes = self.ana.report_outcomes()
        self.assertEqual([True, False], [row["tookAction"] for row in outcomes])
        # Nothing says whom it was about.
        self.assertEqual({"id", "tookAction"}, set(outcomes[0]))
        # Until the player closes it, and nobody closes it for them.
        ids = [row["id"] for row in outcomes]
        self.assertEqual(204, self.luis.call("see_report_outcomes_v2", ids=ids)[0])
        self.assertEqual(outcomes, self.ana.report_outcomes())
        self.assertEqual(204, self.ana.call("see_report_outcomes_v2", ids=ids[:1])[0])
        self.assertEqual(outcomes[1:], self.ana.report_outcomes())

    def test_closing_one_that_is_not_waiting_fails(self):
        self.ana.report(self.luis)
        self.close(True)

        for report in (self.reports("id")[0], "0"):
            with self.assertRaisesRegex(AssertionError, "No Report"):
                sql(f"select public.close_report({report}, false)")
        self.assertEqual(["t"], self.reports("took_action"))

    def test_without_the_reporter_it_stays_and_without_the_reported_player_it_goes(self):
        eva = named_player("Eva")
        eva.report(self.luis, "Harassment")
        self.ana.report(eva)

        eva.call("delete_account_v2")

        self.assertEqual([], self.reports())
        self.assertEqual("Harassment|", sql(f"select reason, reporter from public.reports where reported = '{self.luis.id}'"))

    def test_a_community_is_reported_for_three_reasons_by_who_is_in_it_or_not(self):
        shop = self.luis.create_community("Shop")
        for reason in ("Harassment", "Cheating", "SomethingElse"):
            with self.subTest(reason=reason):
                self.assertEqual(400, self.ana.call("report_community_v2", community=shop["id"], reason=reason, explanation="")[0])

        self.assertEqual("Done", self.ana.report_community(shop, "OffensiveName"))
        self.assertEqual("AlreadyReported", self.ana.report_community(shop, "Impersonation"))
        self.assertEqual("Done", self.luis.report_community(shop, "SomethingElse", " x "))
        # One about its Owner is another one.
        self.assertEqual("Done", self.ana.report(self.luis))
        self.luis.rename(shop, "Club")
        self.assertEqual(["OffensiveName|Shop|", "OffensiveName|Luis|"], self.reports())
        self.assertEqual("Shop|x", sql(f"select name, explanation from public.reports where reporter = '{self.luis.id}'"))

    def test_the_ten_a_day_count_players_and_communities(self):
        for number in range(9):
            self.assertEqual("Done", self.ana.report_community(self.luis.create_community(f"Shop {number}")))
        self.assertEqual("Done", self.ana.report(self.luis))

        self.assertEqual("TooMany", self.ana.report_community(self.luis.create_community("One more")))
        self.assertEqual("TooMany", self.ana.report(named_player("Eva")))

    def test_a_report_of_a_community_that_is_closed_stays_and_its_reporter_sees_the_outcome(self):
        shop = self.luis.create_community("Shop")
        self.ana.report_community(shop)

        sql(f"select public.close_community('{shop['id']}')")
        self.assertEqual(["OffensiveName|Shop|"], self.reports())
        sql(f"select public.close_report({self.reports('id')[0]}, true)")

        self.assertEqual([True], [row["tookAction"] for row in self.ana.report_outcomes()])
        self.assertEqual("Done", self.ana.report_community(shop))
        self.assertEqual(1, len(self.reports()))

    def test_the_daily_job_deletes_it_a_year_after_its_review(self):
        daily = (Path(__file__).parent / "daily.sql").read_text()
        old, recent, waiting = (named_player("Eva") for _ in range(3))
        for other in (old, recent, waiting):
            self.ana.report(other)
        for other, days in ((old, 367), (recent, 364)):
            self.close(True, other)
            sql(f"update public.reports set reviewed = now() - interval '{days} days' where reported = '{other.id}'")
        sql(f"update public.reports set created = now() - interval '3 years' where reported = '{waiting.id}'")

        # It runs before the table exists too.
        sql(f"alter table public.reports rename to later; {daily}; alter table public.later rename to reports;")
        self.assertEqual(3, len(self.reports()))
        sql(daily)
        self.assertEqual([recent.id, waiting.id], self.reports("reported"))


class SuspendedTest(TradesCase):
    """Ana and Luis are Friends, and the maintainer suspends Luis."""

    def find(self, caller, owner, function="find_code_owner_v2"):
        status, answer = caller.call(function, typed_code=owner.code())
        self.assertEqual(200, status, answer)
        return answer

    def test_they_are_told_why_and_only_their_collection_and_decks_go_on(self):
        self.assertIsNone(self.luis.sync()["suspension"])

        suspend(self.luis, "  Insults  ")

        answer = self.luis.sync(change("OP01-025", 1), decks=[deck("Zoro", str(uuid.uuid4()))], marks=[mark("OP01-025", True)])
        self.assertEqual("Insults", answer["suspension"])
        self.assertEqual(({"OP01-025": 3}, ["Zoro"]), (self.luis.collection(), list(self.luis.decks().values())))
        self.assertEqual({"OP01-025": True}, kept(answer))
        # Also on a phone that has yet to join the account.
        refused = self.luis.sync(change("OP01-025", 1), joining=True)
        self.assertEqual((True, "Insults"), (refused["refused"], refused["suspension"]))
        # Friends are told nothing.
        self.assertIsNone(self.ana.sync()["suspension"])

        suspend(self.luis, "Cheating")
        self.assertEqual("Cheating", self.luis.sync()["suspension"])
        lift(self.luis)
        self.assertIsNone(self.luis.sync()["suspension"])

    def test_nobody_sees_or_finds_them_nor_they_the_others_until_it_is_lifted(self):
        asked, asks, stranger = named_player("Eva"), named_player("Leo"), named_player("Zoe")
        self.luis.call("request_friend_v2", typed_code=asked.code())
        asks.call("request_friend_v2", typed_code=self.luis.code())
        everyone = self.ana, self.luis, asked, asks
        before = [player.friends() for player in everyone]

        suspend(self.luis)

        self.assertEqual([seen()] * 4, [player.friends() for player in everyone])
        self.assertEqual(({}, {}), (self.ana.friend_collections(), self.luis.friend_collections()))
        for other in (self.ana, asked, asks, stranger):
            for caller, owner in ((self.luis, other), (other, self.luis)):
                for function in ("find_code_owner_v2", "request_friend_v2"):
                    self.assertIsNone(self.find(caller, owner, function), function)
        self.assertEqual({"type": "self"}, self.find(self.luis, self.luis))

        lift(self.luis)

        self.assertEqual(before, [player.friends() for player in everyone])
        # The phone forgot them meanwhile, so it asks for everything.
        self.assertEqual([{"language": "en", "printing": "OP01-025", "quantity": 2}], self.ana.friend_collections()["Luis"]["owned"])
        self.assertEqual({"type": "none", "name": "Luis"}, self.find(stranger, self.luis))

    def test_nothing_that_either_does_changes_what_is_hidden(self):
        asked, asks = named_player("Eva"), named_player("Leo")
        self.luis.call("request_friend_v2", typed_code=asked.code())
        asks.call("request_friend_v2", typed_code=self.luis.code())
        everyone = self.ana, self.luis, asked, asks
        before = [player.friends() for player in everyone]
        suspend(self.luis)

        for one, other in ((self.luis, self.ana), (self.ana, self.luis)):
            one.call("end_friendship_v2", friend=other.id)
        for receiver, sender in ((asked, self.luis), (self.luis, asks)):
            for function in ("accept_request_v2", "decline_request_v2"):
                self.assertEqual(200, receiver.call(function, sender=sender.id)[0])
            sender.call("cancel_request_v2", receiver=receiver.id)
        self.assertEqual([], self.luis.block(self.ana)["blocked"])

        lift(self.luis)
        self.assertEqual(before, [player.friends() for player in everyone])

    def test_what_waits_is_hidden_on_every_phone_and_returns_and_accepted_trades_stay(self):
        mine, theirs, accepted, asked, answered = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(5))
        theirs["friend"] = self.ana.id
        self.record(mine, accepted, asked, answered)
        self.luis.sync(trades=[theirs])
        for sent in (accepted, asked, answered):
            self.luis.accept(sent)
        self.ana.ask_undo(asked)
        self.luis.ask_undo(answered)
        self.ana.answer_undo(answered, False)
        players = self.ana, self.luis
        before = [player.sync() for player in players]
        collections = self.ana.collection(), self.luis.collection()

        suspend(self.luis)

        for player, last, declined in zip(players, before, (None, "Declined")):
            answer = player.sync(since=last["version"])
            self.assertEqual({mine["id"], theirs["id"]}, set(answer["removed"]))
            self.assertEqual(
                {accepted["id"]: None, asked["id"]: None, answered["id"]: declined}, {row["id"]: row["undo"] for row in answer["trades"]},
            )
        for one, other in ((self.ana, self.luis), (self.luis, self.ana)):
            for sent in (mine, theirs):
                self.assertFalse(one.accept(sent))
                self.assertFalse(one.decline(sent))
                self.assertFalse(one.cancel(sent))
                self.assertNotEqual("Done", one.change(sent, gives={"OP01-016": 2}))
            self.assertFalse(one.ask_undo(accepted))
            self.assertFalse(one.withdraw_undo(asked))
            self.assertFalse(one.answer_undo(asked, True))
            new = trade(other, gives={"OP01-016": 1})
            self.assertEqual("NotRelated", one.propose(new))
            self.assertEqual([new["id"]], one.sync(trades=[new])["rejected"])

        hidden = [player.sync()["version"] for player in players]
        lift(self.luis)

        for player, last, version in zip(players, before, hidden):
            answer = player.sync(since=version)
            self.assertEqual([], answer["removed"])
            by_id = lambda rows: sorted(rows, key=lambda row: row["id"])
            self.assertEqual(by_id(last["trades"]), by_id(answer["trades"]))
        self.assertEqual(collections, (self.ana.collection(), self.luis.collection()))
        self.assertTrue(self.luis.accept(mine))
        self.assertTrue(self.luis.answer_undo(asked, True))

    def test_an_agreed_trade_returns_agreed(self):
        agreed, waiting = trade(self.luis, gives={"OP01-016": 1}), trade(self.luis, gives={"OP01-016": 2})
        for sent in (agreed, waiting):
            self.assertEqual("Done", self.ana.propose(sent))
        self.assertTrue(self.luis.agree(agreed))
        suspend(self.luis)

        self.assertFalse(self.ana.cancel(agreed))
        self.assertFalse(self.luis.agree(waiting))
        self.assertIsNone(self.luis.check(waiting))

        lift(self.luis)
        for player in (self.ana, self.luis):
            self.assertEqual({agreed["id"]: True, waiting["id"]: False}, {row["id"]: row["isAgreed"] for row in player.trades()})

    def test_a_friend_can_delete_a_declined_trade(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.record(sent)
        self.luis.decline(sent)
        suspend(self.luis)

        self.assert_states(["Declined"], [])
        self.assertTrue(self.ana.remove(sent, True))
        self.assert_states([], [])

    def test_two_suspended_friends_return_once_both_are_lifted(self):
        self.record(trade(self.luis, gives={"OP01-016": 1}))
        suspend(self.ana)
        suspend(self.luis)

        lift(self.ana)
        self.assertEqual((seen(), seen()), (self.ana.friends(), self.luis.friends()))
        self.assert_states([], [])
        lift(self.luis)
        self.assertEqual((seen(friends=["Luis"]), seen(friends=["Ana"])), (self.ana.friends(), self.luis.friends()))
        self.assert_states(["Pending"], ["Pending"])

    def test_the_lists_of_blocked_players_hide_them_and_blocking_them_lasts(self):
        eva = named_player("Eva")
        self.ana.block(eva)
        self.luis.block(eva)
        suspend(eva)

        self.assertEqual([], self.ana.blocked())
        self.assertIsNone(self.find(self.ana, eva))
        lift(eva)
        self.assertEqual(["Eva"], self.ana.blocked())

        # Luis is still in the history of Ana.
        suspend(self.luis)
        self.assertEqual([], self.luis.blocked())
        self.assertEqual(["Eva"], [row["name"] for row in self.ana.block(self.luis)["blocked"]])
        lift(self.luis)
        self.assertEqual(["Eva", "Luis"], self.ana.blocked())
        self.assertEqual((seen(), seen()), (self.ana.friends(), self.luis.friends()))

    def test_the_versions_before_1_1_respect_it(self):
        waiting, accepted = trade(self.luis, gives={"OP01-016": 1}), trade(self.luis, gives={"OP01-016": 1})
        self.record(waiting, accepted)
        self.luis.accept(accepted)
        collections = {self.ana: {"OP01-016": 2}, self.luis: {"OP01-016": 1, "OP01-025": 2}}

        suspend(self.luis)

        for caller, owner in ((self.ana, self.luis), (self.luis, self.ana)):
            for function in ("find_player", "find_code_owner"):
                self.assertIsNone(self.find(caller, owner, function), function)
            answer = caller.call("get_friends")[1]
            self.assertEqual({"code": caller.code(), "friends": [], "received": [], "sent": []}, answer)
            self.assertEqual((200, []), caller.call("get_friend_collections", versions={owner.id: 0}))
            sent = trade(owner, gives={"OP01-016": 1})
            synced = caller.sync_1_0(trades=[sent])
            self.assertEqual([sent["id"]], synced["rejected"])
            self.assertEqual([accepted["id"]], [row["id"] for row in synced["trades"]])
            self.assertEqual([waiting["id"]], synced["removed"])
            self.assertEqual(
                {"refused", "name", "version", "owned", "decks", "rejected", "trades", "removed"}, set(synced),
            )
            self.assertEqual(collections[caller], {row["printing"]: row["quantity"] for row in synced["owned"]})

    def test_their_communities_go_and_return_and_nobody_in_them_sees_them(self):
        eva, leo = named_player("Eva"), named_player("Leo")
        shop, club = self.ana.create_community("Shop"), self.luis.create_community("Club")
        join(self.ana, shop, self.luis, eva)
        join(self.luis, club, self.ana)
        self.assertEqual("Done", self.ana.set_admin(shop, self.luis))
        school = eva.create_community("School")
        self.luis.ask_to_join(school)
        leo.ask_to_join(club)
        everyone = self.ana, self.luis, eva

        def seen(player):
            answer = player.ok("get_communities_v2")
            return [(row["name"], [member["name"] for member in row["members"]]) for row in answer["communities"]], answer["asked"]

        before = [seen(player) for player in everyone]

        suspend(self.luis)

        self.assertEqual({"communities": [], "asked": []}, self.luis.ok("get_communities_v2"))
        names = lambda player, community: [member["name"] for member in player.communities()[community]["members"]]
        # Not even whoever runs it.
        self.assertEqual((["Ana", "Eva"], ["Ana", "Eva"], ["Ana"]), (names(self.ana, "Shop"), names(eva, "Shop"), names(self.ana, "Club")))
        self.assertEqual([], eva.communities()["School"]["requests"])
        self.assertEqual("Changed", eva.answer_join(school, self.luis))
        self.assertEqual(2, leo.find_community(shop)["members"])
        self.assertIsNone(self.luis.find_community(shop))
        self.assertIsNone(self.luis.ask_to_join(school))
        self.assertEqual("Changed", self.luis.answer_join(club, leo))
        self.assertEqual(400, self.luis.call("create_community_v2", new_id=str(uuid.uuid4()), new_name="Mine")[0])
        for answer in (self.luis.rename(club, "Mine"), self.luis.set_admin(club, self.ana), self.luis.delete_community(club)):
            self.assertEqual("Changed", answer)
        self.luis.leave(shop)
        self.luis.call("cancel_join_request_v2", community=school["id"])

        lift(self.luis)
        self.assertEqual(before, [seen(player) for player in everyone])
        # But he runs none of them.
        roles = lambda community: [member["role"] for member in self.ana.communities()[community]["members"]]
        self.assertEqual((["Owner", "Member", "Member"], ["Member", "Owner"]), (roles("Shop"), roles("Club")))
        self.assertEqual(["Leo"], [asked["name"] for asked in self.ana.communities()["Club"]["requests"]])

        # Luis joined before Eva, but the role of the Owner never falls on him.
        suspend(self.luis)
        self.ana.leave(shop)
        self.assertEqual("Owner", eva.communities()["Shop"]["members"][0]["role"])

    def test_they_can_delete_the_account(self):
        self.record(trade(self.luis, gives={"OP01-016": 1}))
        suspend(self.luis)

        self.assertEqual(204, self.luis.call("delete_account_v2")[0])

        self.assertEqual("0", sql(f"select count(*) from public.players where id = '{self.luis.id}'"))
        self.assertEqual([], self.ana.trades())

    def test_nothing_is_accepted_once_they_are_suspended_at_the_same_time(self):
        for _ in range(5):
            self.setUp()
            sent = trade(self.luis, gives={"OP01-016": 1})
            self.record(sent)
            with ThreadPoolExecutor(2) as pool:
                suspending, accepting = pool.submit(suspend, self.luis), pool.submit(self.luis.accept, sent)
                suspending.result()

            self.assert_states(*([["Accepted"]] * 2 if accepting.result() else [[], []]))
            self.assertEqual({"OP01-016": 2 if accepting.result() else 3}, self.ana.collection())

    def test_the_maintainer_learns_of_a_mistake(self):
        for call in (
            f"suspend_player('{self.luis.id}', ' ')", f"suspend_player('{self.luis.id}', null)",
            f"suspend_player('{uuid.uuid4()}', 'Insults')", f"lift_suspension('{uuid.uuid4()}')", f"remove_name('{uuid.uuid4()}')",
        ):
            with self.subTest(call=call), self.assertRaises(AssertionError):
                sql(f"select public.{call}")
        self.assertIsNone(self.luis.sync()["suspension"])


class RemovedNameTest(TradesCase):
    """The maintainer removes the name of Luis."""

    def test_it_leaves_every_phone_and_the_trades_that_keep_a_copy(self):
        waiting, accepted, declined = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(3))
        theirs = trade(self.ana, gives={"OP01-025": 1})
        self.record(waiting, accepted, declined)
        self.luis.sync(trades=[theirs])
        self.luis.accept(accepted)
        self.luis.decline(declined)
        before, version = self.ana.sync()["version"], self.luis.sync()["version"]
        self.assertFalse(self.luis.sync()["isNameRemoved"])

        remove_name(self.luis)

        answer = self.luis.sync(since=version)
        self.assertEqual((None, True), (answer["name"], answer["isNameRemoved"]))
        self.assertEqual({"Ana"}, {row["friendName"] for row in answer["trades"]})
        answer = self.ana.sync(since=before)
        self.assertEqual(
            {sent["id"]: "" for sent in (waiting, accepted, declined, theirs)}, {row["id"]: row["friendName"] for row in answer["trades"]},
        )
        self.assertEqual(("Ana", False), (answer["name"], answer["isNameRemoved"]))
        self.assertEqual([""], self.ana.friends()["friends"])
        self.assertEqual([""], list(self.ana.friend_collections()))
        self.assertEqual("0", sql(f"select count(*) from public.trades where 'Luis' in (recorder_name, friend_name) and '{self.luis.id}' in (recorder, friend)"))
        # The versions before 1.1.0 read it as somebody without one.
        self.assertEqual({""}, {row["friendName"] for row in self.ana.sync_1_0()["trades"]})

    def test_nobody_finds_them_until_they_choose_another(self):
        code = self.luis.code()
        remove_name(self.luis)

        self.assertEqual((200, None), named_player("Eva").call("find_code_owner_v2", typed_code=code))
        self.assertEqual(400, self.luis.call("request_friend_v2", typed_code=named_player("Leo").code())[0])

        self.assertEqual(204, self.luis.call("change_name_v2", new_name="Luisa")[0])
        answer = self.luis.sync()
        self.assertEqual(("Luisa", False), (answer["name"], answer["isNameRemoved"]))
        self.assertEqual(["Luisa"], self.ana.friends()["friends"])


class OnTheWayTest(unittest.TestCase):
    """What a player has bought but not received yet."""

    def setUp(self):
        self.ana = named_player("Ana")

    def test_changes_add_up_once_and_stop_at_0_and_10000(self):
        first = change("OP01-016", 2)
        self.ana.sync(on_the_way=[first, change("OP01-025", 1)])
        answer = self.ana.sync(on_the_way=[first, change("OP01-016", 1)])

        self.assertEqual({"OP01-016": 3, "OP01-025": 1}, coming(answer))
        # They are not Copies.
        self.assertEqual([], answer["owned"])
        answer = self.ana.sync(on_the_way=[change("OP01-016", 20000), change("OP01-025", -5)])
        self.assertEqual({"OP01-016": 10000, "OP01-025": 0}, coming(answer))

    def test_only_what_changed_is_downloaded(self):
        before = self.ana.sync(on_the_way=[change("OP01-016", 1)])
        after = self.ana.sync(on_the_way=[change("OP01-025", 1)], since=before["version"])

        self.assertEqual({"OP01-025": 1}, coming(after))

    def test_what_it_cannot_read_is_skipped_and_the_rest_is_stored(self):
        bad = [
            {**change("OP01-025", 1), "id": "no"}, {**change("OP01-025", 1), "change": 10 ** 12},
            {**change("OP01-025", 1), "change": "one"}, {**change("OP01-025", 1), "language": "x" * 11},
            {**change("x" * 41, 1)}, {"id": str(uuid.uuid4()), "change": 1},
        ]

        answer = self.ana.sync(change("OP01-001", 1), on_the_way=[*bad, change("OP01-016", 1)])

        self.assertEqual({"OP01-016": 1}, coming(answer))
        self.assertEqual({"OP01-001": 1}, self.ana.collection())

    def test_over_the_limits_the_new_ones_are_skipped_and_the_rest_syncs(self):
        self.ana.sync(on_the_way=[change("OP01-016", 1)])
        sql(
            "insert into public.on_the_way (player, language, printing, quantity, version) "
            f"select '{self.ana.id}', 'en', 'X' || n, 0, 1 from generate_series(1, 29999) as n"
        )

        answer = self.ana.sync(change("OP01-001", 1), on_the_way=[change("OP01-025", 1), change("OP01-016", 1)])

        self.assertEqual((2, None), (coming(answer)["OP01-016"], coming(answer).get("OP01-025")))
        sql(
            "insert into public.on_the_way_changes (player, id) "
            f"select '{self.ana.id}', gen_random_uuid() from generate_series(1, 200000)"
        )
        answer = self.ana.sync(change("OP01-001", 1), on_the_way=[change("OP01-016", 1)])
        self.assertEqual(2, coming(answer)["OP01-016"])
        self.assertEqual({"OP01-001": 2}, self.ana.collection())

    def test_they_count_as_copies_do_for_a_device_that_joins(self):
        added = change("OP01-016", 1)
        self.ana.sync(on_the_way=[added])
        # Both have data, whatever it is on each side.
        for sent in ({"on_the_way": [change("OP01-025", 1)]}, {"changes": [change("OP01-025", 1)], "on_the_way": []}):
            with self.subTest(sent=sent):
                answer = self.ana.sync(*sent.get("changes", []), on_the_way=sent["on_the_way"], joining=True)
                self.assertEqual((True, []), (answer["refused"], answer["onTheWay"]))
        # A retry of the device that did join.
        self.assertFalse(self.ana.sync(on_the_way=[added], joining=True)["refused"])
        # 1.1.0 is not asked about what it cannot show.
        self.assertFalse(self.ana.sync(change("OP01-025", 1), joining=True)["refused"])
        # And Copies in the account refuse a device with only cards on the way.
        self.assertTrue(self.ana.sync(on_the_way=[change("OP01-016", 1)], joining=True)["refused"])
        self.assertEqual({"OP01-016": 1}, coming(self.ana.sync()))

    def test_without_the_new_parameter_the_answer_has_all_that_1_1_reads(self):
        self.ana.sync(on_the_way=[change("OP01-016", 1)])

        answer = self.ana.sync(change("OP01-025", 1))

        self.assertEqual({
            "refused", "name", "isNameRemoved", "suspension", "version", "owned", "kept", "decks", "trades", "removed",
            "rejected", "onTheWay",
        }, set(answer))
        self.assertEqual({"OP01-016": 1}, coming(answer))

    def test_an_arrival_moves_at_most_what_is_on_the_way_and_counts_once(self):
        self.ana.sync(on_the_way=[change("OP01-016", 4)])
        first, second = arrival("OP01-016", 3), arrival("OP01-016", 3)

        self.ana.sync(on_the_way=[first])
        # The answer got lost.
        answer = self.ana.sync(on_the_way=[first])
        self.assertEqual(({"OP01-016": 1}, {"OP01-016": 3}), (coming(answer), self.ana.collection()))
        answer = self.ana.sync(on_the_way=[second, arrival("OP01-025", 1)], since=answer["version"])

        self.assertEqual({"OP01-016": 0, "OP01-025": 0}, coming(answer))
        self.assertEqual({"OP01-016": 4}, self.ana.collection())

    def test_what_does_not_fit_in_the_copies_stays_on_the_way(self):
        self.ana.sync(change("OP01-016", 9999), on_the_way=[change("OP01-016", 4)])

        answer = self.ana.sync(on_the_way=[arrival("OP01-016", 4)])

        self.assertEqual(({"OP01-016": 3}, {"OP01-016": 10000}), (coming(answer), self.ana.collection()))

    def test_an_arrival_never_takes_the_copies_over_the_limit(self):
        self.ana.sync(change("OP01-016", 1), on_the_way=[change("OP01-025", 2), change("OP01-016", 1)])
        sql(
            "insert into public.owned (player, language, printing, quantity, version) "
            f"select '{self.ana.id}', 'en', 'X' || n, 0, 1 from generate_series(1, 29998) as n"
        )
        before = self.ana.sync()["version"]

        # The other change takes the last row, and the Printing that has a row still arrives.
        answer = self.ana.sync(
            change("OP01-001", 1), on_the_way=[arrival("OP01-025", 2), arrival("OP01-016", 1)], since=before,
        )

        owned = {row["printing"]: row["quantity"] for row in answer["owned"]}
        self.assertEqual({"OP01-001": 1, "OP01-016": 2, "OP01-025": 0}, owned)
        self.assertEqual({"OP01-025": 2, "OP01-016": 0}, coming(answer))
        # Nothing changed for it, and the phone that moved it still learns how it is.
        answer = self.ana.sync(on_the_way=[arrival("OP01-025", 2)], since=answer["version"])
        self.assertEqual(({"OP01-025": 2}, [0]), (coming(answer), [row["quantity"] for row in answer["owned"]]))

    def test_what_arrives_reaches_1_1_as_copies(self):
        before = self.ana.sync(on_the_way=[change("OP01-016", 2)])
        self.ana.sync(on_the_way=[arrival("OP01-016", 2)])

        answer = self.ana.sync(since=before["version"])

        self.assertEqual([{"language": "en", "printing": "OP01-016", "quantity": 2}], answer["owned"])

    def test_no_function_gives_them_to_anybody_else(self):
        friend, member, stranger = (named_player(name) for name in ("Luis", "Eva", "Leo"))
        make_friends(self.ana, friend)
        store_copy_limits(**{"OP01-016": 4})
        join(self.ana, self.ana.create_community("Shop"), member)
        self.ana.sync(change("OP01-025", 1), on_the_way=[change("OP01-016", 9)])

        for who, player in {"a Friend": friend, "a member": member, "a stranger": stranger}.items():
            with self.subTest(who=who):
                answers = [
                    player.sync(on_the_way=[]), player.friend_collections(), player.spares(),
                    player.call("get_friends_v2")[1], player.call("get_communities_v2")[1],
                ]
                self.assertNotIn("OP01-016", json.dumps(answers))
        self.assertIn("OP01-025", json.dumps(friend.friend_collections()))


class DeleteAccountTest(TradesCase):
    def delete(self, player):
        status, body = player.call("delete_account_v2")
        self.assertEqual(204, status, body)

    def test_nothing_of_the_player_is_left(self):
        self.ana.sync(change("OP01-016", 2), decks=[deck("Zoro", str(uuid.uuid4()))], marks=[mark("OP01-016", True)],
                      on_the_way=[change("OP01-025", 1)])
        self.ana.register("ana's phone")
        self.ana.call("find_code_owner_v2", typed_code=NOBODYS_CODE)
        accepted, pending = trade(self.luis, gives={"OP01-016": 1}), trade(self.luis, gives={"OP01-016": 1})
        self.ana.sync(trades=[accepted, pending])
        self.luis.accept(accepted)

        self.delete(self.ana)

        self.assertEqual("0", sql(f"select count(*) from auth.users where id = '{self.ana.id}'"))
        for table, column in {
            "players": "id", "owned": "player", "collection_changes": "player", "decks": "player", "phones": "player",
            "kept": "player", "failed_tries": "player", "on_the_way": "player", "on_the_way_changes": "player",
            "friend_requests": "sender", "trades": "recorder",
        }.items():
            with self.subTest(table=table):
                self.assertEqual("0", sql(f"select count(*) from public.{table} where {column} = '{self.ana.id}'"))
        # What is left of her Trades says neither who she was nor what they had.
        left = f"id in ('{accepted['id']}', '{pending['id']}')"
        self.assertEqual("2", sql(f"select count(*) from public.trades where {left} and recorder_name = '' and recorder is null"))
        self.assertEqual("0", sql(f"select count(*) from public.trade_copies where trade in ('{accepted['id']}', '{pending['id']}')"))

    def test_every_phone_of_a_friend_learns_that_the_trades_are_gone(self):
        mine, theirs, undone = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(3))
        theirs["friend"] = self.ana.id
        self.ana.sync(trades=[mine, undone])
        self.luis.sync(trades=[theirs])
        self.luis.accept(undone)
        self.ana.ask_undo(undone)
        self.luis.answer_undo(undone, True)
        self.luis.accept(mine)
        before = self.luis.sync()

        self.delete(self.ana)

        after = self.luis.sync(since=before["version"])
        self.assertEqual({mine["id"], theirs["id"], undone["id"]}, set(after["removed"]))
        self.assertEqual([], after["trades"])
        # Luis keeps the Copy that he got.
        self.assertEqual({"OP01-016": 1, "OP01-025": 2}, self.luis.collection())
        self.assertEqual([], self.luis.friends()["friends"])
        self.assertTrue(self.luis.cancel(theirs))

    def test_both_friends_can_delete_their_accounts(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.ana.sync(trades=[sent])

        self.delete(self.ana)
        self.delete(self.luis)

        self.assertEqual("0", sql(f"select count(*) from public.trades where id = '{sent['id']}'"))

    def test_friends_can_delete_their_accounts_at_the_same_time(self):
        self.ana.sync(trades=[trade(self.luis, gives={"OP01-016": 1})])

        with ThreadPoolExecutor(2) as pool:
            list(pool.map(self.delete, (self.ana, self.luis)))

        self.assertEqual("0", sql(f"select count(*) from public.players where id in ('{self.ana.id}', '{self.luis.id}')"))

    def test_deleting_again_is_not_an_error_and_brings_nothing_back(self):
        self.delete(self.ana)

        # The first answer got lost.
        self.delete(self.ana)
        self.assertNotEqual(200, self.ana.call(
            "sync_account_v2", new_changes=[change("OP01-016", 1)], new_decks=[], new_trades=[], since=0, joining=False,
        )[0])

        self.assertEqual("0", sql(f"select count(*) from public.players where id = '{self.ana.id}'"))


class OlderVersionTest(TradesCase):
    """What a version from before a Trade had to be accepted can still do."""

    def test_its_collection_and_decks_sync(self):
        id, added = str(uuid.uuid4()), change("OP01-016", 1)

        for _ in range(2):
            answer = self.ana.old_sync(added, decks=[deck("Zoro", id)])

        self.assertEqual({"OP01-016": 4}, self.ana.collection())
        self.assertEqual({id: "Zoro"}, self.ana.decks())
        self.assertEqual({"refused", "name", "version", "owned", "decks", "trades", "rejected", "held"}, set(answer))
        self.assertTrue(self.ana.old_sync(change("OP01-016", 1), joining=True)["refused"])

    def test_its_new_trades_are_rejected_and_the_rest_counts(self):
        sent, changes = old_trade(trade(self.luis, gives={"OP01-016": 1}, gets={"OP01-025": 1}))

        answer = self.ana.old_sync(*changes, change("OP01-040", 1), trades=[sent])

        self.assertEqual(([sent["id"]], [], []), (answer["rejected"], answer["held"], answer["trades"]))
        self.assert_collections({"OP01-016": 3, "OP01-040": 1}, {"OP01-025": 2})
        self.assert_states([], [])

    def test_a_retry_of_a_trade_that_was_applied_is_not_rejected(self):
        applied = trade(self.luis, gives={"OP01-016": 1})
        self.apply(applied)
        sent, changes = old_trade(applied)

        answer = self.ana.old_sync(*changes, trades=[sent])

        self.assertEqual([], answer["rejected"])
        self.assertEqual([sent["id"]], [row["id"] for row in answer["trades"]])
        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})

    def test_its_undos_are_rejected_except_the_retries(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.apply(sent)

        for who in (self.ana, self.luis):
            self.assertEqual([sent["id"]], who.old_sync(*old_undo(sent), change("OP01-040", 1))["rejected"])
        self.assert_collections({"OP01-016": 2, "OP01-040": 1}, {"OP01-016": 1, "OP01-025": 2, "OP01-040": 1})

        self.ana.ask_undo(sent)
        self.assertEqual([sent["id"]], self.ana.old_sync(*old_undo(sent))["rejected"])
        self.luis.answer_undo(sent, True)
        answer = self.ana.old_sync(*old_undo(sent))
        self.assertEqual(([], [True]), (answer["rejected"], [row["isUndoneByMe"] for row in answer["trades"]]))
        self.assertEqual([sent["id"]], named_player("Eve").old_sync(*old_undo(sent))["rejected"])

    def test_it_sees_only_accepted_and_undone_trades(self):
        waiting, declined, accepted, undone, asked = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(5))
        self.record(waiting, declined, accepted, undone, asked)
        before = self.ana.old_sync()["version"]
        self.luis.decline(declined)
        self.luis.accept(accepted)
        self.luis.accept(undone)
        self.luis.ask_undo(undone)
        self.ana.answer_undo(undone, True)
        self.luis.accept(asked)
        self.luis.ask_undo(asked)

        for who in (self.ana, self.luis):
            trades = who.old_sync()["trades"]
            self.assertEqual(
                {accepted["id"]: None, undone["id"]: who is self.luis, asked["id"]: None},
                {row["id"]: row["isUndoneByMe"] for row in trades},
            )
            # It cannot read anything else.
            self.assertEqual({"id", "friend", "friendName", "isMine", "isUndoneByMe", "date", "copies"}, set(trades[0]))
        # And it gets one once it is accepted, with the Copies that it moved.
        self.luis.accept(waiting)
        answer = self.ana.old_sync(since=before)
        self.assertIn(waiting["id"], {row["id"] for row in answer["trades"]})
        self.assertEqual([{"language": "en", "printing": "OP01-016", "quantity": 0}], answer["owned"])


class Version10Test(TradesCase):
    """What the last versions before 1.1.0 can still do, with the exact form of each answer, because they know no other."""

    def test_its_collection_and_decks_sync(self):
        id, added = str(uuid.uuid4()), change("OP01-016", 1)

        for _ in range(2):
            answer = self.ana.sync_1_0(added, decks=[deck("Zoro", id)])

        self.assertEqual({
            "refused": False, "name": "Ana", "version": answer["version"],
            "owned": [{"language": "en", "printing": "OP01-016", "quantity": 4}],
            "decks": [{"deck": id, "content": deck("Zoro", id)["content"]}],
            "trades": [], "removed": [], "rejected": [],
        }, answer)
        self.assertEqual({"OP01-016": 4}, self.ana.collection())
        self.assertEqual({
            "refused": True, "name": "Ana", "version": 0, "owned": [], "decks": [], "trades": [], "removed": [], "rejected": [],
        }, self.ana.sync_1_0(change("OP01-016", 1), joining=True))

    def test_it_sees_its_friends_and_their_collections(self):
        eva, leo = named_player("Eva"), named_player("Leo")
        self.ana.call("request_friend_v2", typed_code=eva.code())
        leo.call("request_friend_v2", typed_code=self.ana.code())
        self.assertEqual((200, {
            "code": self.ana.code(),
            "friends": [{"player": self.luis.id, "name": "Luis"}],
            "received": [{"player": leo.id, "name": "Leo"}],
            "sent": [{"player": eva.id, "name": "Eva"}],
        }), self.ana.call("get_friends"))

        version = self.luis.sync()["version"]
        luis = {"player": self.luis.id, "name": "Luis", "version": version}
        copies = [{"language": "en", "printing": "OP01-025", "quantity": 2}]
        self.assertEqual((200, [{**luis, "owned": copies}]), self.ana.call("get_friend_collections", versions={}))
        self.assertEqual((200, [{**luis, "owned": []}]), self.ana.call("get_friend_collections", versions={self.luis.id: version}))

    def test_it_neither_sees_nor_erases_the_marks(self):
        self.ana.sync(marks=[mark("OP01-016", True), mark("OP01-025", True)])

        # It gives away its last Copy, and gets another one.
        for copies in (-3, 1):
            self.assertNotIn("kept", self.ana.sync_1_0(change("OP01-016", copies)))
        self.assertNotIn("kept", self.ana.old_sync())
        self.assertNotIn("kept", self.ana.sync_1_0(change("OP01-016", 1), joining=True))
        self.assertNotIn("kept", self.luis.call("get_friend_collections", versions={})[1][0])

        self.assertEqual({"OP01-016": True, "OP01-025": True}, kept(self.ana.sync()))

    def test_it_looks_up_and_replaces_codes(self):
        eva, leo, tim = named_player("Eva"), named_player("Leo"), named_player("Tim")
        self.ana.call("request_friend_v2", typed_code=eva.code())
        leo.call("request_friend_v2", typed_code=self.ana.code())
        for owner, answer in (
            (self.ana, {"type": "self"}),
            (self.luis, {"type": "friend", "player": {"player": self.luis.id, "name": "Luis"}}),
            (eva, {"type": "sent", "player": {"player": eva.id, "name": "Eva"}}),
            (leo, {"type": "received", "player": {"player": leo.id, "name": "Leo"}}),
            (tim, {"type": "none", "name": "Tim"}),
        ):
            self.assertEqual((200, answer), self.ana.call("find_code_owner", typed_code=owner.code()))
        self.assertEqual((200, None), self.ana.call("find_code_owner", typed_code="MZ-UUUUU"))

        old = self.luis.code()
        status, answer = self.luis.call("replace_code")
        self.assertEqual((200, {"code", "friends", "received", "sent"}), (status, set(answer)))
        self.assertNotEqual(old, answer["code"])
        self.assertEqual((200, None), self.ana.call("find_code_owner", typed_code=old))

    def test_it_gets_prices_registers_its_phone_and_deletes_its_account(self):
        self.assertEqual((200, {}), Player().call("get_prices", cards=["OP99-001"]))
        phones = f"select count(*) from public.phones where player = '{self.ana.id}'"
        self.assertEqual(204, self.ana.call("register_phone", fid=f"old phone of {self.ana.id}", sign_in="now")[0])
        self.assertEqual("1", sql(phones))
        self.assertEqual(204, self.ana.call("remove_phone", sign_in="now")[0])
        self.assertEqual("0", sql(phones))

        self.assertEqual(204, self.ana.call("delete_account")[0])
        self.assertEqual([], self.luis.friends()["friends"])

    def test_it_can_do_nothing_to_other_players_and_not_change_its_name(self):
        eva, leo = named_player("Eva"), named_player("Leo")
        self.ana.call("request_friend_v2", typed_code=eva.code())
        leo.call("request_friend_v2", typed_code=self.ana.code())
        waiting, mine, asked = trade(self.ana, gives={"OP01-025": 1}), *(trade(self.luis, gives={"OP01-016": 1}) for _ in range(2))
        self.luis.sync(trades=[waiting])
        self.record(mine, asked)
        self.luis.accept(asked)
        self.luis.ask_undo(asked)
        before = self.ana.sync(), self.ana.friends()

        for function, parameters in (
            ("request_friend", {"typed_code": named_player("Tim").code()}),
            ("accept_request", {"sender": leo.id}),
            ("decline_request", {"sender": leo.id}),
            ("cancel_request", {"receiver": eva.id}),
            ("end_friendship", {"friend": self.luis.id}),
            ("answer_trade", {"trade": waiting["id"], "accepting": True}),
            ("remove_trade", {"trade": mine["id"], "declined": False}),
            ("request_undo", {"trade": asked["id"]}),
            ("withdraw_undo", {"trade": asked["id"]}),
            ("answer_undo", {"trade": asked["id"], "accepting": True}),
            ("change_name", {"new_name": "Eve"}),
        ):
            with self.subTest(function=function):
                status, _ = self.ana.call(function, **parameters)
                # Its app takes 401 for an expired session, and those from 500 for a broken server.
                self.assertIn(status, (400, 403, 404))
        self.assertEqual(before, (self.ana.sync(), self.ana.friends()))

    def test_a_trade_that_it_records_waits_for_the_other_player(self):
        sent = trade(self.luis, gives={"OP01-016": 1}, gets={"OP01-025": 1})
        stranger = trade(named_player("Eva"), gives={"OP01-016": 1})

        added = change("OP01-040", 1)

        # The second one is a retry.
        for _ in range(2):
            answer = self.ana.sync_1_0(added, trades=[sent, stranger])
            self.assertEqual(([], [sent["id"]], [stranger["id"]]), (answer["trades"], answer["removed"], answer["rejected"]))

        self.assert_states(["Pending"], ["Pending"])
        self.assertTrue(self.luis.accept(sent))
        self.assert_collections({"OP01-016": 2, "OP01-025": 1, "OP01-040": 1}, {"OP01-016": 1, "OP01-025": 1})
        accepted = self.ana.sync_1_0()["trades"]
        accepted[0]["copies"].sort(key=lambda row: row["printing"])
        self.assertEqual([{
            "id": sent["id"], "friend": self.luis.id, "friendName": "Luis", "isMine": True, "state": "Accepted", "undo": None,
            "date": sent["date"], "copies": [{**row, "removed": 1} for row in sent["copies"]],
        }], accepted)

    def test_it_sees_only_accepted_trades_without_requests_to_undo(self):
        waiting, declined, cancelled, accepted, undone, asked, refused = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(7))
        self.record(waiting, declined, cancelled, accepted, undone, asked, refused)
        self.luis.decline(declined)
        self.ana.cancel(cancelled)
        for one in (accepted, undone, asked, refused):
            self.luis.accept(one)
        for one in (undone, asked, refused):
            self.luis.ask_undo(one)
        self.ana.answer_undo(undone, True)
        self.ana.answer_undo(refused, False)

        for who, undo in ((self.ana, "ByFriend"), (self.luis, "ByPlayer")):
            answer = who.sync_1_0()
            self.assertEqual(
                {accepted["id"]: None, undone["id"]: undo, asked["id"]: None, refused["id"]: None},
                {row["id"]: row["undo"] for row in answer["trades"]},
            )
            self.assertEqual({"Accepted"}, {row["state"] for row in answer["trades"]})
            self.assertEqual({waiting["id"], declined["id"], cancelled["id"]}, set(answer["removed"]))

        # It gets the one that waited once it is accepted.
        before = self.ana.sync_1_0()["version"]
        self.luis.accept(waiting)
        self.assertEqual([waiting["id"]], [row["id"] for row in self.ana.sync_1_0(since=before)["trades"]])

    def test_what_waited_before_the_new_server_stays_and_leaves_its_phones(self):
        waiting, declined, accepted, asked = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(4))
        self.record(waiting, declined, accepted, asked)
        self.luis.decline(declined)
        self.luis.accept(accepted)
        self.luis.accept(asked)
        self.luis.ask_undo(asked)

        def seen(who):
            return sorted((row["id"], row["state"], row["undo"]) for row in who.trades())

        before = {who: (who.sync()["version"], seen(who)) for who in (self.ana, self.luis)}

        sql((Path(__file__).parent / "migrations/20270201000001_hide_waiting_trades.sql").read_text())

        for who, (version, trades) in before.items():
            self.assertEqual(trades, seen(who))
            answer = who.sync_1_0(since=version)
            self.assertEqual([(asked["id"], None)], [(row["id"], row["undo"]) for row in answer["trades"]])
            self.assertIn(waiting["id"], answer["removed"])
            self.assertNotIn(accepted["id"], answer["removed"])
        self.assertTrue(self.luis.accept(waiting))
        self.assertTrue(self.ana.answer_undo(asked, True))


def require_terms(version):
    """What a migration does when the terms change in something that matters."""
    sql(f"""create or replace function public.required_terms() returns integer
        language sql immutable set search_path = '' as 'select {version}'""")


class TermsTest(TradesCase):
    """What the server does for a player who has not accepted the terms. Luis has."""

    def setUp(self):
        super().setUp()
        self.eva = new_player(has_accepted=False)

    def test_it_says_which_version_is_missing_until_it_is_accepted(self):
        self.assertEqual(1, self.eva.missing_terms())
        self.assertEqual("0", sql(f"select count(*) from public.players where id = '{self.eva.id}'"))

        self.eva.accept_terms()

        self.assertIsNone(self.eva.missing_terms())
        self.eva.sync(change("OP01-016", 1))
        self.assertEqual({"OP01-016": 1}, self.eva.collection())

    def test_every_function_of_1_1_asks_for_them_and_stores_nothing(self):
        waiting, asked = trade(self.ana, gives={"OP01-025": 1}), trade(self.luis, gives={"OP01-016": 1})
        self.luis.sync(trades=[waiting])
        self.apply(asked)
        self.luis.ask_undo(asked)
        code, version = self.ana.code(), self.ana.sync()["version"]
        # As a player who had an account before the terms.
        sql(f"update public.players set terms_version = null, terms_accepted = null where id = '{self.ana.id}'")
        functions = {
            "sync_account_v2": {"new_changes": [change("OP01-016", 1)], "since": 0, "joining": False, "new_decks": [], "new_trades": [], "new_marks": []},
            "propose_trade_v2": {"new_trade": trade(self.luis, gives={"OP01-016": 1})},
            "answer_trade_v2": {"trade": waiting["id"], "seen": 1, "accepting": True},
            "change_trade_v2": {"trade": waiting["id"], "seen": 1, "new_copies": trade(self.luis, gets={"OP01-025": 2})["copies"]},
            "agree_trade_v2": {"trade": waiting["id"], "seen": 1},
            "check_trade_v2": {"trade": waiting["id"], "seen": 1},
            "remove_trade_v2": {"trade": waiting["id"], "seen": 1, "declined": False},
            "request_undo_v2": {"trade": asked["id"]},
            "withdraw_undo_v2": {"trade": asked["id"]},
            "answer_undo_v2": {"trade": asked["id"], "accepting": True},
            "delete_undone_trade_v2": {"trade": asked["id"]},
            "change_name_v2": {"new_name": "Eva"},
            "get_friends_v2": {},
            "get_friend_collections_v2": {"versions": {}},
            "find_code_owner_v2": {"typed_code": self.luis.code()},
            "request_friend_v2": {"typed_code": self.luis.code()},
            "request_member_v2": {"other": self.luis.id},
            "accept_request_v2": {"sender": self.luis.id},
            "decline_request_v2": {"sender": self.luis.id},
            "cancel_request_v2": {"receiver": self.luis.id},
            "end_friendship_v2": {"friend": self.luis.id},
            "block_player_v2": {"other": self.luis.id},
            "unblock_player_v2": {"other": self.luis.id},
            "report_player_v2": {"other": self.luis.id, "reason": "Cheating", "explanation": ""},
            "report_community_v2": {"community": str(uuid.uuid4()), "reason": "OffensiveName", "explanation": ""},
            "get_report_outcomes_v2": {},
            "see_report_outcomes_v2": {"ids": []},
            "replace_code_v2": {},
            "get_communities_v2": {},
            "get_spares_v2": {"versions": {}},
            "find_community_v2": {"typed_code": NO_COMMUNITYS_CODE},
            "create_community_v2": {"new_id": str(uuid.uuid4()), "new_name": "Shop"},
            "ask_to_join_v2": {"typed_code": NO_COMMUNITYS_CODE},
            "cancel_join_request_v2": {"community": str(uuid.uuid4())},
            "answer_join_request_v2": {"community": str(uuid.uuid4()), "other": self.luis.id, "accepting": True},
            "leave_community_v2": {"community": str(uuid.uuid4())},
            "expel_member_v2": {"community": str(uuid.uuid4()), "other": self.luis.id},
            "set_admin_v2": {"community": str(uuid.uuid4()), "other": self.luis.id, "is_admin": True},
            "rename_community_v2": {"community": str(uuid.uuid4()), "new_name": "Club"},
            "replace_community_code_v2": {"community": str(uuid.uuid4())},
            "delete_community_v2": {"community": str(uuid.uuid4())},
            "register_phone_v2": {"fid": f"phone of {self.ana.id}", "sign_in": "now"},
        }
        # Those that need no terms: reading and accepting them, forgetting a phone, deleting the account, and the prices, which
        # need no account.
        exempt = {"missing_terms_v2", "accept_terms_v2", "remove_phone_v2", "delete_account_v2", "get_prices_v2"}
        self.assertEqual(
            {*functions, *exempt},
            set(sql("select proname from pg_proc where pronamespace = 'public'::regnamespace and proname like '%\\_v2'").split()),
        )

        for function, parameters in functions.items():
            for who, player in {"a new player": self.eva, "a player from before": self.ana}.items():
                with self.subTest(function=function, who=who):
                    status, answer = player.call(function, **parameters)
                    self.assertEqual((428, "PT428"), (status, answer["code"]), answer)

        self.assertEqual("0", sql(f"select count(*) from public.players where id = '{self.eva.id}'"))
        self.assertEqual("0", sql(f"select count(*) from public.phones where player = '{self.ana.id}'"))
        self.ana.accept_terms()
        self.assertEqual((code, version, "Ana"), (self.ana.code(), self.ana.sync()["version"], self.ana.sync()["name"]))
        self.assertEqual(["Luis"], self.ana.friends()["friends"])

    def test_who_signs_out_without_accepting_leaves_no_phone_behind(self):
        self.ana.register(f"phone of {self.ana.id}", "now")
        sql(f"update public.players set terms_version = null, terms_accepted = null where id = '{self.ana.id}'")
        self.assertEqual(204, self.ana.call("remove_phone_v2", sign_in="now")[0])
        self.assertEqual("0", sql(f"select count(*) from public.phones where player = '{self.ana.id}'"))

    def test_a_code_tried_without_them_does_not_count(self):
        for function in ("find_code_owner_v2", "request_friend_v2"):
            for _ in range(LIMIT_OF_TRIES + 1):
                self.assertEqual(428, self.eva.call(function, typed_code=NOBODYS_CODE)[0])

        self.eva.accept_terms()
        self.assertEqual((200, {"type": "none", "name": "Luis"}), self.eva.call("find_code_owner_v2", typed_code=self.luis.code()))

    def test_a_player_without_them_can_delete_the_account(self):
        self.assertEqual(204, self.eva.call("delete_account_v2")[0])
        self.assertEqual("0", sql(f"select count(*) from auth.users where id = '{self.eva.id}'"))

    def test_a_new_required_version_asks_everyone_again(self):
        self.addCleanup(require_terms, 1)
        require_terms(2)
        self.assertEqual((2, 2), (self.luis.missing_terms(), self.eva.missing_terms()))
        self.assertEqual(428, self.luis.call("get_friends_v2")[0])

        # The version that the phone showed is no longer the one to accept.
        self.assertEqual(400, self.luis.call("accept_terms_v2", seen=1)[0])
        self.assertEqual(2, self.luis.missing_terms())
        self.luis.accept_terms(2)
        self.assertEqual(["Ana"], self.luis.friends()["friends"])

    def test_nobody_accepts_a_version_that_does_not_exist_yet(self):
        for version in (2, None):
            self.assertEqual(400, self.eva.call("accept_terms_v2", seen=version)[0])
        self.assertEqual(1, self.eva.missing_terms())

    def test_it_keeps_which_version_was_accepted_and_when_until_the_account_is_deleted(self):
        accepted = f"select terms_version, terms_accepted from public.players where id = '{self.eva.id}'"
        self.eva.accept_terms()
        first = sql(accepted)
        self.assertRegex(first, r"^1\|20\d\d-")

        # The answer got lost.
        self.eva.accept_terms()
        self.assertEqual(first, sql(accepted))

        self.eva.call("delete_account_v2")
        self.assertEqual("", sql(accepted))

    def test_the_versions_before_1_1_are_not_asked(self):
        eva = self.eva
        self.assertEqual([{"language": "en", "printing": "OP01-016", "quantity": 1}], eva.sync_1_0(change("OP01-016", 1))["owned"])
        self.assertEqual(1, eva.missing_terms())
        eva.old_sync(change("OP01-016", 1))
        for function, parameters, expected in (
            ("get_friends", {}, 200),
            ("get_friend_collections", {"versions": {}}, 200),
            ("find_code_owner", {"typed_code": self.luis.code()}, 200),
            ("find_player", {"typed_code": self.luis.code()}, 200),
            ("replace_code", {}, 200),
            ("register_phone", {"fid": f"phone of {eva.id}", "sign_in": "now"}, 204),
            ("remove_phone", {"sign_in": "now"}, 204),
            ("delete_account", {}, 204),
        ):
            with self.subTest(function=function):
                status, answer = eva.call(function, **parameters)
                self.assertEqual(expected, status, answer)


class DeletedAccountTest(unittest.TestCase):
    """How another phone of a player learns that the account was deleted."""

    def exists(self, id):
        """As a phone whose session expired asks it."""
        return Player().call("account_exists", account=id)

    def test_with_a_session_still_valid_the_answer_is_not_that_of_missing_terms(self):
        ana = new_player()
        self.assertEqual(204, ana.call("delete_account_v2")[0])

        for function, parameters in (
            ("missing_terms_v2", {}), ("get_friends_v2", {}),
            ("sync_account_v2", {"new_changes": [], "new_decks": [], "new_trades": [], "new_marks": [], "since": 0, "joining": False}),
        ):
            with self.subTest(function=function):
                status, answer = ana.call(function, **parameters)
                self.assertEqual((410, "PT410"), (status, answer["code"]))

    def test_a_new_account_that_has_not_accepted_the_terms_is_not_taken_for_a_deleted_one(self):
        eva = new_player(has_accepted=False)

        self.assertEqual(1, eva.missing_terms())
        self.assertEqual(428, eva.call("get_friends_v2")[0])
        self.assertEqual((200, True), self.exists(eva.id))

    def test_without_a_session_it_says_only_whether_the_account_exists(self):
        ana = named_player("Ana")
        self.assertEqual((200, True), self.exists(ana.id))

        ana.call("delete_account_v2")

        self.assertEqual((200, False), self.exists(ana.id))
        self.assertEqual((200, False), self.exists(str(uuid.uuid4())))


class PricesTest(unittest.TestCase):
    """The calls of the daily job, which are in .github/workflows/prices.yml, and those of the app."""

    def setUp(self):
        self.job("DELETE", "?card=neq.none")

    def job(self, method, query="", rows=None):
        status, answer = request(
            method, f"/rest/v1/prices{query}", rows, key=STATUS["SERVICE_ROLE_KEY"], prefer="resolution=merge-duplicates",
        )
        self.assertIn(status, (200, 201, 204), answer)

    def store(self, days_ago=0, **cents):
        day = (datetime.now(timezone.utc) - timedelta(days_ago)).date().isoformat()
        self.job("POST", rows=[{"card": card, "cents": price, "day": day} for card, price in cents.items()])

    def test_anyone_can_ask_for_the_prices_of_some_cards(self):
        self.store(**{"OP01-016": 40, "OP01-025": 1250})

        for player in (Player(), new_player()):
            self.assertEqual((200, {"OP01-016": 40}), player.call("get_prices_v2", cards=["OP01-016", "OP01-001"]))
            self.assertEqual((200, {}), player.call("get_prices_v2", cards=["OP01-001"]))

    def test_a_newer_price_replaces_the_older_one(self):
        self.store(days_ago=1, **{"OP01-016": 40, "OP01-025": 1250})
        self.store(**{"OP01-016": 55})

        answer = Player().call("get_prices_v2", cards=["OP01-016", "OP01-025"])

        self.assertEqual((200, {"OP01-016": 55, "OP01-025": 1250}), answer)

    def test_a_price_older_than_30_days_is_never_given(self):
        # Even if the job, which deletes them, stops running.
        self.store(days_ago=31, **{"OP01-016": 40})
        self.store(days_ago=30, **{"OP01-025": 1250})

        self.assertEqual((200, {"OP01-025": 1250}), Player().call("get_prices_v2", cards=["OP01-016", "OP01-025"]))


class NoticesTest(unittest.TestCase):
    """What the maintainer writes in the dashboard, and the call of .github/workflows/announce.yml."""

    def setUp(self):
        sql("delete from public.notices; delete from public.latest_version;")

    def write(self, values, columns="es, en, ends"):
        return int(sql(f"insert into public.notices ({columns}) values ({values}) returning id"))

    def announce(self, version):
        return request(
            "POST", "/rest/v1/latest_version", {"id": 0, "version": version}, key=STATUS["SERVICE_ROLE_KEY"],
            prefer="resolution=merge-duplicates",
        )[0]

    def test_anyone_gets_the_live_notices_from_the_newest(self):
        older = self.write("'Hola', 'Hello', now() + interval '1 day'")
        self.write("'Ya no', 'Not any more', now() - interval '1 minute'")
        newer = self.write(
            "'Actualiza', 'Update', now() + interval '1 day', '1.9.0', true", "es, en, ends, highest_version, has_update",
        )

        for player in (Player(), new_player()):
            status, answer = player.call("get_notices")
            self.assertEqual(200, status)
            self.assertEqual(
                [
                    {"id": newer, "es": "Actualiza", "en": "Update", "highestVersion": "1.9.0", "hasUpdate": True},
                    {"id": older, "es": "Hola", "en": "Hello", "highestVersion": None, "hasUpdate": False},
                ],
                answer["notices"],
            )

    def test_a_notice_needs_both_texts_and_an_end(self):
        for values in (
            "null, 'Hello', now() + interval '1 day'", "'Hola', null, now() + interval '1 day'", "'Hola', ' ', now() + interval '1 day'",
            "'Hola', 'Hello', null",
        ):
            with self.subTest(values=values), self.assertRaises(AssertionError):
                self.write(values)

    def test_a_version_has_three_numbers_and_the_button_needs_one(self):
        for highest, has_update in (("'1.9'", "false"), ("'v1.9.0'", "false"), ("null", "true")):
            with self.subTest(highest=highest), self.assertRaises(AssertionError):
                self.write(f"'Hola', 'Hello', now(), {highest}, {has_update}", "es, en, ends, highest_version, has_update")

    def test_the_latest_version_is_the_last_one_published(self):
        self.assertEqual((200, {"notices": [], "latestVersion": None}), Player().call("get_notices"))

        for version in ("1.1.0", "1.2.0"):
            self.assertIn(self.announce(version), (200, 201))
            self.assertEqual((200, {"notices": [], "latestVersion": version}), Player().call("get_notices"))

        self.assertEqual(400, self.announce("nightly"))
        self.assertEqual("1.2.0", Player().call("get_notices")[1]["latestVersion"])


class PushTest(unittest.TestCase):
    """The requests that leave the database for the Edge Function, which a small server here takes the place of."""

    @classmethod
    def setUpClass(cls):
        cls.arrived = []

        class Handler(BaseHTTPRequestHandler):
            def do_POST(self):
                body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
                cls.arrived.append((self.path, self.headers["x-push-secret"], body))
                self.send_response(200)
                self.end_headers()

            def log_message(self, *_):
                pass

        cls.server = ThreadingHTTPServer(("0.0.0.0", 0), Handler)
        cls.addClassCleanup(cls.server.server_close)
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()
        cls.addClassCleanup(cls.server.shutdown)
        cls.address = f"http://host.docker.internal:{cls.server.server_port}"

    def setUp(self):
        self.set_secrets(push_url=f"{self.address}/push", push_secret="only the database knows it")
        self.addCleanup(self.set_secrets)
        self.ana, self.luis = named_player("Ana"), named_player("Luis")
        self.phones = {player: f"phone of {player.id}" for player in (self.ana, self.luis)}
        for player, fid in self.phones.items():
            player.register(fid)
        # Those of the test before may still be on their way.
        self.sent()

    def set_secrets(self, **secrets):
        sql("delete from vault.secrets where name like 'push_%';" + "".join(
            f"select vault.create_secret('{value}', '{name}');" for name, value in secrets.items()
        ))

    def sent(self, forget=True):
        """What left since the last time, as (kind, name, value of the sign-in by phone) in any order. Leaves in `ids` the Trade or
        the Community of each, and in `named_communities` the name of the latter. Then forgets who was notified, so that the
        limit hides nothing of what comes next."""
        # Whatever left before this one has arrived too, give or take a moment.
        mark = f"/{uuid.uuid4()}"
        sql(f"select net.http_post('{self.address}{mark}')")
        limit = time.monotonic() + 15
        while not any(path == mark for path, _, _ in self.arrived):
            self.assertLess(time.monotonic(), limit, "The database could not reach this computer")
            time.sleep(0.05)
        time.sleep(0.3)
        pushes = [(secret, body) for path, secret, body in self.arrived if path == "/push"]
        self.arrived.clear()
        if forget:
            self.forget_notified()
        self.ids = [body.get("id") for _, body in pushes]
        self.named_communities = [body.get("community") for _, body in pushes]
        for secret, body in pushes:
            self.assertEqual("only the database knows it", secret)
            # Google gets nothing else, such as an id or a code.
            about = {
                "Report": set(), "RequestReceived": {"name"}, "RequestAccepted": {"name"},
                "JoinRequested": {"name", "id", "community"}, "JoinAccepted": {"id", "community"},
            }.get(body["kind"], {"name", "id"})
            self.assertEqual({"kind", "phones"} | about, set(body))
            for phone in body["phones"]:
                self.assertEqual({"fid", "signIn"}, set(phone))
        return [(body["kind"], body.get("name"), {phone["fid"]: phone["signIn"] for phone in body["phones"]}) for _, body in pushes]

    def ask(self, sender, receiver):
        self.assertEqual(200, sender.call("request_friend_v2", typed_code=receiver.code())[0])

    def forget_notified(self):
        """So that the next one of each is sent, and a repeated action that notified again would be seen."""
        sql("delete from public.notified")

    def test_the_same_kind_to_the_same_player_notifies_once_every_10_minutes(self):
        def ask_and_cancel():
            self.ask(self.ana, self.luis)
            self.ana.call("cancel_request_v2", receiver=self.luis.id)

        eva = named_player("Eva")
        eva.register(f"phone of {eva.id}")
        ask_and_cancel()
        self.assertEqual(1, len(self.sent(forget=False)))
        self.ask(self.ana, self.luis)
        self.assertEqual(["Ana"], self.luis.friends()["received"])
        self.assertEqual([], self.sent(forget=False))

        # Another kind, another receiver and another sender.
        self.luis.call("accept_request_v2", sender=self.ana.id)
        self.assertEqual(["Luis"], self.ana.friends()["friends"])
        self.ask(self.ana, eva)
        self.ask(eva, self.luis)
        self.assertEqual(["RequestAccepted", "RequestReceived", "RequestReceived"], sorted(kind for kind, _, _ in self.sent(forget=False)))

        self.ana.call("end_friendship_v2", friend=self.luis.id)
        sql(f"update public.notified set sent = sent - interval '10 minutes' where sender = '{self.ana.id}'")
        ask_and_cancel()
        self.assertEqual([("RequestReceived", "Ana", {self.phones[self.luis]: "now"})], self.sent(forget=False))

    def test_an_action_that_fails_does_not_use_up_the_notification(self):
        claims = json.dumps({"sub": self.ana.id})
        with self.assertRaisesRegex(AssertionError, "on purpose"):
            sql(f"select set_config('request.jwt.claims', '{claims}', true);"
                f"select public.request_friend_v2('{self.luis.code()}');"
                "do $$ begin raise 'on purpose'; end $$;")

        self.ask(self.ana, self.luis)

        self.assertEqual([("RequestReceived", "Ana", {self.phones[self.luis]: "now"})], self.sent())

    def test_only_the_5_latest_phones_of_a_player_get_notifications(self):
        first = self.phones[self.luis]
        others = [f"phone {n} of {self.luis.id}" for n in range(2, 7)]
        for fid in others[:4]:
            self.luis.register(fid)
        # Again, so the second one is now the oldest.
        self.luis.register(first)
        self.luis.register(others[4])

        self.ask(self.ana, self.luis)
        self.assertEqual([("RequestReceived", "Ana", dict.fromkeys([first, *others[1:]], "now"))], self.sent())
        self.ask(self.luis, self.ana)
        self.assertEqual([("RequestAccepted", "Luis", {self.phones[self.ana]: "now"})], self.sent())

    def test_a_request_and_its_answer_notify_the_other_player_once(self):
        for _ in range(2):
            self.forget_notified()
            self.ask(self.ana, self.luis)
        self.assertEqual([("RequestReceived", "Ana", {self.phones[self.luis]: "now"})], self.sent())

        for _ in range(2):
            self.forget_notified()
            self.luis.call("accept_request_v2", sender=self.ana.id)
        self.assertEqual([("RequestAccepted", "Luis", {self.phones[self.ana]: "now"})], self.sent())

    def test_asking_back_is_accepting(self):
        self.ask(self.ana, self.luis)
        self.sent()

        self.ask(self.luis, self.ana)

        self.assertEqual([("RequestAccepted", "Luis", {self.phones[self.ana]: "now"})], self.sent())

    def test_requests_crossed_at_the_same_time_are_one_request_and_its_answer(self):
        codes = {self.ana: self.luis.code(), self.luis: self.ana.code()}
        with ThreadPoolExecutor(2) as pool:
            list(pool.map(lambda player: player.call("request_friend_v2", typed_code=codes[player]), codes))

        self.assertEqual(["RequestAccepted", "RequestReceived"], sorted(kind for kind, _, _ in self.sent()))

    def test_declining_cancelling_and_ending_a_friendship_notify_nobody(self):
        self.ask(self.ana, self.luis)
        self.sent()
        self.luis.call("decline_request_v2", sender=self.ana.id)
        self.assertEqual([], self.sent())

        self.ask(self.ana, self.luis)
        self.sent()
        self.ana.call("cancel_request_v2", receiver=self.luis.id)
        self.assertEqual([], self.sent())

        make_friends(self.ana, self.luis)
        self.sent()
        self.ana.call("end_friendship_v2", friend=self.luis.id)
        self.assertEqual([], self.sent())

    def test_blocking_unblocking_and_whatever_the_blocked_player_tries_notify_nobody(self):
        make_friends(self.ana, self.luis)
        waiting, asked = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(2))
        self.ana.sync(trades=[waiting, asked])
        self.luis.accept(asked)
        self.ana.ask_undo(asked)
        code = self.ana.code()
        self.sent()

        self.ana.block(self.luis)
        self.luis.call("request_friend_v2", typed_code=code)
        self.luis.accept(waiting)
        self.luis.answer_undo(asked, True)
        self.luis.ask_undo(asked)
        self.luis.sync(trades=[trade(self.ana, gives={"OP01-025": 1})])
        self.luis.propose(trade(self.ana, gives={"OP01-025": 1}))
        # Not even if something of theirs were still there.
        sql(f"""
            select set_config('request.jwt.claims', '{{"sub": "{self.luis.id}"}}', true);
            insert into public.friend_requests (sender, receiver) values ('{self.luis.id}', '{self.ana.id}');
            delete from public.friend_requests where sender = '{self.luis.id}';
        """)
        self.ana.unblock(self.luis)

        self.assertEqual([], self.sent())

    def test_nothing_goes_to_or_about_a_suspended_player(self):
        make_friends(self.ana, self.luis)
        waiting, asked, other = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(3))
        for one in (waiting, asked, other):
            self.forget_notified()
            self.ana.sync(trades=[one])
        self.luis.accept(asked)
        self.forget_notified()
        self.luis.accept(other)
        self.ana.ask_undo(asked)
        eva = named_player("Eva")
        eva.register(f"phone of {eva.id}")
        self.ask(eva, self.luis)
        codes = self.ana.code(), self.luis.code()
        club = self.luis.create_community("Club")
        # So many at once take longer: 2 of the friendship, 3 Trades, 2 acceptances, a request to undo and the one of Eva.
        arrived = []
        while len(arrived) < 9:
            arrived += self.sent()

        suspend(self.luis)
        self.luis.accept(waiting)
        self.luis.decline(waiting)
        self.luis.answer_undo(asked, True)
        self.luis.call("accept_request_v2", sender=eva.id)
        self.luis.call("request_friend_v2", typed_code=codes[0])
        leo = named_player("Leo")
        leo.call("request_friend_v2", typed_code=codes[1])
        leo.ask_to_join(club)
        for one, friend in ((self.luis, self.ana), (self.ana, self.luis)):
            one.ask_undo(other)
            one.sync(trades=[trade(friend, gives={"OP01-025": 1})])
            one.propose(trade(friend, gives={"OP01-025": 1}))
        remove_name(self.luis)
        lift(self.luis)

        self.assertEqual([], self.sent())

    def test_every_phone_of_the_player_gets_it_with_the_value_of_its_sign_in(self):
        other = f"another phone of {self.luis.id}"
        self.luis.register(other, sign_in="later")

        self.ask(self.ana, self.luis)

        self.assertEqual([("RequestReceived", "Ana", {other: "later", self.phones[self.luis]: "now"})], self.sent())

    def test_a_phone_belongs_to_the_last_player_who_signed_in_on_it(self):
        eva = named_player("Eva")
        eva.register(self.phones[self.luis], sign_in="later")

        self.ask(self.ana, self.luis)
        self.assertEqual([], self.sent())
        self.ask(self.ana, eva)
        self.assertEqual([("RequestReceived", "Ana", {self.phones[self.luis]: "later"})], self.sent())

    def test_a_phone_that_is_removed_gets_no_more_and_the_others_do(self):
        other = f"another phone of {self.luis.id}"
        self.luis.register(other, sign_in="later")

        self.luis.remove_phone("later")
        self.ask(self.ana, self.luis)

        self.assertEqual([("RequestReceived", "Ana", {self.phones[self.luis]: "now"})], self.sent())

    def test_nobody_removes_the_phone_of_another_player(self):
        # With the same value as that of Luis.
        self.ana.remove_phone("now")
        self.ask(self.ana, self.luis)

        self.assertEqual([("RequestReceived", "Ana", {self.phones[self.luis]: "now"})], self.sent())

    def test_a_restored_backup_and_a_transaction_that_fails_notify_nobody(self):
        self.ask(self.ana, self.luis)
        self.luis.call("accept_request_v2", sender=self.ana.id)
        self.sent()
        both = f"('{self.ana.id}', '{self.luis.id}'), ('{self.luis.id}', '{self.ana.id}')"
        sql(f"delete from public.friend_requests where (sender, receiver) in ({both});"
            f"insert into public.friend_requests (sender, receiver) values {both};")
        self.assertEqual({"friends": ["Luis"], "received": [], "sent": []}, self.ana.friends())
        self.assertEqual([], self.sent())

        eva = named_player("Eva")
        claims = json.dumps({"sub": eva.id})
        with self.assertRaisesRegex(AssertionError, "on purpose"):
            sql(f"select set_config('request.jwt.claims', '{claims}', true);"
                f"select public.request_friend_v2('{self.luis.code()}');"
                "do $$ begin raise 'on purpose'; end $$;")
        self.assertEqual([], self.sent())

    def test_a_push_that_cannot_leave_blocks_no_request(self):
        for secrets in ({}, {"push_url": "nowhere", "push_secret": "x"}, {"push_url": "http://host.docker.internal:9", "push_secret": "x"}):
            with self.subTest(secrets=secrets):
                self.set_secrets(**secrets)
                eva = named_player("Eva")
                self.ask(eva, self.luis)
                self.assertEqual(["Luis"], eva.friends()["sent"])

    def record(self, **options):
        """A Trade that Ana records with Luis."""
        sent = trade(self.luis, gives={"OP01-016": 1}, **options)
        self.ana.sync(trades=[sent])
        return sent

    def friends_with_a_trade(self):
        make_friends(self.ana, self.luis)
        sent = self.record()
        self.assertTrue(self.luis.accept(sent))
        self.sent()
        return sent

    def test_a_trade_and_its_acceptance_notify_the_other_player_once(self):
        make_friends(self.ana, self.luis)
        self.sent()

        # Recorded offline days ago, so it notifies now that it arrives. Then the answer got lost.
        sent = self.record(recorded=datetime.now(timezone.utc) - timedelta(days=3))
        self.forget_notified()
        self.ana.sync(trades=[sent])
        self.assertEqual([("TradeRecorded", "Ana", {self.phones[self.luis]: "now"})], self.sent())

        for _ in range(2):
            self.forget_notified()
            self.assertTrue(self.luis.accept(sent))
        self.assertEqual([("TradeAccepted", "Luis", {self.phones[self.ana]: "now"})], self.sent())
        self.assertEqual([sent["id"]], self.ids)

    def test_a_proposed_and_a_declined_trade_notify_the_other_player_once(self):
        make_friends(self.ana, self.luis)
        self.sent()

        sent = trade(self.luis, gives={"OP01-016": 1})
        for _ in range(2):
            self.forget_notified()
            self.assertEqual("Done", self.ana.propose(sent))
        self.assertEqual([("TradeProposed", "Ana", {self.phones[self.luis]: "now"})], self.sent())
        self.assertEqual([sent["id"]], self.ids)

        for _ in range(2):
            self.forget_notified()
            self.assertTrue(self.luis.decline(sent))
        self.assertEqual([("TradeDeclined", "Luis", {self.phones[self.ana]: "now"})], self.sent())
        self.assertEqual([sent["id"]], self.ids)

        accepted = trade(self.luis, gives={"OP01-016": 1})
        self.ana.propose(accepted)
        self.sent()
        self.luis.accept(accepted)
        self.assertEqual([("TradeAccepted", "Luis", {self.phones[self.ana]: "now"})], self.sent())

    def test_a_changed_trade_notifies_the_other_player_once_each_time(self):
        make_friends(self.ana, self.luis)
        sent = self.record()
        self.sent()

        for _ in range(2):
            self.forget_notified()
            self.assertEqual("Done", self.luis.change(sent, gets={"OP01-016": 5}))
        self.assertEqual([("TradeChanged", "Luis", {self.phones[self.ana]: "now"})], self.sent())
        self.assertEqual([sent["id"]], self.ids)

        self.assertEqual("Changed", self.luis.change(sent, gets={"OP01-016": 6}))
        self.assertEqual([], self.sent())
        self.assertEqual("Done", self.ana.change(sent, gives={"OP01-016": 6}, seen=2))
        self.assertEqual([("TradeChanged", "Ana", {self.phones[self.luis]: "now"})], self.sent())

        self.assertTrue(self.luis.accept(sent, seen=3))
        self.assertEqual([("TradeAccepted", "Luis", {self.phones[self.ana]: "now"})], self.sent())

    def test_agreeing_to_a_trade_and_cancelling_an_agreed_one_notify_the_other_player_once(self):
        make_friends(self.ana, self.luis)
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.ana.propose(sent)
        self.sent()

        for _ in range(2):
            self.forget_notified()
            self.assertTrue(self.luis.agree(sent))
        self.assertEqual([("TradeAgreed", "Luis", {self.phones[self.ana]: "now"})], self.sent())
        self.assertEqual([sent["id"]], self.ids)

        for _ in range(2):
            self.forget_notified()
            self.assertTrue(self.ana.cancel(sent))
        self.assertEqual([("TradeCancelled", "Ana", {self.phones[self.luis]: "now"})], self.sent())
        self.assertEqual([sent["id"]], self.ids)

        # One changed since then is not Agreed any more, and deleting a declined one is not cancelling it.
        changed, declined = (trade(self.luis, gives={"OP01-016": 1}) for _ in range(2))
        for other in (changed, declined):
            self.ana.propose(other)
            self.luis.agree(other)
        self.assertEqual("Done", self.luis.change(changed, gives={"OP01-025": 1}))
        self.luis.decline(declined)
        self.sent()
        self.assertTrue(self.luis.cancel(changed, 2))
        self.assertTrue(self.ana.remove(declined, True))
        self.assertEqual([], self.sent())

    def test_a_request_to_undo_a_trade_notifies_the_other_player_once_whoever_recorded_it(self):
        for asker, name, other in ((self.ana, "Ana", self.luis), (self.luis, "Luis", self.ana)):
            with self.subTest(asker=name):
                sent = self.friends_with_a_trade()
                for _ in range(2):
                    self.forget_notified()
                    self.assertTrue(asker.ask_undo(sent))
                self.assertEqual([("UndoRequested", name, {self.phones[other]: "now"})], self.sent())

    def test_asking_again_to_undo_a_trade_notifies_again(self):
        sent = self.friends_with_a_trade()
        self.ana.ask_undo(sent)
        self.luis.answer_undo(sent, False)
        self.sent()

        self.ana.ask_undo(sent)
        self.assertEqual([("UndoRequested", "Ana", {self.phones[self.luis]: "now"})], self.sent())

        # The one who declined may ask too.
        self.luis.answer_undo(sent, False)
        self.luis.ask_undo(sent)
        self.assertEqual([("UndoRequested", "Luis", {self.phones[self.ana]: "now"})], self.sent())

    def test_cancelling_and_deleting_a_trade_notify_nobody(self):
        make_friends(self.ana, self.luis)
        declined, cancelled, withdrawn = self.record(), self.record(), trade(self.luis, gives={"OP01-016": 1})
        self.ana.propose(withdrawn)
        self.luis.decline(declined)
        self.sent()

        self.assertTrue(self.ana.remove(declined, True))
        self.assertTrue(self.ana.cancel(cancelled))
        self.assertTrue(self.ana.cancel(withdrawn))

        self.assertEqual([], self.sent())

    def test_accepting_to_undo_a_trade_notifies_the_one_who_asked_once(self):
        for accept in (
            lambda sent: self.luis.answer_undo(sent, True),
            # Asking for the same is accepting it.
            lambda sent: self.luis.ask_undo(sent),
        ):
            sent = self.friends_with_a_trade()
            self.ana.ask_undo(sent)
            self.sent()

            for _ in range(2):
                self.forget_notified()
                self.assertTrue(accept(sent))

            self.assertEqual([("UndoAccepted", "Luis", {self.phones[self.ana]: "now"})], self.sent())

    def test_declining_or_withdrawing_a_request_to_undo_notifies_nobody(self):
        for answer in (
            lambda sent: self.luis.answer_undo(sent, False),
            lambda sent: self.ana.withdraw_undo(sent),
        ):
            sent = self.friends_with_a_trade()
            self.ana.ask_undo(sent)
            self.sent()

            self.assertTrue(answer(sent))

            self.assertEqual([], self.sent())

    def test_two_requests_to_undo_at_the_same_time_notify_one_and_its_acceptance(self):
        sent = self.friends_with_a_trade()
        with ThreadPoolExecutor(2) as pool:
            list(pool.map(lambda player: player.ask_undo(sent), (self.ana, self.luis)))

        self.assertEqual(["UndoAccepted", "UndoRequested"], sorted(kind for kind, _, _ in self.sent()))

    def test_ending_a_friendship_with_trades_that_wait_notifies_nobody(self):
        asked, agreed = self.friends_with_a_trade(), trade(self.luis, gives={"OP01-016": 1})
        self.ana.ask_undo(asked)
        self.record()
        self.ana.propose(agreed)
        self.luis.agree(agreed)
        self.sent()

        self.luis.call("end_friendship_v2", friend=self.ana.id)

        self.assertEqual([], self.sent())

    def test_a_trade_that_is_not_recorded_notifies_nobody(self):
        self.assertNotEqual([], self.ana.sync(trades=[trade(self.luis, gives={"OP01-016": 1})])["rejected"])

        self.assertEqual([], self.sent())

    def test_restored_trades_notify_nobody(self):
        accepted = self.friends_with_a_trade()
        self.ana.ask_undo(accepted)
        pending = self.record()
        self.sent()

        both = f"('{accepted['id']}', '{pending['id']}')"
        sql(f"create temporary table kept as select * from public.trades where id in {both};"
            f"delete from public.trades where id in {both};"
            "insert into public.trades select * from kept;"
            f"update public.trades set state = 'Accepted' where id = '{pending['id']}';")

        self.assertEqual([], self.sent())

    def test_a_push_that_cannot_leave_blocks_no_trade(self):
        make_friends(self.ana, self.luis)
        self.set_secrets(push_url="nowhere", push_secret="x")

        sent = self.record()
        self.assertTrue(self.luis.accept(sent))
        self.assertTrue(self.ana.ask_undo(sent))

        self.assertEqual([("Accepted", "AskedByFriend")], [(row["state"], row["undo"]) for row in self.luis.trades()])

    def test_a_request_to_join_notifies_the_owner_and_the_admins_once(self):
        shop, eva = self.ana.create_community("Shop"), named_player("Eva")
        join(self.ana, shop, self.luis, eva)
        eva.register("the phone of a member")
        self.ana.set_admin(shop, self.luis)
        dani = named_player("Dani")
        self.sent()

        for _ in range(2):
            self.forget_notified()
            dani.ask_to_join(shop)

        self.assertCountEqual(
            [("JoinRequested", "Dani", {self.phones[player]: "now"}) for player in (self.ana, self.luis)], self.sent(),
        )
        self.assertEqual(([shop["id"]] * 2, ["Shop"] * 2), (self.ids, self.named_communities))

    def test_a_request_to_join_that_is_sent_again_notifies_each_of_those_who_run_the_community_once(self):
        shop, dani = self.ana.create_community("Shop"), named_player("Dani")
        join(self.ana, shop, self.luis)
        self.ana.set_admin(shop, self.luis)
        self.sent()

        dani.ask_to_join(shop)
        dani.ok("cancel_join_request_v2", community=shop["id"])
        dani.ask_to_join(shop)

        self.assertCountEqual(
            [("JoinRequested", "Dani", {self.phones[player]: "now"}) for player in (self.ana, self.luis)], self.sent(),
        )

    def test_being_accepted_in_a_community_notifies_whoever_asked_and_not_who_accepted(self):
        shop = self.ana.create_community("Shop")
        self.luis.ask_to_join(shop)
        self.sent()

        for _ in range(2):
            self.ana.answer_join(shop, self.luis)

        self.assertEqual([("JoinAccepted", None, {self.phones[self.luis]: "now"})], self.sent())
        self.assertEqual(([shop["id"]], ["Shop"]), (self.ids, self.named_communities))

    def test_nothing_else_in_a_community_notifies_anybody(self):
        shop = self.ana.create_community("Shop")
        for answer in (lambda: self.ana.answer_join(shop, self.luis, False),
                       lambda: self.luis.ok("cancel_join_request_v2", community=shop["id"])):
            self.luis.ask_to_join(shop)
            self.sent()
            answer()
            self.assertEqual([], self.sent())
        join(self.ana, shop, self.luis)
        self.sent()

        self.ana.set_admin(shop, self.luis)
        # Luis becomes the Owner.
        self.ana.leave(shop)
        self.luis.rename(shop, "Club")
        self.luis.delete_community(shop)

        self.assertEqual([], self.sent())

    def test_a_request_to_join_does_not_notify_whoever_is_blocked(self):
        shop, eva = self.ana.create_community("Shop"), named_player("Eva")
        join(self.ana, shop, self.luis)
        self.ana.set_admin(shop, self.luis)
        self.luis.block(eva)
        self.sent()

        eva.ask_to_join(shop)

        self.assertEqual([("JoinRequested", "Eva", {self.phones[self.ana]: "now"})], self.sent())

    def test_a_restored_community_notifies_nobody(self):
        shop = self.ana.create_community("Shop")
        sql(f"""
            insert into public.join_requests (community, player) values ('{shop["id"]}', '{self.luis.id}');
            insert into public.community_members (community, player) values ('{shop["id"]}', '{self.luis.id}');
        """)

        self.assertEqual([], self.sent())

    def test_a_push_that_cannot_leave_blocks_nobody_from_joining(self):
        self.set_secrets(push_url="nowhere", push_secret="x")
        shop = self.ana.create_community("Shop")

        join(self.ana, shop, self.luis)

        self.assertIn("Shop", self.luis.communities())

    def set_maintainer(self, account):
        sql("delete from vault.secrets where name = 'maintainer';"
            + (f"select vault.create_secret('{account}', 'maintainer');" if account else ""))

    def test_a_report_notifies_only_the_maintainer_and_names_nobody(self):
        maintainer = named_player("Dani")
        maintainer.register("the maintainer's phone")
        self.addCleanup(self.set_maintainer, None)
        self.set_maintainer(maintainer.id)
        # Which has nothing to do with it.
        self.ana.block(maintainer)

        for _ in range(2):
            self.ana.report(self.luis, "Harassment", "He insults me")
        self.assertEqual([("Report", None, {"the maintainer's phone": "now"})], self.sent())
        shop = self.luis.create_community("Shop")
        self.ana.report_community(shop)
        self.assertEqual([("Report", None, {"the maintainer's phone": "now"})], self.sent())

        sql(f"select public.close_report(id, true) from public.reports where reporter = '{self.ana.id}'")
        sql(f"insert into public.reports (reported, name, reason) values ('{self.luis.id}', 'Luis', 'Cheating')")
        self.assertEqual([], self.sent())

    def test_a_report_arrives_without_a_maintainer_to_notify(self):
        self.addCleanup(self.set_maintainer, None)
        for account in (None, "nobody", str(uuid.uuid4())):
            with self.subTest(account=account):
                self.set_maintainer(account)
                self.assertEqual("Done", named_player("Eva").report(self.luis))
        self.assertEqual([], self.sent())

    def test_a_phone_goes_with_its_account(self):
        sql(f"delete from auth.users where id = '{self.luis.id}'")

        self.assertEqual("0", sql(f"select count(*) from public.phones where fid = '{self.phones[self.luis]}'"))


class LimitsTest(TradesCase):
    """What one player can store and send, on top of the Trades of `TradesCase`."""

    def sync_status(self, changes=(), decks=(), marks=()):
        return self.ana.call(
            "sync_account_v2", new_changes=list(changes), new_decks=list(decks), new_trades=[], new_marks=list(marks), since=0,
            joining=False,
        )[0]

    def stored(self):
        """How many rows and bytes Ana has, and her version."""
        mine = f"where player = '{self.ana.id}'"
        return sql(
            f"select (select count(*) from public.owned {mine}), (select count(*) from public.kept {mine}),"
            f" (select count(*) from public.collection_changes {mine}), (select count(*) from public.decks {mine}),"
            f" (select version from public.players where id = '{self.ana.id}')"
        )

    def fill_owned(self, rows):
        """Adds rows until Ana has that many."""
        sql(
            "insert into public.owned (player, language, printing, quantity, version)"
            f" select '{self.ana.id}', 'en', 'X' || n, 1, 1 from generate_series(1,"
            f" {rows} - (select count(*) from public.owned where player = '{self.ana.id}')) as n"
        )

    def assert_full(self, **more):
        """Sending `more` fails and saves nothing, and Ana still downloads."""
        before = self.stored()
        self.assertEqual(400, self.sync_status(**more))
        self.assertEqual(before, self.stored())
        self.assertEqual(200, self.sync_status())

    def test_a_quantity_stops_at_10000(self):
        for copies in (20000, 2147483647, 2147483647):
            self.ana.sync(change("OP01-016", copies))
            self.assertEqual(10000, self.ana.collection()["OP01-016"])
        self.ana.sync(change("OP01-016", -1))
        self.assertEqual(9999, self.ana.collection()["OP01-016"])

    def test_the_fullest_card_stops_neither_friends_nor_members(self):
        store_copy_limits(**SparesTest.LIMITS)
        self.ana.sync(
            change("OP01-016", 2147483647), change("OP01-016_p1", 2147483647),
            decks=[deck("Zoro", str(uuid.uuid4()))],
        )

        downloaded = self.luis.friend_collections()["Ana"]
        self.assertEqual([{"card": "OP01-016", "canGive": 19996}], downloaded["inDecks"])

        member = named_player("Eva")
        join(self.ana, self.ana.create_community("Shop"), member)
        spares = member.spares()[self.ana.id]["spares"]
        self.assertEqual({(19996, 10000)}, {(row["offered"], row["most"]) for row in spares})

    def test_no_more_than_30000_printings_owned(self):
        self.fill_owned(29999)
        self.assertEqual(200, self.sync_status([change("OP01-025", 1)]))

        self.assert_full(changes=[change("OP01-001", 1)])

    def test_no_more_than_30000_kept_marks(self):
        sql(
            "insert into public.kept (player, language, printing, is_kept, version)"
            f" select '{self.ana.id}', 'en', 'X' || n, true, 1 from generate_series(1, 29999) as n"
        )
        self.assertEqual(200, self.sync_status(marks=[mark("OP01-016", True)]))

        self.assert_full(marks=[mark("OP01-025", True)])

    def test_no_more_than_200000_changes(self):
        # One was counted before.
        sql(
            "insert into public.collection_changes (player, id)"
            f" select '{self.ana.id}', gen_random_uuid() from generate_series(1, 199998)"
        )
        self.assertEqual(200, self.sync_status([change("OP01-016", 1)]))

        self.assert_full(changes=[change("OP01-016", 1)])

    def test_no_more_than_5000000_bytes_of_decks(self):
        # Each takes 100000 bytes, the most that one can.
        sql(
            "insert into public.decks (player, id, content, version)"
            f" select '{self.ana.id}', gen_random_uuid(), jsonb_build_object('name', repeat('a', 99988)), 1"
            " from generate_series(1, 50)"
        )
        self.assertEqual(200, self.sync_status([change("OP01-016", 1)]))

        self.assert_full(decks=[deck("Zoro", str(uuid.uuid4()))])

    def test_a_trade_with_more_than_1000_rows_is_rejected_and_the_rest_is_saved(self):
        most = trade(self.luis, gives={f"X{n}": 1 for n in range(1000)})
        more = trade(self.luis, gives={f"X{n}": 1 for n in range(1001)})

        answer = self.ana.sync(change("OP01-001", 1), trades=[most, more])

        self.assertEqual([more["id"]], answer["rejected"])
        self.assertEqual([most["id"]], [row["id"] for row in answer["trades"]])
        self.assertEqual(1, self.ana.collection()["OP01-001"])
        # It is Luis's turn.
        status, body = self.luis.call("change_trade_v2", trade=most["id"], seen=1, new_copies=more["copies"])
        self.assertEqual((400, "A Trade has more rows of Copies than the limit"), (status, body["message"]))
        self.assertEqual(1000, len(self.ana.trades()[0]["copies"]))

    def test_no_more_than_50_pending_trades_with_a_friend(self):
        sent = [trade(self.luis, gives={"OP01-016": 1}) for _ in range(51)]
        self.record(*sent[:50])

        self.assertEqual([sent[50]["id"]], self.ana.sync(trades=[sent[50]])["rejected"])
        # Recorded before, so sending it again is no new one.
        self.record(sent[0])
        self.assertEqual(50, len(self.ana.trades()))

    def test_no_more_than_50000_rows_in_all_the_trades_of_a_player(self):
        first = trade(self.luis, gives={"OP01-016": 1})
        self.record(first)
        # 49 more of 1000 rows, declined so that they are not pending: 49001 rows.
        sql(
            "create temporary table added on commit drop as select (jsonb_populate_record(t, jsonb_build_object("
            "'id', gen_random_uuid(), 'state', 'Declined'))).* from public.trades as t, generate_series(1, 49)"
            f" where t.id = '{first['id']}';"
            "insert into public.trades select * from added;"
            "insert into public.trade_copies (trade, is_given, language, printing, quantity)"
            " select id, true, 'en', 'X' || n, 1 from added, generate_series(1, 1000) as n"
        )
        fits = trade(self.luis, gives={f"X{n}": 1 for n in range(999)})
        over = trade(self.luis, gives={"OP01-016": 1})

        self.assertEqual([over["id"]], self.ana.sync(trades=[fits, over])["rejected"])

    def test_accepting_a_trade_over_a_limit_changes_neither_collection(self):
        sent = trade(self.ana, gives={"OP01-025": 1})
        self.assertEqual([], self.luis.sync(trades=[sent])["rejected"])
        self.fill_owned(30000)
        before = (self.stored(), self.luis.collection())

        status, body = self.ana.call("answer_trade_v2", trade=sent["id"], seen=1, accepting=True)

        self.assertEqual((400, "The player stores more than the limit"), (status, body["message"]))
        self.assertEqual(before, (self.stored(), self.luis.collection()))
        self.assertEqual(["Pending"], [row["state"] for row in self.luis.trades()])

    def test_a_trade_takes_no_longer_text_than_a_collection(self):
        status, body = self.ana.call(
            "sync_account_v2", new_changes=[], new_decks=[], new_trades=[trade(self.luis, gives={"X" * 41: 1})], since=0,
            joining=False,
        )

        self.assertEqual((400, "23514"), (status, body["code"]))


class SuspensionAfterDeletingTest(unittest.TestCase):
    """Ana signs in with Google, the maintainer suspends her, and she deletes the account."""

    def setUp(self):
        sql("delete from public.deleted_suspensions; delete from vault.secrets where name = 'suspension_key';"
            "select vault.create_secret('a key for the tests', 'suspension_key');")
        self.google = str(uuid.uuid4())

    def tearDown(self):
        sql("delete from vault.secrets where name = 'suspension_key'")

    def sign_in(self, has_accepted=True):
        """The Google identity is there before anything creates the player."""
        player = new_player(has_accepted=False)
        sql(f"""insert into auth.identities (provider_id, user_id, identity_data, provider, created_at, updated_at)
            values ('{self.google}', '{player.id}', '{{"sub": "{self.google}"}}', 'google', now(), now())""")
        if has_accepted:
            player.accept_terms()
        return player

    def delete_suspended(self, reason="Insults"):
        ana = self.sign_in()
        ana.sync()
        suspend(ana, reason)
        self.assertEqual(204, ana.call("delete_account_v2")[0])

    def kept(self):
        return sql("select encode(code, 'hex') || ' ' || reason from public.deleted_suspensions")

    def test_only_a_hash_and_the_reason_are_kept_and_they_return(self):
        self.delete_suspended()

        code = hmac.new(b"a key for the tests", self.google.encode(), "sha256").hexdigest()
        self.assertEqual(f"{code} Insults", self.kept())
        again = self.sign_in()
        self.assertEqual("Insults", again.sync()["suspension"])
        self.assertEqual("", self.kept())
        # And another year starts if they delete it again.
        self.assertEqual(204, again.call("delete_account_v2")[0])
        self.assertEqual("Insults", self.sign_in().sync()["suspension"])

    def test_it_returns_before_they_can_do_anything_and_lifting_it_leaves_nothing(self):
        self.delete_suspended()

        again = self.sign_in(has_accepted=False)
        again.accept_terms()

        self.assertEqual("Insults", sql(f"select suspension from public.players where id = '{again.id}'"))
        lift(again)
        self.assertEqual(204, again.call("delete_account_v2")[0])
        self.assertIsNone(self.sign_in().sync()["suspension"])

    def test_after_a_year_it_is_over(self):
        self.delete_suspended()
        sql("update public.deleted_suspensions set deleted = now() - interval '1 year 1 day'")

        self.assertIsNone(self.sign_in().sync()["suspension"])
        with open(os.path.join(os.path.dirname(__file__), "daily.sql")) as daily:
            sql(daily.read())
        self.assertEqual("", self.kept())

    def test_nothing_is_kept_of_who_is_not_suspended(self):
        ana = self.sign_in()
        ana.sync()

        self.assertEqual(204, ana.call("delete_account_v2")[0])

        self.assertEqual("", self.kept())

    def test_without_the_key_the_account_is_deleted_and_nothing_is_kept(self):
        sql("delete from vault.secrets where name = 'suspension_key'")

        self.delete_suspended()

        self.assertEqual("", self.kept())


class LimitRequestsTest(unittest.TestCase):
    """How much each player can ask of the server."""

    def setUp(self):
        self.ana = self.player()

    def player(self, taken=()):
        """A named player whose bucket is none of `taken`, and is emptied afterwards: others can get it."""
        while self.bucket(player := named_player("Ana")) in taken:
            pass
        self.addCleanup(self.empty, player)
        return player

    def bucket(self, player):
        return sql(f"select 'limits.bucket_' || (hashtextextended('{player.id}', 0) & 511)")

    def empty(self, player):
        sql(f"select setval('{self.bucket(player)}', 1)")

    def owed(self, player):
        """The milliseconds that the player is ahead of now."""
        return int(sql(f"select last_value - (extract(epoch from now()) * 1000)::bigint from {self.bucket(player)}"))

    def fill(self, player):
        sql(f"select setval('{self.bucket(player)}', (extract(epoch from now()) * 1000)::bigint + 120000)")

    def fail(self, player):
        """A call that is refused and saves nothing."""
        return player.call("change_name_v2", new_name="a" * 99)

    def sync_status(self, decks=(), trades=()):
        return self.ana.call(
            "sync_account_v2", new_changes=[], new_decks=list(decks), new_trades=list(trades), new_marks=[], since=0,
            joining=False,
        )[0]

    def test_too_many_failing_calls_are_refused_for_a_while(self):
        luis = self.player(taken=[self.bucket(self.ana)])

        for _ in range(500):
            status, body = self.fail(self.ana)
            if status == 429:
                break
            self.assertEqual(400, status, body)

        self.assertEqual((429, "PT429", "Too many requests"), (status, body["code"], body["message"]))
        self.assertEqual(400, self.fail(luis)[0])
        self.fill(self.ana)
        owed = self.owed(self.ana)
        self.assertEqual(429, self.fail(self.ana)[0])
        # A refused call is not charged.
        self.assertLessEqual(self.owed(self.ana), owed)
        self.empty(self.ana)
        self.assertEqual(400, self.fail(self.ana)[0])

    def test_a_big_sync_gets_in_and_leaves_the_player_waiting(self):
        # To someone who is no Friend, so it is rejected and nothing of it is stored. 7 MB are 70 seconds.
        big = trade(Player(id=str(uuid.uuid4())), gives={"X" * 7_000_000: 1})

        self.assertEqual(200, self.sync_status(trades=[big]))

        self.assertEqual(429, self.sync_status())

    def test_a_big_sync_that_fails_counts_too(self):
        self.assertEqual(400, self.sync_status(decks=[deck("a" * 7_000_000, str(uuid.uuid4()))]))

        self.assertEqual(429, self.sync_status())

    def test_the_cards_on_the_way_that_are_sent_count_too(self):
        self.ana.sync(on_the_way=[change("X" * 7_000_000, 1)])

        self.assertEqual(429, self.sync_status())

    def test_what_only_reads_and_what_needs_no_account_still_answer(self):
        self.fill(self.ana)
        self.assertEqual(429, self.fail(self.ana)[0])

        self.assertEqual(200, self.ana.call("get_communities_v2")[0])
        self.assertEqual(200, Player().call("get_notices")[0])
        self.assertEqual(200, Player().call("get_prices_v2", cards=["OP01-016"])[0])

    def test_the_versions_from_before_count_too(self):
        self.empty(self.ana)

        self.ana.old_sync(change("OP01-016", 1))

        self.assertGreater(self.owed(self.ana), 0)
        self.fill(self.ana)
        status, _ = self.ana.call("sync_collection", new_changes=[], since=0, joining=False, new_decks=[], new_trades=[])
        self.assertEqual(429, status)


class NamesTest(unittest.TestCase):
    REAL = (
        "Ana", "José Muñoz", "Zoë O'Brien-Ñíguez", "Jose\u0301", "山田　太郎", "さくら", "葛\U000E0100城", "محمد علي", "علی\u200cرضا",
        "ශ්\u200dරී", "👩\u200d👩\u200d👧\u200d👦", "👨🏽\u200d🚀", "🏃\u200d♀\ufe0f\u200d➡\ufe0f", "🏳\ufe0f\u200d🌈", "❤\ufe0f\u200d🔥",
        "🙂\u200d↔\ufe0f", "🇪🇸 Lu 1️⃣", "🏴\U000E0067\U000E0062\U000E0073\U000E0063\U000E0074\U000E007F",
    )
    REFUSED = (
        "\ue000", "\ufffc", "\uffff", "\U0001d159", "\U00016fe4", "\U000f0000", "\u200b", "\u00a0", "Ana\u00a0Ruiz", "\tAna", "Ana\nRuiz", "Ana\u202e", "Mazzo\u200d", "Ma\u200dzzo",
        "Ma\u200czzo", "\u200d👩", "👩\u200d", "👩\u200dA", "\u3164", "\u2800", "\u3000", "Ana\u3000", "\ufe0f", "A\u00adna",
        "A\ufeff", "A\u2066", "A\U000E0041", "🏴\U000E0067", "A\u034f", "A\x7f",
    )

    def setUp(self):
        self.ana = named_player("Ana")

    def test_real_names_are_accepted(self):
        for name in self.REAL:
            with self.subTest(name=ascii(name)):
                self.assertEqual(204, self.ana.call("change_name_v2", new_name=name)[0])
                self.assertEqual(name, self.ana.sync()["name"])

    def test_names_that_could_pass_for_empty_or_for_another_are_refused(self):
        shop = self.ana.create_community("Shop")
        for name in self.REFUSED:
            with self.subTest(name=ascii(name)):
                self.assertEqual(422, self.ana.call("change_name_v2", new_name=name)[0])
                self.assertEqual(422, self.ana.call("create_community_v2", new_id=str(uuid.uuid4()), new_name=name)[0])
                self.assertEqual(422, self.ana.call("rename_community_v2", community=shop["id"], new_name=name)[0])
        self.assertEqual("Ana", self.ana.sync()["name"])
        self.assertEqual(["Shop"], list(self.ana.communities()))

    def test_whoever_has_such_a_name_from_before_goes_on(self):
        sql(f"update public.players set name = E'Ana\\u200B' where id = '{self.ana.id}';")

        self.assertEqual("Ana\u200b", self.ana.sync(change("OP01-001", 1))["name"])
        shop = self.ana.create_community("Shop")
        sql(f"update public.communities set name = E'Shop\\u200B' where id = '{shop['id']}';")
        self.assertEqual(["Shop\u200b"], list(self.ana.communities()))
        self.assertEqual(204, self.ana.call("change_name_v2", new_name="Ana")[0])


class AccessTest(unittest.TestCase):
    """No other player, and nobody without an account, reads or changes a Collection or a Deck. A Friend neither, except to
    read the Collection, which has its own function."""

    def setUp(self):
        self.ana = new_player()
        self.ana.call("change_name_v2", new_name="Ana")
        self.change = change("OP01-016", 2)
        self.deck = deck("Zoro", str(uuid.uuid4()))
        self.ana.sync(self.change, decks=[self.deck])
        friend = named_player("Luis")
        make_friends(self.ana, friend)
        self.others = {"another player": new_player(), "a Friend": friend, "nobody": Player()}

    def tearDown(self):
        self.assertEqual({"OP01-016": 2}, self.ana.collection())
        self.assertEqual({self.deck["deck"]: "Zoro"}, self.ana.decks())
        self.assertEqual("Ana", self.ana.sync()["name"])

    def test_the_tables_are_closed(self):
        rows = {
            "players": {"id": self.ana.id, "name": "Eve"},
            "owned": {"player": self.ana.id, "language": "en", "printing": "OP01-016", "quantity": 9, "version": 9},
            "collection_changes": {"player": self.ana.id, "id": str(uuid.uuid4())},
            "decks": {"player": self.ana.id, "id": self.deck["deck"], "content": None, "version": 9},
            "kept": {"player": self.ana.id, "language": "en", "printing": "OP01-016", "is_kept": True, "version": 9},
            "on_the_way": {"player": self.ana.id, "language": "en", "printing": "OP01-016", "quantity": 9, "version": 9},
            "on_the_way_changes": {"player": self.ana.id, "id": str(uuid.uuid4())},
            "deleted_suspensions": {"code": "\\x00", "reason": "Eve"},
            "prices": {"card": "OP01-016", "cents": 1, "day": "2026-12-23"},
            "friend_requests": {"sender": self.ana.id, "receiver": self.others["another player"].id},
            "trades": {"id": str(uuid.uuid4()), "recorder": self.ana.id, "friend": self.others["a Friend"].id},
            "trade_copies": {"trade": str(uuid.uuid4()), "is_given": True, "language": "en", "printing": "OP01-016", "quantity": 1},
            "blocks": {"player": self.ana.id, "blocked": self.others["another player"].id},
            "communities": {"id": str(uuid.uuid4()), "name": "Shop"},
            "community_members": {"community": str(uuid.uuid4()), "player": self.ana.id},
            "join_requests": {"community": str(uuid.uuid4()), "player": self.ana.id},
            "copy_limits": {"card": "OP01-016", "copy_limit": 1},

            "reports": {"reported": self.ana.id, "name": "Ana", "reason": "Cheating"},
            "phones": {"fid": "phone", "player": self.ana.id, "sign_in": "now"},
            "failed_tries": {"player": self.ana.id, "tries": 0},
            "notices": {"ends": "2126-12-23", "es": "Hola", "en": "Hello"},
            "notified": {"sender": self.ana.id, "receiver": self.ana.id, "kind": "Report", "sent": "2026-12-23"},
            "latest_version": {"id": 0, "version": "9.0.0"},
        }
        # Not even Ana: only the functions touch them.
        for who, player in {**self.others, "Ana": self.ana}.items():
            for table, row in rows.items():
                path, everything = f"/rest/v1/{table}", f"/rest/v1/{table}?{next(iter(row))}=eq.{next(iter(row.values()))}"
                for method, target, body in (
                    ("GET", path, None), ("POST", path, row), ("PATCH", everything, row), ("DELETE", everything, None),
                ):
                    with self.subTest(who=who, table=table, method=method):
                        status, answer = request(method, target, body, token=player.token)
                        self.assertIn(status, (401, 403), answer)
                        self.assertEqual("42501", answer["code"])

    def test_without_an_account_the_functions_are_closed(self):
        nobody = self.others["nobody"]
        for function, parameters in {
            "sync_collection": {"new_changes": [change("OP01-016", 1)], "since": 0, "joining": False},
            "sync_account_v2": {"new_changes": [change("OP01-016", 1)], "since": 0, "joining": False, "new_decks": [], "new_trades": [], "new_marks": []},
            "propose_trade_v2": {"new_trade": trade(self.ana, gives={"OP01-016": 1})},
            "answer_trade_v2": {"trade": str(uuid.uuid4()), "seen": 1, "accepting": True},
            "change_trade_v2": {"trade": str(uuid.uuid4()), "seen": 1, "new_copies": trade(self.ana, gives={"OP01-016": 1})["copies"]},
            "agree_trade_v2": {"trade": str(uuid.uuid4()), "seen": 1},
            "check_trade_v2": {"trade": str(uuid.uuid4()), "seen": 1},
            "remove_trade_v2": {"trade": str(uuid.uuid4()), "seen": 1, "declined": False},
            "request_undo_v2": {"trade": str(uuid.uuid4())},
            "withdraw_undo_v2": {"trade": str(uuid.uuid4())},
            "answer_undo_v2": {"trade": str(uuid.uuid4()), "accepting": True},
            "delete_undone_trade_v2": {"trade": str(uuid.uuid4())},
            "change_name_v2": {"new_name": "Eve"},
            "get_friends_v2": {},
            "get_friend_collections_v2": {"versions": {}},
            "find_player": {"typed_code": self.ana.code()},
            "find_code_owner_v2": {"typed_code": self.ana.code()},
            "request_friend_v2": {"typed_code": self.ana.code()},
            "request_member_v2": {"other": self.ana.id},
            "accept_request_v2": {"sender": self.ana.id},
            "decline_request_v2": {"sender": self.ana.id},
            "cancel_request_v2": {"receiver": self.ana.id},
            "end_friendship_v2": {"friend": self.ana.id},
            "block_player_v2": {"other": self.ana.id},
            "unblock_player_v2": {"other": self.ana.id},
            "report_player_v2": {"other": self.ana.id, "reason": "Cheating", "explanation": ""},
            "report_community_v2": {"community": str(uuid.uuid4()), "reason": "OffensiveName", "explanation": ""},
            "get_report_outcomes_v2": {},
            "see_report_outcomes_v2": {"ids": []},
            "replace_code_v2": {},
            "get_communities_v2": {},
            "get_spares_v2": {"versions": {}},
            "find_community_v2": {"typed_code": NO_COMMUNITYS_CODE},
            "create_community_v2": {"new_id": str(uuid.uuid4()), "new_name": "Shop"},
            "ask_to_join_v2": {"typed_code": NO_COMMUNITYS_CODE},
            "cancel_join_request_v2": {"community": str(uuid.uuid4())},
            "answer_join_request_v2": {"community": str(uuid.uuid4()), "other": self.ana.id, "accepting": True},
            "leave_community_v2": {"community": str(uuid.uuid4())},
            "expel_member_v2": {"community": str(uuid.uuid4()), "other": self.ana.id},
            "set_admin_v2": {"community": str(uuid.uuid4()), "other": self.ana.id, "is_admin": True},
            "rename_community_v2": {"community": str(uuid.uuid4()), "new_name": "Club"},
            "replace_community_code_v2": {"community": str(uuid.uuid4())},
            "delete_community_v2": {"community": str(uuid.uuid4())},
            "register_phone_v2": {"fid": "phone", "sign_in": "now"},
            "remove_phone_v2": {"sign_in": "now"},
            "delete_account_v2": {},
            "missing_terms_v2": {},
            "accept_terms_v2": {"seen": 1},
            # Those that the versions before 1.1.0 still use.
            "sync_account": {"new_changes": [change("OP01-016", 1)], "since": 0, "joining": False, "new_decks": [], "new_trades": []},
            "get_friends": {},
            "get_friend_collections": {"versions": {}},
            "find_code_owner": {"typed_code": self.ana.code()},
            "replace_code": {},
            "register_phone": {"fid": "phone", "sign_in": "now"},
            "remove_phone": {"sign_in": "now"},
            "delete_account": {},
        }.items():
            with self.subTest(function=function):
                status, answer = nobody.call(function, **parameters)
                self.assertEqual((401, "42501"), (status, answer["code"]))

    def test_nobody_can_make_codes(self):
        for player in self.others.values():
            self.assertIn(player.call("new_code")[0], (401, 403))

    def test_nobody_can_send_a_notification_directly(self):
        for player in self.others.values():
            self.assertIn(player.call("notify_player", receiver=self.ana.id, kind="RequestReceived", extra={})[0], (401, 403))
            self.assertIn(player.call("send_push", receiver=self.ana.id, body={"kind": "Report"})[0], (401, 403))

    def test_nobody_can_change_the_state_of_a_trade_directly(self):
        for player in self.others.values():
            for function, parameters in {
                "set_trade_state": {"new_state": "Accepted"}, "set_undo_request": {"asker": self.ana.id, "declined": False},
                "undo_trade": {}, "lock_accepted_trade": {},
            }.items():
                status, _ = player.call(function, trade=str(uuid.uuid4()), **parameters)
                self.assertIn(status, (401, 403))

    def test_nobody_can_change_a_collection_directly(self):
        for player in self.others.values():
            status, _ = player.call(
                "change_owned", owner=self.ana.id, its_language="en", its_printing="OP01-016", copies=1, new_version=9,
            )
            self.assertIn(status, (401, 403))

    def test_nobody_can_use_a_part_of_a_function_directly(self):
        ana, trade_of_ana = self.ana.id, trade(self.ana, gives={"OP01-016": 1})
        for player in self.others.values():
            for function, parameters in {
                "refuses_to_join": {"who": ana, "new_changes": [], "new_decks": [], "new_on_the_way": []},
                "store_on_the_way": {"new_changes": [change("OP01-016", 1)], "new_version": 9, "new_copies": []},
                "on_the_way_since": {"who": ana, "since": 0},
                "record_trade": {"new_trade": trade_of_ana, "new_version": 9, "proposed": True},
                "keep_limits": {"who": ana},
                "can_be_asked": {"giver": ana, "asked": [], "whole": []},
                "has_turn": {"trade": {}, "who": ana},
                "count_changes": {"new_changes": [self.change], "new_version": 9},
                "store_decks": {"new_decks": [self.deck], "new_version": 9},
                "store_marks": {"new_marks": [mark("OP01-016", True)], "new_version": 9},
                "owned_since": {"who": ana, "since": 0},
                "kept_since": {"who": ana, "since": 0},
                "in_decks": {"who": ana},
                "decks_since": {"who": ana, "since": 0},
                "trades_since": {"who": ana, "since": 0},
                "removed_since": {"who": ana, "since": 0},
                "end_waiting_trades": {"other": ana},
                "can_see": {"other": ana},
                "can_trade": {"other": ana},
                "are_related": {"one": ana, "other": player.id or ana},
                "is_suspended": {"who": ana},
                "can_see_other": {"trade": {}},
                "resend_trades": {"who": ana},
                "new_community_code": {},
                "community_with_code": {"typed_code": NO_COMMUNITYS_CODE},
                "has_room_for_community": {},
                "runs_community": {"community": str(uuid.uuid4())},
                "sees_member": {"community": str(uuid.uuid4()), "other": ana},
                "next_owner": {"community": str(uuid.uuid4())},
                "is_owner_of": {"community": str(uuid.uuid4()), "who": ana},
                "suspension_code": {"who": ana},
                "keep_suspension": {"who": ana},
                "take_out": {"community": str(uuid.uuid4()), "who": ana},
                "spares_of": {"who": ana},
                "store_copy_limits": {"limits": {"OP01-016": 1}},
                "check_name": {"new_name": "Ana"},

                "close_report": {"report": 1, "took_action": True},
                "remove_name": {"player": ana},
                "suspend_player": {"player": ana, "reason": "Insults"},
                "lift_suspension": {"player": ana},
                "remove_community_name": {"community": str(uuid.uuid4())},
                "close_community": {"community": str(uuid.uuid4())},
                "pass_on_role": {"community": str(uuid.uuid4())},
                "store_report": {"other": ana, "its_community": None, "its_name": "Ana", "reason": "Cheating", "explanation": ""},
                "only_keys": {"rows": [], "keys": []},
                "limit_tries": {"is_found": False},
                "player_with_code": {"typed_code": self.ana.code()},
                "required_terms": {},
                "require_terms": {},
            }.items():
                with self.subTest(function=function):
                    status, answer = player.call(function, **parameters)
                    self.assertEqual("42501", answer["code"], answer)

    def test_another_player_only_reaches_their_own_collection(self):
        for who, name in (("another player", None), ("a Friend", "Luis")):
            with self.subTest(who=who):
                player = self.others[who]

                # Even with an id that Ana used, which must neither fail nor say that it exists.
                answer = player.sync({**self.change, "change": -1}, change("OP01-025", 1))

                self.assertEqual({"OP01-025": 1}, player.collection())
                self.assertEqual([], answer["decks"])

                # With the id of Ana's Deck they get one of their own.
                player.sync(decks=[deck("Eve", self.deck["deck"], change=self.deck["id"])])

                self.assertEqual({self.deck["deck"]: "Eve"}, player.decks())
                self.assertEqual(name, answer["name"])


if __name__ == "__main__":
    unittest.main()
