import 'dart:convert';
import 'package:http/http.dart' as http;

/// Calls a Gemma 4 model (31B-it or 26B-A4B-it) to clean up the raw
/// speech-to-text output. The user toggles this on/off in settings.
class GemmaRefineClient {
  final String apiKey;
  final String model;

  GemmaRefineClient({required this.apiKey, required this.model});

  /// Returns a polished version of [raw] (fixes punctuation, removes filler
  /// words, applies basic formatting). Throws on transport / HTTP error.
  Future<String> refine(String raw) async {
    if (raw.trim().isEmpty) return raw;
    final url = Uri.parse(
      'https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey',
    );
    final body = {
      'contents': [
        {
          'role': 'user',
          'parts': [
            {
              'text':
                'You are cleaning up a speech-to-text transcript before it is '
                'inserted into a text field. Tasks:\n'
                '1. Remove filler words (um, uh, like, you know) unless they '
                'are part of the meaning.\n'
                '2. Fix punctuation and capitalization.\n'
                '3. Split run-on sentences.\n'
                '4. Keep the original wording as much as possible.\n'
                '5. Output ONLY the cleaned text, no preamble.\n\n'
                'Transcript:\n"""$raw"""',
            },
          ],
        },
      ],
      'generationConfig': {
        'temperature': 0.2,
        'maxOutputTokens': 1024,
      },
    };
    final res = await http.post(
      url,
      headers: {'Content-Type': 'application/json'},
      body: jsonEncode(body),
    );
    if (res.statusCode != 200) {
      throw Exception('Gemma ${res.statusCode}: ${res.body}');
    }
    final decoded = jsonDecode(res.body) as Map<String, dynamic>;
    final candidates = decoded['candidates'] as List?;
    if (candidates == null || candidates.isEmpty) {
      throw Exception('Gemma returned no candidates');
    }
    final content = (candidates.first as Map)['content'] as Map?;
    final parts = content?['parts'] as List?;
    if (parts == null || parts.isEmpty) {
      throw Exception('Gemma returned no parts');
    }
    final out = StringBuffer();
    for (final p in parts) {
      final t = (p as Map)['text'];
      if (t is String) out.write(t);
    }
    return out.toString().trim();
  }
}
