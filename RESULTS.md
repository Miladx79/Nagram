# r13-delete — "Delete downloaded file" says Deleted but the media stays

Branch `r13-delete`, base origin/main 7608900 (1278). Not merged, not released.

## Cause (verified on this base)
User case: 6.4 MB video in his own 1-member channel. Menu `nkbtn_deldlcache` → `TelegramUtil.clearMessageCaches`.

1. **Video qualities never go back to "not downloaded".** Channel videos usually come with `media.alt_documents` (several qualities). For them `MessageObject.mediaExists()` returns `highestQuality.isCached()`, i.e. "uri scheme is file://". `VideoPlayer.VideoUri.updateCached()` only turns tg:// into file://, never back, and `checkMediaExistance()` ends with `mediaExists = highestQuality.isCached()`. So even after the file is gone, the cell keeps "downloaded" (no download arrow, size shown) and keeps autoplaying from the stale `cachedQuality` path.
2. **Only one of the files was handled.** Cancel + delete used `msg.getDocument()`, which for multi-quality videos is the chosen quality, not the original `media.document`. The original's `forceCache` copy and partial files were not covered.
3. **Save-to-Gallery copies were skipped.** For channel media with "Save to Gallery" on, FileLoader stores the file in `Android/media/<pkg>/Nagram/Nagram Video|Images` (path kept in FilePathDatabase). `addIfManaged` only accepted paths under `EnvUtil.getTelegramPath()` (`Android/data/...`), so that file was never deleted.
4. **The cell was not rebuilt** (only `updateButtonState`), so the autoplaying ImageReceiver kept playing, and **the bulletin always said "Deleted"**, even when nothing was removed.

## Fix (3 files)
- `tw/nekomimi/nekogram/utils/TelegramUtil.java`
  - `messageDocuments`: chosen quality + original `media.document` + all `alt_documents` (incl. m3u8 manifests), deduped. Used for cancel and delete.
  - New `addIfLoaderManaged`: a path FileLoader resolved (getPathToMessage / getPathToAttach(doc,false)) is deleted if inside Telegram storage (as before) **or** inside Nagram's own public gallery dirs (`FileLoader.checkDirectory(MEDIA_DIR_IMAGE_PUBLIC / MEDIA_DIR_VIDEO_PUBLIC)`), with a proper directory-boundary check. `attachPath` and `document.localPath` (the user's own picked/sent files) are never deleted outside Telegram storage; attachPath handling is unchanged from 1278 (only inside Telegram storage).
  - On UI thread after deleting: `resetVideoQualities()` + `checkMediaExistance()`, `loadingCancelled = true`, `forceUpdate = true`, then `chatAdapter.updateRowWithMessageObject(msg, true, false)` so the cell is fully rebound (download button back, autoplay stops).
  - Bulletin: "Deleted" only if nothing remains; else "External file is skipped." (a file outside Telegram storage, e.g. the sender's original) or "An error occurred." (delete failed). Existing strings only, EN+FA already present.
- `org/telegram/messenger/MessageObject.java`: new `resetVideoQualities()` (clears videoQualitiesCached/videoQualities/highest/thumb/cachedQuality so they are rebuilt with fresh tg:// / file:// uris).
- `org/telegram/ui/Cells/ChatMessageCell.java` (1 line): the video autoplay condition that streams a not-downloaded video now also requires `!loadingCancelled` (same rule the photo branch already uses). Without this, the rebind would immediately start streaming/re-downloading the video when auto-download is on. `loadingCancelled` is set only by the user cancelling a download or by this action, and is cleared when the user taps play/download.

No new settings, no new strings.

## Tests
- build-check (apk=y) on b5e879b: green (run 50347867643, both jobs success).
- No JVM test: no JDK in this sandbox and the repo's CI does not run unit tests; the only pure logic (`isInsideDir`) is a 3-line prefix check reviewed by hand.
- Self-review of the full diff: download/forward/theme/network paths untouched; only callers of `clearMessageCaches` (ChatActivity `nkbtn_deldlcache`) are affected, plus the one `loadingCancelled` guard.

## Risks
- Gallery copy of a channel video saved by "Save to Gallery" is now deleted too (intended per bug); the system gallery may show a stale entry until MediaStore rescans.
- If auto-download is on, the video now stays not-downloaded in that chat session until the user taps it (by design); reopening the chat creates new MessageObjects, and auto-download may fetch it again, same as official Telegram after clearing cache.
- `checkMediaExistance()` moved to the UI thread (same as upstream ChatActivity calls it).

## تست روی گوشی
1. اپ این بیلد را نصب کن. در کانال «Download» همان ویدیوی ۶٫۴ مگابایتی را باز کن تا کامل دانلود شود (بدون فلش دانلود، پخش خودکار).
2. روی پیام نگه دار ← «حذف فایل دانلودشده».
3. باید: پخش خودکار قطع شود، دکمهٔ دانلود (فلش) دوباره روی ویدیو بیاید، پیام «حذف شد».
4. روی ویدیو بزن: باید دوباره دانلود/استریم شود (یعنی واقعاً پاک شده بود).
5. اگر «ذخیره در گالری» برای کانال‌ها روشن است: در گالری پوشهٔ Nagram Video را ببین؛ کپی همین ویدیو هم باید پاک شده باشد.
6. یک فایل/ویدیو که خودت از حافظهٔ گوشی فرستادی را امتحان کن: فایل اصلی تو در گوشی نباید پاک شود؛ اگر چیزی باقی ماند پیام «فایل خارجی نادیده گرفته شد.» می‌آید.
7. یک آلبوم چندعکسی و یک عکس معمولی را هم امتحان کن.

## Release lines
- FA: رفع مشکل «حذف فایل دانلودشده» که پیام «حذف شد» می‌داد ولی ویدیو (به‌خصوص ویدیوهای چندکیفیتی و کپی گالری) همچنان دانلودشده می‌ماند و پخش می‌شد.
- EN: Fixed "Delete downloaded file" showing "Deleted" while the video (multi-quality videos and Save-to-Gallery copies) stayed downloaded and kept playing.

## CI
build-check workflow_dispatch apk=y, run 50347867643 on b5e879b: Compile Java/Kotlin = success, Build APK = success.
https://github.com/Miladx79/Nagram/actions/runs/50347867643
