# Media permission matrix

Who can see, download, export or search each kind of media, how it's cleaned and when it's
deleted. Enforced on the server: every file is in a private bucket and served through signed links
that expire (`MEDIA_URL_EXPIRE_SECONDS`, 1 hour), issued only after the visibility check for that
object. Code: `common/validators.py`, `apps/downloads/permissions.py`, each app's selectors and
`post_delete` signals (which remove the stored file).

## Matrix

| Media | Who can view | Download / export | Find similar | Metadata cleaning | Deleted when |
|---|---|---|---|---|---|
| **Post photos** | the post's audience: public, followers or close friends (followers only on private accounts); never blocked people | only if the creator turned on `allow_downloads` (off by default); always for the author. Expiring link (`DOWNLOAD_LINK_TTL_SECONDS`, 5 min), re-checked at download time, logged | yes, matching public posts only | EXIF and GPS removed, image re-encoded upright | the post (or the account) is deleted; uploads never attached to a post after 24 h |
| **Post and reel videos** | same as post photos | same as post photos | from the generated thumbnail | transcoded to H.264 MP4 with all metadata dropped (location, device, titles); the original upload is deleted; shown to others only once processed. Also 720p and 480p versions. Thumbnails are new JPEGs | same as post photos (versions included) |
| **Reel original audio** | anyone who can see a reel using it | only original audio (`is_original`) whose creator allowed it (`allow_download`, off by default); licensed music is never exportable | – | – | the audio's creator deletes their account |
| **Story photos and videos** | the story's audience (followers or close friends), minus people the author hid their story from; never after 24 h unless kept | no | no | photos as for posts; videos transcoded without metadata, visible to others only once processed | 24 h after posting, unless it's in a highlight, the author keeps a story archive, or a report on it is still open |
| **Highlights** | the profile's audience; close-friends stories only for current close friends; nothing for people hidden from the author's stories | no | no | as stories | the author removes the story from every highlight (then normal expiry applies) or deletes the account |
| **Avatars** | anyone who can see the profile | no | no | EXIF and GPS removed | replaced or account deleted |
| **Message attachments and voice notes** | members of that chat only | the members can open them through signed links; no public link | no | photos cleaned as above; videos transcoded without metadata (others can open them only once processed); documents and voice notes stored as sent | unsent (any time within 15 min), removed by moderators, or the sender's account deleted |
| **Problem report screenshots** | the person who sent it and VYRA staff in the admin | no | no | EXIF and GPS removed | the report is closed for `SUPPORT_RETENTION_DAYS` (365) or the account is deleted |
| **Visual search query photo** | nobody | – | the photo itself is the query | – | never stored: hashed in memory |
| **Data export archive** | the account owner, through a signed short-lived link after re-entering their password | it is the download | – | – | after `DATA_EXPORT_TTL_DAYS` (7) or when the account is deleted |
| **Live video** | the live's audience while it's on air | no | no | – | never recorded |
| **Calls** | the participants | no | no | – | never stored (peer-to-peer or relayed through TURN) |

## Upload checks
- **Type and size:** images are opened with Pillow and must decode (`MAX_IMAGE_UPLOAD_BYTES`, 10 MB);
  videos are probed with ffprobe for real dimensions and duration (`MAX_VIDEO_UPLOAD_BYTES`, 200 MB);
  message files are capped at `MAX_MESSAGE_FILE_BYTES` (25 MB).
- **Rate limits:** uploads, downloads (30/hour) and visual search (30/hour) are throttled.
- **Malware scanning:** not done yet (needs a provider). Files are never executed or served with
  an executable content type, and they're served from the bucket, not the API host.

## Long-press action sheet
`GET posts/{id}/actions/` returns each action with `enabled` and a `reason`, computed by the same
functions that guard the download endpoints, so the sheet can't offer what the server would refuse:
save, download_media, download_audio, translate_caption, find_similar, share, report,
not_interested.

## Account deletion
Deleting an account deletes its posts, stories, avatar, audio it created, attachments it sent and
its export archives, and the stored files with them. Copies in backups expire within
`BACKUP_RETENTION_DAYS`.

## Open items
1. Malware scanning of uploads once a provider is chosen.
2. A CDN in front of the bucket (signed URLs keep working with a signed-CDN setup), then HLS.
3. Metadata in documents sent in chats (PDF and Office author fields) is kept as sent.
