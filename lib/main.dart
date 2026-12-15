import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'ai_config.dart';
import 'design.dart';

/// Method channel bridging the Flutter settings UI and the native
/// [MainActivity] / IME side.
const MethodChannel _channel = MethodChannel('oneliton/keyboard');

const String appTitle = 'OneLiton Keyboard';

/// Preference keys. The IME reads the same keys from Flutter's
/// `FlutterSharedPreferences` file (see KeyboardService.loadPrefs), so changes
/// made here apply the next time the keyboard opens.
const String kPrefHaptics = 'haptics';
const String kPrefSound = 'sound';
const String kPrefTheme = 'theme';

/// The AI chain: every provider the user added, the failover rules and each
/// provider's health. One JSON document, shared with the keyboard.
const String kPrefAiConfig = 'ai_config';

/// Legacy (single-key) storage: still mirrored, and read once to migrate.
const String kPrefGeminiKey = 'gemini_api_key';
const String kPrefModels = 'gemini_models';

/// Built-in default for the voice-dictation model.
const String kDefaultModelId = AiConfig.kAiDefaultGeminiModel;

void main() {
  runApp(const KeyboardSettingsApp());
}

class KeyboardSettingsApp extends StatelessWidget {
  const KeyboardSettingsApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: appTitle,
      debugShowCheckedModeBanner: false,
      theme: AppTheme.light,
      darkTheme: AppTheme.dark,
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

  // Voice input: the AI chain and its failover rules (BYOK).
  AiConfig _ai = AiConfig();
  String _defaultKey = '';
  bool _micGranted = false;
  bool _testingAll = false;
  final Set<String> _busy = <String>{};
  final TextEditingController _defaultKeyController = TextEditingController();
  final FocusNode _defaultKeyFocus = FocusNode();

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    // The default key is applied once the field is left (or the app goes to
    // the background), not on every keystroke: a half-typed key must never be
    // copied onto the AIs or written to the keyboard's config.
    _defaultKeyFocus.addListener(() {
      if (!_defaultKeyFocus.hasFocus) _commitDefaultKey();
    });
    _load();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _defaultKeyFocus.dispose();
    _defaultKeyController.dispose();
    super.dispose();
  }

  /// Re-check the IME + mic-permission state whenever the user comes back
  /// from system settings / the permission dialog — and pick up the health the
  /// keyboard recorded (including any AI it had to fail over to).
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _refreshImeStatus();
      _refreshMicStatus();
      _reloadAi();
    } else if (state == AppLifecycleState.paused) {
      _commitDefaultKey();
    }
  }

  Future<void> _load() async {
    final prefs = await SharedPreferences.getInstance();
    // The plugin caches its snapshot; reload() sees what the native keyboard
    // screen wrote while this app was in the background.
    await prefs.reload();
    final defaultKey = prefs.getString(kPrefGeminiKey) ?? '';
    final config = AiConfig.decode(prefs.getString(kPrefAiConfig)) ??
        _migrateLegacy(prefs, defaultKey);
    if (!mounted) return;
    setState(() {
      _haptics = prefs.getBool(kPrefHaptics) ?? true;
      _sound = prefs.getBool(kPrefSound) ?? false;
      _theme = prefs.getString(kPrefTheme) ?? 'system';
      _defaultKey = defaultKey;
      _defaultKeyController.text = defaultKey;
      _ai = config;
    });
    await _refreshImeStatus();
    await _refreshMicStatus();
  }

  Future<void> _reloadAi() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.reload();
    final decoded = AiConfig.decode(prefs.getString(kPrefAiConfig));
    if (decoded == null || !mounted) return;
    setState(() => _ai = decoded);
  }

  /// v1/v2 stored one key plus a flat model list — keep that list, with the
  /// model that was marked default at the head of the chain.
  AiConfig _migrateLegacy(SharedPreferences prefs, String defaultKey) {
    final ids = <String>[];
    final names = <String, String>{};
    var preferred = '';
    final rawModels = prefs.getString(kPrefModels);
    if (rawModels != null && rawModels.isNotEmpty) {
      try {
        final decoded = jsonDecode(rawModels);
        if (decoded is List) {
          for (final m in decoded) {
            if (m is Map && m['id'] is String && (m['id'] as String).isNotEmpty) {
              final id = m['id'] as String;
              if (!ids.contains(id)) ids.add(id);
              final name = m['name'];
              if (name is String && name.trim().isNotEmpty) names[id] = name.trim();
              if (m['default'] == true) preferred = id;
            }
          }
        }
      } catch (_) {
        // corrupt JSON — fall through to the default preset
      }
    }
    if (preferred.isNotEmpty && ids.remove(preferred)) ids.insert(0, preferred);
    final config = AiConfig.starter(defaultKey: defaultKey, models: ids);
    for (final b in config.backends) {
      final name = names[b.model];
      if (name != null) b.name = name;
    }
    return config;
  }

  /// Countdowns are computed per rebuild (load, resume, edit) — no timer is
  /// kept running inside the settings app.
  int get _now => DateTime.now().millisecondsSinceEpoch;

  Future<void> _refreshImeStatus() async {
    try {
      final enabled = await _channel.invokeMethod<bool>('isImeEnabled') ?? false;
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

  Future<void> _refreshMicStatus() async {
    try {
      final granted =
          await _channel.invokeMethod<bool>('recordAudioGranted') ?? false;
      if (!mounted) return;
      setState(() => _micGranted = granted);
    } on PlatformException {
      if (!mounted) return;
      setState(() => _micGranted = false);
    } on MissingPluginException {
      if (!mounted) return;
      setState(() => _micGranted = false);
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

  Future<void> _openNativeAiScreen() async {
    try {
      await _channel.invokeMethod('openAiSettings');
    } on PlatformException {
      _snackbar('Could not open the keyboard\'s AI screen.');
    } on MissingPluginException {
      _snackbar('Native side unavailable — rebuild the app from source.');
    }
  }

  void _snackbar(String message) {
    if (!mounted) return;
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

  // ---- Voice input: the AI chain (BYOK + failover) -----------------------

  /// Writes the config where the IME is guaranteed to find it.
  ///
  /// Two writes happen, and both matter:
  ///  1. `SharedPreferences` — the app's own copy, read back on resume.
  ///  2. the native `AiConfigStore` via `saveAiConfig` — this is the one the
  ///     keyboard reads. It writes `ai_config.json` and the mirrored prefs in
  ///     the file the IME actually opens, so "I added a key but the keyboard
  ///     says no key" cannot happen again.
  ///
  /// The channel call is best-effort: if the native side is missing (a widget
  /// test, an old APK), the prefs write still happened and the app stays usable.
  Future<void> _saveAi() async {
    final prefs = await SharedPreferences.getInstance();
    final encoded = _ai.encode();
    await prefs.setString(kPrefAiConfig, encoded);
    try {
      await _channel.invokeMethod<bool>('saveAiConfig', {'json': encoded});
    } on PlatformException {
      // Native screen unavailable; the prefs copy is still written.
    } on MissingPluginException {
      // Running without the Android host (tests).
    }
  }

  /// Applies what is in the default-key field once the user is done editing.
  Future<void> _commitDefaultKey() async {
    if (!mounted) return;
    final value = _defaultKeyController.text.trim();
    if (value == _defaultKey) return;
    final previous = _defaultKey;
    setState(() {
      _defaultKey = value;
      // Blank keys — and AIs still holding the old default — follow this field.
      _ai.applyDefaultKey(previous, value);
    });
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(kPrefGeminiKey, value);
    await _saveAi();
  }

  void _addAi(AiBackend backend) {
    setState(() {
      _ai.backends.add(backend);
      if (_ai.preferredId.isEmpty) _ai.preferredId = backend.id;
      _ai.normalize();
    });
    _saveAi();
  }

  void _updateAi(int index, AiBackend next) {
    setState(() {
      _ai.backends[index] = next;
      _ai.normalize();
    });
    _saveAi();
  }

  void _removeAi(int index) {
    setState(() {
      final removed = _ai.backends.removeAt(index);
      if (_ai.preferredId == removed.id) _ai.preferredId = '';
      if (_ai.backends.isEmpty) {
        // the chain is never empty: one Gemini slot to start again from
        _ai.backends.add(
          AiBackend(
            id: AiConfig.uniqueId(kAiKindGemini, kDefaultModelId),
            name: AiConfig.prettyModelId(kDefaultModelId),
            kind: kAiKindGemini,
            model: kDefaultModelId,
            key: _defaultKey,
          ),
        );
      }
      _ai.normalize();
    });
    _saveAi();
  }

  void _moveAi(int index, int delta) {
    final target = index + delta;
    if (target < 0 || target >= _ai.backends.length) return;
    setState(() {
      final list = _ai.backends;
      final moved = list.removeAt(index);
      list.insert(target, moved);
      // Moving something to the top is an explicit choice, so it takes the
      // crown too — otherwise the remembered AI would still be asked first.
      if (target == 0) _ai.preferredId = moved.id;
    });
    _saveAi();
  }

  void _setPreferred(int index) {
    setState(() => _ai.preferredId = _ai.backends[index].id);
    _saveAi();
  }

  void _toggleEnabled(int index) {
    setState(() => _ai.backends[index].enabled = !_ai.backends[index].enabled);
    _saveAi();
  }

  void _setFailover(bool value) {
    setState(() => _ai.failoverEnabled = value);
    _saveAi();
  }

  void _setMaxAttempts(int value) {
    setState(() => _ai.maxAttempts = value);
    _saveAi();
  }

  void _setAttemptsPerBackend(int value) {
    setState(() => _ai.attemptsPerBackend = value);
    _saveAi();
  }

  void _setCooldown(int ms) {
    setState(() => _ai.cooldownMs = ms);
    _saveAi();
  }

  /// Forgets every failure the keyboard recorded, so all AIs are eligible
  /// again right away (useful the moment a provider comes back up).
  void _clearHealth() {
    setState(() {
      for (final b in _ai.backends) {
        b.failures = 0;
        b.parkedUntil = 0;
        b.lastError = '';
        b.lastErrorKind = '';
        b.enabled = true;
      }
      _ai.normalize();
    });
    _saveAi();
    _snackbar('Health reset — every AI is eligible again.');
  }

  Future<void> _requestMic() async {
    try {
      await _channel.invokeMethod('requestRecordAudioPermission');
      // The dialog (if any) is up; state refreshes on resume — check now in
      // case it was already granted.
      await _refreshMicStatus();
    } on PlatformException {
      _snackbar('Could not request microphone access.');
    } on MissingPluginException {
      _snackbar('Native side unavailable — rebuild the app from source.');
    }
  }

  Future<String> _ping(AiBackend b) async {
    try {
      return await _channel.invokeMethod<String>('testAiBackend', {
            'name': b.displayName,
            'kind': b.kind,
            'model': b.model,
            'key': b.key,
            'baseUrl': b.baseUrl,
          }) ??
          'No answer.';
    } on PlatformException catch (e) {
      return 'Failed: ${e.message ?? e.code}';
    } on MissingPluginException {
      return 'Native side unavailable — rebuild the app from source.';
    }
  }

  Future<void> _testOne(AiBackend b) async {
    if (b.model.trim().isEmpty || b.key.trim().isEmpty) {
      _snackbar('That AI needs a model id and an API key first.');
      return;
    }
    setState(() => _busy.add(b.id));
    final result = await _ping(b);
    if (!mounted) return;
    setState(() => _busy.remove(b.id));
    _snackbar('${b.displayName}: $result');
  }

  /// Walks the chain exactly like the keyboard does, so the user can see
  /// whether a fallback is actually reachable before relying on it.
  Future<void> _testAll() async {
    final chain = _ai.readyNow(_now, needAudio: false);
    if (chain.isEmpty) {
      _snackbar('Add an AI with a key and a model first.');
      return;
    }
    setState(() => _testingAll = true);
    final lines = <String>[];
    for (final b in chain) {
      if (!mounted) return;
      setState(() => _busy.add(b.id));
      final out = await _ping(b);
      lines.add('${b.displayName}: $out');
      if (!mounted) return;
      setState(() => _busy.remove(b.id));
    }
    if (!mounted) return;
    setState(() => _testingAll = false);
    _snackbar(lines.join('\n'));
  }

  Future<void> _editAi(int index) async {
    final next = await showModalBottomSheet<AiBackend>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      builder: (_) => _AiEditorSheet(
        initial: _ai.backends[index],
        takenIds: _ai.backends.map((b) => b.id).toList(),
      ),
    );
    if (next != null) _updateAi(index, next);
  }

  Future<void> _addAiDialog() async {
    final next = await showModalBottomSheet<AiBackend>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      builder: (_) => _AiEditorSheet(
        defaultKey: _defaultKey,
        takenIds: _ai.backends.map((b) => b.id).toList(),
      ),
    );
    if (next != null) _addAi(next);
  }

  // ---- build -------------------------------------------------------------

  @override
  Widget build(BuildContext context) {
    final now = _now;
    final theme = Theme.of(context);

    return Scaffold(
      body: SafeArea(
        bottom: false,
        child: ListView(
          padding: const EdgeInsets.fromLTRB(
            AppTokens.pagePadding,
            AppTokens.pagePadding,
            AppTokens.pagePadding,
            40,
          ),
          children: [
            const _Masthead(),
            const SizedBox(height: 22),
            _KeyboardStatusCard(
              enabled: _imeEnabled,
              onOpenSettings: _openImeSettings,
              onShowPicker: _showImePicker,
            ),
            const SizedBox(height: 28),
            _SectionLabel(
              title: 'Voice input',
              trailing: Text(
                _ai.statusLine(now),
                style: theme.textTheme.labelSmall,
              ),
            ),
            const SizedBox(height: 10),
            _AiSection(
              config: _ai,
              now: now,
              defaultKey: _defaultKey,
              defaultKeyController: _defaultKeyController,
              defaultKeyFocus: _defaultKeyFocus,
              busy: _busy,
              testingAll: _testingAll,
              micGranted: _micGranted,
              onRequestMic: _requestMic,
              onTestOne: _testOne,
              onTestAll: _testAll,
              onAdd: _addAiDialog,
              onEdit: _editAi,
              onRemove: _removeAi,
              onMove: _moveAi,
              onSetPreferred: _setPreferred,
              onToggleEnabled: _toggleEnabled,
              onSetFailover: _setFailover,
              onSetMaxAttempts: _setMaxAttempts,
              onSetAttemptsPerBackend: _setAttemptsPerBackend,
              onSetCooldown: _setCooldown,
              onClearHealth: _clearHealth,
              onOpenNative: _openNativeAiScreen,
            ),
            const SizedBox(height: 28),
            const _SectionLabel(title: 'Keyboard'),
            const SizedBox(height: 10),
            _PreferencesCard(
              haptics: _haptics,
              sound: _sound,
              theme: _theme,
              onHaptics: _saveHaptics,
              onSound: _saveSound,
              onTheme: _saveTheme,
            ),
            const SizedBox(height: 28),
            const _HowItWorks(),
            const SizedBox(height: 24),
            Text(
              'Changes apply the next time the keyboard opens.',
              textAlign: TextAlign.center,
              style: theme.textTheme.bodySmall,
            ),
          ],
        ),
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// Masthead
// ---------------------------------------------------------------------------

class _Masthead extends StatelessWidget {
  const _Masthead();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    return Row(
      crossAxisAlignment: CrossAxisAlignment.center,
      children: [
        Container(
          width: 44,
          height: 44,
          decoration: BoxDecoration(
            color: scheme.primary,
            borderRadius: BorderRadius.circular(12),
          ),
          child: Icon(
            Icons.keyboard_alt_outlined,
            size: 24,
            color: scheme.onPrimary,
          ),
        ),
        const SizedBox(width: 12),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(appTitle, style: theme.textTheme.titleLarge),
              const SizedBox(height: 1),
              Text(
                'System keyboard for Android',
                style: theme.textTheme.bodySmall,
              ),
            ],
          ),
        ),
      ],
    );
  }
}

// ---------------------------------------------------------------------------
// Section label
// ---------------------------------------------------------------------------

class _SectionLabel extends StatelessWidget {
  const _SectionLabel({required this.title, this.trailing});

  final String title;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(left: 2, right: 2),
      child: Row(
        children: [
          Expanded(
            child: Text(
              title,
              style: theme.textTheme.titleSmall?.copyWith(
                fontSize: 15,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
          if (trailing != null) trailing!,
        ],
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// Keyboard status
// ---------------------------------------------------------------------------

class _KeyboardStatusCard extends StatelessWidget {
  const _KeyboardStatusCard({
    required this.enabled,
    required this.onOpenSettings,
    required this.onShowPicker,
  });

  final bool enabled;
  final VoidCallback onOpenSettings;
  final VoidCallback onShowPicker;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final brightness = theme.brightness;
    final state = enabled ? AppState.good : AppState.warn;
    final accent = AppTokens.state(brightness, state);
    final accentBg = AppTokens.stateSoft(brightness, state);

    return Container(
      decoration: BoxDecoration(
        color: scheme.surface,
        borderRadius: BorderRadius.circular(AppTokens.radiusCard),
        border: Border.all(color: scheme.outlineVariant),
      ),
      padding: const EdgeInsets.all(18),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              _StatusDot(color: accent, background: accentBg),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  enabled ? 'Keyboard is on' : 'Keyboard is off',
                  style: theme.textTheme.titleMedium,
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Text(
            enabled
                ? 'Open any text field and pick $appTitle from the switcher.'
                : 'Turn it on in Android settings, then pick it from the '
                    'keyboard switcher.',
            style: theme.textTheme.bodySmall,
          ),
          const SizedBox(height: 16),
          Row(
            children: [
              Expanded(
                child: FilledButton(
                  onPressed: onOpenSettings,
                  child: Text(enabled ? 'Keyboard settings' : 'Turn on'),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: OutlinedButton(
                  onPressed: onShowPicker,
                  child: const Text('Switch keyboard'),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _StatusDot extends StatelessWidget {
  const _StatusDot({required this.color, required this.background});

  final Color color;
  final Color background;

  @override
  Widget build(BuildContext context) {
    return Container(
      width: 26,
      height: 26,
      decoration: BoxDecoration(color: background, shape: BoxShape.circle),
      alignment: Alignment.center,
      child: Container(
        width: 9,
        height: 9,
        decoration: BoxDecoration(color: color, shape: BoxShape.circle),
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// AI chain section
// ---------------------------------------------------------------------------

class _AiSection extends StatelessWidget {
  const _AiSection({
    required this.config,
    required this.now,
    required this.defaultKey,
    required this.defaultKeyController,
    required this.defaultKeyFocus,
    required this.busy,
    required this.testingAll,
    required this.micGranted,
    required this.onRequestMic,
    required this.onTestOne,
    required this.onTestAll,
    required this.onAdd,
    required this.onEdit,
    required this.onRemove,
    required this.onMove,
    required this.onSetPreferred,
    required this.onToggleEnabled,
    required this.onSetFailover,
    required this.onSetMaxAttempts,
    required this.onSetAttemptsPerBackend,
    required this.onSetCooldown,
    required this.onClearHealth,
    required this.onOpenNative,
  });

  final AiConfig config;
  final int now;
  final String defaultKey;
  final TextEditingController defaultKeyController;
  final FocusNode defaultKeyFocus;
  final Set<String> busy;
  final bool testingAll;
  final bool micGranted;
  final VoidCallback onRequestMic;
  final ValueChanged<AiBackend> onTestOne;
  final VoidCallback onTestAll;
  final VoidCallback onAdd;
  final ValueChanged<int> onEdit;
  final ValueChanged<int> onRemove;
  final void Function(int index, int delta) onMove;
  final ValueChanged<int> onSetPreferred;
  final ValueChanged<int> onToggleEnabled;
  final ValueChanged<bool> onSetFailover;
  final ValueChanged<int> onSetMaxAttempts;
  final ValueChanged<int> onSetAttemptsPerBackend;
  final ValueChanged<int> onSetCooldown;
  final VoidCallback onClearHealth;
  final VoidCallback onOpenNative;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final backends = config.backends;
    final ready = config.readyNow(now);

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        // --- chain list -----------------------------------------------------
        Container(
          decoration: BoxDecoration(
            color: scheme.surface,
            borderRadius: BorderRadius.circular(AppTokens.radiusCard),
            border: Border.all(color: scheme.outlineVariant),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(18, 16, 8, 4),
                child: Row(
                  children: [
                    Expanded(
                      child: Text(
                        backends.isEmpty
                            ? 'No AI yet'
                            : 'Tried in this order',
                        style: theme.textTheme.titleSmall,
                      ),
                    ),
                    IconButton(
                      tooltip: 'More options',
                      onPressed: () async {
                        final value = await showMenu<String>(
                          context: context,
                          position: const RelativeRect.fromLTRB(0, 0, 0, 0),
                          items: const [
                            PopupMenuItem(
                              value: 'test-all',
                              child: Text('Test every AI'),
                            ),
                            PopupMenuItem(
                              value: 'reset',
                              child: Text('Reset health'),
                            ),
                            PopupMenuItem(
                              value: 'native',
                              child: Text('Open keyboard AI screen'),
                            ),
                          ],
                        );
                        if (value == 'test-all') onTestAll();
                        if (value == 'reset') onClearHealth();
                        if (value == 'native') onOpenNative();
                      },
                      icon: const Icon(Icons.more_horiz, size: 20),
                      visualDensity: VisualDensity.compact,
                    ),
                  ],
                ),
              ),
              if (backends.isEmpty)
                Padding(
                  padding: const EdgeInsets.fromLTRB(18, 0, 18, 12),
                  child: Text(
                    'Add at least one AI below.',
                    style: theme.textTheme.bodySmall,
                  ),
                )
              else
                for (var i = 0; i < backends.length; i++) ...[
                  if (i > 0)
                    Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 18),
                      child: Divider(color: scheme.outlineVariant, height: 1),
                    ),
                  _AiRow(
                    key: ValueKey('${backends[i].id}_$i'),
                    rank: i + 1,
                    backend: backends[i],
                    isPreferred: backends[i].id == config.preferredId,
                    isReady: backends[i].isConfigured &&
                        !backends[i].isParked(now) &&
                        backends[i].acceptsAudio,
                    busy: busy.contains(backends[i].id),
                    parkRemainingMs: backends[i].parkRemainingMs(now),
                    canMoveUp: i > 0,
                    canMoveDown: i < backends.length - 1,
                    onTest: () => onTestOne(backends[i]),
                    onEdit: () => onEdit(i),
                    onRemove: () => onRemove(i),
                    onMoveUp: () => onMove(i, -1),
                    onMoveDown: () => onMove(i, 1),
                    onMakeFirst: () => onSetPreferred(i),
                    onToggleEnabled: () => onToggleEnabled(i),
                  ),
                ],
              Padding(
                padding: const EdgeInsets.fromLTRB(14, 8, 14, 14),
                child: Row(
                  children: [
                    Expanded(
                      child: OutlinedButton.icon(
                        onPressed: onAdd,
                        icon: const Icon(Icons.add, size: 18),
                        label: const Text('Add an AI'),
                      ),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: OutlinedButton.icon(
                        onPressed: testingAll ? null : onTestAll,
                        icon: testingAll
                            ? const SizedBox(
                                width: 16,
                                height: 16,
                                child:
                                    CircularProgressIndicator(strokeWidth: 2),
                              )
                            : const Icon(Icons.bolt_outlined, size: 18),
                        label: Text(testingAll ? 'Testing…' : 'Test all'),
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 12),

        // --- next message preview -------------------------------------------
        _NextMessageCard(
          preview: ready.isEmpty
              ? null
              : ready.take(config.maxAttempts).map((b) => b.displayName).toList(),
          attemptsPerBackend: config.attemptsPerBackend,
          failover: config.failoverEnabled,
        ),
        const SizedBox(height: 12),

        // --- default key ----------------------------------------------------
        Container(
          decoration: BoxDecoration(
            color: scheme.surface,
            borderRadius: BorderRadius.circular(AppTokens.radiusCard),
            border: Border.all(color: scheme.outlineVariant),
          ),
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text('Default API key', style: theme.textTheme.titleSmall),
              const SizedBox(height: 4),
              Text(
                defaultKey.isEmpty
                    ? 'Used by any AI whose own key is blank. Get a free '
                        'Gemini key at aistudio.google.com/apikey'
                    : 'Applied to AIs with a blank key, and to AIs still '
                        'holding the previous default.',
                style: theme.textTheme.bodySmall,
              ),
              const SizedBox(height: 10),
              TextField(
                controller: defaultKeyController,
                focusNode: defaultKeyFocus,
                obscureText: true,
                autocorrect: false,
                enableSuggestions: false,
                textInputAction: TextInputAction.done,
                onSubmitted: (_) => defaultKeyFocus.unfocus(),
                decoration: const InputDecoration(
                  hintText: 'AIza… or sk-…',
                  prefixIcon: Icon(Icons.key_outlined, size: 20),
                ),
              ),
              const SizedBox(height: 10),
              Row(
                children: [
                  Expanded(
                    child: OutlinedButton.icon(
                      onPressed: onRequestMic,
                      icon: Icon(
                        micGranted ? Icons.mic : Icons.mic_off_outlined,
                        size: 18,
                      ),
                      label:
                          Text(micGranted ? 'Mic ready' : 'Allow microphone'),
                    ),
                  ),
                ],
              ),
            ],
          ),
        ),
        const SizedBox(height: 12),

        // --- failover rules -------------------------------------------------
        _FailoverCard(
          config: config,
          onSetFailover: onSetFailover,
          onSetMaxAttempts: onSetMaxAttempts,
          onSetAttemptsPerBackend: onSetAttemptsPerBackend,
          onSetCooldown: onSetCooldown,
        ),
      ],
    );
  }
}

/// One AI in the chain: rank, name, model, health, and its own menu.
class _AiRow extends StatelessWidget {
  const _AiRow({
    super.key,
    required this.rank,
    required this.backend,
    required this.isPreferred,
    required this.isReady,
    required this.busy,
    required this.parkRemainingMs,
    required this.canMoveUp,
    required this.canMoveDown,
    required this.onTest,
    required this.onEdit,
    required this.onRemove,
    required this.onMoveUp,
    required this.onMoveDown,
    required this.onMakeFirst,
    required this.onToggleEnabled,
  });

  final int rank;
  final AiBackend backend;
  final bool isPreferred;
  final bool isReady;
  final bool busy;
  final int parkRemainingMs;
  final bool canMoveUp;
  final bool canMoveDown;
  final VoidCallback onTest;
  final VoidCallback onEdit;
  final VoidCallback onRemove;
  final VoidCallback onMoveUp;
  final VoidCallback onMoveDown;
  final VoidCallback onMakeFirst;
  final VoidCallback onToggleEnabled;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final brightness = theme.brightness;
    final detail = StringBuffer('${backend.kindLabel} · ${backend.model}');
    if (!backend.acceptsAudio) detail.write(' · text only');
    if (!backend.isConfigured && backend.enabled) detail.write(' · needs a key');

    final (statusText, statusState) = _status();

    return InkWell(
      onTap: onEdit,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 12, 6, 12),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            // Rank: this IS a sequence, so numbering carries meaning.
            Container(
              width: 24,
              height: 24,
              margin: const EdgeInsets.only(top: 1),
              alignment: Alignment.center,
              decoration: BoxDecoration(
                color: isPreferred ? scheme.primary : scheme.surfaceContainerHighest,
                borderRadius: BorderRadius.circular(8),
              ),
              child: Text(
                '$rank',
                style: theme.textTheme.labelSmall?.copyWith(
                  fontWeight: FontWeight.w700,
                  color: isPreferred
                      ? scheme.onPrimary
                      : scheme.onSurfaceVariant,
                ),
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Flexible(
                        child: Text(
                          backend.displayName,
                          style: theme.textTheme.bodyMedium?.copyWith(
                            fontWeight: FontWeight.w600,
                          ),
                          overflow: TextOverflow.ellipsis,
                        ),
                      ),
                      if (isPreferred) ...[
                        const SizedBox(width: 6),
                        Icon(Icons.star_rounded,
                            size: 15, color: scheme.primary),
                      ],
                      if (!backend.enabled) ...[
                        const SizedBox(width: 6),
                        Icon(Icons.visibility_off_outlined,
                            size: 14, color: scheme.onSurfaceVariant),
                      ],
                    ],
                  ),
                  const SizedBox(height: 1),
                  Text(
                    detail.toString(),
                    style: theme.textTheme.bodySmall?.copyWith(fontSize: 12.5),
                    overflow: TextOverflow.ellipsis,
                  ),
                  const SizedBox(height: 5),
                  Container(
                    padding:
                        const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                    decoration: BoxDecoration(
                      color: AppTokens.stateSoft(brightness, statusState),
                      borderRadius: BorderRadius.circular(AppTokens.radiusPill),
                    ),
                    child: Text(
                      statusText,
                      style: theme.textTheme.labelSmall?.copyWith(
                        fontSize: 11.5,
                        fontWeight: FontWeight.w600,
                        color: AppTokens.state(brightness, statusState),
                      ),
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(width: 4),
            IconButton(
              tooltip: 'Test this AI',
              iconSize: 18,
              visualDensity: VisualDensity.compact,
              onPressed: busy ? null : onTest,
              icon: busy
                  ? const SizedBox(
                      width: 14,
                      height: 14,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.bolt_outlined),
            ),
            PopupMenuButton<String>(
              tooltip: 'Options',
              iconSize: 18,
              visualDensity: VisualDensity.compact,
              onSelected: (value) {
                switch (value) {
                  case 'first':
                    onMakeFirst();
                  case 'up':
                    onMoveUp();
                  case 'down':
                    onMoveDown();
                  case 'toggle':
                    onToggleEnabled();
                  case 'remove':
                    onRemove();
                  default:
                    onEdit();
                }
              },
              itemBuilder: (_) => [
                if (!isPreferred)
                  const PopupMenuItem(
                      value: 'first', child: Text('Ask this one first')),
                if (canMoveUp)
                  const PopupMenuItem(
                      value: 'up', child: Text('Move up')),
                if (canMoveDown)
                  const PopupMenuItem(
                      value: 'down', child: Text('Move down')),
                PopupMenuItem(
                    value: 'toggle',
                    child: Text(
                        backend.enabled ? 'Skip this AI' : 'Include this AI')),
                const PopupMenuItem(value: 'edit', child: Text('Edit…')),
                PopupMenuItem(
                    value: 'remove',
                    child: Text(
                      'Remove',
                      style: TextStyle(
                        color: AppTokens.state(brightness, AppState.bad),
                      ),
                    )),
              ],
            ),
          ],
        ),
      ),
    );
  }

  /// Dot + word: the state is legible without relying on colour alone.
  (String, AppState) _status() {
    if (parkRemainingMs > 0) {
      return ('Cooling down ${_fmt(parkRemainingMs)}', AppState.warn);
    }
    if (!backend.enabled) {
      return ('Skipped', AppState.muted);
    }
    if (!backend.isConfigured) {
      return ('Needs a key', AppState.warn);
    }
    if (backend.failures > 0) {
      return ('${backend.failures}× ${_errorLabel()}', AppState.bad);
    }
    if (backend.lastSuccessAt > 0) {
      return ('Working', AppState.good);
    }
    return ('Not tested', AppState.muted);
  }

  String _errorLabel() => backend.lastErrorKind.isEmpty
      ? 'error'
      : backend.lastErrorKind.toLowerCase().replaceAll('_', ' ');

  static String _fmt(int ms) {
    final s = ms ~/ 1000;
    if (s < 60) return '${s}s';
    if (s < 3600) return '${s ~/ 60}m ${(s % 60).toString().padLeft(2, '0')}s';
    return '${s ~/ 3600}h';
  }
}

/// "What the next message will do", spelled out in plain language.
class _NextMessageCard extends StatelessWidget {
  const _NextMessageCard({
    required this.preview,
    required this.attemptsPerBackend,
    required this.failover,
  });

  final List<String>? preview;
  final int attemptsPerBackend;
  final bool failover;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;

    final String title;
    final String body;
    if (preview == null) {
      title = 'Nothing will be tried';
      body = 'Add a key and a model, or reset health to retry a cooling AI.';
    } else if (!failover || preview!.length == 1) {
      title = 'Next message goes to ${preview!.first}';
      body = 'No automatic switching. If it fails, you see the error.';
    } else {
      title = 'Next message: ${preview!.join(' → ')}';
      body = 'Each AI is tried $attemptsPerBackend '
          '${attemptsPerBackend == 1 ? 'time' : 'times'} with the same '
          'recording before the next one takes over.';
    }

    return Container(
      decoration: BoxDecoration(
        color: scheme.primaryContainer,
        borderRadius: BorderRadius.circular(AppTokens.radiusCard),
      ),
      padding: const EdgeInsets.all(16),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(Icons.route_outlined, size: 20, color: scheme.onPrimaryContainer),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  title,
                  style: theme.textTheme.titleSmall?.copyWith(
                    color: scheme.onPrimaryContainer,
                  ),
                ),
                const SizedBox(height: 3),
                Text(
                  body,
                  style: theme.textTheme.bodySmall?.copyWith(
                    color: scheme.onPrimaryContainer,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// The retry / failover rules.
class _FailoverCard extends StatelessWidget {
  const _FailoverCard({
    required this.config,
    required this.onSetFailover,
    required this.onSetMaxAttempts,
    required this.onSetAttemptsPerBackend,
    required this.onSetCooldown,
  });

  final AiConfig config;
  final ValueChanged<bool> onSetFailover;
  final ValueChanged<int> onSetMaxAttempts;
  final ValueChanged<int> onSetAttemptsPerBackend;
  final ValueChanged<int> onSetCooldown;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;

    return Container(
      decoration: BoxDecoration(
        color: scheme.surface,
        borderRadius: BorderRadius.circular(AppTokens.radiusCard),
        border: Border.all(color: scheme.outlineVariant),
      ),
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text('When an AI fails', style: theme.textTheme.titleSmall),
          const SizedBox(height: 6),
          Text(
            config.failoverEnabled
                ? 'An error is retried on the same AI, then the recording '
                    'moves down the chain. If the last AI fails too, the '
                    'message is not sent.'
                : 'The first AI answers or the message fails. Nothing else is '
                    'tried.',
            style: theme.textTheme.bodySmall,
          ),
          const SizedBox(height: 4),
          SwitchListTile(
            contentPadding: EdgeInsets.zero,
            dense: true,
            title: const Text('Switch to the next AI automatically'),
            value: config.failoverEnabled,
            onChanged: onSetFailover,
          ),
          const Divider(height: 20),
          _NumberChoice(
            label: 'Tries per AI',
            value: config.attemptsPerBackend,
            max: AiConfig.kAiMaxAttemptsPerBackendLimit,
            onChanged: onSetAttemptsPerBackend,
          ),
          const SizedBox(height: 12),
          _NumberChoice(
            label: 'AIs to try at most',
            value: config.maxAttempts,
            max: AiConfig.kAiMaxAttemptsLimit,
            onChanged: onSetMaxAttempts,
          ),
          const SizedBox(height: 12),
          Row(
            children: [
              Expanded(
                child: Text('Cool down a failing AI',
                    style: theme.textTheme.bodyMedium),
              ),
              DropdownButton<int>(
                value: _cooldownValue(config.cooldownMs),
                underline: const SizedBox.shrink(),
                borderRadius:
                    BorderRadius.circular(AppTokens.radiusField),
                items: const [
                  DropdownMenuItem(value: 30000, child: Text('30 sec')),
                  DropdownMenuItem(value: 120000, child: Text('2 min')),
                  DropdownMenuItem(value: 600000, child: Text('10 min')),
                  DropdownMenuItem(value: 1800000, child: Text('30 min')),
                ],
                onChanged: (v) {
                  if (v != null) onSetCooldown(v);
                },
              ),
            ],
          ),
          const SizedBox(height: 2),
          Text(
            'The wait doubles with each further failure, up to an hour. '
            'An AI that answers becomes the one asked first.',
            style: theme.textTheme.bodySmall,
          ),
        ],
      ),
    );
  }

  static int _cooldownValue(int stored) {
    for (final v in const [30000, 120000, 600000, 1800000]) {
      if (v >= stored) return v;
    }
    return 1800000;
  }
}

class _NumberChoice extends StatelessWidget {
  const _NumberChoice({
    required this.label,
    required this.value,
    required this.max,
    required this.onChanged,
  });

  final String label;
  final int value;
  final int max;
  final ValueChanged<int> onChanged;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    // Label above the chips, not beside them: five chips plus a label do not
    // fit on a 360dp phone, and an overflow stripe is a worse label than none.
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(label, style: theme.textTheme.bodyMedium),
        const SizedBox(height: 6),
        Wrap(
          spacing: 6,
          runSpacing: 6,
          children: [
            for (var n = 1; n <= max; n++)
              ChoiceChip(
                // Keyed by label so a test (and the semantics tree) can point
                // at "the 3 in the tries-per-AI row", not just "a 3".
                key: ValueKey('$label-$n'),
                label: Text('$n'),
                selected: value == n,
                onSelected: (_) => onChanged(n),
                visualDensity: VisualDensity.compact,
                showCheckmark: false,
              ),
          ],
        ),
      ],
    );
  }
}

// ---------------------------------------------------------------------------
// Add / edit one AI
// ---------------------------------------------------------------------------

class _AiEditorSheet extends StatefulWidget {
  const _AiEditorSheet({
    this.initial,
    this.defaultKey = '',
    this.takenIds = const [],
  });

  final AiBackend? initial;
  final String defaultKey;
  final List<String> takenIds;

  @override
  State<_AiEditorSheet> createState() => _AiEditorSheetState();
}

class _AiEditorSheetState extends State<_AiEditorSheet> {
  late final TextEditingController _name;
  late final TextEditingController _model;
  late final TextEditingController _key;
  late final TextEditingController _baseUrl;
  late String _kind;
  late bool _acceptsAudio;
  late bool _useDefaultKey;
  String? _error;

  @override
  void initState() {
    super.initState();
    final b = widget.initial;
    _kind = b?.kind ?? kAiKindGemini;
    _name = TextEditingController(text: b?.name ?? '');
    _model = TextEditingController(text: b?.model ?? '');
    _useDefaultKey = b == null && widget.defaultKey.trim().isNotEmpty;
    _key = TextEditingController(text: _useDefaultKey ? '' : (b?.key ?? ''));
    _baseUrl = TextEditingController(text: b?.baseUrl ?? '');
    _acceptsAudio = b?.acceptsAudio ?? true;
  }

  @override
  void dispose() {
    _name.dispose();
    _model.dispose();
    _key.dispose();
    _baseUrl.dispose();
    super.dispose();
  }

  bool get _isGemini => _kind == kAiKindGemini;

  void _submit() {
    final model = _model.text.trim();
    if (model.isEmpty) {
      setState(() => _error =
          'Type a model id, e.g. ${_isGemini ? 'gemini-3.5-flash-lite' : 'gpt-4o-mini'}.');
      return;
    }
    if (!RegExp(r'^[a-zA-Z0-9._:/-]+$').hasMatch(model)) {
      setState(() =>
          _error = 'Model ids use letters, numbers, dots, dashes, : and /.');
      return;
    }
    final key = _useDefaultKey ? widget.defaultKey.trim() : _key.text.trim();
    if (key.isEmpty) {
      setState(
          () => _error = 'Add an API key, or set a default key for it to use.');
      return;
    }
    final base = _baseUrl.text.trim();
    if (base.isNotEmpty && !base.startsWith('http')) {
      setState(() => _error = 'A base URL starts with http:// or https://');
      return;
    }
    final id = widget.initial?.id ??
        AiConfig.uniqueId(_kind, model, taken: widget.takenIds);
    final backend = AiBackend(
      id: id,
      name: _name.text.trim().isEmpty
          ? AiConfig.prettyModelId(model)
          : _name.text.trim(),
      kind: _kind,
      model: model,
      key: key,
      baseUrl: base,
      acceptsAudio: _acceptsAudio,
      enabled: widget.initial?.enabled ?? true,
      failures: widget.initial?.failures ?? 0,
      parkedUntil: widget.initial?.parkedUntil ?? 0,
      lastError: widget.initial?.lastError ?? '',
      lastErrorKind: widget.initial?.lastErrorKind ?? '',
      lastSuccessAt: widget.initial?.lastSuccessAt ?? 0,
      lastLatencyMs: widget.initial?.lastLatencyMs ?? 0,
    );
    Navigator.of(context).pop(backend);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: EdgeInsets.only(
        left: AppTokens.pagePadding,
        right: AppTokens.pagePadding,
        top: 4,
        bottom: MediaQuery.of(context).viewInsets.bottom + 20,
      ),
      child: SingleChildScrollView(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(
              widget.initial == null ? 'Add an AI' : 'Edit this AI',
              style: theme.textTheme.titleLarge,
            ),
            const SizedBox(height: 16),
            SegmentedButton<String>(
              segments: const [
                ButtonSegment(
                  value: kAiKindGemini,
                  label: Text('Gemini'),
                  icon: Icon(Icons.auto_awesome_outlined, size: 18),
                ),
                ButtonSegment(
                  value: kAiKindOpenAi,
                  label: Text('OpenAI-compatible'),
                  icon: Icon(Icons.hub_outlined, size: 18),
                ),
              ],
              selected: {_kind},
              onSelectionChanged: (s) => setState(() {
                _kind = s.first;
                _model.text = '';
              }),
              showSelectedIcon: false,
            ),
            const SizedBox(height: 14),
            TextField(
              controller: _model,
              autocorrect: false,
              enableSuggestions: false,
              decoration: InputDecoration(
                labelText: 'Model id',
                hintText: _isGemini ? kDefaultModelId : 'gpt-4o-mini',
                helperText: _isGemini
                    ? 'gemini-3.1-flash-lite, gemini-3.5-flash-lite…'
                    : 'gpt-4o-mini, whisper-large-v3…',
              ),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _name,
              decoration: const InputDecoration(
                labelText: 'Label',
                hintText: 'Shown on the keyboard',
              ),
            ),
            const SizedBox(height: 12),
            CheckboxListTile(
              contentPadding: EdgeInsets.zero,
              dense: true,
              controlAffinity: ListTileControlAffinity.leading,
              value: _useDefaultKey,
              onChanged: widget.defaultKey.trim().isEmpty
                  ? null
                  : (v) => setState(() => _useDefaultKey = v ?? false),
              title: Text(
                widget.defaultKey.trim().isEmpty
                    ? 'Needs its own key (no default key set)'
                    : 'Use the default API key',
                style: theme.textTheme.bodySmall,
              ),
            ),
            if (!_useDefaultKey)
              TextField(
                controller: _key,
                obscureText: true,
                autocorrect: false,
                enableSuggestions: false,
                decoration: InputDecoration(
                  labelText: 'API key',
                  hintText: _isGemini ? 'AIza…' : 'sk-…',
                ),
              ),
            if (!_isGemini) ...[
              const SizedBox(height: 12),
              TextField(
                controller: _baseUrl,
                autocorrect: false,
                enableSuggestions: false,
                decoration: const InputDecoration(
                  labelText: 'Base URL (optional)',
                  helperText: 'OpenAI, Groq, OpenRouter, LM Studio, Ollama…',
                ),
              ),
            ],
            const SizedBox(height: 4),
            SwitchListTile(
              contentPadding: EdgeInsets.zero,
              dense: true,
              title: const Text('Can listen to audio'),
              subtitle: Text(
                _acceptsAudio
                    ? 'Used for voice dictation.'
                    : 'Text-only model: skipped when dictating.',
                style: theme.textTheme.bodySmall,
              ),
              value: _acceptsAudio,
              onChanged: (v) => setState(() => _acceptsAudio = v),
            ),
            if (_error != null)
              Padding(
                padding: const EdgeInsets.only(top: 4),
                child: Text(
                  _error!,
                  style: theme.textTheme.bodySmall
                      ?.copyWith(color: Theme.of(context).colorScheme.error),
                ),
              ),
            const SizedBox(height: 16),
            Row(
              children: [
                Expanded(
                  child: OutlinedButton(
                    onPressed: () => Navigator.of(context).pop(),
                    child: const Text('Cancel'),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: FilledButton(
                    onPressed: _submit,
                    child: Text(
                        widget.initial == null ? 'Add to the chain' : 'Save'),
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// Preferences
// ---------------------------------------------------------------------------

class _PreferencesCard extends StatelessWidget {
  const _PreferencesCard({
    required this.haptics,
    required this.sound,
    required this.theme,
    required this.onHaptics,
    required this.onSound,
    required this.onTheme,
  });

  final bool haptics;
  final bool sound;
  final String theme;
  final ValueChanged<bool> onHaptics;
  final ValueChanged<bool> onSound;
  final ValueChanged<String> onTheme;

  @override
  Widget build(BuildContext context) {
    final t = Theme.of(context);
    final scheme = t.colorScheme;

    return Container(
      decoration: BoxDecoration(
        color: scheme.surface,
        borderRadius: BorderRadius.circular(AppTokens.radiusCard),
        border: Border.all(color: scheme.outlineVariant),
      ),
      padding: const EdgeInsets.fromLTRB(16, 4, 16, 16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SwitchListTile(
            contentPadding: EdgeInsets.zero,
            title: const Text('Haptic feedback'),
            subtitle: Text('Vibrate on key press', style: t.textTheme.bodySmall),
            value: haptics,
            onChanged: onHaptics,
          ),
          const Divider(height: 1),
          SwitchListTile(
            contentPadding: EdgeInsets.zero,
            title: const Text('Key sound'),
            subtitle: Text('Click on each key', style: t.textTheme.bodySmall),
            value: sound,
            onChanged: onSound,
          ),
          const Divider(height: 1),
          const SizedBox(height: 12),
          Text('Appearance', style: t.textTheme.titleSmall),
          const SizedBox(height: 8),
          Row(
            children: [
              for (final option in const [
                ('system', 'System', Icons.brightness_auto_outlined),
                ('light', 'Light', Icons.light_mode_outlined),
                ('dark', 'Dark', Icons.dark_mode_outlined),
              ])
                Expanded(
                  child: Padding(
                    padding: const EdgeInsets.only(right: 8),
                    child: _ThemeChoice(
                      label: option.$2,
                      icon: option.$3,
                      selected: theme == option.$1,
                      onTap: () => onTheme(option.$1),
                    ),
                  ),
                ),
            ],
          ),
        ],
      ),
    );
  }
}

class _ThemeChoice extends StatelessWidget {
  const _ThemeChoice({
    required this.label,
    required this.icon,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final IconData icon;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Material(
      color: selected ? scheme.primaryContainer : Colors.transparent,
      borderRadius: BorderRadius.circular(AppTokens.radiusField),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(AppTokens.radiusField),
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 12),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(AppTokens.radiusField),
            border: Border.all(
              color: selected ? scheme.primary : scheme.outlineVariant,
            ),
          ),
          child: Column(
            children: [
              Icon(
                icon,
                size: 20,
                color: selected ? scheme.primary : scheme.onSurfaceVariant,
              ),
              const SizedBox(height: 4),
              Text(
                label,
                style: Theme.of(context).textTheme.labelSmall?.copyWith(
                      fontWeight: FontWeight.w600,
                      color:
                          selected ? scheme.onPrimaryContainer : scheme.onSurface,
                    ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// How it works
// ---------------------------------------------------------------------------

class _HowItWorks extends StatelessWidget {
  const _HowItWorks();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;

    return Container(
      decoration: BoxDecoration(
        color: scheme.surface,
        borderRadius: BorderRadius.circular(AppTokens.radiusCard),
        border: Border.all(color: scheme.outlineVariant),
      ),
      child: Theme(
        data: Theme.of(context).copyWith(dividerColor: Colors.transparent),
        child: ExpansionTile(
          title: Text('How dictation works', style: theme.textTheme.titleSmall),
          tilePadding: const EdgeInsets.symmetric(horizontal: 16),
          childrenPadding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
          expandedCrossAxisAlignment: CrossAxisAlignment.start,
          children: [
            _Step(
              number: 1,
              title: 'Type, or tap the mic',
              body: 'The keyboard works offline. Voice is optional and uses '
                  'your own API keys.',
            ),
            _Step(
              number: 2,
              title: 'The recording goes to the first AI',
              body: 'Up to three minutes. Each AI gets '
                  '${AiConfig.kAiDefaultAttemptsPerBackend} tries with the '
                  'same audio before the next one is asked.',
            ),
            _Step(
              number: 3,
              title: 'A working AI is remembered',
              body: 'Whoever answers is asked first next time. A failing AI '
                  'cools down, then rejoins.',
            ),
            _Step(
              number: 4,
              title: 'Your keys stay on this device',
              body: 'Audio and keys are only sent to the provider you chose, '
                  'only when you send a recording.',
              last: true,
            ),
          ],
        ),
      ),
    );
  }
}

class _Step extends StatelessWidget {
  const _Step({
    required this.number,
    required this.title,
    required this.body,
    this.last = false,
  });

  final int number;
  final String title;
  final String body;
  final bool last;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    return Padding(
      padding: EdgeInsets.only(bottom: last ? 0 : 14),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            width: 22,
            height: 22,
            alignment: Alignment.center,
            decoration: BoxDecoration(
              color: scheme.primaryContainer,
              shape: BoxShape.circle,
            ),
            child: Text(
              '$number',
              style: theme.textTheme.labelSmall?.copyWith(
                fontWeight: FontWeight.w700,
                color: scheme.onPrimaryContainer,
              ),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  title,
                  style: theme.textTheme.bodyMedium
                      ?.copyWith(fontWeight: FontWeight.w600),
                ),
                const SizedBox(height: 2),
                Text(body, style: theme.textTheme.bodySmall),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
