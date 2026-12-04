from django.db import transaction
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from .models import Acceptance, LegalDocument


def current_documents():
    """The latest published version of each kind (at most three rows)."""
    now = timezone.now()
    current = {}
    for doc in LegalDocument.objects.filter(published_at__lte=now).order_by("kind", "-published_at"):
        current.setdefault(doc.kind, doc)
    return list(current.values())


def pending_for(user):
    """Current versions that need acceptance and that this person hasn't accepted yet."""
    docs = [d for d in current_documents() if d.requires_acceptance]
    accepted = set(Acceptance.objects.filter(user=user, document__in=docs).values_list("document_id", flat=True))
    return [d for d in docs if d.pk not in accepted]


@transaction.atomic
def accept(user, documents, request=None):
    from apps.accounts.services import client_ip

    current = {d.pk for d in current_documents()}
    if any(d.pk not in current for d in documents):
        raise ValidationError({"document_ids": ["Only the current versions can be accepted."]})
    ip = client_ip(request) if request is not None else None
    for doc in documents:
        Acceptance.objects.get_or_create(user=user, document=doc, defaults={"ip_address": ip})


def accept_current(user, request=None):
    """At sign-up: record acceptance of every current version that needs it."""
    accept(user, [d for d in current_documents() if d.requires_acceptance], request)
