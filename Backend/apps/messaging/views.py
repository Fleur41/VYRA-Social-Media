import mimetypes

from django.conf import settings
from django.contrib.auth import get_user_model
from django.http import FileResponse, HttpResponseRedirect
from django.shortcuts import get_object_or_404
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound
from rest_framework.pagination import CursorPagination
from rest_framework.parsers import FormParser, MultiPartParser
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.accounts.models import UserSettings
from common.exceptions import Conflict
from common.storage import file_url

from . import services
from .models import Attachment, Conversation, Membership, Message
from .selectors import conversations_for, get_membership, messages_by_id, visible_messages
from .serializers import (
    AddMembersSerializer,
    AttachmentSerializer,
    AttachmentUploadSerializer,
    ConversationSerializer,
    DirectStartSerializer,
    EmojiSerializer,
    GroupCreateSerializer,
    GroupUpdateSerializer,
    MessageCreateSerializer,
    MessageSerializer,
)

User = get_user_model()


class RecentActivityPagination(CursorPagination):
    ordering = ("-last_message_at", "-id")
    page_size = 20
    page_size_query_param = "page_size"
    max_page_size = 50


class NewestFirstPagination(CursorPagination):
    ordering = ("-created_at", "-id")
    page_size = 30
    page_size_query_param = "page_size"
    max_page_size = 100


def _ctx(request):
    prefs = UserSettings.objects.filter(user=request.user).first()
    from apps.social_graph.models import Restrict

    return {
        "request": request,
        "viewer_receipts": prefs.read_receipts_enabled if prefs else True,
        # People who restricted the viewer: the viewer never sees when they've read messages.
        "restricted_by": set(Restrict.objects.filter(restricted=request.user).values_list("restrictor_id", flat=True)),
    }


def _conversation_response(request, conversation_id, code=status.HTTP_200_OK):
    conversation = Conversation.objects.filter(pk=conversation_id).prefetch_related("memberships__user__settings").get()
    return Response(ConversationSerializer(conversation, context=_ctx(request)).data, status=code)


@extend_schema(
    tags=["messaging"],
    parameters=[OpenApiParameter("box", str, enum=["inbox", "requests"], description="Default: inbox")],
)
class ConversationListView(generics.ListAPIView):
    queryset = Conversation.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = ConversationSerializer
    pagination_class = RecentActivityPagination

    def get_queryset(self):
        return conversations_for(self.request.user, self.request.query_params.get("box", "inbox"))

    def get_serializer_context(self):
        return {**super().get_serializer_context(), **_ctx(self.request)}

    def list(self, request, *args, **kwargs):
        page = self.paginate_queryset(self.get_queryset())
        context = {**self.get_serializer_context(), "last_messages": messages_by_id(c.last_message_id for c in page)}
        return self.get_paginated_response(self.get_serializer_class()(page, many=True, context=context).data)


@extend_schema(tags=["messaging"], request=DirectStartSerializer, responses=ConversationSerializer)
class DirectStartView(APIView):
    """Open (or reuse) the 1:1 chat with someone."""

    def post(self, request):
        ser = DirectStartSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        recipient = get_object_or_404(User, username__iexact=ser.validated_data["username"].lstrip("@"))
        conversation = services.start_direct(request.user, recipient)
        return _conversation_response(request, conversation.pk)


@extend_schema(tags=["messaging"], request=GroupCreateSerializer, responses={201: ConversationSerializer})
class GroupCreateView(APIView):
    def post(self, request):
        ser = GroupCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        conversation = services.create_group(request.user, **ser.validated_data)
        return _conversation_response(request, conversation.pk, status.HTTP_201_CREATED)


@extend_schema(tags=["messaging"])
class ConversationDetailView(APIView):
    @extend_schema(responses=ConversationSerializer)
    def get(self, request, conversation_id):
        get_membership(request.user, conversation_id)
        return _conversation_response(request, conversation_id)

    @extend_schema(request=GroupUpdateSerializer, responses=ConversationSerializer)
    def patch(self, request, conversation_id):
        membership = get_membership(request.user, conversation_id)
        ser = GroupUpdateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.rename_group(membership, ser.validated_data["title"])
        return _conversation_response(request, conversation_id)


def _membership_action(fn, statuses=None):
    """Build a POST view that applies a service to the requester's membership."""

    @extend_schema(tags=["messaging"], request=None, responses={204: None})
    class _View(APIView):
        def post(self, request, conversation_id):
            kwargs = {"statuses": statuses} if statuses else {}
            fn(get_membership(request.user, conversation_id, **kwargs))
            return Response(status=status.HTTP_204_NO_CONTENT)

    _View.__name__ = f"{fn.__name__.title().replace('_', '')}View"
    return _View


AcceptRequestView = _membership_action(services.accept_request)
DeclineRequestView = _membership_action(services.decline_request)
LeaveView = _membership_action(services.leave)
ClearView = _membership_action(services.clear_history)
ReadView = _membership_action(services.mark_read, statuses=(Membership.Status.ACTIVE,))


@extend_schema(tags=["messaging"])
class MuteView(APIView):
    @extend_schema(request=None, responses={204: None})
    def post(self, request, conversation_id):
        services.set_muted(get_membership(request.user, conversation_id), True)
        return Response(status=status.HTTP_204_NO_CONTENT)

    @extend_schema(responses={204: None})
    def delete(self, request, conversation_id):
        services.set_muted(get_membership(request.user, conversation_id), False)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["messaging"])
class MembersView(APIView):
    @extend_schema(request=AddMembersSerializer, responses=ConversationSerializer)
    def post(self, request, conversation_id):
        membership = get_membership(request.user, conversation_id)
        ser = AddMembersSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.add_members(membership, ser.validated_data["usernames"])
        return _conversation_response(request, conversation_id)


@extend_schema(tags=["messaging"], responses={204: None})
class MemberRemoveView(APIView):
    def delete(self, request, conversation_id, username):
        services.remove_member(get_membership(request.user, conversation_id), username)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["messaging"])
class MessageListCreateView(generics.ListAPIView):
    """Messages newest-first (Paging 3 friendly). POST sends a message."""

    queryset = Message.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = MessageSerializer
    pagination_class = NewestFirstPagination

    def get_throttles(self):
        self.throttle_scope = "messages" if self.request.method == "POST" else None
        return super().get_throttles()

    def get_queryset(self):
        return visible_messages(get_membership(self.request.user, self.kwargs["conversation_id"]))

    @extend_schema(request=MessageCreateSerializer, responses={201: MessageSerializer, 200: MessageSerializer})
    def post(self, request, conversation_id):
        membership = get_membership(request.user, conversation_id)
        ser = MessageCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        message, created = services.send_message(membership=membership, **ser.validated_data)
        code = status.HTTP_201_CREATED if created else status.HTTP_200_OK
        return Response(MessageSerializer(message, context={"request": request}).data, status=code)


def _message_for_member(request, message_id):
    message = Message.objects.select_related("conversation").filter(pk=message_id).first()
    if message is None:
        raise NotFound("Message not found.")
    get_membership(request.user, message.conversation_id)
    return message


@extend_schema(tags=["messaging"])
class MessageReactView(APIView):
    @extend_schema(request=EmojiSerializer, responses={204: None})
    def post(self, request, message_id):
        message = _message_for_member(request, message_id)
        ser = EmojiSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.react(message, request.user, ser.validated_data["emoji"])
        return Response(status=status.HTTP_204_NO_CONTENT)

    @extend_schema(responses={204: None})
    def delete(self, request, message_id):
        services.unreact(_message_for_member(request, message_id), request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["messaging"], request=None, responses={204: None})
class MessageUnsendView(APIView):
    def post(self, request, message_id):
        services.unsend(_message_for_member(request, message_id), request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["messaging"], request=None, responses={204: None})
class MessageHideView(APIView):
    def post(self, request, message_id):
        services.hide_for_me(_message_for_member(request, message_id), request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["messaging"])
class AttachmentUploadView(APIView):
    """Upload first, then send a message with attachment_id. Voice notes: kind=voice."""

    parser_classes = [MultiPartParser, FormParser]
    throttle_scope = "uploads"

    @extend_schema(request={"multipart/form-data": AttachmentUploadSerializer}, responses={201: AttachmentSerializer})
    def post(self, request):
        ser = AttachmentUploadSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        attachment = services.upload_attachment(uploader=request.user, **ser.validated_data)
        return Response(
            AttachmentSerializer(attachment, context={"request": request}).data, status=status.HTTP_201_CREATED
        )


@extend_schema(tags=["messaging"], responses={(200, "application/octet-stream"): bytes})
class AttachmentFileView(APIView):
    """Stream an attachment to its uploader or members of the conversation it was sent in."""

    def get(self, request, attachment_id):
        attachment = get_object_or_404(Attachment.objects.select_related("message"), pk=attachment_id)
        message = getattr(attachment, "message", None)
        if message is None:
            if attachment.uploader_id != request.user.pk:
                raise NotFound("Attachment not found.")
        else:
            membership = get_membership(request.user, message.conversation_id)
            if membership.cleared_at and message.created_at <= membership.cleared_at:
                raise NotFound("Attachment not found.")
        if attachment.processing_status != "ready" and attachment.uploader_id != request.user.pk:
            # Others only ever get the processed file, never the original upload.
            raise Conflict(
                "This video is still being processed."
                if attachment.processing_status == "pending"
                else "This video couldn't be processed."
            )
        if settings.USE_S3:
            # Pre-signed and expiring; shown or saved under its own name, as below.
            return HttpResponseRedirect(file_url(attachment.file, attachment.original_name, as_attachment=False))
        content_type = (
            attachment.content_type or mimetypes.guess_type(attachment.file.name)[0] or "application/octet-stream"
        )
        return FileResponse(attachment.file.open("rb"), content_type=content_type, filename=attachment.original_name)
