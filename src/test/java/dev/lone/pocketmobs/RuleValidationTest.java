package dev.lone.pocketmobs;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RuleValidationTest
{
    @ParameterizedTest
    @ValueSource(strings = {"worlds: world", "worlds: [1]", "worlds: [' ']", "config-version: '3'",
            "keep-entity-uuid: sometimes", "logic: {craft: {enabled: 1}}",
            "world-filter: true", "world-filter: {whitelist: []}", "world-filter: {blacklist: {enabled: 1}}",
            "world-filter: {blacklist: {worlds: ['']}}", "world-filter: {whitelist: {worlds: world}}",
            "logic: {catch-protection: {block-other-players-pets: 0}}",
            "logic: {catch-protection: {block-pet-plugin-pets: 'false'}}"})
    void invalidSettingsAreNotSilentlyApplied(String raw) throws Exception
    {
        var yaml = new YamlConfiguration();
        yaml.loadFromString(raw);
        assertThrows(IllegalArgumentException.class, () -> Settings.validate(yaml));
    }

    @ParameterizedTest
    @ValueSource(strings = {"storage: item", "storage: []", "storage: {mode: true}", "storage: {mode: 1}",
            "storage: {mode: [server]}", "storage: {mode: {}}", "storage: {mode: ''}",
            "storage: {mode: '   '}", "storage: {mode: database}"})
    void invalidStorageSettingsAreRejected(String raw) throws Exception
    {
        var yaml = new YamlConfiguration();
        yaml.loadFromString(raw);
        assertThrows(IllegalArgumentException.class, () -> Settings.validate(yaml));
    }

    @Test
    void storageModeRequiresAnActualString()
    {
        var yaml = new YamlConfiguration();
        yaml.set("storage.mode", new StringBuilder("server"));
        assertThrows(IllegalArgumentException.class, () -> Settings.validate(yaml));
    }

    @Test
    void storageDefaultsToItemAndAcceptsBothModes()
    {
        var yaml = new YamlConfiguration();
        assertEquals(Settings.StorageMode.ITEM, Settings.storageMode(yaml));
        yaml.createSection("storage");
        assertEquals(Settings.StorageMode.ITEM, Settings.storageMode(yaml));
        yaml.set("storage.mode", "  SeRvEr  ");
        assertEquals(Settings.StorageMode.SERVER, Settings.storageMode(yaml));
        yaml.set("storage.mode", "item");
        assertEquals(Settings.StorageMode.ITEM, Settings.storageMode(yaml));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "worlds: []", "worlds: [custom, custom]"})
    void migrateLegacyWhitelistWithoutChangingAccess(String raw) throws Exception
    {
        var yaml = new YamlConfiguration();
        yaml.loadFromString(raw);
        Settings.migrate(yaml, 3);
        assertEquals(5, yaml.getInt("config-version"));
        assertFalse(yaml.contains("worlds"));
        var worlds = Settings.WorldFilter.read(yaml);
        assertTrue(worlds.allows("custom"));
        assertEquals(!raw.contains("custom"), worlds.allows("other"));
        var saved = yaml.saveToString();
        yaml.loadFromString(saved);
        Settings.migrate(yaml, 5);
        assertEquals(worlds, Settings.WorldFilter.read(yaml));
        assertEquals(saved, yaml.saveToString());
    }

    @Test
    void nestedFilterPreservesExplicitEmptyWhitelistAndBlacklistTakesPrecedence()
    {
        var yaml = new YamlConfiguration();
        yaml.set("world-filter.whitelist.enabled", true);
        yaml.set("world-filter.whitelist.worlds", List.of());
        yaml.set("world-filter.blacklist.enabled", true);
        yaml.set("world-filter.blacklist.worlds", List.of("nether"));
        yaml.set("worlds", List.of("old"));
        Settings.migrate(yaml, 4);
        var empty = Settings.WorldFilter.read(yaml);
        assertFalse(empty.allows("old"));
        yaml.set("world-filter.whitelist.worlds", List.of("nether", "end"));
        var restricted = Settings.WorldFilter.read(yaml);
        assertTrue(restricted.allows("end"));
        assertFalse(restricted.allows("nether"));
        assertFalse(restricted.allows("old"));
        yaml.set("world-filter.whitelist.enabled", false);
        var open = Settings.WorldFilter.read(yaml);
        assertTrue(open.allows("old"));
        assertFalse(open.allows("nether"));
        assertFalse(restricted.allows("old"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"catch-success: -1", "catch-success: 101", "catch-success: .nan", "catch-success: '50%'",
            "blacklisted-entities: WITHER", "catchable-entities: [2]", "max-usages: 0", "unlimited-usages: 'no'"})
    void invalidRulesAreRejected(String raw) throws Exception
    {
        var yaml = new YamlConfiguration();
        yaml.loadFromString(raw);
        assertThrows(IllegalArgumentException.class, () -> BallsManager.validateRules(yaml));
    }

    @Test
    void allowEmptyWorldListAndFractionalChance()
    {
        var settings = new YamlConfiguration();
        settings.set("worlds", List.of());
        settings.set("logic.craft.enabled", false);
        assertDoesNotThrow(() -> Settings.validate(settings));
        var ball = new YamlConfiguration();
        ball.set("unlimited-usages", true);
        ball.set("max-usages", -1);
        ball.set("catch-success", 0.01d);
        ball.set("blacklisted-entities", List.of("minecraft:warden", "ALL_MONSTERS"));
        assertDoesNotThrow(() -> BallsManager.validateRules(ball));
    }
}
