# Gboard reference-এর মাপ, clipboard, emoji ও ব্যক্তিগত suggestions-এর পরিকল্পনা

ব্যবহারকারীর দুই screenshot থেকে নেওয়া মাপ ও গৃহীত implementation design।
`2026.12.17.4`-এর code এই নকশা অনুযায়ী তৈরি হচ্ছে; release-এর exact commit
ও পরীক্ষার ফল GitHub Actions-এর verification artifact-এ থাকবে।

পরবর্তী user requirement-এ clipboard history, pinned text/image card, comma
long-press-এ সম্পূর্ণ emoji picker, recent emoji এবং context অনুযায়ী emoji
শেখা যোগ হয়েছে। এগুলো একই revision-এর অংশ। মাপ, আচরণ, storage ও পরীক্ষার
বিস্তারিত [clipboard ও emoji পরিকল্পনায়](keyboard-clipboard-emoji-plan.bn.md)।

## ১. বর্তমান সমস্যার কারণ

- `SuggestionEngine` শুধু prefix মেলায়; source word-list-এর ক্রমই ranking।
  তালিকায় English 35,000 ও বাংলা 40,000 শব্দ থাকলেও ব্যবহারভিত্তিক frequency
  বা আগের শব্দের context নেই।
- `requestSuggestions()` active composition ছাড়া চলে না। Space দেওয়ার পরে
  next-word prediction হয় না।
- `KeyboardUiState.suggestionSlots()` বর্তমান শব্দকে মাঝখানে রেখে সর্বোচ্চ দুটি
  বিকল্প দেখায়; বর্তমান শব্দ না থাকলে তিনটি slot-ই ফাঁকা করে।
- `updateSuggestionViews()` ফাঁকা slot-এ `Suggestions` / `টাইপ করুন` লেখে।
- কোনো personal word বা word combination স্থায়ীভাবে সংরক্ষিত হয় না।
- দ্বিতীয় reference-এ `onek`-এর পরে `din / besi / kichu` দেখা যায়। Roman হরফে
  বাংলা লেখা ব্যক্তিগত শেখার একটি প্রাথমিক requirement; English layout মানেই
  কেবল English শব্দ ধরে নেওয়া যাবে না।

## ২. Screenshot থেকে নেওয়া মাপ

দুইটি সংযুক্ত JPEG-ই **706 × 1568 px**। একই scanline-এ key surface-এর সীমানা
পরীক্ষায় দুই ছবির নিচের পাঁচ সারির geometry মিলে গেছে। নিচের মাপ screenshot
pixel-এ; JPEG compression ও edge smoothing-এর জন্য প্রায় 1–2 px অনিশ্চয়তা
আছে। এগুলো device-এর dp মাপ নয়।

| অংশ | Screenshot-এ মাপ / অবস্থান |
|---|---|
| Keyboard panel-এর উপরের সীমানা | y ≈ 988 |
| প্রথম/শেষ key-এর বাইরের ফাঁক | ≈ 7 px |
| সাধারণ key-এর চওড়া | ≈ 62 px; rounding-এ 61–63 px |
| পাশাপাশি key-এর দৃশ্যমান ফাঁক | ≈ 8 px; edge threshold-এ প্রায় 7–9 px |
| Number surface | y ≈ 1069–1135; উচ্চতা ≈ 66–67 px |
| QWERTY surface | y ≈ 1148–1217; উচ্চতা ≈ 70 px |
| Home-row surface | y ≈ 1232–1302; উচ্চতা ≈ 71 px |
| Shift-row surface | y ≈ 1316–1386; উচ্চতা ≈ 71 px |
| পাশাপাশি letter row-এর শুরুতে দূরত্ব | ≈ 84 px |
| Number থেকে QWERTY surface-এর ফাঁক | ≈ 12 px |
| অন্য key row-এর মধ্যের দৃশ্যমান ফাঁক | ≈ 13–14 px |
| Home-row-এর প্রথম key বনাম Q | x ≈ 42 বনাম 7; offset ≈ 35 px |
| Shift / Backspace surface-এর চওড়া | ≈ 97 / 98 px |
| Bottom-row surface | y ≈ 1400–1474; উচ্চতা ≈ 75 px |
| Spacebar surface | x ≈ 251–523; চওড়া ≈ 273 px, panel width-এর ≈ 38.7% |
| Bottom keys-এর পরে screen-এর শেষ পর্যন্ত | ≈ 93 px; system controls-সহ |

Bottom row-এর ছয়টি cell-এর লক্ষ্য অনুপাত:

```text
?123  :  comma  :  globe  :  space  :  dot  :  enter
 1.5  :    1    :    1    :    4    :   1   :   1.5
```

বর্তমান code-এ তা `1.4 : 1 : 1 : 4.2 : 1 : 1.4`। শুধু weight পাল্টালেই সব
alignment ঠিক হয় না: `LinearLayout` key margin বাদ দেওয়ার পরে weight ভাগ
করে। তাই row-ভেদে key সংখ্যা বদলালে letter cell-এর চওড়াও বদলে যেতে পারে।
লক্ষ্য হবে আগে common column-এর cell boundary স্থির করা, তারপর তার ভেতরে key
surface-এর margin বসানো। Home row-তে দুই পাশে অর্ধেক cell এবং Shift/Backspace-এ
দেড় cell থাকবে।

Portrait-এ available keyboard width / 706 দিয়ে reference-এর দূরত্ব scale
করতে হবে। একই available width ও system font scale-এ screenshot overlay করে
key bounds, label baseline, radius, toolbar এবং bottom row মিলিয়ে দেখতে হবে।
Landscape-এ height সীমিত থাকবে। Android-এর hide/switcher controls-এর জন্য
বিদ্যমান `max(48 dp, navigation inset) + 8 dp` clearance কার্যকর থাকবে; ওই
system অংশে ভিন্ন ফোনে একই screenshot height চাপিয়ে দেওয়া যাবে না।

## ৩. Suggestions-এর ব্যবহার

1. **ফাঁকা editor:** পরিচিত tools row; candidate area-তে `Suggestions`,
   `টাইপ করুন` বা অন্য instructional placeholder থাকবে না।
2. **আংশিক শব্দ:** prefix এবং আগের ১–২টি শব্দ মিলিয়ে completion। যেমন `hel`
   থেকে `hello / help`; ব্যক্তিগত Roman বাংলা শব্দও candidate হতে পারবে।
   ব্যবহারকারীর হুবহু লেখা গ্রহণের সুযোগ থাকবে।
3. **Space বা candidate গ্রহণের পরে:** সম্পন্ন শব্দের context থেকে সর্বোচ্চ
   তিনটি next word। যেমন `onek ` থেকে `din / besi / kichu`, `how are ` থেকে
   `you`, অথবা `আমি ভালো ` থেকে `আছি`। এগুলো লক্ষ্য আচরণের উদাহরণ।
4. **Candidate-এ tap:** completion হলে যাচাই করা composing span replace;
   next word হলে cursor-এ insert। Word গ্রহণের পরে একটি প্রয়োজনীয় space
   এবং পরের prediction আসবে; punctuation বা আগে থাকা space-এ double space হবে না।
5. **Cursor/selection/editor বদল:** পুরোনো candidate নিষ্ক্রিয় হবে। নতুন
   অবস্থান যাচাইয়ের পরে নতুন prediction হবে; পুরোনো শব্দ replace হবে না।
6. **বানান:** কাছাকাছি ভুল key-এর সীমিত বিকল্প দেওয়া যাবে। ব্যবহারকারীর
   শব্দ নিজে থেকে পাল্টানোর autocorrect এই পরিবর্তনের requirement নয়।
7. **Emoji:** শব্দের সঙ্গে একই candidate row-এ প্রাসঙ্গিক emoji আসবে।
   ব্যবহারকারী `ধন্যবাদ ❤️` বা `good night 🌙` বারবার গ্রহণ করলে সংশ্লিষ্ট
   context-এ emoji-টির অগ্রাধিকার বাড়বে। Emoji candidate শব্দ replace না করে
   cursor-এ insert হবে; emoji-এর পরে বাধ্যতামূলক space হবে না।

## ৪. ফোনে কীভাবে শেখা সংরক্ষণ হবে

প্রস্তাব: **app-private SQLite database + memory-তে prediction index**।
বিদ্যমান `SettingsRepository`-তে শুধু learning-এর switch থাকবে; শব্দ ও
combination-এর structured data আলাদা database-এ থাকবে। Database-এর owner হবে
একটি repository, এবং read/write হবে background worker-এ। প্রতি keypress-এ
disk query/write বা network request লাগবে না।

| Record | তথ্য | ব্যবহার |
|---|---|---|
| Personal word | normalized token, display form, script/mode, use count, accepted count, last used | নতুন নাম, Roman বাংলা এবং পছন্দের শব্দের completion |
| দুই শব্দের জোড়া | previous word, next word, mode/script, count, last used | `onek → din` |
| তিন শব্দের combination | previous two words, next word, mode/script, count, last used | `onek din → por` |
| Recent emoji | exact emoji sequence, last used, use count | picker-এর Recently used |
| Emoji combination | আগের ১–২টি word/emoji, next emoji, count, accepted count, last used | `good night → 🌙`, `😂 → 🤣` |
| Suppressed suggestion | token/phrase identifier | ব্যবহারকারী সরানো suggestion আবার সঙ্গে সঙ্গে না ফেরানো |

উদাহরণ: `onek din por` সম্পূর্ণ করে লিখলে `onek`, `din`, `por`-এর ব্যবহার;
`onek → din`, `din → por`; এবং `onek din → por`-এর count বাড়বে। বারবার
ব্যবহার করলে একই context-এ সেগুলো আরও আগে আসবে। সম্পূর্ণ message-এর আলাদা
copy রাখার দরকার নেই; তবে শেখা শব্দ এবং ছোট combination-ও ব্যক্তিগত তথ্য।

শেখার নিয়ম:

- গৃহীত/সম্পন্ন শব্দ শিখবে; প্রতিটি অর্ধেক বানান স্থায়ীভাবে জমবে না।
  অজানা শব্দের passive promotion-এ পুনর্ব্যবহার এবং স্পষ্ট candidate গ্রহণে
  বেশি weight দিলে একবারের ভুল বানান কম জমবে।
- শেষের শব্দ মুছে আবার ঠিক করলে সাম্প্রতিক শেখার event প্রত্যাহার/সংশোধন
  করতে হবে। একই editor callback/restart-এ একই commit দুবার শেখা যাবে না।
- Sentence boundary, editor/app পরিবর্তন এবং যাচাই করা cursor move-এ learning
  context reset হবে। আলাদা message জুড়ে অনিচ্ছাকৃত combination বানাবে না।
- English ও Roman বাংলা একই Latin script-এ সহাবস্থান করতে পারবে; বাংলা
  Unicode-এর canonical normalization হবে। বাংলা phonetic-এর raw case-sensitive
  mapping অক্ষুণ্ণ থাকবে।
- নতুন database-এ starter prediction ও সাধারণ শব্দের ভালো ranking লাগবে।
  ব্যবহারকারীর আগের Gboard-এ শেখা শব্দ এই app-এ স্বয়ংক্রিয়ভাবে আসে না।
- প্রথম সীমা হিসেবে প্রায় 20,000 personal word এবং 50,000 combination রাখা
  যেতে পারে। কম ব্যবহৃত পুরোনো entry ছাঁটা এবং frequency-এর সময়ভিত্তিক decay
  memory ও database-এর বৃদ্ধি নিয়ন্ত্রণ করবে। Benchmark দেখে সীমা স্থির হবে।
- Emoji-কে code point-এ ভেঙে word শেখানো যাবে না। সম্পূর্ণ Unicode sequence,
  skin tone ও ZWJ combination অক্ষুণ্ণ রেখে আলাদা candidate kind হিসেবে রাখতে
  হবে। Recent emoji এবং contextual emoji learning-এর ব্যবহারও আলাদা হবে।

## ৫. Ranking এবং প্রথম দিন থেকেই মান

শুধু বড় dictionary quality নিশ্চিত করে না। Candidate সংগ্রহের উৎস হবে
bundled word-frequency index, প্রাসঙ্গিক starter combinations, personal word,
personal দুই/তিন শব্দের combination এবং ব্যক্তিগত emoji association।

Score-এ prefix/script মিল, context-এর নির্দিষ্টতা, ব্যবহারের সংখ্যা,
candidate গ্রহণের সংখ্যা, সাম্প্রতিক ব্যবহার এবং সাধারণ frequency থাকবে।
শক্তিশালী personal দুই-শব্দ context সাধারণ one-word context-এর আগে আসবে;
তথ্য কম হলে সাধারণ model-এ ফিরে যাবে। নতুন বা ভুল শেখা একটি entry যেন সব
ভালো candidate সরিয়ে না দেয়, তার জন্য confidence/weight সীমা থাকবে।

বাংলা ও Roman বাংলার সাধারণ কথ্য বাক্যসহ license যাচাই করা starter data
দরকার। বর্তমান word-list-এর source order-কে verified frequency বলে ধরা
যাবে না। কয়েকটি hard-coded উদাহরণ পাস করলেই suggestion quality ঠিক হয়েছে
বলা যাবে না; আলাদা evaluation phrases দরকার।

## ৬. ব্যবহারকারীর নিয়ন্ত্রণ

- Settings-এ `Learn my typing` চালু/বন্ধ; এটি word ও contextual emoji learning
  দুটোই নিয়ন্ত্রণ করবে। Learned words/emoji associations এবং recent emoji
  আলাদাভাবে clear করা যাবে।
- Candidate ধরে নির্দিষ্ট ভুল/অপছন্দের suggestion ও সংশ্লিষ্ট personal
  combination মুছতে পারা।
- Password/PIN, email/URL, numeric token এবং app-এর
  `IME_FLAG_NO_PERSONALIZED_LEARNING` নির্দেশে শেখা বন্ধ। Private context-এ
  personal suggestions পড়েও দেখাবে না।
- সাধারণ prediction সম্পূর্ণ offline। App-private database app update ও
  phone restart-এর পরে থাকবে। বর্তমান app backup বন্ধ; uninstall বা app data
  clear করলে শেখা মুছে যাবে।

## ৭. বাস্তবায়ন ও গ্রহণের পরীক্ষা

কাজের ক্রম: reference geometry ও blank state; clipboard/emoji panel ও insert;
context-aware completion/next word/emoji; personal repository ও learning
events; settings/removal; CI ও release। Clipboard history-এর নিজস্ব controls
থাকবে; copied text/image স্বয়ংক্রিয়ভাবে prediction শেখানোর input হবে না।

GitHub Actions-এ JVM ranking/normalization tests এবং Android API 24/36-এ
আসল editor-এ typing, completion গ্রহণ, next-word insert, persistence,
learning বন্ধ/clear/remove, private-field guards ও cursor-change পরীক্ষা হবে।
Clipboard text/image insert, pin/expiry/delete, পূর্ণ emoji catalogue,
recent persistence এবং context অনুযায়ী emoji ranking-ও যাচাই হবে।
Repeated phrase-এ ranking উন্নতি এবং নতুন phrase-এর ফল আলাদা করে দেখা হবে।
কেবল শেখানো উদাহরণের ওপর quality মাপা যাবে না।

Reference-এর সমান aspect/available width-এ key-bound overlay, blank toolbar,
partial-word ও next-word screenshot নিতে হবে। Light/dark, system navigation,
rapid typing এবং বিদ্যমান Record/Live flow-ও regression check-এর অংশ থাকবে।
সব build/test/emulator verification GitHub Actions-এ হবে। Screenshot ও
ranking ফল পরীক্ষা করে তবেই verified APK প্রকাশ করতে হবে।
