from django.dispatch import Signal

# Sent (inside the saving transaction) when the automatic check holds a listing for review.
# kwargs: opportunity, flags. The moderation app files it in the staff queue.
held_for_review = Signal()
