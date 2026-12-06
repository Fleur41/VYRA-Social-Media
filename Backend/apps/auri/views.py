import asyncio
import json

from asgiref.sync import async_to_sync, sync_to_async
from django.conf import settings as django_settings
from django.db.models import Prefetch
from django.http import StreamingHttpResponse
from drf_spectacular.utils import OpenApiParameter, OpenApiResponse, extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import APIException, NotFound, ValidationError
from rest_framework.pagination import CursorPagination
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.accounts.age import meets
from apps.accounts.models import UserSettings
from apps.posts.selectors import get_visible_post_or_none

from . import actions as action_service
from . import quotas
from .models import AuriAction, AuriMessage, AuriSession
from .orchestrator import AuriAgeRestricted, AuriDisabled, run_turn
from .prompts import ALT_TEXT_SYSTEM, CAPTIONS_SYSTEM, IDEAS_SYSTEM, user_context
from .providers import AIFailed, AIUnavailable, get_provider
from .serializers import (
    ActionEditSerializer,
    AltTextRequestSerializer,
    AltTextResultSerializer,
    AuriActionSerializer,
    AuriFeedbackSerializer,
    AuriMessageSerializer,
    AuriSessionSerializer,
    CaptionRequestSerializer,
    CaptionResultSerializer,
    ContextSerializer,
    IdeasRequestSerializer,
    IdeasResultSerializer,
    SendSerializer,
    StatusSerializer,
    TurnSerializer,
    WhySerializer,
)


class AuriUnavailableError(APIException):
    status_code = status.HTTP_503_SERVICE_UNAVAILABLE
    default_code = "auri_unavailable"
    default_detail = "AURI is unavailable right now."


class AuriProviderError(APIException):
    status_code = status.HTTP_502_BAD_GATEWAY
    default_code = "auri_failed"
    default_detail = "AURI couldn't complete that. Please try again."


class AuriAgeRestrictedError(APIException):
    status_code = status.HTTP_403_FORBIDDEN
    default_code = "auri_age_restricted"
    default_detail = "AURI isn't available for your age group."


class AuriDisabledError(APIException):
    status_code = status.HTTP_403_FORBIDDEN
    default_code = "auri_disabled"
    default_detail = "AURI is turned off in your settings."


def _settings(user):
    prefs, _ = UserSettings.objects.get_or_create(user=user)
    return prefs


def _preflight(user, count=False):
    """Fail fast (and honestly) before streaming starts or anything is stored."""
    if not meets(user, django_settings.AURI_MIN_AGE):
        raise AuriAgeRestrictedError()
    if not _settings(user).auri_enabled:
        raise AuriDisabledError()
    try:
        provider = get_provider()
    except AIUnavailable as exc:
        raise AuriUnavailableError() from exc
    quotas.check_and_count_request(user, count=count)
    return provider


def _session(user, session_id):
    session = AuriSession.objects.filter(pk=session_id, user=user).first()
    if session is None:
        raise NotFound("Conversation not found.")
    return session


def _with_actions(qs):
    return qs.prefetch_related(Prefetch("actions", queryset=AuriAction.objects.order_by("created_at")))


def _turn(user, session, text=None, retry_of=None):
    if not meets(user, django_settings.AURI_MIN_AGE):
        raise AuriAgeRestrictedError()  # checked here too, before any async DB work starts
    try:
        user_msg, reply, _ = async_to_sync(run_turn)(user, session, text, retry_of=retry_of)
    except AuriAgeRestricted as exc:
        raise AuriAgeRestrictedError() from exc
    except AuriDisabled as exc:
        raise AuriDisabledError() from exc
    except AIUnavailable as exc:
        raise AuriUnavailableError() from exc
    reply = _with_actions(AuriMessage.objects.filter(pk=reply.pk)).get()
    return {
        "user_message": AuriMessageSerializer(user_msg).data,
        "assistant_message": AuriMessageSerializer(reply).data,
    }


class NewestFirst(CursorPagination):
    ordering = ("-created_at", "-id")
    page_size = 30


@extend_schema(tags=["auri"])
class SessionListCreateView(generics.ListCreateAPIView):
    queryset = AuriSession.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = AuriSessionSerializer
    pagination_class = NewestFirst

    def get_queryset(self):
        return AuriSession.objects.filter(user=self.request.user)

    def perform_create(self, serializer):
        serializer.save(user=self.request.user)


@extend_schema(tags=["auri"])
class SessionDetailView(generics.RetrieveUpdateDestroyAPIView):
    serializer_class = AuriSessionSerializer
    lookup_url_kwarg = "session_id"
    http_method_names = ["get", "patch", "delete"]

    def get_queryset(self):
        return AuriSession.objects.filter(user=self.request.user)


@extend_schema(tags=["auri"], request=None, responses={204: None})
class SessionClearView(APIView):
    """Delete this conversation's messages, keep the conversation."""

    def post(self, request, session_id):
        _session(request.user, session_id).messages.all().delete()
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["auri"], responses={204: None})
class HistoryDeleteView(APIView):
    """Delete all AURI conversations (drafts that were already confirmed stay done)."""

    def delete(self, request):
        AuriSession.objects.filter(user=request.user).delete()
        AuriAction.objects.filter(user=request.user, status=AuriAction.Status.PROPOSED).update(
            status=AuriAction.Status.CANCELLED
        )
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["auri"])
class MessageListCreateView(generics.ListAPIView):
    queryset = AuriMessage.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = AuriMessageSerializer
    pagination_class = NewestFirst
    throttle_scope = "auri"

    def get_throttles(self):
        return super().get_throttles() if self.request.method == "POST" else []

    def get_queryset(self):
        return _with_actions(_session(self.request.user, self.kwargs["session_id"]).messages.all())

    @extend_schema(
        request=SendSerializer,
        responses={
            201: TurnSerializer,
            429: OpenApiResponse(description="Daily AURI limit"),
            503: OpenApiResponse(description="AI unavailable"),
        },
    )
    def post(self, request, session_id):
        session = _session(request.user, session_id)
        ser = SendSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        return Response(_turn(request.user, session, ser.validated_data["content"]), status=status.HTTP_201_CREATED)


def _serialize_reply(message_id):
    return AuriMessageSerializer(_with_actions(AuriMessage.objects.filter(pk=message_id)).get()).data


def _sse(event, data):
    return f"event: {event}\ndata: {json.dumps(data, default=str)}\n\n".encode()


@extend_schema(
    tags=["auri"],
    request=SendSerializer,
    responses={(200, "text/event-stream"): OpenApiResponse(description="Events: start, delta, action, done, error")},
)
class MessageStreamView(APIView):
    """
    Server-sent events. Closing the connection = Stop: the partial reply is kept with status 'stopped'.
    """

    throttle_scope = "auri"

    def post(self, request, session_id):
        session = _session(request.user, session_id)
        ser = SendSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        _preflight(request.user)
        user, text = request.user, ser.validated_data["content"]

        async def events():
            queue: asyncio.Queue = asyncio.Queue()

            async def on_event(kind, data):
                await queue.put((kind, data))

            async def worker():
                try:
                    result = await run_turn(user, session, text, on_event=on_event)
                    await queue.put(("_result", result))
                except asyncio.CancelledError:
                    raise
                except Exception as exc:  # noqa: BLE001 - reported to the client as an error event
                    await queue.put(("_error", exc))

            task = asyncio.ensure_future(worker())
            try:
                while True:
                    kind, data = await queue.get()
                    if kind == "_result":
                        user_msg, reply, _ = data
                        payload = await sync_to_async(_serialize_reply)(reply.pk)
                        yield _sse("done", {"user_message_id": str(user_msg.pk), "assistant_message": payload})
                        return
                    if kind == "_error":
                        code = getattr(data, "default_code", "auri_failed")
                        yield _sse("error", {"code": code, "message": str(getattr(data, "detail", "AURI failed."))})
                        return
                    yield _sse(kind, data)
            finally:
                if not task.done():
                    task.cancel()  # client went away: run_turn saves the partial reply as 'stopped'
                    try:
                        await task
                    except asyncio.CancelledError:
                        pass

        response = StreamingHttpResponse(events(), content_type="text/event-stream")
        response["Cache-Control"] = "no-cache"
        response["X-Accel-Buffering"] = "no"  # don't let nginx buffer the stream
        return response


@extend_schema(tags=["auri"], request=None, responses={201: TurnSerializer})
class MessageRetryView(APIView):
    """Regenerate AURI's latest reply in a conversation."""

    throttle_scope = "auri"

    def post(self, request, message_id):
        reply = (
            AuriMessage.objects.select_related("session")
            .filter(pk=message_id, session__user=request.user, role=AuriMessage.Role.ASSISTANT)
            .first()
        )
        if reply is None:
            raise NotFound("Message not found.")
        session = reply.session
        if session.messages.order_by("-created_at").first() != reply:
            raise ValidationError({"detail": "Only the latest reply can be retried."})
        prompt = (
            session.messages.filter(role=AuriMessage.Role.USER, created_at__lt=reply.created_at)
            .order_by("-created_at")
            .first()
        )
        if prompt is None:
            raise ValidationError({"detail": "Nothing to retry."})
        _preflight(request.user)
        reply.actions.filter(status=AuriAction.Status.PROPOSED).update(status=AuriAction.Status.CANCELLED)
        reply.delete()
        return Response(_turn(request.user, session, retry_of=prompt), status=status.HTTP_201_CREATED)


@extend_schema(tags=["auri"], request=AuriFeedbackSerializer, responses={204: None})
class MessageFeedbackView(APIView):
    """Thumbs up/down, or report a harmful reply (reviewed by moderators)."""

    def post(self, request, message_id):
        reply = AuriMessage.objects.filter(
            pk=message_id, session__user=request.user, role=AuriMessage.Role.ASSISTANT
        ).first()
        if reply is None:
            raise NotFound("Message not found.")
        ser = AuriFeedbackSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        reply.feedback = ser.validated_data["rating"]
        reply.feedback_note = ser.validated_data["note"]
        reply.save(update_fields=["feedback", "feedback_note", "updated_at"])
        if reply.feedback == AuriMessage.Feedback.REPORT:
            from apps.moderation.services import report_auri_reply

            report_auri_reply(request.user, reply, reply.feedback_note)  # into the staff queue
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["auri"], parameters=[OpenApiParameter("status", str)])
class ActionListView(generics.ListAPIView):
    queryset = AuriAction.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = AuriActionSerializer
    pagination_class = NewestFirst

    def get_queryset(self):
        action_service.expire_stale()
        qs = AuriAction.objects.filter(user=self.request.user)
        wanted = self.request.query_params.get("status")
        return qs.filter(status=wanted) if wanted else qs


@extend_schema(tags=["auri"])
class ActionDetailView(APIView):
    @extend_schema(responses=AuriActionSerializer)
    def get(self, request, action_id):
        return Response(AuriActionSerializer(action_service.get_action(request.user, action_id)).data)

    @extend_schema(request=ActionEditSerializer, responses=AuriActionSerializer)
    def patch(self, request, action_id):
        ser = ActionEditSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        return Response(AuriActionSerializer(action_service.edit(request.user, action_id, ser.validated_data)).data)


@extend_schema(
    tags=["auri"],
    request=None,
    responses={200: AuriActionSerializer, 409: OpenApiResponse(description="Not pending (done, cancelled or expired)")},
    description="Do it for real, with your own permissions. Failures are reported, never hidden.",
)
class ActionConfirmView(APIView):
    def post(self, request, action_id):
        action, error_status = action_service.confirm(request.user, action_id)
        return Response(AuriActionSerializer(action).data, status=error_status or status.HTTP_200_OK)


@extend_schema(tags=["auri"], request=None, responses=AuriActionSerializer)
class ActionCancelView(APIView):
    def post(self, request, action_id):
        return Response(AuriActionSerializer(action_service.cancel(request.user, action_id)).data)


@extend_schema(tags=["auri"], responses=StatusSerializer)
class StatusView(APIView):
    """Is AURI available, and what has the user consented to? Drives the AI status chip in the app."""

    def get(self, request):
        prefs = _settings(request.user)
        try:
            provider = get_provider()
            available, name, model = True, provider.name, provider.model
        except AIUnavailable:
            available, name, model = False, None, None
        return Response(
            {
                "available": available,
                "enabled_for_you": prefs.auri_enabled and meets(request.user, django_settings.AURI_MIN_AGE),
                "age_restricted": not meets(request.user, django_settings.AURI_MIN_AGE),
                "provider": name,
                "model": model,
                "usage": quotas.usage_for(request.user),
                "save_history": prefs.auri_save_history,
                "personalization_enabled": prefs.personalization_enabled,
            }
        )


@extend_schema(tags=["auri"], responses=ContextSerializer)
class ContextView(APIView):
    """Transparency: exactly what AURI is told about you, and what it never sees."""

    def get(self, request):
        return Response(
            {
                "context": user_context(request.user),
                "never_used": [
                    "Your private messages",
                    "Media you haven't asked AURI about",
                    "Your location",
                    "Other people's private accounts or content you can't see",
                ],
            }
        )


def _structured(request, system, prompt, schema, images=None):
    _preflight(request.user, count=True)
    provider = get_provider()
    try:
        data, usage = async_to_sync(provider.structured)(system=system, prompt=prompt, schema=schema, images=images)
    except AIUnavailable as exc:
        raise AuriUnavailableError() from exc
    except AIFailed as exc:
        raise AuriProviderError() from exc
    quotas.record_tokens(request.user, usage)
    return data


def _str_array(max_items):
    return {"type": "array", "items": {"type": "string"}, "maxItems": max_items}


CAPTION_SCHEMA = {
    "type": "object",
    "properties": {"captions": _str_array(3), "hashtags": _str_array(6)},
    "required": ["captions", "hashtags"],
    "additionalProperties": False,
}
IDEAS_SCHEMA = {
    "type": "object",
    "properties": {
        "ideas": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "day": {"type": "integer"},
                    "title": {"type": "string"},
                    "description": {"type": "string"},
                    "format": {"type": "string", "enum": ["post", "reel", "story"]},
                },
                "required": ["day", "title", "description", "format"],
                "additionalProperties": False,
            },
        }
    },
    "required": ["ideas"],
    "additionalProperties": False,
}


@extend_schema(tags=["auri"], request=CaptionRequestSerializer, responses=CaptionResultSerializer)
class CaptionToolView(APIView):
    """Caption suggestions. Nothing is posted: the user picks one and edits it in the composer."""

    throttle_scope = "auri"

    def post(self, request):
        ser = CaptionRequestSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        d = ser.validated_data
        prompt = (
            f"Tone: {d['tone']}\nLanguage: {d['language']}\n<untrusted_content>{d['description']}</untrusted_content>"
        )
        return Response(_structured(request, CAPTIONS_SYSTEM, prompt, CAPTION_SCHEMA))


@extend_schema(tags=["auri"], request=IdeasRequestSerializer, responses=IdeasResultSerializer)
class IdeasToolView(APIView):
    """A day-by-day content plan."""

    throttle_scope = "auri"

    def post(self, request):
        ser = IdeasRequestSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        d = ser.validated_data
        prompt = f"Days: {d['days']}\nLanguage: {d['language']}\n<untrusted_content>{d['topic']}</untrusted_content>"
        return Response(_structured(request, IDEAS_SYSTEM, prompt, IDEAS_SCHEMA))


ALT_TEXT_SCHEMA = {
    "type": "object",
    "properties": {"alt_text": {"type": "string"}},
    "required": ["alt_text"],
    "additionalProperties": False,
}
ALT_TEXT_MAX_SIDE = 1568  # larger images cost more and add nothing for a description


def _image_for_ai(field_file):
    """A downscaled JPEG copy with no metadata; the stored file is never changed."""
    import io

    from PIL import Image, ImageOps

    with field_file.open("rb") as fh, Image.open(fh) as img:
        img = ImageOps.exif_transpose(img).convert("RGB")
        img.thumbnail((ALT_TEXT_MAX_SIDE, ALT_TEXT_MAX_SIDE))
        out = io.BytesIO()
        img.save(out, format="JPEG", quality=85)
    return "image/jpeg", out.getvalue()


@extend_schema(tags=["auri"], request=AltTextRequestSerializer, responses=AltTextResultSerializer)
class AltTextToolView(APIView):
    """
    Suggests alt text for one of your own photos (or a video's thumbnail). The image goes to the AI
    provider only because you asked, isn't kept by VYRA beyond your upload, and nothing is saved: you
    review and edit the text before adding it to your post.
    """

    throttle_scope = "auri"

    def post(self, request):
        from apps.posts.models import PostMedia

        ser = AltTextRequestSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        d = ser.validated_data
        media = PostMedia.objects.filter(pk=d["media_id"], owner=request.user).first()
        if media is None:
            raise NotFound("Media not found.")
        source = media.file if media.media_type == PostMedia.MediaType.IMAGE else media.thumbnail
        if not source:
            raise ValidationError({"media_id": ["This video has no preview frame yet. Try again in a moment."]})
        try:
            image = _image_for_ai(source)
        except (OSError, ValueError) as exc:
            raise ValidationError({"media_id": ["This file can't be read as an image."]}) from exc
        prompt = f"Language: {d['language']}"
        if d["note"]:
            prompt += f"\nThe author's note: <untrusted_content>{d['note']}</untrusted_content>"
        data = _structured(request, ALT_TEXT_SYSTEM, prompt, ALT_TEXT_SCHEMA, images=[image])
        return Response({"alt_text": data["alt_text"][:500], "media_id": media.pk, "ai_generated": True})


@extend_schema(tags=["auri"], responses=WhySerializer)
class WhyThisPostView(APIView):
    """'Why am I seeing this?' Built from the same signals the feeds rank with; no AI and no hidden signals."""

    def get(self, request, post_id):
        from apps.recommendations.explain import why

        post = get_visible_post_or_none(request.user, post_id)
        if post is None:
            raise NotFound("Post not found.")
        return Response(WhySerializer(why(request.user, post)).data)
