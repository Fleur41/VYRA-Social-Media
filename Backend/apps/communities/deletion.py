"""When an account is deleted, its communities get a new owner (or close if nobody is left)."""

from django.db.models import Case, Count, IntegerField, OuterRef, Subquery, Value, When
from django.db.models.functions import Coalesce
from django.dispatch import receiver

from apps.accounts.signals import account_deleting

from .models import Community, CommunityComment, CommunityPost, Membership, ModLogEntry

R, S = Membership.Role, Membership.Status
_RANK = Case(
    When(role=R.ADMIN, then=Value(0)),
    When(role=R.MODERATOR, then=Value(1)),
    default=Value(2),
    output_field=IntegerField(),
)


def _successor(community):
    """The most senior active member: admins, then moderators, then members; longest-standing first."""
    return (
        Membership.objects.filter(community=community, status=S.ACTIVE, user__is_active=True)
        .annotate(seniority=_RANK)
        .order_by("seniority", "created_at")
        .first()
    )


@receiver(account_deleting)
def collect(sender, user, **kwargs):
    owned = list(
        Community.objects.filter(memberships__user=user, memberships__role=R.OWNER).values_list("pk", flat=True)
    )
    joined = set(Membership.objects.filter(user=user, status=S.ACTIVE).values_list("community_id", flat=True))
    commented = set(CommunityComment.objects.filter(author=user).values_list("post_id", flat=True))

    def finish():
        for community in Community.objects.filter(pk__in=owned):
            heir = _successor(community)
            if heir is None:
                community.delete()  # nobody left to run it
                continue
            heir.role = R.OWNER
            heir.save(update_fields=["role", "updated_at"])
            ModLogEntry.objects.create(
                community=community,
                action=ModLogEntry.Action.TRANSFER_OWNERSHIP,
                target_user=heir.user,
                details={"reason": "The previous owner deleted their account."},
            )
        active = Membership.objects.filter(community=OuterRef("pk"), status=S.ACTIVE).order_by()
        active = active.values("community").annotate(n=Count("pk")).values("n")[:1]
        Community.objects.filter(pk__in=joined).update(member_count=Coalesce(Subquery(active), Value(0)))
        visible = CommunityComment.objects.filter(post=OuterRef("pk"), removed_at__isnull=True).order_by()
        visible = visible.values("post").annotate(n=Count("pk")).values("n")[:1]
        CommunityPost.objects.filter(pk__in=commented).update(comment_count=Coalesce(Subquery(visible), Value(0)))

    return finish
