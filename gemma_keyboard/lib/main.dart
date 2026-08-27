import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'screens/home_screen.dart';
import 'keyboard/keyboard_view.dart';
import 'keyboard/keyboard_controller.dart';
import 'services/settings_store.dart';

/// Single entrypoint used by BOTH the host app and the IME service.
///
/// At runtime, the Dart code asks the native side which "mode" it is in
/// via the [ModeChannel]. The native InputMethodService sets the channel
/// to "ime" before executing this entrypoint; the host MainActivity leaves
/// it as "host". This avoids the need for a second Dart entrypoint (which
/// the AOT tree-shaker would otherwise eliminate) and keeps the keyboard
/// UI reachable from a single bundle.
void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  const modeCh = MethodChannel('gemma_keyboard/mode');
  String mode = 'host';
  try {
    final m = await modeCh.invokeMethod<String>('get');
    if (m != null) mode = m;
  } catch (_) {
    // Not running inside an InputMethodService or the host activity has
    // not registered the channel yet; fall back to host mode.
  }

  if (mode == 'ime') {
    runApp(const _KeyboardHostApp());
  } else {
    runApp(const GemmaKeyboardApp());
  }
}

/// Host-app widget (settings + test field).
class GemmaKeyboardApp extends StatelessWidget {
  const GemmaKeyboardApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Gemma AI Keyboard',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        useMaterial3: true,
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFF7C4DFF),
          brightness: Brightness.dark,
        ),
      ),
      home: const HomeScreen(),
    );
  }
}

/// Widget tree rendered inside the InputMethodService. Wraps the
/// keyboard in a minimal MaterialApp so it gets the right text direction
/// and theme. Loads settings synchronously before first build so the API
/// key is available immediately when the user taps the mic.
class _KeyboardHostApp extends StatefulWidget {
  const _KeyboardHostApp();
  @override
  State<_KeyboardHostApp> createState() => _KeyboardHostAppState();
}

class _KeyboardHostAppState extends State<_KeyboardHostApp> {
  KeyboardController? _controller;
  String? _error;

  @override
  void initState() {
    super.initState();
    _init();
  }

  Future<void> _init() async {
    try {
      final s = await SettingsStore.load();
      _controller = KeyboardController(s);
      if (mounted) setState(() {});
    } catch (e) {
      _error = e.toString();
      if (mounted) setState(() {});
    }
  }

  @override
  Widget build(BuildContext context) {
    if (_error != null) {
      return Material(
        color: const Color(0xFF101014),
        child: Center(
          child: Text('Error: $_error', style: const TextStyle(color: Colors.white)),
        ),
      );
    }
    if (_controller == null) {
      return const Material(color: Color(0xFF101014), child: SizedBox.shrink());
    }
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      theme: ThemeData.dark(useMaterial3: true),
      home: KeyboardView(controller: _controller!),
    );
  }
}
