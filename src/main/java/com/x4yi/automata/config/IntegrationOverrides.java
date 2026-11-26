package com.x4yi.automata.config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.util.ResourceLocation;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.compat.ModCompatBridge;

public final class IntegrationOverrides {

    private static final double MIN_REACH_BONUS = -2.0D;
    private static final double MAX_REACH_BONUS = 16.0D;
    private static final double MIN_PREFERRED_RANGE = 0.0D;
    private static final double MAX_PREFERRED_MIN_RANGE = 64.0D;
    private static final double MAX_PREFERRED_MAX_RANGE = 96.0D;
    private static final double MIN_THREAT_WEIGHT = 0.05D;
    private static final double MAX_THREAT_WEIGHT = 20.0D;

    public record WeaponOverride(
            String useMode,
            boolean twoHanded,
            double reachBonus,
            String fuelItemId,
            boolean ignore) {}

    public record EntityTacticOverride(
            double preferredMinRange,
            double preferredMaxRange,
            boolean waitForLandingWhenMelee,
            boolean fleeWhenSwelling,
            boolean prioritizeCritOnLanding,
            boolean highPriorityFocus,
            boolean avoidMeleeRush,
            double threatWeightMultiplier,
            boolean ignore,
            ModCompatBridge.TacticalDirective directive) {

        public EntityTacticOverride(
                double preferredMinRange,
                double preferredMaxRange,
                boolean waitForLandingWhenMelee,
                boolean fleeWhenSwelling,
                boolean prioritizeCritOnLanding,
                boolean highPriorityFocus,
                boolean avoidMeleeRush,
                double threatWeightMultiplier,
                boolean ignore) {
            this(
                    preferredMinRange,
                    preferredMaxRange,
                    waitForLandingWhenMelee,
                    fleeWhenSwelling,
                    prioritizeCritOnLanding,
                    highPriorityFocus,
                    avoidMeleeRush,
                    threatWeightMultiplier,
                    ignore,
                    new ModCompatBridge.TacticalDirective(
                            preferredMinRange * preferredMinRange,
                            preferredMaxRange * preferredMaxRange,
                            waitForLandingWhenMelee,
                            fleeWhenSwelling,
                            prioritizeCritOnLanding,
                            highPriorityFocus,
                            avoidMeleeRush,
                            threatWeightMultiplier));
        }
    }

    private static final String WEAPON_FILE_NAME = "automata_weapon_profiles.json";
    private static final String ENTITY_FILE_NAME = "automata_entity_tactics.json";

    private static volatile File configDirectory;
    private static volatile Map<String, WeaponOverride> weaponOverrides = Collections.emptyMap();
    private static volatile Map<String, EntityTacticOverride> entityOverrides = Collections.emptyMap();
    private static final java.util.concurrent.ConcurrentHashMap<ResourceLocation, java.util.Optional<WeaponOverride>> WEAPON_LOOKUP_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<ResourceLocation, java.util.Optional<EntityTacticOverride>> ENTITY_LOOKUP_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private IntegrationOverrides() {}

    public static void init(@Nullable File configDir) {
        configDirectory = configDir;
        reload();
    }

    public static void reload() {
        if (configDirectory == null) {
            return;
        }
        File weaponFile = new File(configDirectory, WEAPON_FILE_NAME);
        File entityFile = new File(configDirectory, ENTITY_FILE_NAME);
        ensureDefaultTemplate(weaponFile, "{\n  \"_comment\": \"Override weapon profiles by registry ID (useMode: auto|melee|ranged|throw|beam|ignore)\",\n  \"weapons\": {}\n}\n");
        ensureDefaultTemplate(entityFile, "{\n  \"_comment\": \"Override entity tactical directives by registry ID or modid:* prefix\",\n  \"entities\": {}\n}\n");

        String weaponJson = null;
        try {
            weaponJson = new String(Files.readAllBytes(weaponFile.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            AutomataMod.LOGGER.warn("Failed to load {}", WEAPON_FILE_NAME, e);
        }
        String entityJson = null;
        try {
            entityJson = new String(Files.readAllBytes(entityFile.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            AutomataMod.LOGGER.warn("Failed to load {}", ENTITY_FILE_NAME, e);
        }
        loadFromJson(weaponJson, entityJson);
    }

    public static void loadFromJson(@Nullable String weaponJson, @Nullable String entityJson) {
        if (weaponJson != null) {
            Map<String, WeaponOverride> parsed = parseWeapons(weaponJson);
            if (parsed != null) {
                weaponOverrides = parsed;
                WEAPON_LOOKUP_CACHE.clear();
            }
        }
        if (entityJson != null) {
            Map<String, EntityTacticOverride> parsed = parseEntities(entityJson);
            if (parsed != null) {
                entityOverrides = parsed;
                ENTITY_LOOKUP_CACHE.clear();
            }
        }
    }

    @Nullable
    public static WeaponOverride getWeaponOverride(@Nullable ResourceLocation id) {
        if (id == null || weaponOverrides.isEmpty()) {
            return null;
        }
        java.util.Optional<WeaponOverride> cached = WEAPON_LOOKUP_CACHE.get(id);
        if (cached != null) {
            return cached.orElse(null);
        }
        String key = id.toString().toLowerCase(java.util.Locale.ROOT);
        WeaponOverride exact = weaponOverrides.get(key);
        WeaponOverride resolved = exact != null
                ? exact
                : weaponOverrides.get(id.getNamespace().toLowerCase(java.util.Locale.ROOT) + ":*");
        WEAPON_LOOKUP_CACHE.put(id, java.util.Optional.ofNullable(resolved));
        return resolved;
    }

    @Nullable
    public static EntityTacticOverride getEntityOverride(@Nullable ResourceLocation id) {
        if (id == null || entityOverrides.isEmpty()) {
            return null;
        }
        java.util.Optional<EntityTacticOverride> cached = ENTITY_LOOKUP_CACHE.get(id);
        if (cached != null) {
            return cached.orElse(null);
        }
        String key = id.toString().toLowerCase(java.util.Locale.ROOT);
        EntityTacticOverride exact = entityOverrides.get(key);
        EntityTacticOverride resolved = exact != null
                ? exact
                : entityOverrides.get(id.getNamespace().toLowerCase(java.util.Locale.ROOT) + ":*");
        ENTITY_LOOKUP_CACHE.put(id, java.util.Optional.ofNullable(resolved));
        return resolved;
    }

    @Nullable
    private static Map<String, WeaponOverride> parseWeapons(String raw) {
        Map<String, WeaponOverride> result = new HashMap<>();
        try {
            JsonElement parsed = new JsonParser().parse(raw);
            if (!parsed.isJsonObject()) {
                return null;
            }
            JsonObject root = parsed.getAsJsonObject();
            JsonObject map = root.has("weapons") && root.get("weapons").isJsonObject()
                    ? root.getAsJsonObject("weapons")
                    : root;
            for (Map.Entry<String, JsonElement> entry : map.entrySet()) {
                if ("_comment".equals(entry.getKey()) || !entry.getValue().isJsonObject()) {
                    continue;
                }
                try {
                    JsonObject obj = entry.getValue().getAsJsonObject();
                    String useMode = getString(obj, "useMode", "auto").trim().toLowerCase(java.util.Locale.ROOT);
                    boolean twoHanded = getBoolean(obj, "twoHanded", false);
                    double reachBonus = sanitizeDouble(
                            getDouble(obj, "reachBonus", 0.0D), 0.0D, MIN_REACH_BONUS, MAX_REACH_BONUS);
                    String fuelItemId = getString(obj, "fuelItemId", "").trim();
                    boolean ignore = "ignore".equals(useMode) || getBoolean(obj, "ignore", false);
                    String normKey = entry.getKey().trim().toLowerCase(java.util.Locale.ROOT);
                    result.put(normKey, new WeaponOverride(useMode, twoHanded, reachBonus, fuelItemId, ignore));
                } catch (Exception entryEx) {
                    AutomataMod.LOGGER.warn("Skipping invalid weapon override '{}': {}", entry.getKey(), entryEx.getMessage());
                }
            }
            return Collections.unmodifiableMap(result);
        } catch (Exception e) {
            AutomataMod.LOGGER.warn("Invalid {}: {}", WEAPON_FILE_NAME, e.getMessage());
            return null;
        }
    }

    @Nullable
    private static Map<String, EntityTacticOverride> parseEntities(String raw) {
        Map<String, EntityTacticOverride> result = new HashMap<>();
        try {
            JsonElement parsed = new JsonParser().parse(raw);
            if (!parsed.isJsonObject()) {
                return null;
            }
            JsonObject root = parsed.getAsJsonObject();
            JsonObject map = root.has("entities") && root.get("entities").isJsonObject()
                    ? root.getAsJsonObject("entities")
                    : root;
            for (Map.Entry<String, JsonElement> entry : map.entrySet()) {
                if ("_comment".equals(entry.getKey()) || !entry.getValue().isJsonObject()) {
                    continue;
                }
                try {
                    JsonObject obj = entry.getValue().getAsJsonObject();
                    double minRange = sanitizeDouble(
                            getDouble(obj, "preferredMinRange", 0.0D), 0.0D, MIN_PREFERRED_RANGE, MAX_PREFERRED_MIN_RANGE);
                    double maxRange = sanitizeDouble(
                            getDouble(obj, "preferredMaxRange", 3.0D), Math.max(3.0D, minRange), minRange, MAX_PREFERRED_MAX_RANGE);
                    double threatWeight = sanitizeDouble(
                            getDouble(obj, "threatWeightMultiplier", 1.0D), 1.0D, MIN_THREAT_WEIGHT, MAX_THREAT_WEIGHT);
                    String normKey = entry.getKey().trim().toLowerCase(java.util.Locale.ROOT);
                    result.put(normKey, new EntityTacticOverride(
                            minRange,
                            maxRange,
                            getBoolean(obj, "waitForLandingWhenMelee", false),
                            getBoolean(obj, "fleeWhenSwelling", false),
                            getBoolean(obj, "prioritizeCritOnLanding", false),
                            getBoolean(obj, "highPriorityFocus", false),
                            getBoolean(obj, "avoidMeleeRush", false),
                            threatWeight,
                            getBoolean(obj, "ignore", false)));
                } catch (Exception entryEx) {
                    AutomataMod.LOGGER.warn("Skipping invalid entity override '{}': {}", entry.getKey(), entryEx.getMessage());
                }
            }
            return Collections.unmodifiableMap(result);
        } catch (Exception e) {
            AutomataMod.LOGGER.warn("Invalid {}: {}", ENTITY_FILE_NAME, e.getMessage());
            return null;
        }
    }

    private static double sanitizeDouble(double value, double fallback, double min, double max) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static void ensureDefaultTemplate(File file, String content) {
        if (file.exists()) {
            return;
        }
        try {
            File parent = file.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
        }
    }

    private static String getString(JsonObject obj, String key, String def) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return def;
        }
        try {
            return obj.get(key).getAsString();
        } catch (Exception ignored) {
            return def;
        }
    }

    private static boolean getBoolean(JsonObject obj, String key, boolean def) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return def;
        }
        try {
            return obj.get(key).getAsBoolean();
        } catch (Exception ignored) {
            return def;
        }
    }

    private static double getDouble(JsonObject obj, String key, double def) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return def;
        }
        try {
            return obj.get(key).getAsDouble();
        } catch (Exception ignored) {
            return def;
        }
    }
}
