from datetime import timedelta

import pytest
from django.utils import timezone
from rest_framework.test import APIClient

from apps.legal.models import Acceptance, LegalDocument

pytestmark = pytest.mark.django_db
API = "/api/v1"


def publish(kind, version, **extra):
    return LegalDocument.objects.create(
        kind=kind, version=version, title=kind.title(), url=f"https://vyra.example/{kind}", **extra
    )


def register(accept):
    return APIClient().post(
        f"{API}/auth/register/",
        {
            "username": "new_person",
            "email": "new_person@example.com",
            "password": "Str0ng-pass-123",
            "birth_date": "1995-04-12",
            "accept_terms": accept,
        },
        format="json",
    )


def test_sign_up_requires_accepting_and_records_it():
    terms, privacy = publish("terms", "2026-12-01"), publish("privacy", "2026-12-01")
    publish("community_guidelines", "2026-12-01", requires_acceptance=False)
    bad = register(False)
    assert bad.status_code == 400 and "accept_terms" in bad.json()["error"]["details"]
    assert register(True).status_code == 201
    accepted = set(Acceptance.objects.values_list("document_id", flat=True))
    assert accepted == {terms.pk, privacy.pk}


def test_current_documents_are_public_and_skip_future_ones():
    publish("terms", "2026-01-01", published_at=timezone.now() - timedelta(days=30))
    publish("terms", "2026-12-01")
    publish("terms", "2027-01-01", published_at=timezone.now() + timedelta(days=30))
    body = APIClient().get(f"{API}/legal/").json()
    assert [(d["kind"], d["version"]) for d in body] == [("terms", "2026-12-01")]


def test_new_version_asks_again_until_accepted(make_user, client_for):
    old = publish("terms", "2026-01-01", published_at=timezone.now() - timedelta(days=30))
    me = make_user("me_user")
    Acceptance.objects.create(user=me, document=old)
    c = client_for(me)
    assert c.get(f"{API}/me/legal/").json()["acceptance_required"] is False
    new = publish("terms", "2026-12-01", summary_of_changes="Clearer rules on AI features.")
    status = c.get(f"{API}/me/legal/").json()
    assert status["acceptance_required"] is True and status["pending"][0]["id"] == str(new.pk)
    stale = c.post(f"{API}/me/legal/accept/", {"document_ids": [str(old.pk)]}, format="json")
    assert stale.status_code == 400  # only current versions
    done = c.post(f"{API}/me/legal/accept/", {"document_ids": [str(new.pk)]}, format="json")
    assert done.status_code == 200 and done.json()["acceptance_required"] is False
