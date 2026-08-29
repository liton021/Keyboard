import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// Method channel bridging the Flutter settings UI and the native
/// [MainActivity] / IME side.
const MethodChannel _channel = MethodChannel('oneliton/keyboard');

const String appTitle = 'OneLiton Keyboard';

/// Preference keys. The IME (KeyboardService) reads the same keys from the
/// default SharedPreferences file (`<package>_preferences`), so changes made
/// here apply the next time the keyboard opens.
const String kPrefHaptics = 'haptics';
const String kPrefSound = 'sound';
const String kPrefTheme = 'theme';

void main() {
  runApp(const KeyboardSettingsApp());
}

class KeyboardSettingsApp extends StatelessWidget {
  const KeyboardSettingsApp({super.key});

  @override
  Widget build(BuildContext context) {
    final seed = const Color(0xFF4F63FF);
    return MaterialApp(
      title: appTitle,
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: seed),
        useMaterial3: true,
      ),
      darkTheme: ThemeData(
        colorScheme: ColorScheme.fromSeed(
          seedColor: seed,
          brightness: Brightness.dark,
        ),
        useMaterial3: true,
      ),
      home: const SettingsScreen(),
    );
  }
}

class SettingsScreen extends StatefulWidget {
  const SettingsScreen({super.key});

  @override
  State<SettingsScreen> createState() => _SettingsScreenState();
}

class _SettingsScreenState extends State<SettingsScreen>
    with WidgetsBindingObserver {
  bool _imeEnabled = false;
  bool _haptics = true;
  bool _sound = false;
  String _theme = 'system';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _load();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  /// Re-check the IME state whenever the user comes back from system
  /// settings (where they enable the keyboard).
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) _refreshImeStatus();
  }

  Future<void> _load() async {
    final prefs = await SharedPreferences.getInstance();
    setState(() {
      _haptics = prefs.getBool(kPrefHaptics) ?? true;
      _sound = prefs.getBool(kPrefSound) ?? false;
      _theme = prefs.getString(kPrefTheme) ?? 'system';
    });
    await _refreshImeStatus();
  }

  Future<void> _refreshImeStatus() async {
    try {
      final enabled = await _channel.invokeMethod<bool>('isImeEnabled') ??
          false;
      if (!mounted) return;
      setState(() => _imeEnabled = enabled);
    } on PlatformException {
      if (!mounted) return;
      setState(() => _imeEnabled = false);
    } on MissingPluginException {
      if (!mounted) return;
      setState(() => _imeEnabled = false);
    }
  }

  Future<void> _openImeSettings() async {
    try {
      await _channel.invokeMethod('openImeSettings');
      if (!mounted) return;
      _snackbar('Find "OneLiton Keyboard" in the list and turn it on.');
    } on PlatformException catch (e) {
      if (!mounted) return;
      _snackbar(
        'Could not open system settings (${e.code}). Open Settings → System → '
        'Languages & input → On-screen keyboard manually.',
      );
    } on MissingPluginException {
      if (!mounted) return;
      _snackbar('Native side unavailable — rebuild the app from source.');
    }
  }

  Future<void> _showImePicker() async {
    try {
      await _channel.invokeMethod('showImePicker');
    } on PlatformException {
      // Picker unavailable; the user can long-press a text field instead.
    }
  }

  void _snackbar(String message) {
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _saveHaptics(bool value) async {
    setState(() => _haptics = value);
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(kPrefHaptics, value);
  }

  Future<void> _saveSound(bool value) async {
    setState(() => _sound = value);
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(kPrefSound, value);
  }

  Future<void> _saveTheme(String value) async {
    setState(() => _theme = value);
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(kPrefTheme, value);
  }

  @override
  Widget build(BuildContext context) {
    final textTheme = Theme.of(context).textTheme;
    final colorScheme = Theme.of(context).colorScheme;

    return Scaffold(
      body: SafeArea(
        child: ListView(
          padding: const EdgeInsets.all(20),
          children: [
            _Header(),
            const SizedBox(height: 20),
            _StatusCard(
              enabled: _imeEnabled,
              onOpenSettings: _openImeSettings,
              onShowPicker: _showImePicker,
            ),
            const SizedBox(height: 16),
            Card(
              child: Padding(
                padding:
                    const EdgeInsets.symmetric(horizontal: 20, vertical: 12),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text('Preferences', style: textTheme.titleMedium),
                    const SizedBox(height: 4),
                    SwitchListTile(
                      contentPadding: EdgeInsets.zero,
                      title: const Text('Haptic feedback'),
                      subtitle: const Text('Vibrate on key press'),
                      value: _haptics,
                      onChanged: _saveHaptics,
                    ),
                    SwitchListTile(
                      contentPadding: EdgeInsets.zero,
                      title: const Text('Key sound'),
                      subtitle: const Text('Play a click sound per key'),
                      value: _sound,
                      onChanged: _saveSound,
                    ),
                    const SizedBox(height: 8),
                    Text('Theme', style: textTheme.titleSmall),
                    const SizedBox(height: 4),
                    Row(
                      children: const [
                        ('system', 'System'),
                        ('light', 'Light'),
                        ('dark', 'Dark'),
                      ].map((option) {
                        return Expanded(
                          child: Padding(
                            padding: const EdgeInsets.symmetric(horizontal: 4),
                            child: ChoiceChip(
                              label: Text(option.$2),
                              selected: _theme == option.$1,
                              onSelected: (_) => _saveTheme(option.$1),
                            ),
                          ),
                        );
                      }).toList(),
                    ),
                    const SizedBox(height: 8),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 16),
            _HowToCard(),
            const SizedBox(height: 12),
            Text(
              'Preferences apply the next time the keyboard opens.',
              textAlign: TextAlign.center,
              style: textTheme.bodySmall?.copyWith(
                color: colorScheme.onSurface.withOpacity(0.65),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _Header extends StatelessWidget {
  const _Header();

  @override
  Widget build(BuildContext context) {
    final colorScheme = Theme.of(context).colorScheme;
    final textTheme = Theme.of(context).textTheme;
    return Row(
      children: [
        Container(
          width: 52,
          height: 52,
          decoration: BoxDecoration(
            color: colorScheme.primaryContainer,
            borderRadius: BorderRadius.circular(14),
          ),
          child: Icon(Icons.keyboard_alt_rounded,
              size: 28, color: colorScheme.onPrimaryContainer),
        ),
        const SizedBox(width: 14),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(appTitle,
                  style:
                      textTheme.titleLarge?.copyWith(fontWeight: FontWeight.w700)),
              Text(
                'System keyboard (IME) for Android',
                style: textTheme.bodySmall?.copyWith(
                  color: colorScheme.onSurface.withOpacity(0.7),
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

class _StatusCard extends StatelessWidget {
  const _StatusCard({
    required this.enabled,
    required this.onOpenSettings,
    required this.onShowPicker,
  });

  final bool enabled;
  final VoidCallback onOpenSettings;
  final VoidCallback onShowPicker;

  @override
  Widget build(BuildContext context) {
    final colorScheme = Theme.of(context).colorScheme;
    final textTheme = Theme.of(context).textTheme;
    final statusColor =
        enabled ? Colors.green.shade600 : colorScheme.error;

    return Card(
      child: Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Container(
                  width: 12,
                  height: 12,
                  decoration: BoxDecoration(
                    color: statusColor,
                    shape: BoxShape.circle,
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Text(
                    enabled ? 'Keyboard is enabled' : 'Keyboard not enabled yet',
                    style: textTheme.titleMedium,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 6),
            Text(
              enabled
                  ? 'Great! Open any text field and pick '
                      '$appTitle from the keyboard switcher.'
                  : 'Enable it in system settings, then pick it from the '
                      'keyboard switcher when a text field is focused.',
              style: textTheme.bodySmall?.copyWith(
                color: colorScheme.onSurface.withOpacity(0.75),
              ),
            ),
            const SizedBox(height: 14),
            SizedBox(
              width: double.infinity,
              child: FilledButton.icon(
                onPressed: onOpenSettings,
                icon: const Icon(Icons.settings_outlined),
                label: Text(enabled ? 'Keyboard settings' : 'Enable keyboard'),
              ),
            ),
            const SizedBox(height: 8),
            SizedBox(
              width: double.infinity,
              child: OutlinedButton.icon(
                onPressed: onShowPicker,
                icon: const Icon(Icons.keyboard_alt_outlined),
                label: const Text('Open keyboard switcher'),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _HowToCard extends StatelessWidget {
  const _HowToCard();

  @override
  Widget build(BuildContext context) {
    final textTheme = Theme.of(context).textTheme;
    final colorScheme = Theme.of(context).colorScheme;

    const steps = [
      'Tap "Enable keyboard" above and turn on OneLiton Keyboard in system settings.',
      'Open any text field in any app.',
      'Tap the keyboard icon and choose OneLiton Keyboard.',
    ];

    return Card(
      child: Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text('How it works', style: textTheme.titleMedium),
            const SizedBox(height: 10),
            for (var i = 0; i < steps.length; i++)
              Padding(
                padding: const EdgeInsets.only(bottom: 8),
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Container(
                      width: 22,
                      height: 22,
                      alignment: Alignment.center,
                      decoration: BoxDecoration(
                        color: colorScheme.secondaryContainer,
                        shape: BoxShape.circle,
                      ),
                      child: Text(
                        '${i + 1}',
                        style: textTheme.labelSmall?.copyWith(
                          color: colorScheme.onSecondaryContainer,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Text(
                        steps[i],
                        style: textTheme.bodySmall?.copyWith(
                          color: colorScheme.onSurface.withOpacity(0.8),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }
}
