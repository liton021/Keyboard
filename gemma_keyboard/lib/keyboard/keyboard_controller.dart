import 'dart:async';
import 'package:flutter/services.dart';
import 'package:flutter/foundation.dart';
import '../services/settings_store.dart';
import '../services/gemini_live_client.dart';
import '../services/gemma_refine_client.dart';

/// Drives the keyboard UI. Talks to the native IME through `gemma_keyboard/text`
/// and streams audio through `gemma_keyboard/audio`.
class KeyboardController extends ChangeNotifier {
  final SettingsStore settings;

  static const _text = MethodChannel('gemma_keyboard/text');
  static const _audio = MethodChannel('gemma_keyboard/audio');

  GeminiLiveClient? _live;
  GemmaRefineClient? _refiner;

  final _statusCtl = StreamController<VoiceStatus>.broadcast();
  Stream<VoiceStatus> get status => _statusCtl.stream;

  final _transcriptCtl = StreamController<String>.broadcast();
  Stream<String> get transcripts => _transcriptCtl.stream;

  bool _voiceActive = false;
  String _partial = '';
  VoiceStatus _state = VoiceStatus.idle;

  KeyboardController(this.settings) {
    // Forward raw PCM chunks from the native IME to the live STT client.
    _audio.setMethodCallHandler((call) async {
      if (call.method == 'onAudioChunk' && call.arguments is Uint8List) {
        _live?.sendAudioChunk((call.arguments as Uint8List).toList());
      }
    });
  }

  VoiceStatus get voiceState => _state;
  String get partial => _partial;
  bool get voiceActive => _voiceActive;

  // ---------- Text actions ----------

  Future<void> commit(String text) async {
    if (text.isEmpty) return;
    await _text.invokeMethod('commitText', {'text': text});
  }

  Future<void> deleteBackward([int count = 1]) async {
    await _text.invokeMethod('deleteBackward', {'count': count});
  }

  Future<void> enter() => _text.invokeMethod('performEnter');
  Future<void> hide() => _text.invokeMethod('hideKeyboard');
  Future<bool> switchIme() async {
    final r = await _text.invokeMethod<bool>('switchToNextIme');
    return r ?? false;
  }

  // ---------- Voice ----------

  Future<bool> startVoice() async {
    if (_voiceActive) return true;
    if (!settings.hasApiKey) {
      _emit(VoiceStatus.noApiKey, '');
      return false;
    }
    _partial = '';
    _emit(VoiceStatus.connecting, '');

    final hasPerm = await _audio.invokeMethod<bool>('hasPermission') ?? false;
    if (!hasPerm) {
      _emit(VoiceStatus.needPermission, '');
      return false;
    }

    _live = GeminiLiveClient(apiKey: settings.apiKey, language: settings.language);
    try {
      await _live!.connect();
    } catch (e) {
      _emit(VoiceStatus.error, '');
      await _live?.close();
      _live = null;
      return false;
    }

    _live!.transcripts.listen((chunk) {
      // The live API can stream the same text repeatedly while it refines; we
      // keep a simple accumulation by appending the new chunk. The UI shows
      // it as "interim" and replaces the field on commit.
      _partial = chunk;
      _emit(VoiceStatus.listening, _partial);
    });

    _live!.state.listen((s) {
      if (s == LiveState.disconnected || s == LiveState.error) {
        _emit(VoiceStatus.error, _partial);
      }
    });

    final ok = await _audio.invokeMethod<bool>('start') ?? false;
    if (!ok) {
      _emit(VoiceStatus.error, '');
      await _live?.close();
      _live = null;
      return false;
    }
    _voiceActive = true;
    _emit(VoiceStatus.listening, _partial);
    return true;
  }

  /// Called by the UI when the user taps the mic to stop.
  Future<void> stopVoice() async {
    if (!_voiceActive) return;
    _voiceActive = false;
    _emit(VoiceStatus.processing, _partial);
    try {
      _live?.commitTurn();
    } catch (_) {}
    // Give the API a moment to flush the final transcript.
    await Future.delayed(const Duration(milliseconds: 400));
    try {
      await _audio.invokeMethod('stop');
    } catch (_) {}
    await _live?.close();
    _live = null;

    var finalText = _partial.trim();
    if (finalText.isEmpty) {
      _emit(VoiceStatus.idle, '');
      return;
    }

    if (settings.refine && settings.model != SettingsStore.modelNone) {
      try {
        _refiner = GemmaRefineClient(apiKey: settings.apiKey, model: settings.model);
        finalText = await _refiner!.refine(finalText);
      } catch (e) {
        // On refine failure, fall back to raw transcript.
        if (kDebugMode) debugPrint('Refine failed: $e');
      }
    }

    await commit('$finalText ');
    _partial = '';
    _emit(VoiceStatus.idle, '');
  }

  void _emit(VoiceStatus s, String p) {
    _state = s;
    _partial = p;
    _statusCtl.add(s);
    _transcriptCtl.add(p);
    notifyListeners();
  }

  @override
  void dispose() {
    _live?.close();
    _statusCtl.close();
    _transcriptCtl.close();
    super.dispose();
  }
}

enum VoiceStatus {
  idle,
  connecting,
  listening,
  processing,
  needPermission,
  noApiKey,
  error,
}
