package com.example.keyboard;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Reproduces the old on-disk format, without requiring Flutter in CI. */
public class LegacySeedActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        String config = "{\"version\":2,\"savedAt\":20,\"preferred\":\"legacy-b\",\"failover\":true,\"maxAttempts\":4,\"attemptsPerBackend\":3,\"cooldownMs\":600000,\"backends\":["
            + "{\"id\":\"legacy-a\",\"name\":\"Legacy primary\",\"kind\":\"gemini\",\"model\":\"legacy-model-a\",\"key\":\"test-key-a\"},"
            + "{\"id\":\"legacy-b\",\"name\":\"Legacy backup\",\"kind\":\"openai_compatible\",\"model\":\"legacy-model-b\",\"key\":\"test-key-b\",\"baseUrl\":\"https://example.test/v1\"}]}";
        getSharedPreferences("FlutterSharedPreferences", MODE_PRIVATE).edit()
            .putString("flutter.ai_config", config)
            .putString("flutter.gemini_api_key", "test-default")
            .putString("flutter.theme", "dark")
            .putString("flutter.ime_language", "bn")
            .putBoolean("flutter.haptics", false)
            .putBoolean("flutter.sound", true).commit();
        try (java.io.FileOutputStream stream = new java.io.FileOutputStream(new File(getFilesDir(), "ai_config.json"))) {
            stream.write(config.getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException exception) { throw new RuntimeException(exception); }
        TextView label = new TextView(this);
        label.setText("Legacy settings seeded");
        setContentView(label);
    }
}
