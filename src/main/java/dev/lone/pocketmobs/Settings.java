package dev.lone.pocketmobs;

import dev.lone.pocketmobs.utils.CustomConfigFile;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Files;
import java.util.List;
import java.util.Set;

/** Prepared in full on the global thread, then published as a single volatile reference. */
public final class Settings
{
    public enum StorageMode { ITEM, SERVER }
    public final StorageMode storageMode;
    private static final int CONFIG_VERSION = 5;
    private static final String BEHAVIOUR = "logic.ball-behaviour.";
    private static final String PROTECTION = "logic.catch-protection.";
    private static final String WHITELIST = "world-filter.whitelist.";
    private static final String BLACKLIST = "world-filter.blacklist.";

    public final CustomConfigFile lang;
    public final BallsManager balls;
    private final WorldFilter worlds;
    public final boolean blockOtherPlayersPets;
    public final boolean blockPetPluginPets;
    public final boolean returnToInvFree;
    public final boolean returnToInvCatch;
    public final boolean dropperSpawnMob;
    public final boolean reduceUsagesOnMiss;
    public final boolean restoreFullHealthOnRelease;
    public final boolean keepEntityUuid;
    public final boolean debug;

    public static Settings get()
    {
        return Main.inst.settings();
    }

    public boolean allows(String world)
    {
        return worlds.allows(world);
    }

    record WorldFilter(boolean restricted, Set<String> whitelist, Set<String> blacklist)
    {
        boolean allows(String world)
        {
            return !blacklist.contains(world) && (!restricted || whitelist.contains(world));
        }

        static WorldFilter read(YamlConfiguration yaml)
        {
            return new WorldFilter(yaml.getBoolean(WHITELIST + "enabled", true),
                    Set.copyOf(yaml.getStringList(WHITELIST + "worlds")),
                    yaml.getBoolean(BLACKLIST + "enabled", false)
                            ? Set.copyOf(yaml.getStringList(BLACKLIST + "worlds")) : Set.of());
        }
    }

    static void migrate(YamlConfiguration yaml, int version)
    {
        if (version < 4)
        {
            // In v3 an absent or empty top-level list allowed every world. In v4 an
            // enabled whitelist with no entries denies every world.
            boolean nested = yaml.contains(WHITELIST + "worlds");
            List<String> legacy = yaml.getStringList("worlds");
            if (!nested) yaml.set(WHITELIST + "worlds", legacy);
            if (!yaml.contains(WHITELIST + "enabled"))
                yaml.set(WHITELIST + "enabled", nested || !legacy.isEmpty());
            yaml.set("worlds", null);
        }
        // Persist the same fallback values that are effective before defaults are copied.
        if (version < CONFIG_VERSION)
        {
            for (String key : List.of(BEHAVIOUR + "return-to-inventory.on-free-mob",
                    BEHAVIOUR + "return-to-inventory.on-catch-mob", BEHAVIOUR + "restore-full-health.on-free-mob"))
                if (!yaml.contains(key)) yaml.set(key, false);
            if (!yaml.contains(WHITELIST + "worlds")) yaml.set(WHITELIST + "worlds", List.of());
            if (!yaml.contains("logic.craft.enabled")) yaml.set("logic.craft.enabled", version < 4);
            yaml.set("config-version", CONFIG_VERSION);
        }
    }

    static void validate(YamlConfiguration yaml)
    {
        storageMode(yaml);
        if (yaml.contains("config-version") && !yaml.isInt("config-version"))
            throw new IllegalArgumentException("config-version must be an integer.");
        for (String key : List.of("world-filter", "world-filter.whitelist", "world-filter.blacklist",
                "logic", "logic.catch-protection", "logic.ball-behaviour", "logic.craft", "logic.buy"))
            if (yaml.contains(key) && !yaml.isConfigurationSection(key))
                throw new IllegalArgumentException("config.yml " + key + " must be a section.");
        for (String key : List.of("worlds", WHITELIST + "worlds", BLACKLIST + "worlds"))
            if (yaml.contains(key) && (!yaml.isList(key)
                    || yaml.getList(key, List.of()).stream().anyMatch(x -> !(x instanceof String s) || s.isBlank())))
                throw new IllegalArgumentException("config.yml " + key + " must be a list of world names.");
        for (String key : List.of("keep-entity-uuid", "debug", "logic.craft.enabled", "logic.buy.enabled",
                WHITELIST + "enabled", BLACKLIST + "enabled",
                PROTECTION + "block-other-players-pets", PROTECTION + "block-pet-plugin-pets",
                BEHAVIOUR + "return-to-inventory.on-free-mob", BEHAVIOUR + "return-to-inventory.on-catch-mob",
                BEHAVIOUR + "dropper-spawns-mob", BEHAVIOUR + "reduce-usages.miss-target",
                BEHAVIOUR + "restore-full-health.on-free-mob"))
            if (yaml.contains(key) && !yaml.isBoolean(key))
                throw new IllegalArgumentException("config.yml " + key + " must be true or false.");
    }

    static StorageMode storageMode(YamlConfiguration yaml)
    {
        if (yaml.contains("storage") && !yaml.isConfigurationSection("storage"))
            throw new IllegalArgumentException("config.yml storage must be a section.");
        // Bukkit's getString() coerces non-string objects, including arbitrary toString() results.
        Object value = yaml.get("storage.mode", "item");
        if (!(value instanceof String mode) || mode.isBlank())
            throw new IllegalArgumentException("config.yml storage.mode must be a non-empty string.");
        return switch (mode.strip().toLowerCase(java.util.Locale.ROOT))
        {
            case "item" -> StorageMode.ITEM;
            case "server" -> StorageMode.SERVER;
            default -> throw new IllegalArgumentException("config.yml storage.mode must be item or server.");
        };
    }

    Settings(Main plugin)
    {
        CustomConfigFile config = new CustomConfigFile(plugin, "config");
        YamlConfiguration yaml = config.getConfig();
        validate(yaml);
        int version = yaml.getInt("config-version", 1);
        if (version > CONFIG_VERSION)
            throw new IllegalArgumentException("This config.yml needs a newer PocketMobs version.");
        migrate(yaml, version);
        storageMode = storageMode(yaml);
        worlds = WorldFilter.read(yaml);
        blockOtherPlayersPets = yaml.getBoolean(PROTECTION + "block-other-players-pets", true);
        blockPetPluginPets = yaml.getBoolean(PROTECTION + "block-pet-plugin-pets", true);

        String language = config.getString("lang", "en").trim();
        if (!language.matches("[a-zA-Z0-9_-]+"))
            throw new IllegalArgumentException("Invalid language file name in config.yml");
        String path = "lang/" + language;
        if (!language.equals("zh") && !language.equals("en")
                && !Files.isRegularFile(plugin.getDataFolder().toPath().resolve(path + ".yml")))
        {
            plugin.getLogger().warning("Missing " + path + ".yml, using English.");
            path = "lang/en";
        }
        lang = new CustomConfigFile(plugin, path);
        lang.defaultsFrom(path.equals("lang/zh") ? path : "lang/en");

        returnToInvFree = yaml.getBoolean(BEHAVIOUR + "return-to-inventory.on-free-mob", false);
        returnToInvCatch = yaml.getBoolean(BEHAVIOUR + "return-to-inventory.on-catch-mob", false);
        dropperSpawnMob = yaml.getBoolean(BEHAVIOUR + "dropper-spawns-mob", false);
        reduceUsagesOnMiss = yaml.getBoolean(BEHAVIOUR + "reduce-usages.miss-target", true);
        restoreFullHealthOnRelease = yaml.getBoolean(BEHAVIOUR + "restore-full-health.on-free-mob", false);
        keepEntityUuid = yaml.getBoolean("keep-entity-uuid", false);
        debug = yaml.getBoolean("debug", false);

        config.defaultsFrom("config");
        balls = new BallsManager(plugin, config, lang);
        if (version < CONFIG_VERSION)
        {
            yaml.options().copyDefaults(true);
            config.save();
            plugin.getLogger().info("Migrated config.yml from v" + version + " to v" + CONFIG_VERSION);
        }
    }
}
