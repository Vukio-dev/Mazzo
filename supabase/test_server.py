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


class Player:
    """Someone with an account, or without one if there is no token."""

    def __init__(self, token=None, id=None):
        self.token = token
        self.id = id

    def call(self, function, **parameters):
        return request("POST", f"/rest/v1/rpc/{function}", parameters, token=self.token)

    def sync(self, *changes, since=0, joining=False):
        status, body = self.call("sync_collection", new_changes=list(changes), since=since, joining=joining)
        assert status == 200, body
        return body

    def collection(self):
        return {row["printing"]: row["quantity"] for row in self.sync()["owned"] if row["quantity"]}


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
    """No other player, and nobody without an account, reads or changes a Collection."""

    def setUp(self):
        self.ana = new_player()
        self.ana.call("change_name", new_name="Ana")
        self.change = change("OP01-016", 2)
        self.ana.sync(self.change)
        self.others = {"another player": new_player(), "nobody": Player()}

    def tearDown(self):
        self.assertEqual({"OP01-016": 2}, self.ana.collection())
        self.assertEqual("Ana", self.ana.sync()["name"])

    def test_the_tables_are_closed(self):
        rows = {
            "players": {"id": self.ana.id, "name": "Eve"},
            "owned": {"player": self.ana.id, "language": "en", "printing": "OP01-016", "quantity": 9, "version": 9},
            "collection_changes": {"player": self.ana.id, "id": str(uuid.uuid4())},
            "prices": {"card": "OP01-016", "cents": 1, "day": "2026-12-23"},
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
        }.items():
            with self.subTest(function=function):
                status, answer = nobody.call(function, **parameters)
                self.assertEqual((401, "42501"), (status, answer["code"]))

    def test_another_player_only_reaches_their_own_collection(self):
        eve = self.others["another player"]

        # Even with an id that Ana used, which must neither fail nor say that it exists.
        answer = eve.sync({**self.change, "change": -1}, change("OP01-025", 1))

        self.assertEqual({"OP01-025": 1}, eve.collection())
        self.assertIsNone(answer["name"])


if __name__ == "__main__":
    unittest.main()
