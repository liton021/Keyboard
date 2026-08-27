import 'dart:async';
import 'dart:convert';
import 'package:web_socket_channel/web_socket_channel.dart';
import 'package:web_socket_channel/status.dart' as ws_status;

/// Gemini 3.1 Flash Live Preview client.
///
/// We connect to the public Google AI Studio Live endpoint
/// (`wss://generativelanguage.googleapis.com/ws/...`) using the API key as a
/// query parameter. The model is configured for AUDIO input only and we ask
/// for an INPUT audio transcription, which means the server streams back
/// `server_content.input_audio_transcription` chunks as soon as it has text.
class GeminiLiveClient {
  final String apiKey;
  final String language;

  WebSocketChannel? _channel;
  StreamSubscription? _sub;
  final _transcriptCtl = StreamController<String>.broadcast();
  final _stateCtl = StreamController<LiveState>.broadcast();

  Stream<String> get transcripts => _transcriptCtl.stream;
  Stream<LiveState> get state => _stateCtl.stream;

  bool _isOpen = false;
  bool _closed = false;

  GeminiLiveClient({required this.apiKey, this.language = 'auto'});

  Future<void> connect() async {
    if (_isOpen || _closed) return;
    final model = 'gemini-3.1-flash-live-preview';
    final uri = Uri.parse(
      'wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent'
      '?key=$apiKey',
    );

    _stateCtl.add(LiveState.connecting);
    try {
      _channel = WebSocketChannel.connect(uri);
      await _channel!.ready;
    } catch (e) {
      _stateCtl.add(LiveState.error);
      _transcriptCtl.addError(e);
      rethrow;
    }

    _isOpen = true;
    _stateCtl.add(LiveState.connected);

    // Send the initial setup: text-only response so we just get the
    // transcript of the user's speech. The model itself produces text
    // (not audio) because responseModalities is TEXT.
    final setup = <String, dynamic>{
      'setup': {
        'model': 'models/$model',
        'generationConfig': {
          'responseModalities': ['TEXT'],
        },
        'inputAudioTranscription': <String, dynamic>{},
        'systemInstruction': {
          'parts': [
            {
              'text':
                'You are a speech transcription system. Output ONLY the exact '
                'words the user said, in the user\'s language. Do not respond '
                'to questions, do not add commentary, do not translate. Output '
                'raw transcript text only.',
            },
          ],
        },
      },
    };
    _channel!.sink.add(jsonEncode(setup));

    _sub = _channel!.stream.listen(
      (raw) {
        try {
          final msg = jsonDecode(raw as String) as Map<String, dynamic>;
          // 1) Input audio transcription chunks (what the user just said).
          final sc = msg['serverContent'];
          if (sc is Map<String, dynamic>) {
            final it = sc['inputAudioTranscription'];
            if (it is Map<String, dynamic>) {
              final t = it['text'];
              if (t is String && t.isNotEmpty) {
                _transcriptCtl.add(t);
              }
            }
            final mt = sc['modelTurn'];
            if (mt is Map<String, dynamic>) {
              final parts = mt['parts'];
              if (parts is List) {
                for (final p in parts) {
                  if (p is Map<String, dynamic> && p['text'] is String) {
                    _transcriptCtl.add(p['text'] as String);
                  }
                }
              }
            }
          }
        } catch (e) {
          _transcriptCtl.addError(e);
        }
      },
      onDone: () {
        _isOpen = false;
        _stateCtl.add(_closed ? LiveState.closed : LiveState.disconnected);
      },
      onError: (e) {
        _isOpen = false;
        _stateCtl.add(LiveState.error);
        _transcriptCtl.addError(e);
      },
      cancelOnError: true,
    );
  }

  void sendAudioChunk(List<int> pcm16leBytes) {
    if (!_isOpen || _channel == null) return;
    final b64 = base64Encode(pcm16leBytes);
    final msg = {
      'realtimeInput': {
        'mediaChunks': [
          {
            'mimeType': 'audio/pcm;rate=16000',
            'data': b64,
          },
        ],
      },
    };
    _channel!.sink.add(jsonEncode(msg));
  }

  /// Tells the server to finish the current turn and emit the final transcript.
  void commitTurn() {
    if (!_isOpen || _channel == null) return;
    _channel!.sink.add(jsonEncode({
      'clientContent': {
        'turns': [
          {'role': 'user', 'parts': [{'text': ' '}]},
        ],
        'turnComplete': true,
      },
    }));
  }

  Future<void> close() async {
    _closed = true;
    _isOpen = false;
    await _sub?.cancel();
    await _channel?.sink.close(ws_status.normalClosure);
    _stateCtl.add(LiveState.closed);
  }
}

enum LiveState { idle, connecting, connected, disconnected, closed, error }
