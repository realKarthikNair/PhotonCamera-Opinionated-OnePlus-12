package com.particlesdevs.photoncamera.settings;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.util.Log;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** This fork's default settings, they take the place of the built-in ones. */
public final class DefaultSettings {
    static final String ASSET = "default_settings.json";
    static Map<String, String> values;

    private DefaultSettings() {}

    static JsonObject read(Context context) throws IOException {
        try (InputStreamReader reader = new InputStreamReader(context.getAssets().open(ASSET), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    /** The default of a setting, or null if only the built-in one exists. */
    @Nullable
    public static synchronized String get(Context context, String key) {
        if (values == null) values = load(context);
        return values == null ? null : values.get(key);
    }

    @Nullable
    private static Map<String, String> load(Context context) {
        Map<String, String> loaded = new HashMap<>();
        try {
            JsonObject root = read(context);
            for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("main_preferences").entrySet()) {
                if (entry.getValue().isJsonPrimitive()) loaded.put(entry.getKey(), entry.getValue().getAsString());
            }
            for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("tunable_settings").entrySet()) {
                loaded.put("pref_tunable_" + entry.getKey().replace('.', '_').toLowerCase(Locale.ROOT),
                        entry.getValue().getAsString());
            }
        } catch (Exception e) {
            Log.e("DefaultSettings", "Read error: " + Log.getStackTraceString(e));
            return null;
        }
        return loaded;
    }

    /** Saves the defaults of all settings with this prefix that have no saved value. */
    public static void restoreMissing(Context context, String prefix) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        SharedPreferences.Editor editor = prefs.edit();
        try {
            JsonObject main = read(context).getAsJsonObject("main_preferences");
            for (String key : main.keySet()) {
                if (key.startsWith(prefix) && !prefs.contains(key)) {
                    BackupRestoreUtil.putJsonValueToEditor(editor, key, main.get(key));
                }
            }
        } catch (Exception e) {
            Log.e("DefaultSettings", "Restore error: " + Log.getStackTraceString(e));
        }
        editor.apply();
    }

    /** The defaults of the tunable settings, by backup name. */
    static Map<String, Object> tunables(Context context) {
        Map<String, Object> tunables = new HashMap<>();
        try {
            for (Map.Entry<String, JsonElement> entry : read(context).getAsJsonObject("tunable_settings").entrySet()) {
                boolean number = entry.getValue().getAsJsonPrimitive().isNumber();
                tunables.put(entry.getKey(), number ? (Object) entry.getValue().getAsDouble() : entry.getValue().getAsString());
            }
        } catch (Exception e) {
            Log.e("DefaultSettings", "Tunable read error: " + Log.getStackTraceString(e));
        }
        return tunables;
    }
}
