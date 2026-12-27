package com.example.keyboard.receiver;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.inputmethod.EditorInfoCompat;
import androidx.core.view.inputmethod.InputConnectionCompat;
import java.io.InputStream;

/** Different application/UID: image reads require a real provider permission grant. */
public class ReceiveActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        TextView result = new TextView(this);
        result.setContentDescription("Received image");
        result.setText("Waiting for an image");
        EditText editor = new EditText(this) {
            @Override public InputConnection onCreateInputConnection(EditorInfo info) {
                InputConnection connection = super.onCreateInputConnection(info);
                if (connection == null) return null;
                EditorInfoCompat.setContentMimeTypes(info, new String[] {"image/png", "image/jpeg"});
                return InputConnectionCompat.createWrapper(connection, info, (content, flags, extras) -> {
                    boolean granted = (flags & InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) != 0;
                    try {
                        if (granted) content.requestPermission();
                        int count = 0;
                        try (InputStream stream = getContentResolver().openInputStream(content.getContentUri())) {
                            if (stream == null) return false;
                            byte[] buffer = new byte[4096];
                            int size;
                            while ((size = stream.read(buffer)) >= 0) count += size;
                        }
                        result.setText("Image received " + content.getDescription().getMimeType(0) + " " + count + " bytes");
                        if (granted) content.releasePermission();
                        return true;
                    } catch (Exception error) { result.setText("Image read failed: " + error.getClass().getSimpleName()); return false; }
                });
            }
        };
        editor.setContentDescription("External image editor");
        editor.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        boolean copyOnly = getIntent().getBooleanExtra("copy_only", false);
        if (copyOnly) getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 96, 32, 32);
        root.addView(result);
        if (copyOnly) {
            Button copy = new Button(this);
            int[] index = { 0 };
            copy.setText("Copy next fixture");
            copy.setContentDescription("Copy next fixture from external app");
            copy.setOnClickListener(view -> {
                String value = "Cross-app clip " + ++index[0];
                ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("CI", value));
                result.setText(value);
            });
            root.addView(copy);
        } else root.addView(editor, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (!copyOnly) {
            editor.requestFocus();
            editor.postDelayed(() -> ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
                .showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT), 300);
        }
    }
}
