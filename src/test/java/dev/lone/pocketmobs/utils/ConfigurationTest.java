package dev.lone.pocketmobs.utils;

import dev.lone.pocketmobs.Constants;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationTest
{
    private YamlConfiguration load(String name) throws Exception
    {
        try (var reader = new InputStreamReader(Objects.requireNonNull(getClass().getResourceAsStream("/" + name)),
                StandardCharsets.UTF_8))
        {
            YamlConfiguration config = new YamlConfiguration();
            config.load(reader);
            return config;
        }
    }

    @Test
    void bundledLanguageKeysMatch() throws Exception
    {
        var english = load("lang/en.yml");
        var chinese = load("lang/zh.yml");
        assertEquals(english.getKeys(true), chinese.getKeys(true));
        for (String key : english.getKeys(true))
        {
            if (!english.isString(key)) continue;
            assertFalse(CustomConfigFile.renderColors(english.getString(key)).isBlank(), key);
            assertFalse(CustomConfigFile.renderColors(chinese.getString(key)).isBlank(), key);
        }
    }

    @Test
    void builtInHeadTexturesAreValid() throws Exception
    {
        var definitions = load("balls.yml").getConfigurationSection("balls");
        assertNotNull(definitions);
        for (String key : definitions.getKeys(false))
        {
            String reference = definitions.getString(key + ".head-texture");
            assertTrue(HeadUtils.normalizeTextureReference(reference).matches("[a-f0-9]{32,64}"), key);
        }
    }

    @Test
    void acceptsHashesUrlsAndBase64TextureProperties()
    {
        String hash = "fa12".repeat(16);
        String url = "https://textures.minecraft.net/texture/" + hash;
        String property = "{\"textures\": {\"SKIN\": {\"url\": \"" + url + "\"}}}";
        assertEquals(hash, HeadUtils.normalizeTextureReference(hash.toUpperCase(Locale.ROOT)));
        assertEquals(hash, HeadUtils.normalizeTextureReference(url));
        assertEquals(hash, HeadUtils.normalizeTextureReference(Base64.getEncoder()
                .encodeToString(property.getBytes(StandardCharsets.UTF_8))));
        assertEquals("", HeadUtils.normalizeTextureReference(null));
        assertEquals("", HeadUtils.normalizeTextureReference("invalid"));
    }

    @Test
    void correctsBrokenTwoPointZeroTextureInMemory()
    {
        assertEquals("67752aea0bf348d5f5a21ddd743240d922b2ec86179fd0f41f4373f5ff4fe0ef",
                HeadUtils.normalizeTextureReference(
                        "https://textures.minecraft.net/texture/67752aea0bf348d5f5a21ddd743240d922b2ec86179fd0f41f4373f5fff4fe0ef"));
    }

    @Test
    void supportsMiniMessageAndLegacyColors()
    {
        assertEquals("§aGreen", CustomConfigFile.renderColors("&aGreen"));
        assertEquals("§aGreen", CustomConfigFile.renderColors("<green>Green"));
        var text = LegacyComponentSerializer.legacySection().deserialize(CustomConfigFile.renderColors("<#0123ab>RGB"));
        assertNotNull(text.color());
        assertEquals(0x0123ab, text.color().value());
    }

    @Test
    void itemKeysDoNotDependOnLocale()
    {
        Locale previous = Locale.getDefault();
        try
        {
            Locale.setDefault(Locale.forLanguageTag("tr"));
            assertEquals("pocketmobs:pbispokeyball", Constants.key("PBIsPokeyball").toString());
        }
        finally
        {
            Locale.setDefault(previous);
        }
    }

    @Test
    void metadataMatchesRuntimeRequirements() throws Exception
    {
        var plugin = load("plugin.yml");
        assertEquals("1.21.5", plugin.getString("api-version"));
        assertTrue(plugin.getBoolean("folia-supported"));
        assertTrue(plugin.getBoolean("permissions.pocketmob.user.catch.default"));
        assertTrue(plugin.getBoolean("permissions.pocketmob.user.release.default"));
        assertFalse(plugin.getString("version").contains("$"));
    }
}
