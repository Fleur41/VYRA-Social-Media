from .base import JoinCredentials, LiveProvider


class FakeLiveProvider(LiveProvider):
    """Development/test stand-in. Its tokens connect to nothing; it records calls for tests."""

    name = "fake"
    calls: list = []

    def join_credentials(self, room, identity, display_name, *, can_publish):
        FakeLiveProvider.calls.append(("join", room, str(identity), can_publish))
        role = "publisher" if can_publish else "viewer"
        return JoinCredentials(url="wss://live.invalid", token=f"fake-{role}-{room}-{identity}", expires_in=600)

    def end_room(self, room):
        FakeLiveProvider.calls.append(("end", room))
        return True

    def remove_participant(self, room, identity):
        FakeLiveProvider.calls.append(("remove", room, str(identity)))
        return True
