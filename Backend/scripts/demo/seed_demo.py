"""Fill a VYRA server with demo accounts and content for store screenshots and the Play reviewer.

Everything goes through the public API, so it works against the local server or a staging one. Every picture is
drawn by art.py and every video is made from those pictures with ffmpeg, so nothing belongs to anyone else.
The people are made up.

    python scripts/demo/seed_demo.py                         # http://localhost:8000
    python scripts/demo/seed_demo.py --api https://staging.example/api/v1/
    python scripts/demo/seed_demo.py --delete                # delete the demo accounts again

Sign in on the phone as maya.vyra with the password printed at the end (or DEMO_PASSWORD).
Needs ffmpeg for the reels and the worker running to process them.
"""

import argparse
import io
import os
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path

import httpx

sys.path.insert(0, str(Path(__file__).parent))
from art import SCENES, blobs  # noqa: E402

PASSWORD = os.environ.get("DEMO_PASSWORD", "Vyra-demo-2026!")
VIEWER = "maya.vyra"

PEOPLE = {
    VIEWER: ("Maya Njeri", "Sunsets, coffee and long walks 🌅 Nairobi", ("#7b2ff7", "#f107a3", "#ffb800")),
    "amani.creates": ("Amani Kariuki", "Illustrator. Drawing the city at night ✏️", ("#00c2ff", "#7b2ff7", "#14f1d9")),
    "zuri.travels": ("Zuri Achieng", "Coast girl 🌊 Diani · Lamu · wherever's next", ("#ff6a88", "#ffb800", "#ff99ac")),
    "kofi.brews": ("Kofi Mensah", "Barista. Your next coffee spot ☕", ("#c2703d", "#f3e2c9", "#7a4a2a")),
    "leila.studio": ("Leila Hassan", "Colour, shape, feeling 🎨", ("#f107a3", "#00c2ff", "#ffb800")),
    "theo.outdoors": ("Theo Otieno", "Hikes, trails and early mornings 🥾", ("#2f5a4d", "#a8c5bb", "#e9c46a")),
}

# (author, scenes with seeds, caption, place); the first in the list ends up at the bottom of the feed.
POSTS = [
    (
        "theo.outdoors",
        [("forest", 11)],
        "Fog rolling through the pines at 6 am. Worth the alarm 🌲 #hiking #morning",
        "Ngong Forest",
    ),
    (
        "kofi.brews",
        [("coffee", 12)],
        "Today's pour. Single origin from Nyeri, notes of blackcurrant ☕ #coffee",
        "Westlands",
    ),
    ("leila.studio", [("blobs", 13)], "New series: colour studies. Which one would you hang? 🎨 #art #abstract", ""),
    (
        "amani.creates",
        [("city", 14), ("city", 15)],
        "The city after midnight, two ways ✨ Swipe → #illustration #nightcity",
        "Nairobi CBD",
    ),
    ("zuri.travels", [("ocean", 16)], "Golden hour never gets old 🌊 #travel #beach", "Diani Beach"),
    ("theo.outdoors", [("mountains", 17)], "Above the clouds by sunrise ⛰️ #hiking #kenya", "Mt. Kenya"),
    (
        "zuri.travels",
        [("savanna", 18), ("dunes", 19)],
        "Three days, two landscapes, zero signal 🦒 #safari #travel",
        "Maasai Mara",
    ),
]

VIEWER_POSTS = [
    ("dunes", 21, "Sand for days 🏜️ #travel"),
    ("coffee", 22, "Sunday ritual ☕ #coffee"),
    ("forest", 23, "Breathe in 🌿"),
    ("ocean", 24, "Back where I belong 🌊 #beach"),
    ("city", 25, "Night walks 🌃"),
    ("savanna", 26, "Home 🧡 #kenya"),
    ("mountains", 27, "Made it to the top ⛰️ #hiking"),
]

REELS = [
    ("zuri.travels", "ocean", 31, "Waves on loop 🌊 #beach #travel"),
    ("theo.outdoors", "forest", 32, "Trail mornings 🥾 #hiking"),
    ("amani.creates", "city", 33, "City lights timelapse ✨ #nightcity"),
]
VIEWER_REEL = ("savanna", 34, "Sunset in the Mara 🦒 #safari")

STORIES = [
    ("amani.creates", "city", 41),
    ("zuri.travels", "ocean", 42),
    ("kofi.brews", "coffee", 43),
    ("leila.studio", "blobs", 44),
]
VIEWER_HIGHLIGHTS = [
    ("Travel", [("dunes", 51), ("savanna", 52)]),
    ("Coffee", [("coffee", 53)]),
    ("Hikes", [("mountains", 54)]),
]

COMMENTS = [
    ("zuri.travels", "Okay this is stunning 😍"),
    ("amani.creates", "The colours here 🔥"),
    ("kofi.brews", "Need to go back here"),
    ("theo.outdoors", "Where was this? Adding it to my list"),
]

CHAT = [
    ("zuri.travels", "Are you still coming to Diani next weekend? 🌴"),
    (VIEWER, "Yes!! Already booked the bus 🙌"),
    ("zuri.travels", "Yay 🥳 I found a spot that does the best seafood"),
    ("zuri.travels", "And sunset from the cliff is unreal"),
    (VIEWER, "Send me the location"),
    (VIEWER, "Can't wait 😍"),
    ("zuri.travels", "Saturday 9 am at the station then?"),
]
GROUP = (
    "Weekend hike 🥾",
    ["theo.outdoors", "zuri.travels", "kofi.brews"],
    [
        ("theo.outdoors", "Trail starts at 6, who's in?"),
        ("kofi.brews", "I'll bring the coffee ☕"),
        (VIEWER, "Count me in!"),
    ],
)


class Client:
    def __init__(self, api: str, token: str | None = None) -> None:
        headers = {"X-Device-Name": "Demo seed", "X-Platform": "web"}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        self.http = httpx.Client(base_url=api, headers=headers, timeout=60)

    def call(self, method: str, path: str, **kwargs) -> dict:
        for _ in range(6):
            response = self.http.request(method, path, **kwargs)
            if response.status_code != 429:
                break
            wait = int(response.headers.get("Retry-After", "15"))
            print(f"  waiting {wait}s for the server's rate limit")
            time.sleep(wait)
        if response.status_code >= 400:
            raise SystemExit(f"{method} {path} → {response.status_code}: {response.text[:400]}")
        return response.json() if response.content else {}


def png(image) -> bytes:
    out = io.BytesIO()
    image.save(out, "JPEG", quality=90)
    return out.getvalue()


def picture(scene: str, seed: int, size=(1080, 1350)) -> bytes:
    return png(SCENES[scene](size, seed))


def video(scene: str, seed: int, folder: Path) -> bytes:
    """A slow 8-second zoom over a picture, with a soft chord as its soundtrack."""
    still = folder / f"{scene}{seed}.jpg"
    still.write_bytes(png(SCENES[scene]((1620, 2880), seed)))
    out = folder / f"{scene}{seed}.mp4"
    subprocess.run(
        [
            "ffmpeg",
            "-v",
            "error",
            "-y",
            "-loop",
            "1",
            "-i",
            str(still),
            "-f",
            "lavfi",
            "-i",
            "sine=frequency=220:duration=8",
            "-f",
            "lavfi",
            "-i",
            "sine=frequency=277:duration=8",
            "-f",
            "lavfi",
            "-i",
            "sine=frequency=330:duration=8",
            "-filter_complex",
            "[0]zoompan=z='1+0.0015*on':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=240:s=1080x1920:fps=30,format=yuv420p[v];"
            "[1][2][3]amix=inputs=3,volume=0.6,afade=t=in:d=1,afade=t=out:st=7:d=1[a]",
            "-map",
            "[v]",
            "-map",
            "[a]",
            "-t",
            "8",
            "-c:v",
            "libx264",
            "-c:a",
            "aac",
            "-shortest",
            str(out),
        ],
        check=True,
    )
    return out.read_bytes()


def sign_in(api: str, username: str) -> Client | None:
    response = httpx.post(api + "auth/login/", json={"login": username, "password": PASSWORD}, timeout=30)
    if response.status_code == 200:
        return Client(api, response.json()["tokens"]["access"])
    return None


def register(api: str, username: str, name: str) -> Client:
    body = {
        "username": username,
        "email": f"{username}@example.com",
        "password": PASSWORD,
        "birth_date": "1996-04-12",
        "accept_terms": True,
        "display_name": name,
    }
    data = Client(api).call("POST", "auth/register/", json=body)
    return Client(api, data["tokens"]["access"])


def upload_media(client: Client, data: bytes, name: str, alt: str = "") -> dict:
    kind = "video/mp4" if name.endswith(".mp4") else "image/jpeg"
    return client.call("POST", "media/", files={"file": (name, data, kind)}, data={"alt_text": alt})


def wait_ready(client: Client, media_id) -> None:
    for _ in range(90):
        status = client.call("GET", f"media/{media_id}/").get("processing_status")
        if status == "ready":
            return
        if status == "failed":
            raise SystemExit(f"media {media_id} failed to process")
        time.sleep(2)
    raise SystemExit(f"media {media_id} is still processing: is the worker running?")


def post(client: Client, scenes, caption: str, place: str = "") -> dict:
    ids = [upload_media(client, picture(s, seed), f"{s}{seed}.jpg", f"Illustration: {s}")["id"] for s, seed in scenes]
    return client.call(
        "POST",
        "posts/",
        json={
            "caption": caption,
            "media_ids": ids,
            "visibility": "public",
            "comments_enabled": True,
            "allow_downloads": True,
            "location_name": place,
        },
    )


def reel(client: Client, scene: str, seed: int, caption: str, folder: Path) -> dict:
    media = upload_media(client, video(scene, seed, folder), f"{scene}{seed}.mp4")
    wait_ready(client, media["id"])
    return client.call(
        "POST",
        "reels/create/",
        json={
            "media_id": media["id"],
            "caption": caption,
            "allow_audio_reuse": True,
            "visibility": "public",
            "comments_enabled": True,
            "allow_downloads": True,
        },
    )


def story(client: Client, scene: str, seed: int) -> dict:
    return client.call(
        "POST",
        "stories/",
        files={"file": (f"{scene}{seed}.jpg", picture(scene, seed, (1080, 1920)), "image/jpeg")},
        data={"audience": "followers", "allow_reactions": "true", "allow_replies": "true"},
    )


def seed(api: str) -> None:
    if sign_in(api, VIEWER):
        raise SystemExit(f"{VIEWER} already exists: run with --delete first to start again.")
    clients: dict[str, Client] = {}
    for username, (name, bio, palette) in PEOPLE.items():
        print(f"account {username}")
        client = sign_in(api, username) or register(api, username, name)
        client.call("PATCH", "me/", json={"bio": bio})
        client.call("PATCH", "me/settings/", json={"onboarding_completed": True})
        client.call(
            "PUT",
            "me/avatar/",
            files={"avatar": ("avatar.jpg", png(blobs((400, 400), len(username), palette)), "image/jpeg")},
        )
        clients[username] = client

    for username, client in clients.items():
        for other in clients:
            if other != username:
                client.call("POST", f"users/{other}/follow/")

    maya = clients[VIEWER]
    with tempfile.TemporaryDirectory() as tmp:
        folder = Path(tmp)
        print("Maya's posts and reel")
        mine = [post(maya, [(s, seed)], caption) for s, seed, caption in VIEWER_POSTS]
        reel(maya, *VIEWER_REEL, folder)
        print("reels")
        reels = [reel(clients[u], s, seed, caption, folder) for u, s, seed, caption in REELS]
    print("posts")
    others = [post(clients[u], scenes, caption, place) for u, scenes, caption, place in POSTS]

    print("likes and comments")
    for i, item in enumerate(others + reels):
        for j, liker in enumerate(clients.values()):
            if (i + j) % 3 != 0:
                liker.call("POST", f"posts/{item['id']}/like/")
    for item in mine[-3:]:
        for username, text in COMMENTS:
            clients[username].call("POST", f"posts/{item['id']}/comments/", json={"body": text})
        for username, client in clients.items():
            if username != VIEWER:
                client.call("POST", f"posts/{item['id']}/like/")
    maya.call("POST", f"posts/{others[-1]['id']}/comments/", json={"body": "Take me with you next time 😭"})

    print("stories and highlights")
    for username, scene, number in STORIES:
        story(clients[username], scene, number)
    for title, scenes in VIEWER_HIGHLIGHTS:
        ids = [story(maya, scene, number)["id"] for scene, number in scenes]
        maya.call("POST", "highlights/", json={"title": title, "story_ids": ids})

    print("chats")
    group_people = GROUP[1]
    chat = maya.call("POST", "conversations/direct/", json={"username": "zuri.travels"})
    zuri_chat = clients["zuri.travels"].call("POST", "conversations/direct/", json={"username": VIEWER})
    for author, text in CHAT:
        cid = chat["id"] if author == VIEWER else zuri_chat["id"]
        clients[author].call("POST", f"conversations/{cid}/messages/", json={"body": text})
        time.sleep(1)
    group = clients["theo.outdoors"].call(
        "POST",
        "conversations/group/",
        json={"title": GROUP[0], "usernames": [VIEWER] + [u for u in group_people if u != "theo.outdoors"]},
    )
    for author, text in GROUP[2]:
        clients[author].call("POST", f"conversations/{group['id']}/messages/", json={"body": text})
        time.sleep(1)
    kofi = clients["kofi.brews"].call("POST", "conversations/direct/", json={"username": VIEWER})
    clients["kofi.brews"].call(
        "POST", f"conversations/{kofi['id']}/messages/", json={"body": "New beans in on Friday, I saved you a bag ☕"}
    )

    print(f"\nDone. Sign in as {VIEWER} with the password {PASSWORD}")


def delete(api: str) -> None:
    for username in PEOPLE:
        client = sign_in(api, username)
        if client:
            client.call("POST", "me/delete/", json={"password": PASSWORD})
            print(f"deleted {username}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--api", default="http://localhost:8000/api/v1/")
    parser.add_argument("--delete", action="store_true", help="delete the demo accounts")
    args = parser.parse_args()
    api = args.api if args.api.endswith("/") else args.api + "/"
    if args.delete:
        delete(api)
    else:
        if not shutil.which("ffmpeg"):
            raise SystemExit("ffmpeg is needed for the reels")
        seed(api)


if __name__ == "__main__":
    main()
