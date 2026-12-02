"""Mission progress comes only from real, committed activity."""

from django.db import transaction
from django.db.models.signals import post_save
from django.dispatch import receiver

from apps.messaging.models import Message
from apps.posts.models import Post
from apps.social_graph.models import Follow
from apps.stories.models import Story

from .models import MissionStep
from .services import record_activity

K = MissionStep.Kind


def _later(user, kind):
    transaction.on_commit(lambda: record_activity(user, kind))


@receiver(post_save, sender=Post)
def on_post(sender, instance, created, **kwargs):
    if created and instance.repost_of_id is None:
        _later(instance.author, K.CREATE_REEL if instance.kind == Post.Kind.REEL else K.CREATE_POST)


@receiver(post_save, sender=Story)
def on_story(sender, instance, created, **kwargs):
    if created:
        _later(instance.author, K.CREATE_STORY)


@receiver(post_save, sender=Follow)
def on_follow(sender, instance, created, **kwargs):
    if created:  # a follow request to a private account counts too: the user did reach out
        _later(instance.follower, K.FOLLOW_ACCOUNTS)


@receiver(post_save, sender=Message)
def on_message(sender, instance, created, **kwargs):
    if created and instance.sender_id and instance.kind != Message.Kind.SYSTEM:
        _later(instance.sender, K.START_CONVERSATION)
