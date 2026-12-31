package dev.lone.pocketmobs.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Loaded once per configuration snapshot, then read-only on region threads. */
public final class CustomConfigFile
{
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('§').hexColors().useUnusualXRepeatedCharacterHexFormat().build();
    private static final LegacyComponentSerializer AMPERSAND = LegacyComponentSerializer.legacyAmpersand();
    private final YamlConfiguration config = new YamlConfiguration();
    private final Map<String, String> messages = new ConcurrentHashMap<>();
    private final Plugin plugin;
    private final String fileName;
    private final Path path;

    public CustomConfigFile(Plugin plugin, String fileName)
    {
        this.plugin = plugin;
        this.fileName = fileName + ".yml";
        path = plugin.getDataFolder().toPath().resolve(this.fileName);
        try
        {
            if (Files.notExists(path))
            {
                Files.createDirectories(path.getParent());
                try (InputStream bundled = resource(this.fileName))
                {
                    Files.copy(bundled, path);
                }
            }
            // loadConfiguration(File) swallows syntax errors and returns an empty file.
            // Propagate errors so a bad edit cannot silently replace the working catalog.
            config.load(path.toFile());
        }
        catch (IOException | InvalidConfigurationException e)
        {
            throw new IllegalArgumentException("Cannot read " + this.fileName + ": " + e.getMessage(), e);
        }
    }

    private InputStream resource(String name) throws IOException
    {
        InputStream stream = plugin.getResource(name);
        if (stream == null) throw new IOException("Missing resource " + name);
        return stream;
    }

    public void defaultsFrom(String resourceName)
    {
        try (var reader = new InputStreamReader(resource(resourceName + ".yml"), StandardCharsets.UTF_8))
        {
            YamlConfiguration defaults = new YamlConfiguration();
            defaults.load(reader);
            config.setDefaults(defaults);
        }
        catch (IOException | InvalidConfigurationException e)
        {
            throw new IllegalArgumentException("Cannot load defaults for " + fileName, e);
        }
    }

    /** Only write validated migrations. Keep the original file intact on write failure. */
    public void save()
    {
        try
        {
            saveAtomically(config, path);
        }
        catch (IOException e)
        {
            throw new IllegalStateException("Cannot write " + fileName, e);
        }
    }

    public static void saveAtomically(YamlConfiguration yaml, Path path) throws IOException
    {
        Path temp = Files.createTempFile(path.getParent(), path.getFileName().toString(), ".tmp");
        try
        {
            yaml.save(temp.toFile());
            try
            {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException ex)
            {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        finally
        {
            Files.deleteIfExists(temp);
        }
    }

    public static String renderColors(String raw)
    {
        if (raw == null) return "";
        if (raw.contains("<") && raw.contains(">"))
        {
            try
            {
                return LEGACY.serialize(MINI.deserialize(raw));
            }
            catch (RuntimeException ignored)
            {
                // Legacy language files may mix literal angle brackets and color codes.
            }
        }
        if (raw.indexOf('&') < 0) return raw;
        return LEGACY.serialize(AMPERSAND.deserialize(raw));
    }

    public String getColored(String name)
    {
        return messages.computeIfAbsent(name, key -> {
            String value = config.getString(key);
            if (value != null) return renderColors(value);
            plugin.getLogger().warning("Missing key " + key + " in " + fileName);
            return "§7[" + key + "]";
        });
    }

    public Component component(String key)
    {
        return LEGACY.deserialize(getColored(key));
    }

    public String getStripped(String name)
    {
        return PlainTextComponentSerializer.plainText().serialize(component(name));
    }

    public YamlConfiguration getConfig() { return config; }
    public String getString(String path) { return config.getString(path); }
    public String getString(String path, String fallback) { return config.getString(path, fallback); }
    public boolean getBoolean(String path) { return config.getBoolean(path); }
    public boolean getBoolean(String path, boolean fallback) { return config.getBoolean(path, fallback); }
}
