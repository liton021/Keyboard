import 'package:flutter/material.dart';
import 'keyboard_controller.dart';
import 'keyboard_view.dart';
import '../services/settings_store.dart';

/// The Dart entry point for the IME service. The native service runs the
/// Flutter engine with `keyboardMain` as the entrypoint name.
void keyboardMain() {
  runApp(const KeyboardHostApp());
}

class KeyboardHostApp extends StatefulWidget {
  const KeyboardHostApp({super.key});

  @override
  State<KeyboardHostApp> createState() => _KeyboardHostAppState();
}

class _KeyboardHostAppState extends State<KeyboardHostApp> {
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
      home: KeyboardView(controller: _controller!),
    );
  }
}
