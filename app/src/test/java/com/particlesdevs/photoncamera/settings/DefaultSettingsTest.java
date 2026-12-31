package com.particlesdevs.photoncamera.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.app.PhotonCamera;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class DefaultSettingsTest {
    private final Map<String, Object> saved = new HashMap<>();
    private final Map<String, Object> lenses = new HashMap<>();
    private final Context context = mock(Context.class);
    private final SettingsManager settings = mock(SettingsManager.class);
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<TunableSettingsManager> tuning;
    private SharedPreferences main, perLens;
    private String json, scope;

    @Before public void setUp() throws Exception {
        DefaultSettings.values = null;
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call -> "key_" + call.getArgument(0));
        tuning = mockStatic(TunableSettingsManager.class);
        scope = PreferenceKeys.Key.DEVICES_PREFERENCE_FILE_NAME.mValue;
        json = new String(Files.readAllBytes(
                Paths.get("src/main/assets", DefaultSettings.ASSET)), StandardCharsets.UTF_8);
        main = preferences(saved);
        perLens = preferences(lenses);
        AssetManager assets = mock(AssetManager.class);
        when(settings.getContext()).thenReturn(context);
        when(settings.getString(scope, "settings_build", "")).thenReturn("1");
        when(context.getPackageName()).thenReturn("test");
        when(context.getString(R.string._per_lens)).thenReturn("_lenses");
        when(context.getSharedPreferences("test_preferences", 0)).thenReturn(main);
        when(context.getSharedPreferences("test_lenses", 0)).thenReturn(perLens);
        when(context.getAssets()).thenReturn(assets);
        when(assets.open(DefaultSettings.ASSET)).thenAnswer(
                call -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @After public void tearDown() {
        app.close();
        tuning.close();
        MigrationManager.readAgain = false;
        DefaultSettings.values = null;
    }

    private static SharedPreferences preferences(Map<String, Object> values) {
        SharedPreferences prefs = mock(SharedPreferences.class);
        SharedPreferences.Editor editor = mock(SharedPreferences.Editor.class, call -> {
            String method = call.getMethod().getName();
            if (method.startsWith("put")) values.put(call.getArgument(0), call.getArgument(1));
            else if (method.equals("remove")) values.remove(call.<String>getArgument(0));
            else if (method.equals("clear")) values.clear();
            if (method.equals("commit")) return true;
            return call.getMethod().getReturnType() == SharedPreferences.Editor.class ? call.getMock() : null;
        });
        when(prefs.edit()).thenReturn(editor);
        doAnswer(call -> new HashMap<>(values)).when(prefs).getAll();
        when(prefs.contains(anyString())).thenAnswer(call -> values.containsKey(call.<String>getArgument(0)));
        return prefs;
    }

    private void checkDefaults() {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        assertEquals(root.getAsJsonObject("main_preferences").keySet(), saved.keySet());
        assertEquals("20", saved.get("pref_frame_count_key"));
        assertEquals("5", saved.get("pref_video_logical_id_key"));
        // Off, because a saved mode does nothing until its button is tapped.
        assertEquals("0", saved.get("pref_bracketing_mode_key"));
        assertEquals(32772, saved.get("pref_sensorconfig_2_sessiontype"));
        assertEquals(0.71f, saved.get("pref_sensorconfig_2_exposurebalancemultiplier"));
        assertEquals(Set.of("0", "1"), saved.get("pref_hide_modes_key"));
        assertTrue(lenses.isEmpty());
        tuning.verify(() -> TunableSettingsManager.importTunableSettings(eq(context),
                argThat(map -> map.keySet().equals(root.getAsJsonObject("tunable_settings").keySet()))));
        assertTrue(MigrationManager.readAgain);
        InOrder order = inOrder(main.edit(), perLens.edit(), settings);
        order.verify(main.edit()).commit();
        order.verify(perLens.edit()).commit();
        order.verify(settings).set(scope, "settings_build", "2");
    }

    @Test public void freshInstallGetsTheDefaults() {
        when(settings.getString(scope, "settings_build", "")).thenReturn("");
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        checkDefaults();
    }

    @Test public void updateReplacesEverySetting() {
        saved.put("pref_frame_count_key", "7");
        saved.put("pref_tunable_esd4d_mergetype", "rapid");
        saved.put("pref_sensorconfig_3_oismode", 2);
        saved.put("setting_of_an_old_version", "1");
        lenses.put("settings_for_camera_2", "{\"pref_frame_count_key\":\"15\"}");
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        checkDefaults();
        assertEquals(0, saved.get("pref_sensorconfig_3_oismode"));
    }

    @Test public void videoStartsAt30FpsOnEveryLens() {
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        assertEquals("2", saved.get("pref_video_fps_key"));
        for (int lens = 1; lens <= 4; lens++) assertEquals("2", saved.get("pref_video_fps_key_lens_" + lens));
    }

    @Test public void changesStayUntilTheNextUpdate() {
        when(settings.getString(scope, "settings_build", "")).thenReturn("2");
        saved.put("pref_frame_count_key", "7");
        lenses.put("settings_for_camera_2", "{}");
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        assertEquals(Map.of("pref_frame_count_key", "7"), saved);
        assertEquals(1, lenses.size());
        verify(settings, never()).set(anyString(), anyString(), anyString());
    }

    @Test public void aSingleResetFindsTheDefault() {
        assertEquals("20", DefaultSettings.get(context, "pref_frame_count_key"));
        assertEquals("0.71", DefaultSettings.get(context, "pref_sensorconfig_2_exposurebalancemultiplier"));
        assertEquals("0.5", DefaultSettings.get(context, "pref_tunable_esd4d_mergestrength"));
        assertEquals("tca3fast", DefaultSettings.get(context, "pref_tunable_postpipeline_demosaicingmethod"));
        assertNull(DefaultSettings.get(context, "pref_tunable_esd4d_mergetype"));
    }

    @Test public void lensResetBringsTheDefaultsBack() {
        saved.put("pref_sensorconfig_video_tunablekeys", "[1]");
        saved.put("pref_frame_count_key", "7");
        DefaultSettings.restoreMissing(context, "pref_sensorconfig_");
        assertEquals(0, saved.get("pref_sensorconfig_3_oismode"));
        assertEquals(32772, saved.get("pref_sensorconfig_2_sessiontype"));
        assertTrue(saved.get("pref_sensorconfig_video_2560x1440_60_tunablekeys").toString().contains("Feature1Mode"));
        // What the reset keeps or doesn't cover stays.
        assertEquals("[1]", saved.get("pref_sensorconfig_video_tunablekeys"));
        assertEquals("7", saved.get("pref_frame_count_key"));
        assertFalse(saved.containsKey("pref_video_fps_key"));
    }

    @Test public void tunableResetUsesTheSameDefaults() {
        Map<String, Object> tunables = DefaultSettings.tunables(context);
        assertEquals(9, tunables.size());
        assertEquals(0.5, tunables.get("ESD4D.mergeStrength"));
        assertEquals("3", tunables.get("LocalLaplacian2.algorithm"));
    }

    @Test public void missingSettingsStartWithTheDefaults() {
        SettingsManager real = new SettingsManager(context);
        PreferenceKeys.Key key = PreferenceKeys.Key.KEY_VIDEO_SDR60_RANGE_FIX;
        DefaultSettings.values = new HashMap<>(Map.of(key.mValue, "1"));
        real.setInitial(SettingsManager.SCOPE_GLOBAL, key, false);
        assertEquals("1", saved.get(key.mValue));
        saved.put(key.mValue, "0");
        real.setInitial(SettingsManager.SCOPE_GLOBAL, key, true);
        assertEquals("0", saved.get(key.mValue));
    }

    @Test public void aBrokenFileDoesNotStopTheStart() {
        json = "{";
        saved.put("pref_frame_count_key", "7");
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        assertEquals(Map.of("pref_frame_count_key", "7"), saved);
        assertNull(DefaultSettings.get(context, "pref_frame_count_key"));
        verify(settings, never()).set(anyString(), anyString(), anyString());
    }
}
