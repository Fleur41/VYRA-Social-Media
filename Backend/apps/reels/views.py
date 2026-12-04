from django.shortcuts import get_object_or_404
from drf_spectacular.utils import extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.posts.models import Post
from apps.posts.selectors import visible_posts_for, with_viewer_state
from apps.posts.views import _feed_parameters, get_post_for_viewer
from apps.social_graph.selectors import has_blocked

from . import services
from .models import Audio
from .selectors import reels_feed_for
from .serializers import AudioSerializer, AudioUpdateSerializer, ReelCreateSerializer, ReelSerializer


@extend_schema(tags=["reels"])
class ReelsFeedView(generics.ListAPIView):
    """
    Vertical Reels feed. Ranked by default (popular-with-decay, people you follow and your
    interests boosted, creators spaced out, each with a `reason`); ?order=latest is newest first.
    """

    queryset = Post.objects.none()  # schema hint; real queryset in get_queryset()

    def get_serializer_class(self):
        from apps.recommendations.serializers import RankedReelSerializer

        return RankedReelSerializer

    def get_queryset(self):
        return with_viewer_state(reels_feed_for(self.request.user), self.request.user)

    @extend_schema(parameters=_feed_parameters())
    def get(self, request, *args, **kwargs):
        return super().get(request, *args, **kwargs)

    def list(self, request, *args, **kwargs):
        if request.query_params.get("order") == "latest":
            return super().list(request, *args, **kwargs)
        from apps.recommendations.feeds import ranked_reels
        from apps.recommendations.views import ranked_response, wants_refresh

        order = ranked_reels(request.user, refresh=wants_refresh(request))
        return ranked_response(self, request, order, reels=True)


@extend_schema(tags=["reels"])
class ReelCreateView(APIView):
    @extend_schema(request=ReelCreateSerializer, responses={201: ReelSerializer})
    def post(self, request):
        ser = ReelCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        reel = services.create_reel(author=request.user, **ser.validated_data)
        reel = get_post_for_viewer(request, reel.pk)
        return Response(ReelSerializer(reel, context={"request": request}).data, status=status.HTTP_201_CREATED)


@extend_schema(tags=["reels"], responses=ReelSerializer)
class ReelDetailView(APIView):
    def get(self, request, post_id):
        reel = get_post_for_viewer(request, post_id)
        if reel.kind != Post.Kind.REEL:
            raise NotFound("Reel not found.")
        return Response(ReelSerializer(reel, context={"request": request}).data)


def _visible_audio(request, audio_id):
    audio = get_object_or_404(Audio.objects.select_related("creator"), pk=audio_id, creator__is_active=True)
    if has_blocked(audio.creator, request.user):
        raise NotFound("Sound not found.")
    return audio


@extend_schema(tags=["reels"])
class AudioDetailView(APIView):
    @extend_schema(responses=AudioSerializer)
    def get(self, request, audio_id):
        return Response(AudioSerializer(_visible_audio(request, audio_id), context={"request": request}).data)

    @extend_schema(request=AudioUpdateSerializer, responses=AudioSerializer)
    def patch(self, request, audio_id):
        audio = _visible_audio(request, audio_id)
        if audio.creator_id != request.user.pk:
            raise PermissionDenied("Only the creator can change this sound.")
        ser = AudioUpdateSerializer(audio, data=request.data, partial=True)
        ser.is_valid(raise_exception=True)
        ser.save()
        return Response(AudioSerializer(audio, context={"request": request}).data)


@extend_schema(tags=["reels"])
class AudioReelsView(generics.ListAPIView):
    """Reels using a sound (the 'use this audio' page)."""

    queryset = Post.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = ReelSerializer

    def get_queryset(self):
        audio = _visible_audio(self.request, self.kwargs["audio_id"])
        qs = visible_posts_for(self.request.user).filter(kind=Post.Kind.REEL, reel_audio__audio=audio)
        return with_viewer_state(qs.select_related("reel_audio__audio__creator"), self.request.user)
