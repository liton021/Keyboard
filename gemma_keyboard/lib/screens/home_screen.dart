import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:permission_handler/permission_handler.dart';
import '../services/settings_store.dart';

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  static const _main = MethodChannel('gemma_keyboard/main');
  SettingsStore? _settings;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final s = await SettingsStore.load();
    if (mounted) setState(() => _settings = s);
  }

  Future<void> _save(SettingsStore s) async {
    await s.save();
    if (mounted) setState(() => _settings = s);
  }

  @override
  Widget build(BuildContext context) {
    final s = _settings;
    return Scaffold(
      appBar: AppBar(
        title: const Text('Gemma AI Keyboard'),
      ),
      body: s == null
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.all(16),
              children: [
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        const Text('Setup',
                            style: TextStyle(fontSize: 18, fontWeight: FontWeight.bold)),
                        const SizedBox(height: 8),
                        const Text(
                          '1. Tap "Enable keyboard" and turn on "Gemma AI Keyboard".\n'
                          '2. Tap "Choose keyboard" and select "Gemma AI Keyboard".\n'
                          '3. Tap the globe icon in the keyboard to switch IMEs.',
                        ),
                        const SizedBox(height: 16),
                        FilledButton.icon(
                          onPressed: () => _main.invokeMethod('openImeSettings'),
                          icon: const Icon(Icons.settings),
                          label: const Text('Enable keyboard'),
                        ),
                        const SizedBox(height: 8),
                        FilledButton.tonalIcon(
                          onPressed: () => _main.invokeMethod('showImePicker'),
                          icon: const Icon(Icons.keyboard),
                          label: const Text('Choose keyboard'),
                        ),
                        const SizedBox(height: 8),
                        FilledButton.tonalIcon(
                          onPressed: () async {
                            final status = await Permission.microphone.request();
                            if (!context.mounted) return;
                            ScaffoldMessenger.of(context).showSnackBar(
                              SnackBar(content: Text(
                                status.isGranted
                                  ? 'Microphone permission granted'
                                  : 'Microphone permission denied — open Settings to enable',
                              )),
                            );
                          },
                          icon: const Icon(Icons.mic),
                          label: const Text('Grant microphone permission'),
                        ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 16),
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text('Bring your own API key',
                            style: TextStyle(fontSize: 18, fontWeight: FontWeight.bold)),
                        const SizedBox(height: 8),
                        const Text(
                          'Get a free key at aistudio.google.com. It is used for both '
                          'the live voice transcription (Gemini 3.1 Flash Live) and '
                          'optional refinement (Gemma 4 31B / 26B).',
                        ),
                        const SizedBox(height: 12),
                        TextField(
                          controller: TextEditingController(text: s.apiKey)
                            ..selection = TextSelection.collapsed(offset: s.apiKey.length),
                          obscureText: true,
                          decoration: const InputDecoration(
                            labelText: 'Google AI Studio API key',
                            border: OutlineInputBorder(),
                          ),
                          onSubmitted: (v) {
                            s.apiKey = v.trim();
                            _save(s);
                          },
                        ),
                        const SizedBox(height: 8),
                        OutlinedButton(
                          onPressed: () {
                            s.apiKey = '';
                            _save(s);
                          },
                          child: const Text('Clear stored key'),
                        ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 16),
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text('Refinement model',
                            style: TextStyle(fontSize: 18, fontWeight: FontWeight.bold)),
                        const SizedBox(height: 8),
                        const Text(
                          'After Gemini transcribes your voice, optionally pass the '
                          'text through a Gemma 4 model to clean it up (remove '
                          'filler words, fix punctuation, split sentences).',
                        ),
                        const SizedBox(height: 12),
                        SwitchListTile(
                          title: const Text('Refine with Gemma'),
                          subtitle: const Text('Recommended: cleaner output'),
                          value: s.refine,
                          onChanged: (v) {
                            s.refine = v;
                            _save(s);
                          },
                        ),
                        const Divider(),
                        const Text('Model', style: TextStyle(fontWeight: FontWeight.w600)),
                        Column(
                          children: [
                            RadioListTile<String>(
                              title: const Text('Gemma 4 31B (best quality)'),
                              value: SettingsStore.model31,
                              groupValue: s.model,
                              onChanged: (v) {
                                if (v == null) return;
                                s.model = v;
                                _save(s);
                              },
                            ),
                            RadioListTile<String>(
                              title: const Text('Gemma 4 26B A4B (MoE, faster)'),
                              value: SettingsStore.model26,
                              groupValue: s.model,
                              onChanged: (v) {
                                if (v == null) return;
                                s.model = v;
                                _save(s);
                              },
                            ),
                            RadioListTile<String>(
                              title: const Text('None (raw transcript only)'),
                              value: SettingsStore.modelNone,
                              groupValue: s.model,
                              onChanged: (v) {
                                if (v == null) return;
                                s.model = v;
                                _save(s);
                              },
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 16),
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text('Voice language',
                            style: TextStyle(fontSize: 18, fontWeight: FontWeight.bold)),
                        const SizedBox(height: 8),
                        DropdownButtonFormField<String>(
                          value: s.language,
                          isExpanded: true,
                          decoration: const InputDecoration(border: OutlineInputBorder()),
                          items: [
                            for (final l in SettingsStore.supportedLanguages)
                              DropdownMenuItem(
                                value: l,
                                child: Text(l == 'auto' ? 'Auto-detect' : l.toUpperCase()),
                              ),
                          ],
                          onChanged: (v) {
                            if (v == null) return;
                            s.language = v;
                            _save(s);
                          },
                        ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 24),
                const Center(
                  child: Text(
                    'Tap the mic in the keyboard to dictate.\n'
                    'Tap again to insert the text.',
                    textAlign: TextAlign.center,
                    style: TextStyle(color: Colors.white60),
                  ),
                ),
              ],
            ),
    );
  }
}
