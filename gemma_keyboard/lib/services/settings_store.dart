import 'package:shared_preferences/shared_preferences.dart';

/// Persistent settings for the keyboard. The API key and refinement toggle live
/// here so the host app (MainActivity) and the IME service (GemmaKeyboardService
/// hosting a separate Flutter engine) both read from the same backing store.
class SettingsStore {
  static const _kApiKey = 'gemini_api_key';
  static const _kModel = 'gemma_model';
  static const _kRefine = 'refine_with_gemma';
  static const _kLanguage = 'mic_language';

  static const String model31 = 'gemma-4-31b-it';
  static const String model26 = 'gemma-4-26b-a4b-it';
  static const String modelNone = 'none';

  static const List<String> supportedModels = [model31, model26, modelNone];

  /// Common spoken language tags for the live transcription. The user can pick
  /// "auto" to let the API auto-detect from the audio.
  static const List<String> supportedLanguages = [
    'auto', 'en', 'es', 'fr', 'de', 'it', 'pt', 'ja', 'ko', 'zh', 'hi',
    'ar', 'ru', 'tr', 'vi', 'th', 'id', 'pl', 'nl', 'sv',
  ];

  String apiKey;
  String model;
  bool refine;
  String language;

  SettingsStore._({
    required this.apiKey,
    required this.model,
    required this.refine,
    required this.language,
  });

  static Future<SettingsStore> load() async {
    final p = await SharedPreferences.getInstance();
    return SettingsStore._(
      apiKey: p.getString(_kApiKey) ?? '',
      model: p.getString(_kModel) ?? model31,
      refine: p.getBool(_kRefine) ?? true,
      language: p.getString(_kLanguage) ?? 'auto',
    );
  }

  Future<void> save() async {
    final p = await SharedPreferences.getInstance();
    await p.setString(_kApiKey, apiKey);
    await p.setString(_kModel, model);
    await p.setBool(_kRefine, refine);
    await p.setString(_kLanguage, language);
  }

  bool get hasApiKey => apiKey.trim().isNotEmpty;
}
