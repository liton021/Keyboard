import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'keyboard_controller.dart';
import 'keys.dart';

/// The keyboard UI. Mirrors a Gboard-like 3-page layout (letters / digits /
/// symbols) plus a row of function keys (globe, comma, space, period, mic,
/// enter). The mic button is what triggers Gemini Live transcription.
class KeyboardView extends StatefulWidget {
  final KeyboardController controller;
  const KeyboardView({super.key, required this.controller});

  @override
  State<KeyboardView> createState() => _KeyboardViewState();
}

class _KeyboardViewState extends State<KeyboardView> {
  KeyboardPage _page = KeyboardPage.letters;
  bool _shift = true;
  bool _capsLock = false;
  late VoidCallback _ctrlListener;

  @override
  void initState() {
    super.initState();
    _ctrlListener = () => setState(() {});
    widget.controller.addListener(_ctrlListener);
  }

  @override
  void dispose() {
    widget.controller.removeListener(_ctrlListener);
    super.dispose();
  }

  void _type(String s) {
    final t = _shift ? s.toUpperCase() : s;
    widget.controller.commit(t);
    if (_shift && !_capsLock) setState(() => _shift = false);
    HapticFeedback.selectionClick();
  }

  void _setPage(KeyboardPage p) {
    setState(() => _page = p);
  }

  @override
  Widget build(BuildContext context) {
    return Container(
      color: const Color(0xFF101014),
      child: SafeArea(
        top: false,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          mainAxisAlignment: MainAxisAlignment.end,
          children: [
            _buildInterimBar(),
            _buildRows(),
          ],
        ),
      ),
    );
  }

  Widget _buildInterimBar() {
    final s = widget.controller.voiceState;
    final text = widget.controller.partial;
    if (s == VoiceStatus.idle && text.isEmpty) return const SizedBox.shrink();
    final color = switch (s) {
      VoiceStatus.listening => Colors.greenAccent,
      VoiceStatus.processing => Colors.amberAccent,
      VoiceStatus.connecting => Colors.lightBlueAccent,
      VoiceStatus.error => Colors.redAccent,
      VoiceStatus.needPermission => Colors.orangeAccent,
      VoiceStatus.noApiKey => Colors.orangeAccent,
      VoiceStatus.idle => Colors.white70,
    };
    final label = switch (s) {
      VoiceStatus.listening => '● listening',
      VoiceStatus.processing => '… processing',
      VoiceStatus.connecting => 'connecting',
      VoiceStatus.error => 'error',
      VoiceStatus.needPermission => 'mic permission required',
      VoiceStatus.noApiKey => 'set API key in settings',
      VoiceStatus.idle => '',
    };
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
      color: const Color(0xFF181820),
      child: Row(
        children: [
          Container(width: 8, height: 8, decoration: BoxDecoration(color: color, shape: BoxShape.circle)),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              text.isEmpty ? label : text,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(color: Colors.white, fontSize: 14),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildRows() {
    if (_page == KeyboardPage.letters) return _buildLetterRows();
    if (_page == KeyboardPage.digits) return _buildDigitRows();
    return _buildSymbolRows();
  }

  Widget _buildLetterRows() {
    return Column(
      children: [
        _row(KeyDefinitions.qwertyTop, flex: 1, onTap: _type),
        const SizedBox(height: 6),
        _row(KeyDefinitions.qwertyMid, flex: 1, onTap: _type,
            leftPad: 18, rightPad: 18),
        const SizedBox(height: 6),
        _rowWithShift(KeyDefinitions.qwertyBot, onTap: _type),
        const SizedBox(height: 6),
        _buildSpaceRow(),
      ],
    );
  }

  Widget _buildDigitRows() {
    return Column(
      children: [
        _row(KeyDefinitions.digits, flex: 1, onTap: _type),
        const SizedBox(height: 6),
        _row(KeyDefinitions.symbols, flex: 1, onTap: _type),
        const SizedBox(height: 6),
        _row(KeyDefinitions.symbols2, flex: 1, onTap: _type),
        const SizedBox(height: 6),
        _buildSpaceRow(),
      ],
    );
  }

  Widget _buildSymbolRows() {
    return Column(
      children: [
        _row(KeyDefinitions.symbols2, flex: 1, onTap: _type),
        const SizedBox(height: 6),
        _row(KeyDefinitions.symbols, flex: 1, onTap: _type),
        const SizedBox(height: 6),
        _row(KeyDefinitions.digits, flex: 1, onTap: _type),
        const SizedBox(height: 6),
        _buildSpaceRow(),
      ],
    );
  }

  Widget _row(List<String> keys, {required void Function(String) onTap, int flex = 1, double leftPad = 4, double rightPad = 4}) {
    return Padding(
      padding: EdgeInsets.symmetric(horizontal: leftPad),
      child: Row(
        children: [
          for (final k in keys) ...[
            Expanded(flex: flex, child: _key(k, onTap: () => onTap(k))),
            const SizedBox(width: 4),
          ],
          SizedBox(width: rightPad),
        ],
      ),
    );
  }

  Widget _rowWithShift(List<String> keys, {required void Function(String) onTap}) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 4),
      child: Row(
        children: [
          _shiftKey(),
          const SizedBox(width: 4),
          for (final k in keys) ...[
            Expanded(child: _key(k, onTap: () => onTap(k))),
            const SizedBox(width: 4),
          ],
          _backspaceKey(),
        ],
      ),
    );
  }

  Widget _buildSpaceRow() {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 4),
      child: Row(
        children: [
          _pageSwitcher(),
          const SizedBox(width: 4),
          _globeKey(),
          const SizedBox(width: 4),
          _commaKey(),
          const SizedBox(width: 4),
          Expanded(child: _spaceKey()),
          const SizedBox(width: 4),
          _periodKey(),
          const SizedBox(width: 4),
          _micKey(),
        ],
      ),
    );
  }

  Widget _key(String label, {required VoidCallback onTap}) {
    return AspectRatio(
      aspectRatio: 1.4,
      child: Material(
        color: const Color(0xFF2A2A33),
        borderRadius: BorderRadius.circular(6),
        child: InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(6),
          child: Center(
            child: Text(
              label,
              style: const TextStyle(color: Colors.white, fontSize: 18, fontWeight: FontWeight.w500),
            ),
          ),
        ),
      ),
    );
  }

  Widget _shiftKey() {
    return SizedBox(
      width: 44,
      height: 44,
      child: Material(
        color: _shift || _capsLock ? Colors.white : const Color(0xFF2A2A33),
        borderRadius: BorderRadius.circular(6),
        child: InkWell(
          onTap: () {
            setState(() {
              if (_shift && !_capsLock) {
                _capsLock = true;
              } else if (_capsLock) {
                _capsLock = false;
                _shift = false;
              } else {
                _shift = true;
              }
            });
            HapticFeedback.selectionClick();
          },
          borderRadius: BorderRadius.circular(6),
          child: Icon(Icons.arrow_upward,
              color: _shift || _capsLock ? Colors.black : Colors.white, size: 22),
        ),
      ),
    );
  }

  Widget _backspaceKey() {
    return SizedBox(
      width: 48,
      height: 44,
      child: Material(
        color: const Color(0xFF2A2A33),
        borderRadius: BorderRadius.circular(6),
        child: InkWell(
          onTap: () => widget.controller.deleteBackward(),
          onLongPress: () async {
            // Bulk delete.
            for (var i = 0; i < 8; i++) {
              await widget.controller.deleteBackward();
            }
          },
          borderRadius: BorderRadius.circular(6),
          child: const Icon(Icons.backspace_outlined, color: Colors.white, size: 22),
        ),
      ),
    );
  }

  Widget _globeKey() {
    return SizedBox(
      width: 40,
      height: 44,
      child: Material(
        color: const Color(0xFF2A2A33),
        borderRadius: BorderRadius.circular(6),
        child: InkWell(
          onTap: () => widget.controller.switchIme(),
          borderRadius: BorderRadius.circular(6),
          child: const Icon(Icons.language, color: Colors.white, size: 22),
        ),
      ),
    );
  }

  Widget _pageSwitcher() {
    final label = switch (_page) {
      KeyboardPage.letters => '123',
      KeyboardPage.digits => '=\\<',
      KeyboardPage.symbols => 'abc',
    };
    final next = switch (_page) {
      KeyboardPage.letters => KeyboardPage.digits,
      KeyboardPage.digits => KeyboardPage.symbols,
      KeyboardPage.symbols => KeyboardPage.letters,
    };
    return SizedBox(
      width: 44,
      height: 44,
      child: Material(
        color: const Color(0xFF3A3A45),
        borderRadius: BorderRadius.circular(6),
        child: InkWell(
          onTap: () => _setPage(next),
          borderRadius: BorderRadius.circular(6),
          child: Center(
            child: Text(label,
                style: const TextStyle(color: Colors.white, fontSize: 14, fontWeight: FontWeight.w600)),
          ),
        ),
      ),
    );
  }

  Widget _spaceKey() {
    return Material(
      color: const Color(0xFF2A2A33),
      borderRadius: BorderRadius.circular(6),
      child: InkWell(
        onTap: () => widget.controller.commit(' '),
        borderRadius: BorderRadius.circular(6),
        child: const SizedBox(
          height: 44,
          child: Center(
            child: Text('space',
                style: TextStyle(color: Colors.white, fontSize: 14, fontWeight: FontWeight.w500)),
          ),
        ),
      ),
    );
  }

  Widget _commaKey() => _smallPunct(',');
  Widget _periodKey() => _smallPunct('.');

  Widget _smallPunct(String s) {
    return SizedBox(
      width: 40,
      height: 44,
      child: Material(
        color: const Color(0xFF2A2A33),
        borderRadius: BorderRadius.circular(6),
        child: InkWell(
          onTap: () => widget.controller.commit(s),
          borderRadius: BorderRadius.circular(6),
          child: Center(
            child: Text(s,
                style: const TextStyle(color: Colors.white, fontSize: 20, fontWeight: FontWeight.w500)),
          ),
        ),
      ),
    );
  }

  Widget _micKey() {
    final listening = widget.controller.voiceActive;
    return SizedBox(
      width: 56,
      height: 44,
      child: Material(
        color: listening ? Colors.redAccent : const Color(0xFF7C4DFF),
        borderRadius: BorderRadius.circular(22),
        child: InkWell(
          onTap: () async {
            if (listening) {
              await widget.controller.stopVoice();
            } else {
              await widget.controller.startVoice();
            }
          },
          borderRadius: BorderRadius.circular(22),
          child: Icon(
            listening ? Icons.stop_rounded : Icons.mic,
            color: Colors.white,
            size: 24,
          ),
        ),
      ),
    );
  }
}
