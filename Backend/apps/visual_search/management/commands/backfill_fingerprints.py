from django.core.management.base import BaseCommand

from apps.posts.models import PostMedia
from apps.visual_search.hashing import dhash


class Command(BaseCommand):
    help = "Compute visual-search fingerprints for images and video thumbnails that don't have one."

    def handle(self, *args, **options):
        done = failed = 0
        for media in PostMedia.objects.filter(phash="").iterator():
            source = media.file if media.media_type == PostMedia.MediaType.IMAGE else media.thumbnail
            if not source:
                continue
            try:
                with source.open("rb") as fh:
                    media.phash = dhash(fh)
            except OSError:
                failed += 1
                continue
            media.save(update_fields=["phash"])
            done += 1
        self.stdout.write(self.style.SUCCESS(f"Fingerprinted {done} media item(s); {failed} failed."))
