package com.particlesdevs.photoncamera.settings;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.VendorTagUtils;
import com.particlesdevs.photoncamera.util.Log;

import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** This fork's default settings, they take the place of the built-in ones. */
public final class DefaultSettings {
    static final String ASSET = "default_settings.json";
    /** Video settings with one value per resolution and frame rate, see VideoScope. */
    private static final Pattern VIDEO_SCOPE = Pattern.compile(
            "(pref_video_[hs]dr_session_type|pref_sensorconfig_video(?:_hdr)?+)((?:_selfie)?+)_"
                    + "(?!key$|tunablekeys$)(.+?)(_(?:auto|24|30|60))?(_tunablekeys)?");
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
            for (Map.Entry<String, JsonElement> entry : all(read(context)).entrySet()) {
                if (entry.getValue().isJsonPrimitive()) loaded.put(entry.getKey(), entry.getValue().getAsString());
            }
        } catch (Exception e) {
            Log.e("DefaultSettings", "Read error: " + Log.getStackTraceString(e));
            return null;
        }
        return loaded;
    }

    /** The defaults an earlier version applied, or null if it had none. */
    @Nullable
    static JsonObject parse(String text) {
        try {
            return JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String tunableKey(String name) {
        return "pref_tunable_" + name.replace('.', '_').toLowerCase(Locale.ROOT);
    }

    /** All defaults by the key they are saved under. */
    private static Map<String, JsonElement> all(JsonObject root) {
        Map<String, JsonElement> all = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("main_preferences").entrySet()) {
            all.put(entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("tunable_settings").entrySet()) {
            all.put(tunableKey(entry.getKey()), entry.getValue());
        }
        return all;
    }

    /** The setting the app uses, and copies, while this one has no value. A renamed setting can name its old key here. */
    @Nullable
    static String fallback(String key) {
        if (key.startsWith("pref_fps_preview_key_lens_")) return "pref_fps_preview_key";
        if (key.startsWith("pref_video_fps_key_lens_")) return "pref_video_fps_key";
        Matcher scope = VIDEO_SCOPE.matcher(key);
        if (!scope.matches()) return null;
        String suffix = scope.group(5) != null ? scope.group(5) : "";
        if (scope.group(4) != null) return scope.group(1) + scope.group(2) + "_" + scope.group(3) + suffix;
        return scope.group(1) + (suffix.isEmpty() ? "_key" : suffix);
    }

    @Nullable
    private static <T> T find(Map<String, T> values, String key) {
        while (key != null && !values.containsKey(key)) key = fallback(key);
        return key == null ? null : values.get(key);
    }

    /** Whether two defaults mean the same, even if they are written differently, like 0 and 0.00. */
    static boolean same(String key, @Nullable JsonElement a, @Nullable JsonElement b) {
        if (a == null || b == null) return a == b;
        if (a.equals(b)) return true;
        if (a.isJsonArray() && b.isJsonArray()) {
            return new HashSet<>(a.getAsJsonArray().asList()).equals(new HashSet<>(b.getAsJsonArray().asList()));
        }
        if (!a.isJsonPrimitive() || !b.isJsonPrimitive()) return false;
        if (a.getAsJsonPrimitive().isString() != b.getAsJsonPrimitive().isString()) return false;
        try {
            if (key.endsWith("_tunablekeys")) return vendorTags(a.getAsString()).equals(vendorTags(b.getAsString()));
            return new BigDecimal(a.getAsString()).compareTo(new BigDecimal(b.getAsString())) == 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The tags without the test results that the camera writes into them. */
    private static String vendorTags(String json) {
        VendorTagUtils.TunableKey[] tags = new Gson().fromJson(json, VendorTagUtils.TunableKey[].class);
        for (VendorTagUtils.TunableKey tag : tags) tag.supported = tag.tested = false;
        return new Gson().toJson(tags);
    }

    /** Resets the settings whose default is different now, all others keep their value. */
    static void applyChanges(Context context, JsonObject before, JsonObject now) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        Map<String, ?> saved = prefs.getAll();
        Map<String, JsonElement> old = all(before), current = all(now), changed = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : current.entrySet()) {
            String key = entry.getKey();
            if (!same(key, find(old, key), entry.getValue())) {
                changed.put(key, entry.getValue());
            } else if (!old.containsKey(key) && !saved.containsKey(key)) {
                // Only the entry is new, so the value that the app used until now stays.
                Object used = find(saved, key);
                changed.put(key, used == null ? entry.getValue() : new Gson().toJsonTree(used));
            }
        }
        // Copies the app made of another setting go away with the default they came from.
        Set<String> outdated = new HashSet<>();
        for (String key : saved.keySet()) {
            JsonElement was = find(old, key), is = find(current, key);
            if (!current.containsKey(key) && was != null && is != null && !same(key, was, is)) outdated.add(key);
        }

        SharedPreferences lenses = context.getSharedPreferences(
                context.getPackageName() + context.getString(R.string._per_lens), Context.MODE_PRIVATE);
        SharedPreferences.Editor lensEditor = lenses.edit();
        for (Map.Entry<String, ?> lens : lenses.getAll().entrySet()) {
            if (!lens.getKey().startsWith("settings_for_camera_")) continue;
            JsonObject copy = JsonParser.parseString(lens.getValue().toString()).getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : changed.entrySet()) {
                if (PreferenceKeys.isSavedPerLens(entry.getKey())) copy.add(entry.getKey(), entry.getValue());
            }
            lensEditor.putString(lens.getKey(), copy.toString());
        }

        Map<String, Object> tunables = tunables(now);
        tunables.keySet().removeIf(name -> !changed.containsKey(tunableKey(name)));
        TunableSettingsManager.importTunableSettings(context, tunables);
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : outdated) editor.remove(key);
        for (Map.Entry<String, JsonElement> entry : changed.entrySet()) {
            if (entry.getKey().startsWith("pref_tunable_")) continue;
            BackupRestoreUtil.putJsonValueToEditor(editor, entry.getKey(), entry.getValue());
        }
        editor.apply();
        lensEditor.apply();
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
        try {
            return tunables(read(context));
        } catch (Exception e) {
            Log.e("DefaultSettings", "Tunable read error: " + Log.getStackTraceString(e));
            return new HashMap<>();
        }
    }

    private static Map<String, Object> tunables(JsonObject root) {
        Map<String, Object> tunables = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("tunable_settings").entrySet()) {
            boolean number = entry.getValue().getAsJsonPrimitive().isNumber();
            tunables.put(entry.getKey(), number ? (Object) entry.getValue().getAsDouble() : entry.getValue().getAsString());
        }
        return tunables;
    }
}
