package dev.lone.pocketmobs.data;

import dev.lone.pocketmobs.Main;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class SoundData
{
    public final Sound sound;
    public final float volume;
    public final float pitch;

    public SoundData(String name, float volume, float pitch)
    {
        this.sound = resolve(name);
        this.volume = Float.isFinite(volume) ? Math.clamp(volume, 0.0f, 10.0f) : 1.0f;
        this.pitch = Float.isFinite(pitch) ? Math.clamp(pitch, 0.5f, 2.0f) : 1.0f;
    }

    private static final class LegacyNames
    {
        static final Map<String, Sound> SOUNDS = aliases();

        private static Map<String, Sound> aliases()
        {
            Map<String, Sound> map = new HashMap<>();
            for (Sound sound : Registry.SOUND_EVENT)
            {
                NamespacedKey id = Registry.SOUND_EVENT.getKeyOrThrow(sound);
                if (id.getNamespace().equals("minecraft"))
                    map.putIfAbsent(id.getKey().replace('.', '_'), sound);
            }
            return Map.copyOf(map);
        }
    }

    private static Sound resolve(String name)
    {
        String input = name.trim().toLowerCase(Locale.ROOT);
        NamespacedKey key = NamespacedKey.fromString(input);
        Sound sound = key == null ? null : Registry.SOUND_EVENT.get(key);
        if (sound != null) return sound;
        // Accept pre-2.1 enum names without blindly converting underscores inside names.
        sound = LegacyNames.SOUNDS.get(input);
        if (sound != null) return sound;
        Main.inst.getLogger().warning("Unknown sound '" + name + "', using the pickup sound.");
        return Sound.ENTITY_EXPERIENCE_ORB_PICKUP;
    }
}
