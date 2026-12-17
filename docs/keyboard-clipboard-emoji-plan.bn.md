# Clipboard ও emoji: reference, আচরণ এবং implementation plan

ব্যবহারকারীর তিনটি clipboard screenshot এবং emoji requirement অনুযায়ী
`2026.12.17.4`-এর গৃহীত design। এটি আগের
[layout ও personalization নকশার](keyboard-personalization-plan.bn.md) অংশ।
Release-এর exact commit ও যাচাইয়ের ফল CI artifact-এ আলাদাভাবে নথিভুক্ত হবে।

## ১. ছবির মতো clipboard panel

Toolbar-এর clipboard icon থেকে panel খুলবে। Panel keyboard-এর একই জায়গা ও
উচ্চতা নেবে, ফলে editor উপর-নিচে লাফাবে না। Android hide/switcher controls-এর
বিদ্যমান bottom clearance কার্যকর থাকবে। Back arrow বা system Back প্রথমে
panel বন্ধ করে letter keyboard-এ ফিরবে।

Header-এ ছবির মতো back arrow, `Clipboard`, history switch ও pencil থাকবে।
নিচে `Recent` ও `Pinned` section, দুই column-এ text/image card এবং vertical
scroll থাকবে। Card-এর উচ্চতা content অনুযায়ী হবে; দুই column স্বাধীনভাবে
card সাজাবে। বড় text card-এ সংক্ষিপ্ত preview থাকলেও paste-এ পুরো text যাবে।

নতুন তিনটি reference-ই **706 × 1568 px**। Pixel boundary scan থেকে:

| অংশ | মাপ / অবস্থান |
|---|---|
| Clipboard panel-এর শুরু | y ≈ 988; letter keyboard-এর মতো একই শুরু |
| প্রথম screenshot-এ left card | x ≈ 10–345; চওড়া ≈ 336 px |
| প্রথম screenshot-এ right card | x ≈ 360–695; চওড়া ≈ 336 px |
| বাইরের horizontal margin | ≈ 10 px |
| দুই column-এর দৃশ্যমান ফাঁক | ≈ 14 px |
| প্রথম text card | y ≈ 1097–1286; উচ্চতা ≈ 190 px |
| তার পরের ছোট left card | y ≈ 1299–1394; উচ্চতা ≈ 96 px |
| Card-এর vertical gap | ≈ 12–13 px |

JPEG smoothing ও threshold-এর কারণে প্রায় 1–2 px অনিশ্চয়তা আছে। Header
icon, text baseline ও corner radius-ও screenshot overlay-এ মিলিয়ে নিতে হবে;
এখানে সেগুলোর অযাচাইকৃত exact মাপ দেওয়া হচ্ছে না। Keyboard width অনুযায়ী
scale হবে; 336 px-কে সব ফোনে fixed dp ধরা হবে না।

## ২. Clipboard-এর কাজ

- **Capture:** Android `ClipboardManager` থেকে text ও readable image clip
  নেবে। Default IME হিসেবে Android যে clipboard access দেয় সেটিই ব্যবহার
  করবে; আগের Gboard history স্বয়ংক্রিয়ভাবে import হবে না। Service/process
  বন্ধ থাকার সময়ের প্রতিটি copy event পরে উদ্ধার করার দাবি করা যাবে না।
  Keyboard খোলার সময় current clip-এর সঙ্গে history মিলিয়ে নেবে।
- **Text paste:** card-এ একবার tap করলে active composition শেষ করে বর্তমান
  cursor/selection-এ সম্পূর্ণ text একবার insert করবে। Successful paste-এর
  পরে selection state ও prediction context নতুন করে যাচাই হবে।
- **Image:** screenshot-এর মতো image thumbnail থাকবে। Original image-এর
  readable copy app-private files-এ, thumbnail আলাদা ছোট cache-এ থাকবে। শুধু
  অন্য app-এর অস্থায়ী URI রেখে দিলে pin restart-এর পরে হারাতে পারে। URI
  access না পেলে usable image হিসেবে record করবে না। Network URL fetch করে
  clipboard image বানানো এই capture flow-এর অংশ নয়।
- **Image paste:** editor-এর accepted MIME type অনুযায়ী
  `InputConnectionCompat.commitContent()` দিয়ে original image পাঠাবে।
  Target app image গ্রহণ না করলে card/history থাকবে এবং ওই field-এ image
  paste অসমর্থিত জানাবে। Image-এর বদলে internal file path লেখা বসবে না।
- **Pin/unpin/delete:** card ধরে menu; pencil-এ বহু card select করে
  pin/unpin/delete। Text card edit এবং নতুন text clip যোগ করার action থাকবে।
- **Retention:** প্রাথমিক default-এ unpinned Recent ১ ঘণ্টা পরে expire হবে;
  Pinned ম্যানুয়ালি unpin/delete না করা পর্যন্ত থাকবে। Retention settings-এ
  বদলানো যাবে। একই item পুনরায় copy করলে duplicate card না বানিয়ে recent
  time বদলাবে, pin অবস্থা বজায় থাকবে।
- **History switch:** বন্ধ করলে নতুন clip জমবে না। আগে রাখা item মুছতে
  পৃথক clear/delete action থাকবে। History বন্ধ করা prediction-learning-এর
  switch বদলাবে না।
- **Limits:** recent item count, text length, image bytes ও মোট storage-এর
  সীমা থাকবে। Unpinned পুরোনো item দিয়ে cleanup শুরু হবে। Pinned item
  নিঃশব্দে বাদ যাবে না; pin/storage limit পূর্ণ হলে ব্যবহারকারীকে জানাবে।
- **Sensitive/private context:** Android sensitive-marked clip history-তে
  জমবে না। Password/private editor-এ history capture বন্ধ এবং saved personal
  card panel আড়াল থাকবে। Clipboard-এর সব content অনুমান করে sensitive কি
  না নিশ্চিত চেনা যায় না; capture controls ও delete তাই সরাসরি থাকবে।
- **Prediction:** clipboard history বা bulk pasted content থেকে নিজের থেকে
  শব্দ/emoji association শেখাবে না। User-এর keyboard typing ও গ্রহণ করা
  candidate থেকেই contextual শেখা হবে।

SQLite-এ clip id, kind, content hash, text/file reference, MIME type, created/
last-copied time, pinned state এবং expiry থাকবে। Image decode, thumbnail,
hash ও disk কাজ background-এ হবে। App-private original image OS-evictable
thumbnail cache-এর ওপর নির্ভর করবে না। Delete/expiry-এ সংশ্লিষ্ট files-ও
মুছবে; চলমান paste-এর read permission/stream হঠাৎ ভাঙবে না।

Image সরবরাহে non-exported `FileProvider` বা সমতুল্য provider এবং নির্দিষ্ট
URI-র read grant লাগবে। API 25+ এর grant flag এবং API 24-এর explicit
compatibility permission flow আলাদাভাবে যাচাই করতে হবে। Target editor বদলে
গেলে অসমাপ্ত asynchronous paste নতুন editor-এ পাঠানো যাবে না।

## ৩. কমা ধরে সম্পূর্ণ emoji picker

Comma tap-এ আগের মতো comma; long-press-এ emoji panel। Comma-র ওপরে ছোট smiley
hint থাকবে, যাতে long-press action বোঝা যায়। নতুন bottom-row key যোগ করে
ব্যবহারকারীর পরিচিত key position বা spacebar-এর অনুপাত বদলাবে না।

Picker-এ থাকবে:

- `Recently used` এবং smileys/emotion, people/body, animals/nature,
  food/drink, travel/places, activities, objects, symbols ও flags category।
- প্রকাশিত স্থিতিশীল Unicode emoji data থেকে পূর্ণ standard catalogue;
  অল্প কিছু emoji হাতে লিখে রেখে তাকে সম্পূর্ণ picker বলা যাবে না। Data ও
  artwork/font-এর version, license এবং covered sequences নথিভুক্ত হবে।
- Category navigation, scrollable emoji grid, search, backspace এবং `ABC`
  দিয়ে letter keyboard-এ ফেরা। Search text editor-এ যাবে না এবং typing
  dictionary-তে শেখা হবে না। বাংলা, Roman বাংলা ও English keyword সমর্থন
  starter metadata/aliases অনুযায়ী থাকবে।
- প্রযোজ্য emoji ধরে skin tone/variant নির্বাচন; বেছে নেওয়া exact variant
  মনে রাখা। Family/gender, flag ও ZWJ sequence সম্পূর্ণভাবেই insert হবে।
- সফল insert-এর পরে recently used-এ একবার update; সর্বশেষটি আগে। Picker
  খোলা, scroll বা preview দেখাকে ব্যবহার হিসেবে count করা হবে না।
- Emoji-র পরে নিজে থেকে space বসবে না, যাতে `😂🤣` বা `❤️❤️` লেখা যায়।
  Adjacent word/emoji শেখার সময় whitespace ছাড়াও boundary বোঝা দরকার।
- Backspace-এ পুরো emoji cluster মুছবে; skin tone, flag-এর অর্ধেক বা family
  sequence-এর অংশ ফেলে রাখবে না। পুরোনো API 24 ICU-র আচরণের সঙ্গে bundled
  Unicode sequence/grapheme data মিলিয়ে fallback লাগবে।

পুরোনো Android-এও picker ও suggestion row-এ modern emoji দেখাতে bundled
font + EmojiCompat বা সমমানের offline rendering দরকার। Emoji catalogue ও
renderer-এর coverage CI-তে মিলবে; font-এ না থাকা sequence-কে খালি box দেখিয়ে
সমর্থিত বলা যাবে না। APK size/startup cost মাপতে হবে। Editor-এ Unicode text
commit হবে; অন্য app কীভাবে আঁকবে তা ওই app/font-এর support-এর ওপরও নির্ভরশীল।

## ৪. Recent emoji এবং ব্যক্তিগত emoji prediction

**Recent** হলো সরাসরি ব্যবহার তালিকা। **Context learning** হলো কোন শব্দ বা
emoji-র পরে কোন emoji ব্যবহারকারীর পছন্দ, সেটি শেখা। একটির জায়গায় অন্যটি
দিয়ে requirement পূরণ হয়েছে বলা যাবে না।

| শেখার ধরন | উদাহরণ | ফলের লক্ষ্য |
|---|---|---|
| Emoji ব্যবহার | 😊 বেশি/সম্প্রতি ব্যবহার | recents ও পছন্দভিত্তিক অগ্রাধিকার |
| Word → emoji | `ধন্যবাদ → ❤️`, `thanks → 🙏` | একই শব্দের পরে সেই emoji |
| দুই word → emoji | `good night → 🌙`, `onek moja → 😂` | নির্দিষ্ট কথার জন্য ভালো emoji |
| Emoji → emoji | `😂 → 🤣`, `❤️ → 🥰` | পরিচিত emoji combination |
| Variant পছন্দ | `👍🏽` | tone বাদ দিয়ে অন্য variant না দেখানো |

এগুলো শেখার উদাহরণ; সব ব্যবহারকারীর জন্য একই association চাপানো হবে না।
English, বাংলা Unicode ও Roman বাংলা context-এ একই learning pipeline চলবে।
শুরুর সাধারণ keyword association-এর সঙ্গে user usage, frequency, recency,
explicit suggestion গ্রহণ এবং context confidence মিলে rank হবে।

Prediction data-তে candidate kind (`word`/`emoji`) স্পষ্ট থাকবে। Emoji-কে
ordinary word ধরে completion replacement বা trailing-space rule চালানো
যাবে না। Partially composed word থাকলে সেটি রেখে প্রাসঙ্গিক emoji insert
করবে। সাধারণ অবস্থায় শক্তিশালী emoji থাকলে একই তিন-slot row-এ শব্দের
পাশে emoji আসবে; emoji chain-এর context-এ পরের emoji প্রাধান্য পেতে পারবে।
ব্যবহারকারীর অনুমতি ছাড়া word-কে emoji-তে auto-replace করবে না।

Personal database-এ exact emoji sequence, count, last-used, accepted count,
আগের ১–২টি token, variant preference এবং suppressed association থাকবে।
Unicode presentation alias canonical করা যাবে, তবে skin-tone/gender/ZWJ
পার্থক্য হারানো যাবে না। Recent list ও association আলাদা record/limit পাবে।
Learned index memory-তে পড়বে; save background-এ হবে।

শুধু editor-এ সফল insert শেখা হবে। সদ্য ঢোকানো emoji মুছে/undo করলে সেই
context-এর learning event প্রত্যাহার করতে হবে; callback/restart-এ দ্বিগুণ
count হবে না। App/editor বা যাচাই করা cursor change-এ context reset হবে।
`Learn my typing` বন্ধ থাকলে contextual word/emoji learning থামবে;
`Remember recent emoji` আলাদাভাবে recent history নিয়ন্ত্রণ করবে। Private
field-এ দুটোই বন্ধ এবং ব্যক্তিগত prediction পড়ে দেখানোও বন্ধ থাকবে।
`Clear recent emoji`, `Clear learned associations` ও নির্দিষ্ট suggestion
সরানোর action থাকবে। Restart/update-এ data থাকবে; uninstall/data clear-এ
মুছে যাবে।

## ৫. বাস্তবায়নের কাঠামো ও পরীক্ষা

বর্তমানে comma long-press শুধু placeholder toast দেখায়; clipboard manager,
image provider বা emoji catalogue নেই। `KeyboardService`-এর মধ্যে সব storage/
catalogue code না ঢুকিয়ে `ClipboardRepository`, `EmojiCatalog`, personal
repository এবং panel renderer আলাদা রাখা হবে। Letters, clipboard ও emoji
panel-এর state editor session-এর সঙ্গে যুক্ত থাকবে। Live/Record চলাকালীন
panel action-এর transition স্পষ্ট হবে; visible Live text ownership এবং
cancel/finish behavior অক্ষুণ্ণ রেখে panel খোলা/বন্ধ যাচাই হবে।

GitHub Actions-এ API 24/36 verification-এর লক্ষ্য:

1. Text copy → card → exact paste; selection/composition; duplicate;
   switch off; pin/unpin; edit/delete; expiry ও storage cleanup।
2. Image thumbnail/original persistence; supported editor-এ আসল image
   delivery; unsupported MIME ও expired URI; API 24 read grant; editor
   বদলালে pending paste আটকে দেওয়া।
3. Reference-মেলা Recent/Pinned/image-card screenshot, scroll, long text,
   light/dark, বড় font, ফিরে আসা এবং hide/switcher clearance। সব screenshot
   ও test fixture হবে synthetic content দিয়ে।
4. Comma tap বনাম hold, সম্পূর্ণ catalogue/data integrity, category/search,
   skin tones, ZWJ/flags, repeated emoji এবং cluster backspace।
5. Emoji recents restart-এর পরে থাকা; repeated word/emoji use-এ ranking
   উন্নতি; unrelated context-এ candidate অযথা উঠে না আসা; no-space emoji;
   remove/undo; clear ও private/no-personalized-learning guard।
6. Keyboard typing latency, panel scroll/image decode, emoji font startup,
   APK size এবং existing word/voice regression checks।

## Android/Unicode reference

- [Android clipboard](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste)
- [Keyboard image insertion](https://developer.android.com/develop/ui/views/touch-and-input/image-keyboard)
- [EmojiCompat, bundled font এবং IME integration](https://developer.android.com/develop/ui/views/text-and-emoji/emoji2)
- [Unicode emoji keyboard/display data](https://unicode.org/Public/emoji/latest/emoji-test.txt)

Build-এ `latest` URL পরিবর্তনশীল dependency হিসেবে ব্যবহার করা যাবে না;
প্রকাশিত version, checksum ও license pin করে catalogue তৈরি করতে হবে।
