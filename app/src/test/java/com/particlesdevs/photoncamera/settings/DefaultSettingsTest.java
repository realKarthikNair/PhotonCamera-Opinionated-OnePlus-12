package com.particlesdevs.photoncamera.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.app.PhotonCamera;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class DefaultSettingsTest {
    private final Map<String, Object> saved = new HashMap<>();
    private final Map<String, Object> lenses = new HashMap<>();
    private final Map<String, String> devices = new HashMap<>();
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
        devices.put("settings_build", "1");
        when(settings.getString(eq(scope), anyString(), eq(""))).thenAnswer(
                call -> devices.getOrDefault(call.<String>getArgument(1), ""));
        doAnswer(call -> devices.put(call.getArgument(1), call.getArgument(2)))
                .when(settings).set(eq(scope), anyString(), anyString());
        tuning.when(() -> TunableSettingsManager.importTunableSettings(any(), any())).thenAnswer(call -> {
            call.<Map<String, Object>>getArgument(1).forEach((name, value) -> saved.put(tunable(name), value));
            return null;
        });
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
        List<Runnable> pending = new ArrayList<>();
        SharedPreferences.Editor editor = mock(SharedPreferences.Editor.class, call -> {
            String method = call.getMethod().getName();
            Object[] arguments = call.getArguments();
            if (method.startsWith("put")) pending.add(() -> values.put((String) arguments[0], arguments[1]));
            else if (method.equals("remove")) pending.add(() -> values.remove(arguments[0]));
            else if (method.equals("clear")) pending.add(values::clear);
            else pending.forEach(Runnable::run);
            if (method.equals("commit")) return true;
            return call.getMethod().getReturnType() == SharedPreferences.Editor.class ? call.getMock() : null;
        });
        // Like the real one, an editor without apply or commit changes nothing.
        when(prefs.edit()).thenAnswer(call -> {
            pending.clear();
            return editor;
        });
        doAnswer(call -> new HashMap<>(values)).when(prefs).getAll();
        when(prefs.contains(anyString())).thenAnswer(call -> values.containsKey(call.<String>getArgument(0)));
        return prefs;
    }

    private static String tunable(String name) {
        return "pref_tunable_" + name.replace('.', '_').toLowerCase(Locale.ROOT);
    }

    /** Starts version 1 for the first time, as everyone has it before an update. */
    private void installVersion1() {
        devices.clear();
        BackupRestoreUtil.applyDefaultSettings(settings, 1);
        clearInvocations(settings, main.edit(), perLens.edit());
        tuning.clearInvocations();
        MigrationManager.readAgain = false;
    }

    /** Starts version 2, which has these defaults instead. A null removes the entry. */
    private void updateWith(Object... changes) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        for (int i = 0; i < changes.length; i += 2) {
            String key = (String) changes[i];
            JsonObject section = root.getAsJsonObject(key.contains(".") ? "tunable_settings" : "main_preferences");
            if (changes[i + 1] == null) assertNotNull(key, section.remove(key));
            else section.add(key, new Gson().toJsonTree(changes[i + 1]));
        }
        json = root.toString();
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        assertEquals("2", devices.get("settings_build"));
        assertEquals(root, JsonParser.parseString(devices.get("settings_defaults")));
        assertTrue(MigrationManager.readAgain);
    }

    private void checkDefaults() {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        Set<String> keys = new HashSet<>(root.getAsJsonObject("main_preferences").keySet());
        for (String name : root.getAsJsonObject("tunable_settings").keySet()) keys.add(tunable(name));
        assertEquals(keys, saved.keySet());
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
        order.verify(settings).set(eq(scope), eq("settings_defaults"), anyString());
        order.verify(settings).set(scope, "settings_build", "2");
    }

    @Test public void freshInstallGetsTheDefaults() {
        devices.clear();
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        checkDefaults();
    }

    @Test public void anUpdateWithoutEarlierDefaultsReplacesEverySetting() {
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
        devices.put("settings_build", "2");
        saved.put("pref_frame_count_key", "7");
        lenses.put("settings_for_camera_2", "{}");
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        assertEquals(Map.of("pref_frame_count_key", "7"), saved);
        assertEquals(1, lenses.size());
        verify(settings, never()).set(anyString(), anyString(), anyString());
    }

    @Test public void anUpdateOnlyResetsSettingsWithANewDefault() {
        installVersion1();
        saved.put("pref_frame_count_key", "25");
        saved.put("pref_audio_bitrate_key", "128");
        saved.put("pref_folders_list", Set.of("7"));
        updateWith("pref_audio_bitrate_key", "256", "pref_theme_key", "1");
        assertEquals("25", saved.get("pref_frame_count_key"));
        assertEquals("256", saved.get("pref_audio_bitrate_key"));
        assertEquals("1", saved.get("pref_theme_key"));
        assertEquals(Set.of("7"), saved.get("pref_folders_list"));
        InOrder order = inOrder(main.edit(), perLens.edit(), settings);
        order.verify(main.edit()).commit();
        order.verify(perLens.edit()).commit();
        order.verify(settings).set(eq(scope), eq("settings_defaults"), anyString());
        order.verify(settings).set(scope, "settings_build", "2");
    }

    @Test public void anUpdateWithoutNewDefaultsChangesNothing() {
        installVersion1();
        saved.put("pref_frame_count_key", "25");
        saved.put(tunable("ESD4D.mergeStrength"), 0.8f);
        saved.remove("pref_sensorconfig_2_oismode");
        lenses.put("settings_for_camera_2", "{\"pref_frame_count_key\":\"15\"}");
        Map<String, Object> before = new HashMap<>(saved), lensesBefore = new HashMap<>(lenses);
        updateWith();
        assertEquals(before, saved);
        assertEquals(lensesBefore, lenses);
    }

    @Test public void aChoiceSurvivesSeveralUpdates() {
        installVersion1();
        saved.put("pref_frame_count_key", "25");
        updateWith("pref_theme_key", "1");
        saved.put("pref_theme_key", "2");
        BackupRestoreUtil.applyDefaultSettings(settings, 3);
        assertEquals("25", saved.get("pref_frame_count_key"));
        assertEquals("2", saved.get("pref_theme_key"));
        assertEquals("3", devices.get("settings_build"));
    }

    @Test public void theSameDefaultInAnotherSpellingIsNoChange() {
        installVersion1();
        String tags = "pref_sensorconfig_video_2560x1440_60_tunablekeys";
        String list = JsonParser.parseString(json).getAsJsonObject()
                .getAsJsonObject("main_preferences").get(tags).getAsString();
        Map<String, Object> own = Map.of("pref_compressor_seekbar_key", "0.30", "pref_sharpness_seekbar_key", "0.40",
                "pref_sensorconfig_3_exposurebalancemultiplier", 0.8f, "pref_hide_modes_key", Set.of("3"), tags, "[]");
        saved.putAll(own);
        updateWith("pref_compressor_seekbar_key", "0", "pref_sharpness_seekbar_key", "0.00",
                "pref_sensorconfig_3_exposurebalancemultiplier", 1, "pref_hide_modes_key", List.of("1", "0"),
                tags, list.replace("\"tested\":true", "\"tested\":false").replace("\"enabled\":true,", ""));
        own.forEach((key, value) -> assertEquals(key, value, saved.get(key)));
        // A different tag value is a change.
        assertFalse(DefaultSettings.same(tags, new JsonPrimitive(list),
                new JsonPrimitive(list.replace("\"value\":\"2\"", "\"value\":\"3\""))));
        assertFalse(DefaultSettings.same("a", new JsonPrimitive("1"), new JsonPrimitive(1)));
        assertFalse(DefaultSettings.same("a", new JsonPrimitive("on"), new JsonPrimitive("off")));
    }

    @Test public void newSettingsStartWithTheirDefault() {
        installVersion1();
        updateWith("pref_new_key", "5", "Group.newOne", 0.25);
        assertEquals("5", saved.get("pref_new_key"));
        assertEquals(0.25, saved.get(tunable("Group.newOne")));
    }

    @Test public void tuningFollowsTheSameRule() {
        installVersion1();
        saved.put(tunable("ESD4D.mergeStrength"), 0.8f);
        saved.put(tunable("LocalLaplacian2.algorithm"), "1");
        saved.put(tunable("ESD4D.somethingElse"), 7);
        saved.remove(tunable("ESD4D.refineNet"));
        updateWith("LocalLaplacian2.algorithm", "2");
        assertEquals(0.8f, saved.get(tunable("ESD4D.mergeStrength")));
        assertEquals("2", saved.get(tunable("LocalLaplacian2.algorithm")));
        assertEquals(7, saved.get(tunable("ESD4D.somethingElse")));
        assertFalse(saved.containsKey(tunable("ESD4D.refineNet")));
    }

    @Test public void aFirstDefaultForAnExistingSettingReachesEveryone() {
        installVersion1();
        saved.put(tunable("ESD4D.mergeType"), "rapid");
        saved.put("pref_sensorconfig_1_oismode", 2);
        updateWith("ESD4D.mergeType", "current", "pref_sensorconfig_1_oismode", 0);
        assertEquals("current", saved.get(tunable("ESD4D.mergeType")));
        assertEquals(0, saved.get("pref_sensorconfig_1_oismode"));
    }

    @Test public void copiesTheAppMadeFollowTheirSource() {
        installVersion1();
        String hdr = "pref_sensorconfig_video_hdr_tunablekeys";
        String copied = "pref_sensorconfig_video_hdr_3840x2160_24_tunablekeys";
        saved.put(copied, saved.get(hdr));
        saved.put("pref_sensorconfig_video_1280x720_24_tunablekeys", "[]");
        saved.put("pref_video_fps_key_lens_7", "3");
        saved.put("pref_fps_preview_key_lens_9", "2");
        updateWith(hdr, "[]", "pref_fps_preview_key", "3");
        assertFalse(saved.containsKey(copied));
        assertFalse(saved.containsKey("pref_fps_preview_key_lens_9"));
        assertEquals("[]", saved.get("pref_sensorconfig_video_1280x720_24_tunablekeys"));
        assertEquals("3", saved.get("pref_video_fps_key_lens_7"));
        // These have a default of their own, so it still counts.
        assertEquals("2", saved.get("pref_fps_preview_key_lens_2"));
    }

    @Test public void aCopyThatGetsTheSameDefaultOfItsOwnStays() {
        installVersion1();
        saved.put("pref_video_fps_key_lens_7", "3");
        saved.put("pref_video_fps_key_lens_8", "3");
        updateWith("pref_video_fps_key_lens_7", "2", "pref_video_fps_key_lens_8", "1", "pref_video_fps_key_lens_9", "2");
        assertEquals("3", saved.get("pref_video_fps_key_lens_7"));
        assertEquals("1", saved.get("pref_video_fps_key_lens_8"));
        assertEquals("2", saved.get("pref_video_fps_key_lens_9"));
    }

    @Test public void aNewEntryKeepsTheValueInUse() {
        installVersion1();
        saved.put("pref_video_fps_key", "3");
        updateWith("pref_video_fps_key_lens_9", "2", "pref_video_fps_key_lens_8", "1");
        assertEquals("3", saved.get("pref_video_fps_key_lens_9"));
        assertEquals("1", saved.get("pref_video_fps_key_lens_8"));
        assertEquals("3", saved.get("pref_video_fps_key"));
    }

    @Test public void fallbacksMatchTheApp() {
        String[] sizes = {"3840x2160", "1920x1080", ""};
        for (String size : sizes) for (boolean hdr : new boolean[]{true, false}) for (boolean selfie : new boolean[]{true, false}) {
            String global = hdr ? "video_hdr" : "video";
            for (int fps = 0; fps < 4; fps++) {
                assertEquals(VideoScope.resolutionSessionTypeKey(hdr, selfie, size),
                        DefaultSettings.fallback(VideoScope.sessionTypeKey(hdr, selfie, size, fps)));
                assertEquals("pref_sensorconfig_" + VideoScope.resolutionTunableId(hdr, selfie, size) + "_tunablekeys",
                        DefaultSettings.fallback("pref_sensorconfig_" + VideoScope.tunableId(hdr, selfie, size, fps) + "_tunablekeys"));
            }
            assertEquals("pref_video_" + (hdr ? "hdr" : "sdr") + "_session_type_key",
                    DefaultSettings.fallback(VideoScope.resolutionSessionTypeKey(hdr, selfie, size)));
            assertEquals("pref_sensorconfig_" + global + "_tunablekeys", DefaultSettings.fallback(
                    "pref_sensorconfig_" + VideoScope.resolutionTunableId(hdr, selfie, size) + "_tunablekeys"));
            assertNull(DefaultSettings.fallback("pref_sensorconfig_" + global + "_tunablekeys"));
        }
        assertNull(DefaultSettings.fallback("pref_video_hdr_session_type_key"));
        assertNull(DefaultSettings.fallback("pref_sensorconfig_2_tunablekeys"));
        assertNull(DefaultSettings.fallback("pref_frame_count_key"));
    }

    @Test public void theCopiesPerLensFollowTheRule() {
        installVersion1();
        lenses.put("settings_for_camera_2", "{\"pref_frame_count_key\":\"25\",\"pref_cfa_key\":\"3\"}");
        lenses.put("settings_for_camera_3", "{\"pref_frame_count_key\":\"30\",\"pref_cfa_key\":\"-1\"}");
        updateWith("pref_cfa_key", "1", "pref_sensorconfig_2_oismode", 1);
        assertEquals("{\"pref_frame_count_key\":\"25\",\"pref_cfa_key\":\"1\"}", lenses.get("settings_for_camera_2"));
        assertEquals("{\"pref_frame_count_key\":\"30\",\"pref_cfa_key\":\"1\"}", lenses.get("settings_for_camera_3"));
        assertEquals(1, saved.get("pref_sensorconfig_2_oismode"));
    }

    @Test public void anEntryMissingFromTheFileKeepsWhatPeopleHave() {
        installVersion1();
        saved.put("pref_frame_count_key", "25");
        updateWith("pref_frame_count_key", null);
        assertEquals("25", saved.get("pref_frame_count_key"));
    }

    @Test public void clearedSettingsGetAllDefaultsAgain() {
        installVersion1();
        saved.clear();
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        checkDefaults();
        saved.clear();
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        assertEquals("20", saved.get("pref_frame_count_key"));
    }

    @Test public void unreadableEarlierDefaultsCountAsNone() {
        installVersion1();
        for (String text : new String[]{"", "{", "[]", "null"}) {
            saved.put("pref_frame_count_key", "7");
            devices.put("settings_defaults", text);
            devices.put("settings_build", "1");
            BackupRestoreUtil.applyDefaultSettings(settings, 2);
            assertEquals("20", saved.get("pref_frame_count_key"));
        }
    }

    @Test public void aFailedUpdateChangesNothingAndIsRetried() {
        installVersion1();
        saved.put("pref_frame_count_key", "25");
        lenses.put("settings_for_camera_2", "{\"pref_cfa_key\":\"3\"}");
        String before = json, defaults = devices.get("settings_defaults");
        json = json.replace("\"pref_cfa_key\": \"-1\"", "\"pref_cfa_key\": \"1\"");
        assertNotEquals(before, json);
        tuning.when(TunableSettingsManager::ensureTunableClassesRegistered).thenThrow(new UnsatisfiedLinkError());
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        assertEquals("-1", saved.get("pref_cfa_key"));
        assertEquals("1", devices.get("settings_build"));
        assertEquals(defaults, devices.get("settings_defaults"));
        tuning.when(TunableSettingsManager::ensureTunableClassesRegistered).thenAnswer(call -> null);
        BackupRestoreUtil.applyDefaultSettings(settings, 2);
        assertEquals("1", saved.get("pref_cfa_key"));
        assertEquals("25", saved.get("pref_frame_count_key"));
        assertEquals("{\"pref_cfa_key\":\"1\"}", lenses.get("settings_for_camera_2"));
    }

    /** Without an entry, an update couldn't tell whether the default changed. */
    @Test public void everySettingHasADefault() throws Exception {
        Map<String, String> strings = new HashMap<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(Paths.get("src/main/res/values"), "*.xml")) {
            for (Path file : files) {
                NodeList list = xml(file).getElementsByTagName("string");
                for (int i = 0; i < list.getLength(); i++) {
                    strings.put(((Element) list.item(i)).getAttribute("name"), list.item(i).getTextContent());
                }
            }
        }
        Set<String> keys = new TreeSet<>();
        for (String name : new String[]{"preferences", "gallery_preferences"}) {
            NodeList list = xml(Paths.get("src/main/res/xml", name + ".xml")).getElementsByTagName("*");
            for (int i = 0; i < list.getLength(); i++) {
                Element item = (Element) list.item(i);
                for (String prefix : new String[]{"android:", "app:"}) {
                    if (!item.hasAttribute("android:defaultValue") && !item.hasAttribute("app:defaultValue")) continue;
                    String key = item.getAttribute(prefix + "key");
                    if (!key.isEmpty()) keys.add(key.startsWith("@string/") ? strings.get(key.substring(8)) : key);
                }
            }
        }
        String source = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/particlesdevs/photoncamera/settings/PreferenceKeys.java")), StandardCharsets.UTF_8);
        Matcher initial = Pattern.compile("setInitial\\(SCOPE_GLOBAL, Key\\.(\\w+)").matcher(source);
        while (initial.find()) {
            Matcher key = Pattern.compile("\\b" + initial.group(1) + "\\(R\\.string\\.(\\w+)\\)").matcher(source);
            assertTrue(initial.group(1), key.find());
            keys.add(strings.get(key.group(1)));
        }
        assertTrue(keys.size() > 80);
        keys.removeAll(JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("main_preferences").keySet());
        assertEquals("Add these to default_settings.json", Set.of(), keys);
    }

    private static Document xml(Path file) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file.toFile());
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
