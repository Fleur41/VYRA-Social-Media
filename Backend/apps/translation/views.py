from django.conf import settings
from django.shortcuts import get_object_or_404
from drf_spectacular.utils import extend_schema
from rest_framework import status
from rest_framework.exceptions import NotFound
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.accounts.models import UserSettings
from apps.interactions.models import Comment
from apps.posts.selectors import get_visible_post_or_none
from apps.social_graph.selectors import blocked_user_ids

from . import services
from .models import Translation, TranslationFeedback
from .serializers import FeedbackSerializer, LanguageSerializer, TranslateRequestSerializer, TranslationSerializer

RTL_LANGUAGES = {"ar", "he", "fa", "ur"}


def _source_text(request, source_type, source_id):
    """Only content the requester is allowed to see can be translated."""
    if source_type == Translation.SourceType.POST_CAPTION:
        post = get_visible_post_or_none(request.user, source_id)
        if post is None:
            raise NotFound("Post not found.")
        return post.caption
    if source_type == Translation.SourceType.MESSAGE:
        from apps.messaging.models import Message
        from apps.messaging.selectors import get_membership, visible_messages

        message = Message.objects.filter(pk=source_id).only("conversation_id").first()
        if message is None:
            raise NotFound("Message not found.")
        membership = get_membership(request.user, message.conversation_id)
        message = visible_messages(membership).filter(pk=source_id, is_unsent=False).first()
        if message is None:
            raise NotFound("Message not found.")
        return message.body
    comment = (
        Comment.objects.filter(pk=source_id, author__is_active=True, removed_at__isnull=True)
        .exclude(author_id__in=blocked_user_ids(request.user))
        .first()
    )
    if comment is None or get_visible_post_or_none(request.user, comment.post_id) is None:
        raise NotFound("Comment not found.")
    return comment.body


@extend_schema(tags=["translation"])
class TranslateView(APIView):
    """Translate a caption, comment or chat message the user can see. Always user-triggered."""

    throttle_scope = "translation"

    @extend_schema(request=TranslateRequestSerializer, responses=TranslationSerializer)
    def post(self, request):
        ser = TranslateRequestSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        data = ser.validated_data
        target = data.get("target_language")
        if not target:
            prefs, _ = UserSettings.objects.get_or_create(user=request.user)
            target = prefs.translation_target_language
        text = _source_text(request, data["target_type"], data["target_id"])
        translation = services.translate_content(
            source_type=data["target_type"],
            source_id=data["target_id"],
            text=text,
            target_language=target,
            source_language=data.get("source_language"),
        )
        translation.original_text = text
        from apps.analytics.counters import count

        count("translations")
        return Response(TranslationSerializer(translation).data)


@extend_schema(tags=["translation"])
class TranslationFeedbackView(APIView):
    """Rate a translation (e.g. report a poor or harmful one)."""

    @extend_schema(request=FeedbackSerializer, responses={204: None})
    def post(self, request, translation_id):
        translation = get_object_or_404(Translation, pk=translation_id)
        _source_text(request, translation.source_type, translation.source_id)  # must still be visible
        ser = FeedbackSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        TranslationFeedback.objects.update_or_create(
            translation=translation, user=request.user, defaults=ser.validated_data
        )
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["translation"], responses=LanguageSerializer(many=True))
class LanguagesView(APIView):
    """Languages supported for the app UI and for translation (public)."""

    permission_classes = [AllowAny]
    authentication_classes = []

    def get(self, request):
        return Response(
            [
                {"code": code, "name": str(name), "rtl": code.split("-")[0] in RTL_LANGUAGES}
                for code, name in settings.LANGUAGES
            ]
        )
