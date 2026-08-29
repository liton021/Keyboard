import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:keyboard/main.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('settings screen renders with status and preferences',
      (tester) async {
    SharedPreferences.setMockInitialValues({});

    const channel = MethodChannel('oneliton/keyboard');
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isImeEnabled') return false;
      return null;
    });

    await tester.pumpWidget(const KeyboardSettingsApp());
    await tester.pumpAndSettle();

    expect(find.text('OneLiton Keyboard'), findsWidgets);
    expect(find.text('Keyboard not enabled yet'), findsOneWidget);
    expect(find.text('Preferences'), findsOneWidget);
    expect(find.text('Haptic feedback'), findsOneWidget);
    expect(find.text('Key sound'), findsOneWidget);
    expect(find.text('How it works'), findsOneWidget);
  });
}
