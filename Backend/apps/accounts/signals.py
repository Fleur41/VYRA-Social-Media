from django.dispatch import Signal

# Sent by delete_account() inside its transaction, before the user row is deleted.
# kwargs: user. A receiver collects what it needs (ids of rows that will cascade
# away) and may return a callable; every callable runs after the delete, in the
# same transaction, to repair counters and hand over shared resources.
account_deleting = Signal()
