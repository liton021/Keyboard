import 'package:flutter/material.dart';
import 'screens/home_screen.dart';

void main() {
  runApp(const GemmaKeyboardApp());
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
