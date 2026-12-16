package com.example.keyboard;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

/** Small Java boundary for Android's keyboard enable/select APIs. */
public final class ImePlatform {
    private ImePlatform() {}

    public static boolean isEnabled(Context context) {
        InputMethodManager manager = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        ComponentName target = new ComponentName(context, KeyboardService.class);
        for (InputMethodInfo info : manager.getEnabledInputMethodList()) {
            if (target.equals(new ComponentName(info.getPackageName(), info.getServiceName()))) return true;
        }
        return false;
    }

    public static boolean isSelected(Context context) {
        String selected = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return new ComponentName(context, KeyboardService.class).equals(ComponentName.unflattenFromString(selected == null ? "" : selected));
    }

    public static void openSettings(Activity activity) {
        activity.startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
    }

    public static void showPicker(Context context) {
        ((InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE)).showInputMethodPicker();
    }
}
