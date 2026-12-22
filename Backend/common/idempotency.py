from django.db import IntegrityError, transaction
from rest_framework.exceptions import ValidationError


def create_once(model, *, author, client_id, create):
    """
    Runs `create`, unless this author already made something with `client_id`: then that is returned.
    An app that lost our answer can send the same request again without posting twice.
    """
    if not client_id:
        return create()

    def made():
        return model.objects.filter(author=author, client_id=client_id).first()

    existing = made()
    if existing is not None:
        return existing
    try:
        with transaction.atomic():
            return create()
    except (IntegrityError, ValidationError):
        # The same request at the same moment: the other one won, or took the uploads.
        existing = made()
        if existing is None:
            raise
        return existing
