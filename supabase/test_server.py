"""The server seam: several players call the real functions and access rules of a local Supabase.

Start it first with `npx supabase@3.8.0 start`.
"""

import json
import subprocess
import unittest
import urllib.error
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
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


def deck(name, id, change=None):
    """A version of the Deck with that `id`. Without a name, its deletion."""
    content = name and {"name": name, "format": "Standard", "cards": [{"section": "Main", "card": "OP01-016", "quantity": 4}]}
    return {"id": change or str(uuid.uuid4()), "deck": id, "content": content}


def trade(friend, gives=None, gets=None, id=None, recorded=None, told_apart=()):
    """A Trade with that `friend`, as the app sends it: the Trade and the changes to the recorder's own Collection."""
    id = id or str(uuid.uuid4())
    recorded = recorded or datetime.now(timezone.utc) - timedelta(hours=1)
    changes = [change(printing, -copies) for printing, copies in (gives or {}).items()]
    changes += [change(printing, copies) for printing, copies in (gets or {}).items()]
    sent = {"id": id, "friend": friend.id, "date": int(recorded.timestamp() * 1000), "toldApart": list(told_apart)}
    return sent, [{**row, "trade": id} for row in changes]


def undo(sent):
    """The changes that undo a Trade made by the function above. The server decides how many Copies move."""
    return [{**row, "id": str(uuid.uuid4()), "change": 0, "isUndo": True} for row in sent[1]]


class Player:
    """Someone with an account, or without one if there is no token."""

    def __init__(self, token=None, id=None):
        self.token = token
        self.id = id

    def call(self, function, **parameters):
        return request("POST", f"/rest/v1/rpc/{function}", parameters, token=self.token)

    def sync(self, *changes, decks=(), trades=(), since=0, joining=False):
        status, body = self.call(
            "sync_collection", new_changes=list(changes), new_decks=list(decks), new_trades=list(trades), since=since,
            joining=joining,
        )
        assert status == 200, body
        return body

    def record(self, *trades, since=0):
        """Sends each of the `trades`, made by the function of that name."""
        return self.sync(*(row for _, changes in trades for row in changes), trades=[sent for sent, _ in trades], since=since)

    def trades(self):
        return self.sync()["trades"]

    def collection(self):
        return {row["printing"]: row["quantity"] for row in self.sync()["owned"] if row["quantity"]}

    def decks(self):
        return {row["deck"]: row["content"]["name"] for row in self.sync()["decks"] if row["content"]}

    def friends(self):
        """The names in each part of what the player sees."""
        status, body = self.call("get_friends")
        assert status == 200, body
        return {part: [row["name"] for row in body[part]] for part in ("friends", "received", "sent")}

    def code(self):
        return self.call("get_friends")[1]["code"]

    def friend_collections(self, **versions):
        """What the player downloads of each Friend, by name, having the `versions` by id."""
        status, body = self.call("get_friend_collections", versions=versions)
        assert status == 200, body
        return {friend["name"]: friend for friend in body}


def named_player(name):
    player = new_player()
    assert player.call("change_name", new_name=name)[0] == 204
    return player


def make_friends(one, other):
    one.call("request_friend", typed_code=other.code())
    other.call("request_friend", typed_code=one.code())


def new_player():
    email, password = f"{uuid.uuid4()}@example.com", str(uuid.uuid4())
    status, user = request("POST", "/auth/v1/signup", {
        "email": email, "password": password, "data": {"full_name": "Google Name", "avatar_url": "https://example.com/me.png"},
    })
    assert status == 200, user
    return Player(user["access_token"], user["user"]["id"])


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

        self.assertEqual(204, self.ana.call("change_name", new_name="  Ana ")[0])
        self.assertEqual("Ana", self.ana.sync()["name"])

        for name in ("  ", "a" * 41):
            self.assertEqual(400, self.ana.call("change_name", new_name=name)[0])
        self.assertEqual("Ana", self.ana.sync()["name"])

    def test_the_name_can_be_chosen_before_the_first_sync(self):
        self.assertEqual(204, self.ana.call("change_name", new_name="Ana")[0])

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


class FriendsTest(unittest.TestCase):
    def setUp(self):
        self.ana, self.luis = named_player("Ana"), named_player("Luis")

    def request(self, sender, receiver):
        status, answer = sender.call("request_friend", typed_code=receiver.code())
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
                self.assertEqual((200, {"type": "none", "name": "Ana"}), self.luis.call("find_code_owner", typed_code=typed))
                self.assertEqual((200, {"type": "self"}), self.ana.call("find_code_owner", typed_code=typed))
        # Looking is not asking.
        self.assert_seen(seen(), seen())

    def test_a_code_of_nobody_else_gives_nothing(self):
        unnamed = new_player()
        for typed in ("", "%", "MZ-_____", self.ana.code()[:-1], self.luis.code(), unnamed.code()):
            for function in ("find_player", "request_friend"):
                with self.subTest(typed=typed, function=function):
                    self.assertEqual((200, None), self.luis.call(function, typed_code=typed))
            if typed != self.luis.code():
                with self.subTest(typed=typed, function="find_code_owner"):
                    self.assertEqual((200, None), self.luis.call("find_code_owner", typed_code=typed))

    def test_a_code_says_how_its_owner_is_related_and_gives_the_id_only_with_a_request(self):
        eva = named_player("Eva")

        def assert_owners(of_luis, of_ana):
            """What Ana gets with the code of Luis, and Luis with hers."""
            for caller, owner, name, type in ((self.ana, self.luis, "Luis", of_luis), (self.luis, self.ana, "Ana", of_ana)):
                rest = {"name": name} if type == "none" else {"player": {"player": owner.id, "name": name}}
                self.assertEqual((200, {"type": type, **rest}), caller.call("find_code_owner", typed_code=owner.code()))
                # Whatever there is between them, nobody else learns it.
                self.assertEqual((200, {"type": "none", "name": name}), eva.call("find_code_owner", typed_code=owner.code()))

        assert_owners("none", "none")
        self.request(self.ana, self.luis)
        assert_owners("sent", "received")
        self.luis.call("accept_request", sender=self.ana.id)
        assert_owners("friend", "friend")
        self.luis.call("end_friendship", friend=self.ana.id)
        assert_owners("none", "none")

    def test_an_accepted_request_makes_them_friends(self):
        self.request(self.ana, self.luis)
        self.assert_seen(seen(sent=["Luis"]), seen(received=["Ana"]))

        for _ in range(2):
            self.assertEqual(200, self.luis.call("accept_request", sender=self.ana.id)[0])
        self.assert_seen(seen(friends=["Luis"]), seen(friends=["Ana"]))

        # Too late for any of these.
        self.request(self.ana, self.luis)
        self.luis.call("decline_request", sender=self.ana.id)
        self.ana.call("cancel_request", receiver=self.luis.id)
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
                list(pool.map(lambda call: call[0].call("request_friend", typed_code=call[1]), calls))

            self.assert_seen(seen(friends=["Luis"]), seen(friends=["Ana"]))

    def test_accepting_while_the_other_one_cancels_never_turns_the_request_around(self):
        for _ in range(30):
            self.request(self.ana, self.luis)
            calls = [(self.luis, "accept_request", {"sender": self.ana.id}), (self.ana, "cancel_request", {"receiver": self.luis.id})]
            with ThreadPoolExecutor(2) as pool:
                list(pool.map(lambda call: call[0].call(call[1], **call[2]), calls))

            if self.ana.friends()["friends"]:
                self.assert_seen(seen(friends=["Luis"]), seen(friends=["Ana"]))
                self.ana, self.luis = named_player("Ana"), named_player("Luis")
            else:
                self.assert_seen(seen(), seen())

    def test_a_declined_or_cancelled_request_disappears_and_can_be_sent_again(self):
        for player, function, parameters in (
            (self.luis, "decline_request", {"sender": self.ana.id}),
            (self.ana, "cancel_request", {"receiver": self.luis.id}),
        ):
            with self.subTest(function=function):
                self.request(self.ana, self.luis)
                self.assertEqual(200, player.call(function, **parameters)[0])
                self.assert_seen(seen(), seen())

                self.luis.call("accept_request", sender=self.ana.id)
                self.assert_seen(seen(), seen())

    def test_a_new_code_stops_the_old_one_and_keeps_friends_and_requests(self):
        eva = named_player("Eva")
        self.request(self.ana, self.luis)
        self.luis.call("accept_request", sender=self.ana.id)
        self.request(eva, self.ana)
        old = self.ana.code()

        status, answer = self.ana.call("replace_code")

        self.assertEqual((200, self.ana.code()), (status, answer["code"]))
        self.assertNotEqual(old, answer["code"])
        self.assertEqual((200, None), eva.call("find_player", typed_code=old))
        self.assertEqual((200, None), eva.call("find_code_owner", typed_code=old))
        self.assertEqual((200, None), eva.call("request_friend", typed_code=old))
        self.assertEqual((200, "Ana"), eva.call("find_player", typed_code=answer["code"]))
        self.assert_seen(seen(friends=["Luis"], received=["Eva"]), seen(friends=["Ana"]))

    def test_a_player_without_a_name_cannot_ask(self):
        self.assertEqual(400, new_player().call("request_friend", typed_code=self.ana.code())[0])

        self.assertEqual(seen(), self.ana.friends())

    def test_a_stranger_cannot_answer_a_request_for_someone_else(self):
        self.request(self.ana, self.luis)
        eve = named_player("Eve")

        for function, parameter in (
            ("accept_request", "sender"), ("decline_request", "sender"), ("cancel_request", "receiver"),
        ):
            for player in (self.ana, self.luis):
                with self.subTest(function=function):
                    self.assertEqual(200, eve.call(function, **{parameter: player.id})[0])
        # Nor can Ana accept her own.
        self.ana.call("accept_request", sender=self.luis.id)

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
        sender.call("request_friend", typed_code=self.ana.code())
        self.ana.call("request_friend", typed_code=receiver.code())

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
        self.ana.call("change_name", new_name="Anita")

        self.assertEqual(["Anita"], list(self.luis.friend_collections()))

    def test_after_a_friendship_ends_neither_reads_anything_new(self):
        make_friends(self.ana, self.luis)
        before = self.luis.friend_collections()["Ana"]["version"]

        # Ana ends it alone.
        status, answer = self.ana.call("end_friendship", friend=self.luis.id)

        self.assertEqual((200, []), (status, answer["friends"]))
        self.ana.sync(change("OP01-001", 1))
        self.ana.call("change_name", new_name="Anita")
        self.assertEqual({}, self.copies(self.luis, **{self.ana.id: before}))
        self.assertEqual({}, self.copies(self.luis))
        self.assertEqual({}, self.copies(self.ana))
        # Nor is there any notice, or a request left over.
        self.assertEqual(seen(), self.luis.friends())
        self.assertEqual(seen(), self.ana.friends())

    def test_becoming_friends_again_takes_a_new_request(self):
        make_friends(self.ana, self.luis)
        self.ana.call("end_friendship", friend=self.luis.id)

        # The answer to the old request is worth nothing.
        self.luis.call("accept_request", sender=self.ana.id)
        self.assertEqual({}, self.copies(self.luis))
        self.luis.call("request_friend", typed_code=self.ana.code())
        self.assertEqual(seen(received=["Luis"]), self.ana.friends())
        self.assertEqual({}, self.copies(self.luis))

        self.ana.call("accept_request", sender=self.luis.id)
        self.assertEqual({"Ana": {"OP01-016": 2, "OP01-025": 1}}, self.copies(self.luis))

    def test_ending_a_friendship_touches_no_request_and_no_other_friendship(self):
        make_friends(self.ana, self.luis)
        eva = named_player("Eva")
        make_friends(self.ana, eva)
        sender = named_player("Sender")
        sender.call("request_friend", typed_code=self.ana.code())

        # Neither from a stranger, nor when there is only a request, nor twice, nor with oneself.
        self.assertEqual(200, self.ana.call("end_friendship", friend=self.ana.id)[0])
        self.assertEqual(200, sender.call("end_friendship", friend=self.luis.id)[0])
        for player, other in ((sender, self.ana), (self.ana, sender), (self.ana, eva), (self.ana, eva)):
            self.assertEqual(200, player.call("end_friendship", friend=other.id)[0])

        self.assertEqual(seen(friends=["Luis"], received=["Sender"]), self.ana.friends())
        self.assertEqual(seen(sent=["Ana"]), sender.friends())

    def test_a_deck_is_never_part_of_it(self):
        make_friends(self.ana, self.luis)
        self.ana.sync(decks=[deck("Zoro", str(uuid.uuid4()))])

        self.assertEqual({"player", "name", "version", "owned"}, set(self.luis.friend_collections()["Ana"]))


def moved(*copies):
    """What a Trade moves, as (whether the player gives it, Printing, quantity, how many the giver lost)."""
    return sorted((row["isGiven"], row["printing"], row["quantity"], row["removed"]) for row in copies)


class TradesTest(unittest.TestCase):
    def setUp(self):
        self.ana, self.luis = named_player("Ana"), named_player("Luis")
        make_friends(self.ana, self.luis)
        self.ana.sync(change("OP01-016", 3))
        self.luis.sync(change("OP01-025", 2))

    def assert_collections(self, ana, luis):
        self.assertEqual((ana, luis), (self.ana.collection(), self.luis.collection()))

    def test_a_trade_changes_both_collections_and_is_in_both_histories(self):
        answer = self.ana.record(trade(self.luis, gives={"OP01-016": 2}, gets={"OP01-025": 1}))

        self.assertEqual([], answer["rejected"])
        self.assert_collections({"OP01-016": 1, "OP01-025": 1}, {"OP01-016": 2, "OP01-025": 1})
        (hers,), (his,) = answer["trades"], self.luis.trades()
        self.assertEqual((self.luis.id, "Luis", True), (hers["friend"], hers["friendName"], hers["isMine"]))
        self.assertEqual((self.ana.id, "Ana", False), (his["friend"], his["friendName"], his["isMine"]))
        self.assertEqual((hers["id"], hers["date"]), (his["id"], his["date"]))
        self.assertEqual([(False, "OP01-025", 1, 1), (True, "OP01-016", 2, 2)], moved(*hers["copies"]))
        self.assertEqual([(False, "OP01-016", 2, 2), (True, "OP01-025", 1, 1)], moved(*his["copies"]))

    def test_copies_can_move_in_only_one_direction(self):
        self.ana.record(trade(self.luis, gives={"OP01-016": 1}), trade(self.luis, gets={"OP01-025": 2}))

        self.assert_collections({"OP01-016": 2, "OP01-025": 2}, {"OP01-016": 1})

    def test_a_retry_never_applies_twice(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.ana.record(sent)

        # Even once they are no longer Friends, because it was applied before.
        self.assertEqual([], self.ana.record(sent)["rejected"])
        self.ana.call("end_friendship", friend=self.luis.id)
        answer = self.ana.record(sent)

        self.assertEqual(([], 1), (answer["rejected"], len(answer["trades"])))
        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})

    def test_retries_at_the_same_time_apply_once(self):
        sent = trade(self.luis, gives={"OP01-016": 1})

        with ThreadPoolExecutor(8) as pool:
            list(pool.map(lambda _: self.ana.record(sent), range(8)))

        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})

    def test_trades_crossed_at_the_same_time_all_apply(self):
        with ThreadPoolExecutor(8) as pool:
            list(pool.map(lambda pair: pair[0].record(trade(pair[1], gives={"OP09-001": 1})), [(self.ana, self.luis), (self.luis, self.ana)] * 8))

        self.assertEqual((16, 16), (len(self.ana.trades()), len(self.luis.trades())))

    def test_the_receiver_gets_all_and_the_giver_stops_at_0(self):
        self.ana.record(trade(self.luis, gives={"OP01-016": 4, "OP01-001": 1}, gets={"OP01-025": 5}))

        self.assert_collections({"OP01-025": 5}, {"OP01-016": 4, "OP01-001": 1})
        self.assertEqual(
            [(False, "OP01-025", 5, 2), (True, "OP01-001", 1, 0), (True, "OP01-016", 4, 3)], moved(*self.ana.trades()[0]["copies"]),
        )

    def test_it_applies_in_its_place_among_the_other_changes(self):
        sent, (given,) = trade(self.luis, gives={"OP01-001": 1})

        # She had none when she recorded it, and added one later.
        self.ana.sync(given, change("OP01-001", 1), trades=[sent])

        self.assertEqual(1, self.ana.collection()["OP01-001"])

    def test_only_new_trades_and_what_they_changed_are_downloaded(self):
        self.ana.record(trade(self.luis, gives={"OP01-016": 1}))
        before = self.luis.sync()["version"]
        self.ana.record(trade(self.luis, gets={"OP01-025": 1}))

        answer = self.luis.sync(since=before)

        self.assertEqual([{"language": "en", "printing": "OP01-025", "quantity": 1}], answer["owned"])
        self.assertEqual([(True, "OP01-025", 1, 1)], moved(*(copies for row in answer["trades"] for copies in row["copies"])))
        self.assertEqual([], self.luis.sync(since=answer["version"])["trades"])

    def test_a_trade_between_players_who_are_not_friends_is_rejected_and_the_rest_counts(self):
        former, asked, stranger = named_player("Former"), named_player("Asked"), named_player("Stranger")
        make_friends(self.ana, former)
        self.ana.call("end_friendship", friend=former.id)
        self.ana.call("request_friend", typed_code=asked.code())

        for other in (former, asked, stranger, self.ana):
            with self.subTest(other=other.friends()):
                sent, changes = trade(other, gives={"OP01-016": 1})
                answer = self.ana.sync(*changes, change("OP01-040", 1), trades=[sent])
                self.assertEqual([sent["id"]], answer["rejected"])
                self.assertEqual({}, other.collection() if other is not self.ana else {})
        self.assertEqual({"OP01-016": 3, "OP01-040": 4}, self.ana.collection())
        self.assertEqual([], self.ana.trades())

    def test_a_trade_already_applied_cannot_change_anything_more(self):
        sent, changes = trade(self.luis, gives={"OP01-016": 1})
        self.ana.sync(*changes, trades=[sent])
        self.ana.call("end_friendship", friend=self.luis.id)

        for trades in ([], [sent]):
            self.ana.sync({**change("OP01-025", 2), "trade": sent["id"]}, trades=trades)

        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})

    def test_the_trade_of_another_player_cannot_be_changed_or_taken(self):
        sent, changes = trade(self.luis, gives={"OP01-016": 1})
        self.ana.sync(*changes, trades=[sent])

        again, more = trade(self.ana, gives={"OP01-025": 1}, id=sent["id"])
        self.assertEqual([sent["id"]], self.luis.sync(*more, trades=[again])["rejected"])

        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})
        self.assertEqual([(True, "OP01-016", 1, 1)], moved(*self.ana.trades()[0]["copies"]))

    def test_a_trade_moves_at_least_one_copy(self):
        self.assertEqual(1, len(self.ana.record(trade(self.luis))["rejected"]))
        sent, changes = trade(self.luis, gives={"OP01-016": 0})
        status, _ = self.ana.call("sync_collection", new_changes=changes, new_trades=[sent], since=0, joining=False)

        self.assertEqual(400, status)
        self.assertEqual([], self.ana.trades())

    def test_a_trade_whose_changes_were_already_counted_is_refused(self):
        # As a changed app could send it. An empty Trade would stop the Friend's phone from reading any other.
        counted = change("OP01-016", 1)
        self.ana.sync(counted)
        sent, _ = trade(self.luis)

        status, _ = self.ana.call(
            "sync_collection", new_changes=[{**counted, "trade": sent["id"]}], new_trades=[sent], since=0, joining=False,
        )

        self.assertEqual((400, []), (status, self.luis.trades()))

    def test_a_trade_is_never_from_the_future(self):
        self.ana.record(trade(self.luis, gives={"OP01-016": 1}, recorded=datetime.now(timezone.utc) + timedelta(days=9)))

        self.assertLess(self.ana.trades()[0]["date"], (datetime.now(timezone.utc) + timedelta(days=1)).timestamp() * 1000)

    def test_a_name_changed_after_the_friendship_does_not_reach_the_history(self):
        self.ana.record(trade(self.luis, gives={"OP01-016": 1}))
        self.ana.call("end_friendship", friend=self.luis.id)
        self.ana.call("change_name", new_name="Anita")

        self.assertEqual(["Ana"], [row["friendName"] for row in self.luis.trades()])


class UndoTest(unittest.TestCase):
    def setUp(self):
        self.ana, self.luis = named_player("Ana"), named_player("Luis")
        make_friends(self.ana, self.luis)
        self.ana.sync(change("OP01-016", 3))
        self.luis.sync(change("OP01-025", 2))

    def assert_collections(self, ana, luis):
        self.assertEqual((ana, luis), (self.ana.collection(), self.luis.collection()))

    def assert_undone(self, ana, luis):
        """Whether each of them sees the only Trade as undone by themselves, or None if it is not undone."""
        self.assertEqual(([ana], [luis]), tuple([row["isUndoneByMe"] for row in who.trades()] for who in (self.ana, self.luis)))

    def test_either_friend_undoes_the_whole_trade(self):
        for who in (self.ana, self.luis):
            with self.subTest(recorder=who is self.ana):
                sent = trade(self.luis, gives={"OP01-016": 2}, gets={"OP01-025": 1})
                self.ana.record(sent)
                # One row is enough for all of it.
                answer = who.sync(undo(sent)[0])

                self.assertEqual([], answer["rejected"])
                self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})
                undone = {row["id"]: row["isUndoneByMe"] for row in self.ana.trades()}
                self.assertEqual(who is self.ana, undone[sent[0]["id"]])

    def test_a_trade_is_not_undone_until_someone_does(self):
        self.ana.record(trade(self.luis, gives={"OP01-016": 1}))

        self.assert_undone(None, None)

    def test_the_undo_and_what_it_changed_are_downloaded(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.ana.record(sent)
        ana, luis = self.ana.sync()["version"], self.luis.sync()["version"]

        for answer in (self.ana.sync(*undo(sent), since=ana), self.luis.sync(since=luis)):
            self.assertEqual([sent[0]["id"]], [row["id"] for row in answer["trades"]])
            self.assertEqual(["OP01-016"], [row["printing"] for row in answer["owned"]])

    def test_only_the_first_undo_counts(self):
        sent = trade(self.luis, gives={"OP01-016": 2})
        self.ana.record(sent)

        self.luis.sync(*undo(sent))
        self.assertEqual([], self.ana.sync(*undo(sent))["rejected"])
        self.luis.sync(*undo(sent))

        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})
        self.assert_undone(False, True)

    def test_undos_at_the_same_time_count_once(self):
        sent = trade(self.luis, gives={"OP01-016": 1}, gets={"OP01-025": 1})
        self.ana.record(sent)

        with ThreadPoolExecutor(8) as pool:
            list(pool.map(lambda who: who.sync(*undo(sent)), [self.ana, self.luis] * 4))

        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

    def test_it_gives_back_only_what_was_removed(self):
        sent = trade(self.luis, gives={"OP01-016": 5}, gets={"OP01-025": 4})
        self.ana.record(sent)
        self.luis.sync(*undo(sent))

        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

    def test_the_giver_gets_it_back_even_if_the_receiver_passed_it_on(self):
        sent = trade(self.luis, gives={"OP01-016": 2})
        self.ana.record(sent)
        self.luis.sync(change("OP01-016", -1))
        self.ana.sync(*undo(sent))

        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

    def test_the_same_printing_in_both_directions(self):
        sent = trade(self.luis, gives={"OP01-016": 2}, gets={"OP01-016": 1})
        self.ana.record(sent)
        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})
        self.ana.sync(*undo(sent))

        self.assert_collections({"OP01-016": 3}, {"OP01-025": 2})

    def test_it_applies_in_its_place_among_the_other_changes(self):
        sent = trade(self.luis, gets={"OP01-025": 2})
        self.ana.record(sent)
        self.ana.sync(change("OP01-025", -2))

        self.ana.sync(*undo(sent), change("OP01-025", 1))

        self.assert_collections({"OP01-016": 3, "OP01-025": 1}, {"OP01-025": 2})

    def test_after_the_friendship_it_is_rejected_until_they_are_friends_again(self):
        sent = trade(self.luis, gives={"OP01-016": 1}, gets={"OP01-025": 1})
        self.ana.record(sent)
        self.ana.call("end_friendship", friend=self.luis.id)

        for who in (self.ana, self.luis):
            answer = who.sync(*undo(sent), change("OP01-040", 1))
            self.assertEqual([sent[0]["id"]], answer["rejected"])
        self.assert_collections(
            {"OP01-016": 2, "OP01-025": 1, "OP01-040": 1}, {"OP01-016": 1, "OP01-025": 1, "OP01-040": 1},
        )
        self.assert_undone(None, None)

        make_friends(self.ana, self.luis)
        self.assertEqual([], self.ana.sync(*undo(sent))["rejected"])
        self.assert_undone(True, False)

    def test_a_retry_after_the_friendship_is_not_rejected(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.ana.record(sent)
        again = undo(sent)
        self.ana.sync(*again)
        self.ana.call("end_friendship", friend=self.luis.id)

        self.assertEqual([], self.ana.sync(*again)["rejected"])
        self.assert_undone(True, False)

    def test_nobody_else_can_undo_it(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.ana.record(sent)
        other = named_player("Eve")
        make_friends(other, self.ana)
        make_friends(other, self.luis)

        self.assertEqual([sent[0]["id"]], other.sync(*undo(sent))["rejected"])

        self.assertEqual(({}, []), (other.collection(), other.trades()))
        self.assert_undone(None, None)
        self.assert_collections({"OP01-016": 2}, {"OP01-016": 1, "OP01-025": 2})


class DuplicatesTest(unittest.TestCase):
    """Ana gave Luis 2 Copies, and he has recorded it."""

    def setUp(self):
        self.ana, self.luis = named_player("Ana"), named_player("Luis")
        make_friends(self.ana, self.luis)
        self.ana.sync(change("OP01-016", 5))
        self.recorded = datetime.now(timezone.utc) - timedelta(hours=1)
        self.his = trade(self.ana, gets={"OP01-016": 2}, recorded=self.recorded)
        self.his_id = self.his[0]["id"]
        self.luis.record(self.his)

    def held(self, sent):
        """The Trade of Luis that each Trade in `sent` may be the same as."""
        return [row["other"] for row in self.ana.record(sent)["held"]]

    def assert_collections(self, ana, luis):
        self.assertEqual((ana, luis), (self.ana.collection().get("OP01-016", 0), self.luis.collection().get("OP01-016", 0)))

    def test_a_trade_that_may_be_the_same_is_held_and_changes_nothing(self):
        # Even with other Printings and another quantity.
        sent = trade(self.luis, gives={"OP01-016": 1, "OP01-001": 1}, gets={"OP01-025": 1})
        before = self.luis.sync()["version"]

        answer = self.ana.sync(*sent[1], change("OP01-040", 1), trades=[sent[0]])

        self.assertEqual([{"trade": sent[0]["id"], "other": self.his_id}], answer["held"])
        self.assertEqual([], answer["rejected"])
        self.assertEqual({"OP01-016": 3, "OP01-040": 1}, self.ana.collection())
        seen = self.luis.sync(since=before)
        self.assertEqual(([], []), (seen["owned"], seen["trades"]))
        self.assertEqual([self.his_id], [row["id"] for row in self.ana.trades()])

    def test_later_changes_to_what_it_moves_wait_with_it(self):
        sent, changes = trade(self.luis, gives={"OP01-016": 1}, gets={"OP01-025": 1})
        earlier, later = change("OP01-025", 1), change("OP01-025", -2)

        self.ana.sync(earlier, *changes, later, trades=[sent])
        self.assertEqual(1, self.ana.collection()["OP01-025"])

        self.ana.sync(*changes, later, trades=[{**sent, "toldApart": [self.his_id]}])
        self.assertNotIn("OP01-025", self.ana.collection())

    def test_it_applies_once_told_apart(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.assertEqual([self.his_id], self.held(sent))

        for _ in range(2):
            self.assertEqual([], self.held(({**sent[0], "toldApart": [self.his_id]}, sent[1])))

        self.assert_collections(2, 3)

    def test_each_one_that_may_be_the_same_is_told_apart(self):
        second = trade(self.ana, gets={"OP01-016": 1}, recorded=self.recorded - timedelta(days=1))
        self.luis.record(second)

        # The one closest in time first.
        self.assertEqual([self.his_id], self.held(trade(self.luis, gives={"OP01-016": 1}, recorded=self.recorded)))
        sent = trade(self.luis, gives={"OP01-016": 1}, recorded=self.recorded, told_apart=[self.his_id])
        self.assertEqual([second[0]["id"]], self.held(sent))
        both = [self.his_id, second[0]["id"]]
        self.assertEqual([], self.held(trade(self.luis, gives={"OP01-016": 1}, recorded=self.recorded, told_apart=both)))

    def test_other_trades_are_not_held(self):
        for name, sent in {
            "the other direction": trade(self.luis, gets={"OP01-016": 1}),
            "another Printing": trade(self.luis, gives={"OP01-016_p1": 1}),
            "days before": trade(self.luis, gives={"OP01-016": 1}, recorded=self.recorded - timedelta(days=3, minutes=1)),
        }.items():
            with self.subTest(name):
                self.assertEqual([], self.held(sent))
        # Those of the same player are never compared with each other.
        self.assertEqual([], self.luis.record(trade(self.ana, gets={"OP01-016": 1}))["held"])

    def test_the_days_count_between_the_two_trades_and_not_until_they_arrive(self):
        long_ago = self.recorded - timedelta(days=60)
        his = trade(self.ana, gets={"OP01-016": 1}, recorded=long_ago)
        self.luis.record(his)

        for days in (-3, 3):
            with self.subTest(days):
                self.assertEqual([his[0]["id"]], self.held(trade(self.luis, gives={"OP01-016": 1}, recorded=long_ago + timedelta(days=days))))

    def test_a_trade_with_someone_else_is_not_held(self):
        eva = named_player("Eva")
        make_friends(self.ana, eva)

        self.assertEqual([], self.held(trade(eva, gives={"OP01-016": 1})))

    def test_an_undone_trade_holds_nothing(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.assertEqual([self.his_id], self.held(sent))
        self.luis.sync(*undo(self.his))

        self.assertEqual([], self.held(sent))
        self.assert_collections(4, 1)

    def test_a_trade_undone_in_the_same_sync_holds_nothing(self):
        sent, changes = trade(self.luis, gives={"OP01-016": 1})

        self.assertEqual([], self.ana.sync(*undo(self.his), *changes, trades=[sent])["held"])

        self.assert_collections(4, 1)

    def test_a_held_trade_is_rejected_once_they_are_not_friends(self):
        sent = trade(self.luis, gives={"OP01-016": 1})
        self.assertEqual([self.his_id], self.held(sent))
        self.ana.call("end_friendship", friend=self.luis.id)

        answer = self.ana.record(sent)

        self.assertEqual(([], [sent[0]["id"]]), (answer["held"], answer["rejected"]))

    def test_of_two_that_arrive_at_the_same_time_one_is_held(self):
        for number in range(8):
            printing = f"OP09-{number:03}"
            pairs = [(self.ana, trade(self.luis, gives={printing: 1})), (self.luis, trade(self.ana, gets={printing: 1}))]
            with ThreadPoolExecutor(2) as pool:
                answers = list(pool.map(lambda pair: pair[0].record(pair[1]), pairs))

            self.assertEqual(1, sum(len(answer["held"]) for answer in answers))
            self.assertEqual(1, self.luis.collection()[printing])

    def test_an_app_that_cannot_ask_is_never_held(self):
        sent, changes = trade(self.luis, gives={"OP01-016": 1})
        del sent["toldApart"]

        self.assertEqual([], self.held((sent, changes)))

        self.assert_collections(2, 3)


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
            self.assertEqual((200, {"OP01-016": 40}), player.call("get_prices", cards=["OP01-016", "OP01-001"]))
            self.assertEqual((200, {}), player.call("get_prices", cards=["OP01-001"]))

    def test_a_newer_price_replaces_the_older_one(self):
        self.store(days_ago=1, **{"OP01-016": 40, "OP01-025": 1250})
        self.store(**{"OP01-016": 55})

        answer = Player().call("get_prices", cards=["OP01-016", "OP01-025"])

        self.assertEqual((200, {"OP01-016": 55, "OP01-025": 1250}), answer)

    def test_a_price_older_than_30_days_is_never_given(self):
        # Even if the job, which deletes them, stops running.
        self.store(days_ago=31, **{"OP01-016": 40})
        self.store(days_ago=30, **{"OP01-025": 1250})

        self.assertEqual((200, {"OP01-025": 1250}), Player().call("get_prices", cards=["OP01-016", "OP01-025"]))


class AccessTest(unittest.TestCase):
    """No other player, and nobody without an account, reads or changes a Collection or a Deck. A Friend neither, except to
    read the Collection, which has its own function."""

    def setUp(self):
        self.ana = new_player()
        self.ana.call("change_name", new_name="Ana")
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
            "prices": {"card": "OP01-016", "cents": 1, "day": "2026-12-23"},
            "friend_requests": {"sender": self.ana.id, "receiver": self.others["another player"].id},
            "trades": {"id": str(uuid.uuid4()), "recorder": self.ana.id, "friend": self.others["a Friend"].id},
            "trade_copies": {"trade": str(uuid.uuid4()), "is_given": True, "language": "en", "printing": "OP01-016", "quantity": 1},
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
            "change_name": {"new_name": "Eve"},
            "get_friends": {},
            "get_friend_collections": {"versions": {}},
            "find_player": {"typed_code": self.ana.code()},
            "find_code_owner": {"typed_code": self.ana.code()},
            "request_friend": {"typed_code": self.ana.code()},
            "accept_request": {"sender": self.ana.id},
            "decline_request": {"sender": self.ana.id},
            "cancel_request": {"receiver": self.ana.id},
            "end_friendship": {"friend": self.ana.id},
            "replace_code": {},
        }.items():
            with self.subTest(function=function):
                status, answer = nobody.call(function, **parameters)
                self.assertEqual((401, "42501"), (status, answer["code"]))

    def test_nobody_can_make_codes(self):
        for player in self.others.values():
            self.assertIn(player.call("new_code")[0], (401, 403))

    def test_nobody_can_change_a_collection_directly(self):
        for player in self.others.values():
            status, _ = player.call(
                "change_owned", owner=self.ana.id, its_language="en", its_printing="OP01-016", copies=1, new_version=9,
            )
            self.assertIn(status, (401, 403))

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
