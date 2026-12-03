"""
Load test for the VYRA API: a signed-in user scrolling, reading and reacting.

Run against staging only, never production:

    LOADTEST_PASSWORD=... python manage.py seed_loadtest --users 200 --staging
    pip install -r requirements/load.txt
    LOADTEST_PASSWORD=... LOADTEST_USERS=200 locust -f loadtest/locustfile.py \
        --host https://staging.example --users 200 --spawn-rate 10 --run-time 10m --headless

Staging needs THROTTLE_LOGIN raised (e.g. 1000/min) since every simulated user signs
in from the same IP. Targets (docs/OPERATIONS.md): p95 < 500 ms on reads, < 1 s on
writes, error rate < 1%.
"""

import itertools
import os
import random

from locust import HttpUser, between, events, task

PASSWORD = os.environ.get("LOADTEST_PASSWORD", "")
ACCOUNTS = int(os.environ.get("LOADTEST_USERS", "100"))
_numbers = itertools.cycle(range(1, ACCOUNTS + 1))
API = "/api/v1"


@events.test_start.add_listener
def _check_config(environment, **kwargs):
    if not PASSWORD:
        raise SystemExit("Set LOADTEST_PASSWORD to the password used by seed_loadtest.")


class AppUser(HttpUser):
    wait_time = between(1, 4)  # think time between screens

    def on_start(self):
        self.username = f"loadtest_{next(_numbers)}"
        self.post_ids = []
        self.sign_in()

    def sign_in(self):
        res = self.client.post(
            f"{API}/auth/login/", json={"login": self.username, "password": PASSWORD}, name="auth/login"
        )
        res.raise_for_status()
        self.client.headers["Authorization"] = f"Bearer {res.json()['tokens']['access']}"

    def get(self, path, name):
        with self.client.get(f"{API}/{path}", name=name, catch_response=True) as res:
            if res.status_code == 401:  # access token expired mid-run
                res.success()
                self.sign_in()
                return None
            if res.status_code != 200:
                res.failure(f"{res.status_code}")
                return None
            return res.json()

    @task(10)
    def scroll_feed(self):
        page = self.get("feed/", "feed")
        if page:
            self.post_ids = [p["id"] for p in page["results"]][:20] or self.post_ids
            if page.get("next"):
                self.client.get(page["next"], name="feed (next page)")

    @task(3)
    def open_comments(self):
        if self.post_ids:
            self.get(f"posts/{random.choice(self.post_ids)}/comments/", "post comments")

    @task(3)
    def like_and_unlike(self):
        if self.post_ids:
            post = random.choice(self.post_ids)
            self.client.post(f"{API}/posts/{post}/like/", name="like")
            self.client.delete(f"{API}/posts/{post}/like/", name="unlike")

    @task(3)
    def notifications(self):
        self.get("notifications/", "notifications")

    @task(3)
    def inbox(self):
        self.get("conversations/", "conversations")

    @task(2)
    def profile(self):
        other = f"loadtest_{random.randint(1, ACCOUNTS)}"
        self.get(f"users/{other}/", "profile")
        self.get(f"users/{other}/posts/", "profile posts")

    @task(2)
    def reels(self):
        self.get("reels/", "reels")

    @task(1)
    def discover(self):
        self.get("communities/", "communities")
        self.get("opportunities/", "opportunities")
        self.get("lives/", "lives")

    @task(1)
    def comment(self):
        if self.post_ids:
            self.client.post(
                f"{API}/posts/{random.choice(self.post_ids)}/comments/", json={"body": "Nice!"}, name="add comment"
            )

    @task(1)
    def post_text(self):
        self.client.post(f"{API}/posts/", json={"caption": "Load test #loadtest"}, name="create post")
