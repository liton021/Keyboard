# নেটিভ Android মাইগ্রেশনের পরিকল্পনা

অবস্থা: নেটিভ সোর্স, Gradle build, DataStore repository, Compose settings app,
IME integration ও GitHub Actions ব্যবস্থা বাস্তবায়িত এবং API 24 ও API 36
emulator-এ যাচাই সম্পন্ন। installed upgrade, fresh install, shared settings,
English/বাংলা typing, voice retry/fallback/cancel, screenshot, large-font ও
screen recording পরীক্ষা CI-তে সফল হয়েছে; প্রতিটি যাচাইকৃত commit-এর ফল সেই
commit-এর `native-ci-*` release-এর `verification.json` ও device evidence-এ
রাখা হয়। মূল্যায়নের সময়কার গঠন নিচে রাখা হয়েছে; বর্তমান ব্যবহার ও build
নির্দেশনা [`README.md`](../README.md)-এ আছে।

## লক্ষ্য ও পরিবেশ

- Flutter settings app-কে সম্পূর্ণ নেটিভ Android app-এ নেওয়া। Kotlin প্রধান
  ভাষা হবে; প্রয়োজনমতো Java component/library একই প্রজেক্টে ব্যবহার করা যাবে।
- বর্তমান Kotlin IME, বাংলা ফোনেটিক, offline suggestions এবং AI failover কোড
  মাইগ্রেশনের ভিত্তি হবে। প্রথম নেটিভ সংস্করণে বর্তমান সুবিধাগুলো বজায় রাখতে হবে।
- **স্থানীয় পরিবেশে Android SDK, JDK, Gradle বা emulator থাকার ওপর কোনো কাজ
  নির্ভর করবে না। compilation, automated test, UI preview, APK/AAB build এবং
  release verification সব GitHub Actions workflow-তে চলবে।**
- স্থানীয় কাজ হবে সোর্স সম্পাদনা, Git ব্যবহার এবং GitHub থেকে workflow report,
  screenshot ও recording নিয়ে পর্যালোচনা। স্থানীয় build বা emulator চালানো
  গ্রহণযোগ্যতার শর্ত হবে না।

## বর্তমান গঠন থেকে সিদ্ধান্ত

- `KeyboardService`, `KeyView`, phonetic/composition/suggestion engines,
  recorder এবং AI client/failover ইতিমধ্যেই Kotlin-এ আছে।
- মূল্যায়নের সময় `lib/main.dart` settings UI এবং `lib/ai_config.dart` একই
  AI document-এর Dart প্রতিরূপ চালাত। নেটিভ মাইগ্রেশনে এদের কাজ এক
  `SettingsRepository` ও এক Compose settings UI-তে আনা হয়েছে।
- পুরোনো `AiSettingsActivity` নেটিভ হলেও Flutter UI-র edit, enabled/audio
  controls-সহ সব সুবিধা দিত না। এখন launcher ও keyboard entry point একই
  সম্পূর্ণ settings screen খোলে।
- মূল্যায়নের সময় Gradle build files ও wrapper রিপোতে ছিল না; CI-তে
  `flutter create` চালিয়ে তৈরি হতো। এখন সম্পূর্ণ নেটিভ Gradle প্রজেক্ট ও
  wrapper রিপোতে আছে (নিচের বাস্তবায়নের নোট দেখুন)।
- UI প্রস্তাব: settings app-এ Jetpack Compose/Material 3; IME-তে বর্তমান
  Android Views ও `KeyView`।
- একটি কেন্দ্রীয় নেটিভ settings repository থাকবে। Android DataStore-এ যাওয়ার
  সময় পুরোনো Flutter preferences ও JSON থেকে তথ্য স্থানান্তর করতে হবে।

## মূল্যায়নকালীন বাস্তবায়নের ক্রম

নিচের ধাপগুলো পরিকল্পনার সময়কার ক্রম; চূড়ান্ত বাস্তবায়নের ফল নিচের
“বাস্তবায়নের নোট” অংশে আছে।

1. **বর্তমান আচরণ ও CI-এর ভিত্তি।** আলাদা migration branch, সুবিধা/ত্রুটির
   তালিকা, আগের APK-এর package/service identity, version এবং signing
   compatibility যাচাই। feature branch/PR ও manual run থেকে CI চালানোর ব্যবস্থা।
2. **নেটিভ build।** Gradle wrapper, Android build configuration ও launcher
   resources যোগ করে GitHub Actions-এ Flutter ছাড়া একটি প্রাথমিক APK বানানো।
   এই APK থেকে emulator-এ app/IME খোলা ও screenshot নেওয়ার প্রথম পরীক্ষা।
3. **সেটিংস ও পুরোনো তথ্য স্থানান্তর।** একই repository দিয়ে app/IME-এর
   read/update, একবার সফল migration, process restart-এর পরে তথ্য বজায় থাকা
   এবং সমসাময়িক health update-এ ব্যবহারকারীর নতুন পরিবর্তন অক্ষত রাখা।
4. **সম্পূর্ণ নেটিভ settings UI।** enable/select keyboard, permission,
   appearance, feedback ও সম্পূর্ণ AI manager। launcher এবং keyboard gear একই
   AI settings ব্যবহার করবে। প্রতিটি নতুন screen-এর CI screenshot ও UI test।
5. **Flutter অপসারণ ও গ্রহণযোগ্যতার পরীক্ষা।** সুবিধাগুলো কাজ করা নিশ্চিত হলে
   Dart/pubspec/embedding/MethodChannel সরানো; font/license Android resources-এ
   স্থানান্তর; Gradle-ভিত্তিক সব checks এবং APK/AAB release verification।
6. **পরের উন্নয়ন।** migration-এর গ্রহণযোগ্যতা পূরণের পরে emoji, উন্নত
   suggestions ও অন্যান্য নতুন সুবিধা পৃথক পরিবর্তন হিসেবে বাস্তবায়ন।

প্রতিটি ধাপ ছোট commit-এ থাকবে। যে commit পরীক্ষা হবে, তার workflow run এবং
ফল সেই commit-এর সঙ্গে যুক্ত থাকবে।

## GitHub Actions-এ যাচাই

| যাচাই | workflow-তে কাজ | পর্যালোচনার ফল |
|---|---|---|
| Toolchain | নির্দিষ্ট সামঞ্জস্যপূর্ণ JDK/Gradle/Android SDK versions setup | পুনরায় চালানো যায় এমন build configuration |
| Logic ও storage | Kotlin/JVM regression, settings migration/concurrency tests এবং Android lint | test report ও diagnostics |
| App UI preview | controlled state-এ নেটিভ app emulator-এ খুলে screenshot | light/dark, ছোট screen, বড় font-এর PNG |
| Keyboard preview | emulator-এ IME enable/select করে test editor-এ বাংলা/ইংরেজি input | keyboard ও toolbar-এর PNG |
| Android integration | app/IME navigation, settings readback, restart, selection ও input lifecycle পরীক্ষা | instrumentation report, logcat ও ব্যর্থতার screenshot |
| Voice ও failover | test audio, mock responses এবং recorder/permission lifecycle পরীক্ষা | retry/cancel/discard-এর নির্ধারিত assertions |
| Release build | APK/AAB তৈরি, package/version/signature যাচাই, Flutter runtime অপসারণ যাচাই | installable APK, AAB ও checksum |

- `@Preview` declaration থাকাই preview নেওয়ার প্রমাণ হবে না; workflow থেকে
  তৈরি screenshot সংগ্রহ করে দেখে প্রয়োজনে UI সংশোধন করতে হবে।
- Emulator job-এ KVM/hardware acceleration সেটআপ ও যাচাই করতে হবে। API 24 এবং
  একটি সাম্প্রতিক সমর্থিত API-তে পরীক্ষা, সঙ্গে নির্বাচিত screen/font variants।
- গুরুত্বপূর্ণ input/navigation flow-এর সংক্ষিপ্ত screen recording সংগ্রহ করা
  যাবে; screenshot ও recording দুটোই GitHub runner-এ তৈরি হবে।
- Automated provider tests ব্যবহারকারীর আসল API key ছাড়া mock server দিয়ে
  চলবে। টেক্সট ping-কে audio support-এর প্রমাণ হিসেবে দেখানো হবে না।
- রিপোর্টে emulator, simulated audio এবং mock network-এ কী যাচাই হয়েছে তা
  স্পষ্ট থাকবে। বাস্তব ফোনের microphone, haptics বা OEM আচরণ যাচাই হয়েছে বলে
  এই ফল থেকে দাবি করা হবে না।

## ফল সংগ্রহ ও পর্যালোচনা

- সঠিক commit-এর build → test/preview → report ও image পর্যালোচনা → সংশোধন →
  নতুন run; সব প্রযোজ্য checks সফল হলে সেই commit-এর APK/AAB প্রস্তুত।
- ব্যর্থ run-এও logs, reports ও screenshots সংগ্রহ করতে হবে।
- বর্তমান workflow-তে Actions artifact quota পূর্ণ হওয়ার ইতিহাস আছে। তাই
  প্রয়োজনীয় diagnostics/preview/APK সংগ্রহে quota-নির্ভর একমাত্র পথ রাখা যাবে
  না; repository-র বিদ্যমান GitHub Release assets ব্যবস্থাও উপযোগী করে ব্যবহার
  করা যাবে।
- migration-এর preview build পৃথক prerelease হিসেবে থাকবে; স্বাভাবিক latest
  release অনিচ্ছাকৃতভাবে বদলাবে না।

## প্রথম নেটিভ সংস্করণের গ্রহণযোগ্যতা

- Flutter SDK ছাড়া GitHub Actions-এ build, test, preview ও release verification
  সফল; APK-তে Flutter engine/assets নেই।
- signing compatibility থাকলে আগের ইনস্টলেশনের ওপর update বসে এবং API keys,
  chain order, retry count, theme, feedback ও ভাষা বজায় থাকে। fresh install এবং
  upgrade দুটির পরীক্ষা থাকবে।
- launcher ও keyboard gear থেকে দেখা settings একই; save/restart-এর পরেও মেলে।
- প্রতিটি AI ডিফল্ট দুইবার চেষ্টা করে, প্রয়োজনে পরের AI-তে যায়; সব ব্যর্থ হলে
  transcript insert হয় না; cancellation বা editor change-এ পুরোনো ফল বসে না।
- বাংলা/ইংরেজি typing, composition, suggestions, backspace, selection এবং
  sensitive field-এর নিয়ম বজায় থাকে।
- UI screenshots দেখে text contrast, overflow, light/dark, keyboard geometry
  এবং বড় font-এর ব্যবহারযোগ্যতা পর্যালোচিত।

## মূল্যায়নে চিহ্নিত সমস্যা ও সমাধান

- নির্বাচিত theme সব settings screen ও keyboard-এ একই repository থেকে
  প্রয়োগ হয়; light/dark screenshot দেখে যাচাই করা হয়।
- key না থাকা, audio-capable AI না থাকা এবং cooldown status আলাদা দেখানো হয়;
  `No key` কেবল সত্যিই key না থাকলে দেখানো হয়।
- ভয়েস screen ও connection test-এ টেক্সট ping-কে audio support-এর প্রমাণ
  হিসেবে দেখানো হয় না; audio-capable model-এর শর্ত আলাদা।
- voice worker-এর health update সর্বশেষ settings-এর ওপর atomic transform
  হিসেবে প্রয়োগ হয়; ব্যবহারকারীর পরবর্তী edit বা removed AI ফিরে আসে না।
- emoji বোতাম placeholder হিসেবে আছে; emoji page এই মাইগ্রেশনের অংশ নয়।

প্রদর্শিত নাম হিসেবে **লিপিস্বর — Lipiswar Keyboard** ব্যবহার করা হয়েছে।
এই নাম ও সংশ্লিষ্ট চিহ্নের বিদ্যমান ব্যবহার/availability আলাদা যাচাই করা হয়নি;
package ও service identity আগের মতোই আছে।

## বাস্তবায়নের নোট

- নেটিভ সংস্করণের প্রদর্শিত নাম Lipiswar Keyboard; package ও service identity
  আগের মতো রাখা হয়েছে।
- AGP/Gradle/Kotlin ও Compose versions নির্দিষ্ট করে রিপোতে Gradle wrapper-সহ
  build files রাখা হয়েছে; Flutter সোর্স ও embedding সরানো হয়েছে।
- SettingsRepository-তে এক DataStore, একই Compose settings screen-এর দুটি
  entry point এবং live IME settings observation আছে।
- AI health update সর্বশেষ settings-এর ওপর প্রয়োগ হয়; removed/edited AI
  ফিরে আসে না এবং নতুন preferred choice/rules চাপা পড়ে না।
- workflow API 24/36 emulator-এ legacy-format app থেকে installed upgrade,
  fresh install, storage restart, actual typing ও mock-provider voice পরীক্ষা
  চালায়। screenshot, বড় font preview ও screen recording runner-এ তৈরি হয়।
- Android প্রথম layout-এ EditText-কে focus দিলেও focus listener দিয়ে অটো-স্ক্রল
  হয় না; তাই app সবসময় উপরের header থেকে খোলে। IME খুললে insets/দৃশ্যমান
  উচ্চতা দেখে নিচের navigation bar লুকিয়ে typing preview keyboard-এর ওপরে
  আনা হয়। Compose পরীক্ষায় UiAutomator/IME-চালিত layout পরিবর্তনের জন্য test
  clock আলাদাভাবে pump করা হয়।
- আগের Flutter APK-র অস্থায়ী debug signing key রিপোতে সংরক্ষিত ছিল না।
  নতুন স্থায়ী PKCS#12 key GitHub Secrets-এ আছে; আগের certificate-এর সঙ্গে
  তুলনার ফল signing.txt-এ প্রকাশিত হবে। ভিন্ন certificate হলে পুরোনো APK-তে
  সরাসরি update সম্ভব নয়, যদিও ডেটা পাওয়া গেলে importer তা নিতে পারে।
