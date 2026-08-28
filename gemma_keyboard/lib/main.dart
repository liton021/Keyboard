import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'screens/home_screen.dart';
import 'keyboard/keyboard_view.dart';
import 'keyboard/keyboard_controller.dart';
import 'services/settings_store.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  const modeCh = MethodChannel('gemma_keyboard/mode');
  String mode = 'host';
  try {
    final m = await modeCh.invokeMethod<String>('get');
    if (m != null) mode = m;
  } catch (_) {
  }

  if (mode == 'ime') {
    runApp(const _KeyboardHostApp());
  } else {
    runApp(const GemmaKeyboardApp());
  }
}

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
        color: const Color(0xFF1F1F1F),
        child: SizedBox(
          height: 48,
          child: Center(
            child: Text(
              _error!,
              style: const TextStyle(color: Colors.white70, fontSize: 12),
            ),
          ),
        ),
      );
    }
    if (_controller == null) {
      return const SizedBox.shrink();
    }
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      color: Colors.transparent,
      theme: ThemeData.light(useMaterial3: true).copyWith(
        canvasColor: Colors.transparent,
        scaffoldBackgroundColor: Colors.transparent,
      ),
      darkTheme: ThemeData.dark(useMaterial3: true).copyWith(
        canvasColor: Colors.transparent,
        scaffoldBackgroundColor: Colors.transparent,
      ),
      themeMode: ThemeMode.system,
      builder: (context, child) {
        return Align(
          alignment: Alignment.bottomCenter,
          child: child ?? const SizedBox.shrink(),
        );
      },
      home: KeyboardView(controller: _controller!),
    );
  }
}
