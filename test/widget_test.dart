import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:keyboard/ai_config.dart';
import 'package:keyboard/main.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('oneliton/keyboard');

  // The settings page is one long ListView with a scrollable card inside it,
  // so `scrollUntilVisible` cannot pick a scrollable ("Too many elements") and
  // buttons below the fold cannot be tapped. A viewport as tall as the page
  // lays every card out at once, which is what these tests actually assert on.
  setUp(() {
    final view =
        TestWidgetsFlutterBinding.instance.platformDispatcher.views.first;
    view.physicalSize = const Size(420, 3200);
    view.devicePixelRatio = 1.0;
    addTearDown(view.resetPhysicalSize);
    addTearDown(view.resetDevicePixelRatio);
  });

  /// The native side of the channel: IME state plus one AI ping, which answers
  /// successfully for `a-model` and with a rate-limit error for everything else
  /// — enough to watch the chain being walked in order.
  ///
  /// `saved` collects the config documents the app hands to the native store:
  /// that call is what keeps the keyboard and the app in agreement.
  void mockChannel({List<String> tested = const [], List<String>? saved}) {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isImeEnabled') return false;
      if (call.method == 'saveAiConfig') {
        saved?.add('${call.arguments['json']}');
        return true;
      }
      if (call.method == 'testAiBackend') {
        final model = '${call.arguments['model']}';
        tested.add(model);
        return model == 'a-model'
            ? 'Connected to a-model ✓'
            : 'Failed: HTTP 429 slow down';
      }
      return null;
    });
  }

  /// Everything the AI card shows is already on screen at this viewport size;
  /// one pump is enough to let the config load settle.
  Future<void> openAiCard(WidgetTester tester) async {
    await tester.pump();
    expect(find.text('Add an AI'), findsWidgets);
  }

  testWidgets('settings screen renders with status and preferences',
      (tester) async {
    SharedPreferences.setMockInitialValues({});
    mockChannel();

    await tester.pumpWidget(const KeyboardSettingsApp());
    await tester.pumpAndSettle();

    expect(find.text('OneLiton Keyboard'), findsWidgets);
    // The state is a word, not just a colour: "off" is readable at a glance.
    expect(find.text('Keyboard is off'), findsOneWidget);
    expect(find.text('Keyboard'), findsOneWidget);
    expect(find.text('Haptic feedback'), findsOneWidget);
    expect(find.text('Key sound'), findsOneWidget);

    await openAiCard(tester);
    expect(find.text('How dictation works'), findsOneWidget);
  });

  testWidgets('a fresh install offers one Gemini slot and the failover rules',
      (tester) async {
    SharedPreferences.setMockInitialValues({});
    mockChannel();

    await tester.pumpWidget(const KeyboardSettingsApp());
    await tester.pumpAndSettle();
    await openAiCard(tester);

    expect(find.text('Voice input'), findsOneWidget);
    // No key yet: the keyboard would ask nothing until one is filled in.
    expect(find.text('No AI set up'), findsOneWidget);
    expect(find.textContaining('gemini-3.1-flash-lite'), findsWidgets);
    expect(find.text('Add an AI'), findsOneWidget);
    // The retry rule is on screen with its own label, not hidden in a menu.
    expect(find.text('Tries per AI'), findsOneWidget);
    expect(find.text('AIs to try at most'), findsOneWidget);
    expect(find.text('When an AI fails'), findsOneWidget);
    expect(find.text('Switch to the next AI automatically'), findsOneWidget);
  });

  testWidgets('the saved chain is shown in order, with each AI\'s health',
      (tester) async {
    final config = AiConfig(
      backends: [
        AiBackend(id: 'gemini-a-model', name: 'Primary', model: 'a-model', key: 'AIza-1'),
        AiBackend(
          id: 'openai_b',
          name: 'Backup',
          kind: kAiKindOpenAi,
          model: 'gpt-4o-mini',
          key: 'sk-2',
          failures: 2,
          // parked by the keyboard after two 429s
          parkedUntil: DateTime.now().millisecondsSinceEpoch + 45000,
          lastError: 'HTTP 429 slow down',
          lastErrorKind: 'RATE_LIMIT',
        ),
      ],
      preferredId: 'gemini-a-model',
      maxAttempts: 3,
    );
    SharedPreferences.setMockInitialValues({kPrefAiConfig: config.encode()});
    mockChannel();

    await tester.pumpWidget(const KeyboardSettingsApp());
    await tester.pumpAndSettle();
    await openAiCard(tester);

    expect(find.text('1 of 2 AIs ✓ · auto-switch · 1 cooling'), findsOneWidget);
    expect(find.text('Backup'), findsOneWidget);
    expect(find.textContaining('Cooling down'), findsOneWidget);
    // Only the healthy AI is in the preview, so it is "goes to Primary".
    expect(find.text('Next message goes to Primary'), findsOneWidget);
    // the cooling AI is not in the preview of the next message
    expect(find.textContaining('Primary → Backup'), findsNothing);
  });

  testWidgets('test-all walks the chain and reports each AI', (tester) async {
    final config = AiConfig(
      backends: [
        AiBackend(id: 'gemini-a-model', model: 'a-model', key: 'AIza-1'),
        AiBackend(id: 'openai_b', model: 'b-model', kind: kAiKindOpenAi, key: 'sk-2'),
      ],
    );
    SharedPreferences.setMockInitialValues({kPrefAiConfig: config.encode()});
    final tested = <String>[];
    mockChannel(tested: tested);

    await tester.pumpWidget(const KeyboardSettingsApp());
    await tester.pumpAndSettle();
    await openAiCard(tester);

    expect(find.text('Test all'), findsOneWidget);
    await tester.tap(find.text('Test all'));
    // Deliberately not pumpAndSettle(): the in-flight spinner animates forever.
    for (var i = 0; i < 8; i++) {
      await tester.pump(const Duration(milliseconds: 200));
    }

    expect(tested, ['a-model', 'b-model']);
    expect(find.textContaining('a-model: Connected to a-model ✓'), findsOneWidget);
    expect(find.textContaining('b-model: Failed: HTTP 429'), findsOneWidget);
  });

  testWidgets('adding an AI writes it into the shared config document',
      (tester) async {
    SharedPreferences.setMockInitialValues({
      kPrefGeminiKey: 'AIza-default',
    });
    final saved = <String>[];
    mockChannel(saved: saved);

    await tester.pumpWidget(const KeyboardSettingsApp());
    await tester.pumpAndSettle();
    await openAiCard(tester);

    await tester.tap(find.text('Add an AI'));
    await tester.pumpAndSettle();
    await tester.enterText(
        find.widgetWithText(TextField, 'Model id'), 'gemini-3.5-flash-lite');
    await tester.tap(find.text('Add to the chain'));
    await tester.pumpAndSettle();

    final prefs = await SharedPreferences.getInstance();
    await prefs.reload();
    final raw = prefs.getString(kPrefAiConfig);
    final config = AiConfig.decode(raw);
    expect(config, isNotNull);
    expect(
      config!.backends.map((b) => b.model),
      containsAllInOrder(['gemini-3.1-flash-lite', 'gemini-3.5-flash-lite']),
    );
    // the new AI picked up the default key, like the native screen promises
    expect(config.backends.last.key, 'AIza-default');
    expect(jsonDecode(raw!), isA<Map<String, dynamic>>());

    // …and the SAME document went to the native store the keyboard reads.
    // This is the regression test for "I saved a key but the keyboard says
    // no key": a prefs-only write is not enough.
    expect(saved, isNotEmpty);
    final native = AiConfig.decode(saved.last)!;
    expect(native.backends.map((b) => b.id), config.backends.map((b) => b.id));
    expect(native.backends.last.key, 'AIza-default');
  });

  testWidgets('the retry count is editable and saved with the chain',
      (tester) async {
    SharedPreferences.setMockInitialValues({
      kPrefGeminiKey: 'AIza-default',
    });
    final saved = <String>[];
    mockChannel(saved: saved);

    await tester.pumpWidget(const KeyboardSettingsApp());
    await tester.pumpAndSettle();
    await openAiCard(tester);

    expect(find.text('Tries per AI'), findsOneWidget);
    // The chips sit under their own label: tap "3" inside the tries-per-AI row.
    final triesRow = find.ancestor(
      of: find.text('Tries per AI'),
      matching: find.byType(Column),
    ).first;
    await tester.tap(
      find.descendant(of: triesRow, matching: find.text('3')).first,
    );
    await tester.pumpAndSettle();

    expect(AiConfig.decode(saved.last)!.attemptsPerBackend, 3);
  });

  testWidgets('a one-AI install migrates to a chain, default model first',
      (tester) async {
    SharedPreferences.setMockInitialValues({
      kPrefGeminiKey: 'AIza-legacy',
      kPrefModels: jsonEncode([
        {'id': 'gemini-3.1-flash-lite', 'name': 'Flash Lite', 'default': false},
        {'id': 'gemini-3.5-flash-lite', 'name': 'Newer flash', 'default': true},
      ]),
    });
    mockChannel();

    await tester.pumpWidget(const KeyboardSettingsApp());
    await tester.pumpAndSettle();
    await openAiCard(tester);

    // Nothing saved yet by the app: the legacy list is only shown as a chain.
    final prefs = await SharedPreferences.getInstance();
    expect(AiConfig.decode(prefs.getString(kPrefAiConfig)), isNull);
    expect(find.text('Newer flash'), findsOneWidget);
    expect(find.text('Flash Lite'), findsOneWidget);
    expect(
      find.textContaining('Next message: Newer flash → Flash Lite'),
      findsOneWidget,
    );
    expect(find.text('2 of 2 AIs ✓ · auto-switch'), findsOneWidget);
  });
}
