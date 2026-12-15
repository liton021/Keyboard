import 'package:flutter/material.dart';

/// The visual language shared by the settings app and the keyboard.
///
/// Direction: a quiet instrument panel. Ink-blue neutrals, one deep jade accent
/// used only for the things that carry state, and generous spacing so the page
/// reads as a list of decisions rather than a wall of cards. Type is Hind
/// Siliguri throughout — it sets Latin and Bengali with the same skeleton, so
/// the app never mixes two personalities on one line.
///
/// Two rules drive the colour work here:
///  1. No text below 4.5:1 against its own surface. The old build's secondary
///     greys (`onSurface.withOpacity(0.6)` over a tinted card) landed around
///     3:1, which is why helper text was hard to read.
///  2. State is shown with a dot + word, never with colour alone.
class AppTokens {
  const AppTokens._();

  // ---- Colour: light ------------------------------------------------------
  static const Color ink = Color(0xFF101828);
  static const Color inkSoft = Color(0xFF475467);
  static const Color inkMuted = Color(0xFF667085);
  static const Color canvas = Color(0xFFF7F8FA);
  static const Color surface = Color(0xFFFFFFFF);
  static const Color surfaceSunken = Color(0xFFEEF1F6);
  static const Color hairline = Color(0xFFDDE2EA);

  static const Color jade = Color(0xFF0E6E62);
  static const Color jadeDark = Color(0xFF0A574E);
  static const Color jadeSoft = Color(0xFFE3F2EE);

  static const Color good = Color(0xFF1F6B4C);
  static const Color goodSoft = Color(0xFFE4F3EC);
  static const Color warn = Color(0xFF8A5200);
  static const Color warnSoft = Color(0xFFFCF0DC);
  static const Color bad = Color(0xFFA32018);
  static const Color badSoft = Color(0xFFFCE9E7);

  // ---- Colour: dark -------------------------------------------------------
  static const Color inkDark = Color(0xFFF2F6FB);
  static const Color inkSoftDark = Color(0xFFB6C2D2);
  static const Color canvasDark = Color(0xFF0B0F16);
  static const Color surfaceDark = Color(0xFF151B24);
  static const Color surfaceSunkenDark = Color(0xFF1D2532);
  static const Color hairlineDark = Color(0xFF2A3441);
  static const Color jadeDarkTheme = Color(0xFF57D9BF);
  static const Color jadeSoftDark = Color(0xFF12302C);

  // ---- Geometry -----------------------------------------------------------
  static const double radiusCard = 16;
  static const double radiusField = 12;
  static const double radiusPill = 999;
  static const double gap = 12;
  static const double pagePadding = 20;

  // ---- Type ---------------------------------------------------------------
  static const String fontFamily = 'HindSiliguri';

  /// A state colour that reads on both themes. `good`/`warn`/`bad` are tuned
  /// for white surfaces and go muddy on the dark one, so each theme picks its
  /// own measured value instead of sharing one constant.
  static Color state(Brightness brightness, AppState state) {
    if (brightness == Brightness.light) {
      return switch (state) {
        AppState.good => good,
        AppState.warn => warn,
        AppState.bad => bad,
        AppState.muted => inkMuted,
      };
    }
    return switch (state) {
      AppState.good => const Color(0xFF63D6A8),
      AppState.warn => const Color(0xFFF0B357),
      AppState.bad => const Color(0xFFFF9A8F),
      AppState.muted => inkSoftDark,
    };
  }

  /// The matching badge background for [state].
  static Color stateSoft(Brightness brightness, AppState state) {
    if (brightness == Brightness.dark) {
      // `state` shadows the function name above, so qualify it explicitly.
      return AppTokens.state(brightness, state).withValues(alpha: 0.16);
    }
    return switch (state) {
      AppState.good => goodSoft,
      AppState.warn => warnSoft,
      AppState.bad => badSoft,
      AppState.muted => surfaceSunken,
    };
  }
}

/// Semantic states, so a widget asks for "good" instead of a hex value. The
/// word is always drawn next to the dot, so colour is never the only signal.
enum AppState { good, warn, bad, muted }

class AppTheme {
  const AppTheme._();

  static ThemeData get light => _build(
        brightness: Brightness.light,
        scheme: ColorScheme.fromSeed(
          seedColor: AppTokens.jade,
          brightness: Brightness.light,
        ).copyWith(
          primary: AppTokens.jade,
          onPrimary: Colors.white,
          primaryContainer: AppTokens.jadeSoft,
          onPrimaryContainer: AppTokens.jadeDark,
          surface: AppTokens.surface,
          onSurface: AppTokens.ink,
          onSurfaceVariant: AppTokens.inkSoft,
          outline: AppTokens.hairline,
          outlineVariant: AppTokens.hairline,
          error: AppTokens.bad,
          surfaceContainerHighest: AppTokens.surfaceSunken,
        ),
      );

  static ThemeData get dark => _build(
        brightness: Brightness.dark,
        scheme: ColorScheme.fromSeed(
          seedColor: AppTokens.jadeDarkTheme,
          brightness: Brightness.dark,
        ).copyWith(
          primary: AppTokens.jadeDarkTheme,
          onPrimary: const Color(0xFF04211C),
          primaryContainer: AppTokens.jadeSoftDark,
          onPrimaryContainer: AppTokens.jadeDarkTheme,
          surface: AppTokens.surfaceDark,
          onSurface: AppTokens.inkDark,
          onSurfaceVariant: AppTokens.inkSoftDark,
          outline: AppTokens.hairlineDark,
          outlineVariant: AppTokens.hairlineDark,
          error: const Color(0xFFFF9A8F),
          surfaceContainerHighest: AppTokens.surfaceSunkenDark,
        ),
      );

  static ThemeData _build({
    required Brightness brightness,
    required ColorScheme scheme,
  }) {
    final isDark = brightness == Brightness.dark;
    final base = ThemeData(
      useMaterial3: true,
      brightness: brightness,
      colorScheme: scheme,
      fontFamily: AppTokens.fontFamily,
      scaffoldBackgroundColor:
          isDark ? AppTokens.canvasDark : AppTokens.canvas,
      splashFactory: InkSparkle.splashFactory,
    );

    final text = base.textTheme;

    return base.copyWith(
      textTheme: text.copyWith(
        // A real scale: 28 / 20 / 16 / 14 / 13 / 12 with tuned line height.
        displaySmall: text.displaySmall?.copyWith(
          fontSize: 28,
          height: 1.2,
          fontWeight: FontWeight.w600,
          letterSpacing: -0.4,
          color: scheme.onSurface,
        ),
        titleLarge: text.titleLarge?.copyWith(
          fontSize: 20,
          height: 1.25,
          fontWeight: FontWeight.w600,
          letterSpacing: -0.2,
          color: scheme.onSurface,
        ),
        titleMedium: text.titleMedium?.copyWith(
          fontSize: 16,
          height: 1.3,
          fontWeight: FontWeight.w600,
          color: scheme.onSurface,
        ),
        titleSmall: text.titleSmall?.copyWith(
          fontSize: 14,
          height: 1.35,
          fontWeight: FontWeight.w600,
          color: scheme.onSurface,
        ),
        bodyLarge: text.bodyLarge?.copyWith(
          fontSize: 15,
          height: 1.45,
          color: scheme.onSurface,
        ),
        bodyMedium: text.bodyMedium?.copyWith(
          fontSize: 14,
          height: 1.45,
          color: scheme.onSurface,
        ),
        // Helper text is `bodySmall`, and it is deliberately NOT dimmed by an
        // opacity: `onSurfaceVariant` already clears 4.5:1 on every surface.
        bodySmall: text.bodySmall?.copyWith(
          fontSize: 13,
          height: 1.5,
          color: scheme.onSurfaceVariant,
        ),
        labelLarge: text.labelLarge?.copyWith(
          fontSize: 14,
          fontWeight: FontWeight.w600,
          letterSpacing: 0.1,
        ),
        labelSmall: text.labelSmall?.copyWith(
          fontSize: 12,
          height: 1.3,
          fontWeight: FontWeight.w500,
          color: scheme.onSurfaceVariant,
        ),
      ),
      cardTheme: CardThemeData(
        elevation: 0,
        margin: EdgeInsets.zero,
        color: scheme.surface,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppTokens.radiusCard),
          side: BorderSide(color: scheme.outlineVariant),
        ),
      ),
      dividerTheme: DividerThemeData(
        color: scheme.outlineVariant,
        thickness: 1,
        space: 1,
      ),
      filledButtonTheme: FilledButtonThemeData(
        style: FilledButton.styleFrom(
          minimumSize: const Size(0, 48),
          padding: const EdgeInsets.symmetric(horizontal: 20),
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(AppTokens.radiusField),
          ),
          textStyle: const TextStyle(
            fontFamily: AppTokens.fontFamily,
            fontSize: 15,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
      outlinedButtonTheme: OutlinedButtonThemeData(
        style: OutlinedButton.styleFrom(
          minimumSize: const Size(0, 48),
          padding: const EdgeInsets.symmetric(horizontal: 18),
          side: BorderSide(color: scheme.outlineVariant),
          foregroundColor: scheme.onSurface,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(AppTokens.radiusField),
          ),
          textStyle: const TextStyle(
            fontFamily: AppTokens.fontFamily,
            fontSize: 15,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
      textButtonTheme: TextButtonThemeData(
        style: TextButton.styleFrom(
          minimumSize: const Size(0, 44),
          textStyle: const TextStyle(
            fontFamily: AppTokens.fontFamily,
            fontSize: 14,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
      inputDecorationTheme: InputDecorationTheme(
        filled: true,
        fillColor: isDark ? AppTokens.surfaceSunkenDark : AppTokens.surfaceSunken,
        contentPadding:
            const EdgeInsets.symmetric(horizontal: 14, vertical: 14),
        border: OutlineInputBorder(
          borderRadius: BorderRadius.circular(AppTokens.radiusField),
          borderSide: BorderSide(color: scheme.outlineVariant),
        ),
        enabledBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(AppTokens.radiusField),
          borderSide: BorderSide(color: scheme.outlineVariant),
        ),
        focusedBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(AppTokens.radiusField),
          borderSide: BorderSide(color: scheme.primary, width: 1.6),
        ),
        errorBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(AppTokens.radiusField),
          borderSide: BorderSide(color: scheme.error),
        ),
        labelStyle: TextStyle(fontSize: 14, color: scheme.onSurfaceVariant),
        floatingLabelStyle: TextStyle(
          fontSize: 13,
          fontWeight: FontWeight.w600,
          color: scheme.primary,
        ),
        helperStyle: TextStyle(
          fontSize: 12.5,
          height: 1.4,
          color: scheme.onSurfaceVariant,
        ),
        hintStyle: TextStyle(fontSize: 14, color: scheme.onSurfaceVariant),
      ),
      switchTheme: SwitchThemeData(
        thumbColor: WidgetStateProperty.resolveWith((states) {
          if (states.contains(WidgetState.selected)) {
            return scheme.onPrimary;
          }
          return isDark ? const Color(0xFF8A97A8) : Colors.white;
        }),
        trackColor: WidgetStateProperty.resolveWith((states) {
          if (states.contains(WidgetState.selected)) return scheme.primary;
          return isDark ? const Color(0xFF2A3441) : const Color(0xFFD3DAE4);
        }),
        trackOutlineColor: WidgetStateProperty.all(Colors.transparent),
      ),
      chipTheme: ChipThemeData(
        backgroundColor: isDark ? AppTokens.surfaceSunkenDark : AppTokens.surfaceSunken,
        selectedColor: scheme.primaryContainer,
        side: BorderSide(color: scheme.outlineVariant),
        labelStyle: TextStyle(
          fontFamily: AppTokens.fontFamily,
          fontSize: 13,
          fontWeight: FontWeight.w600,
          color: scheme.onSurface,
        ),
        secondaryLabelStyle: TextStyle(
          fontFamily: AppTokens.fontFamily,
          fontSize: 13,
          fontWeight: FontWeight.w600,
          color: scheme.onPrimaryContainer,
        ),
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppTokens.radiusPill),
        ),
      ),
      snackBarTheme: SnackBarThemeData(
        behavior: SnackBarBehavior.floating,
        backgroundColor: isDark ? const Color(0xFF2A3441) : AppTokens.ink,
        contentTextStyle: const TextStyle(
          fontFamily: AppTokens.fontFamily,
          fontSize: 14,
          color: Colors.white,
        ),
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppTokens.radiusField),
        ),
      ),
      bottomSheetTheme: BottomSheetThemeData(
        backgroundColor: scheme.surface,
        surfaceTintColor: Colors.transparent,
        shape: const RoundedRectangleBorder(
          borderRadius: BorderRadius.vertical(
            top: Radius.circular(24),
          ),
        ),
        showDragHandle: true,
        dragHandleColor: scheme.outlineVariant,
      ),
      popupMenuTheme: PopupMenuThemeData(
        color: scheme.surface,
        surfaceTintColor: Colors.transparent,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppTokens.radiusField),
          side: BorderSide(color: scheme.outlineVariant),
        ),
        textStyle: TextStyle(
          fontFamily: AppTokens.fontFamily,
          fontSize: 14,
          color: scheme.onSurface,
        ),
      ),
    );
  }
}
