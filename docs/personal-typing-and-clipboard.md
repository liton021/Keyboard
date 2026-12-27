# Offline personal typing, clipboard and emoji

Version `2026.12.27.1` adds offline word, bigram and trigram counts from 12,953
Bengali and 293,663 English filtered Tatoeba sentences. The original dictionaries
and authored English, Roman Bangla and Bengali conversations complement the
corpus. The Bangla index looks up both the visible word and the Roman input;
Avro still controls the live transliteration. Regression prompts check specific
behaviors, not overall accuracy.

`PredictionEngine` ranks matching context from the preceding two tokens, then
one-token context, then prefix frequency and dictionary alternatives. Personal
counts, accepted suggestions and recency boost eligible candidates. Unicode
emoji are typed candidates alongside words; tones and joined sequences retain
their exact identities. Words are replaced only on an explicit candidate tap.
Emoji insert without an automatic trailing space. Cursor/session changes and
the text before the cursor are checked before a suggestion can replace text.

`PersonalRepository` stores token/context counts, removed suggestions and up to
90 recent emoji in app-private SQLite. `KeyboardService` learns its own completed
eligible tokens and explicit candidates; it does not harvest a clipboard, pasted
message or field history into the model. Short preceding text is read transiently
for prediction/edit verification. Recent word deletions compensate the latest
learning event. Learning uses a serialized background worker, and generation
checks prevent queued writes from restoring data after a clear operation.
Private/password fields and `IME_FLAG_NO_PERSONALIZED_LEARNING` suppress personal
learning and personal suggestions. Learning and recent-emoji settings are separate.

`ClipboardRepository` owns a separate SQLite database and app-private image
files. History records text up to 65,536 characters and readable image clips up
to 8 MiB each, with a 50 MiB image budget. It keeps up to 50 recent clips and
100 pinned clips. The newest seven unpinned clips are exempt from expiry. Older
unpinned clips expire after one hour by default, with 24-hour and manual-retention
settings. Pinned text and image files survive a reboot. Recent/Pinned tabs open
from the clipboard icon in the toolbar; each card has its own pin button. Copies
refresh the open panel, and decoding an image does not hold up text capture.
Opening the keyboard does not refresh a clip's copy time or resurrect a cleared
item; an explicit new copy does. Native upgrades retain existing clipboard rows.
Sensitive-marked clips and known private editor contexts are excluded. Android
and the source application control what clipboard data and image URIs are
available; a keyboard cannot recover historical copy events while its service
was not running or import another keyboard's private history.

Clipboard thumbnails load only for bound cards and share a bounded cache.
Image paste checks the receiving editor's MIME types, ends composing, and uses
`InputConnectionCompat.commitContent`. Each send gets a separate content URI
and temporary read access, including the API 24 compatibility path. Deleting a
history card therefore preserves an in-flight send. Temporary send files/grants
are cleaned after an hour on subsequent repository access. Unsupported editors
show a short message instead of receiving an internal URI as text.

`EmojiCatalog` is generated from the pinned Unicode Emoji 17.0 data and includes
all 3,944 fully-qualified sequences. The bundled AndroidX Emoji2 1.7.0 font
provides offline rendering in the picker and candidate row. The receiving app
still controls rendering in its own editor. Search has its own small key grid,
so queries do not take over the destination editor or train the typing model.
Search supports official English names and a small Bengali/Roman Bangla alias
set; it is not a complete Bengali translation of all emoji names.

App backup is disabled. Native app updates and phone restarts retain data;
uninstalling or clearing app data removes learned tokens, recents and clips.
These features make no network requests. Existing optional voice dictation
continues to use the configured provider only when the user starts recording.

CI checks the model with JVM suites and actual Android API 24/36 editors:
layout bounds, completion and next-word insertion, emoji variants/whole-sequence
deletion, catalogue/font coverage, live cross-app clipboard capture, clipboard
text/image insertion, pinning, expiry, schema upgrades, clear and private-field
rules. The Android 36 run also reboots the emulator to check pinned text/images. Screenshots
and test content are synthetic. Existing migration, Live/Record, navigation and
typing-performance regressions remain enabled.
