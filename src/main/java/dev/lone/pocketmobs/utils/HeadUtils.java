package dev.lone.pocketmobs.utils;

import dev.lone.pocketmobs.Main;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import com.destroystokyo.paper.profile.PlayerProfile;

import java.net.MalformedURLException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class HeadUtils
{
    private static final String TEXTURE_HOST = "https://textures.minecraft.net/texture/";
    private static final Pattern HASH = Pattern.compile("[0-9a-fA-F]{32,64}");
    private static final Pattern URL = Pattern.compile("(?:https?://)?textures\\.minecraft\\.net/texture/([0-9a-fA-F]{32,64})(?![0-9a-fA-F])");

    private HeadUtils() {}

    public static void setSkullOwner(ItemStack item, UUID uuid, String texture)
    {
        if (!(item.getItemMeta() instanceof SkullMeta meta)) return;
        try
        {
            PlayerProfile profile = Bukkit.createProfileExact(uuid, "PocketMobs");
            var textures = profile.getTextures();
            textures.setSkin(URI.create(TEXTURE_HOST + texture).toURL());
            profile.setTextures(textures);
            meta.setPlayerProfile(profile);
            item.setItemMeta(meta);
        }
        catch (MalformedURLException | IllegalArgumentException ex)
        {
            Main.inst.getLogger().warning("Could not apply ball head texture: " + ex.getMessage());
        }
    }

    public static String normalizeTextureReference(String input)
    {
        if (input == null || input.isBlank()) return "";
        // The 2.0 default monster_ball URL had one extra 'f'. Fix existing configs in memory.
        String text = input.trim().replace(
                "67752aea0bf348d5f5a21ddd743240d922b2ec86179fd0f41f4373f5fff4fe0ef",
                "67752aea0bf348d5f5a21ddd743240d922b2ec86179fd0f41f4373f5ff4fe0ef");
        if (HASH.matcher(text).matches()) return text.toLowerCase(Locale.ROOT);
        Matcher matcher = URL.matcher(text);
        if (matcher.matches()) return matcher.group(1).toLowerCase(Locale.ROOT);
        try
        {
            String decoded = new String(Base64.getDecoder().decode(text), StandardCharsets.UTF_8);
            matcher = URL.matcher(decoded.replace("\\/", "/"));
            if (matcher.find()) return matcher.group(1).toLowerCase(Locale.ROOT);
        }
        catch (IllegalArgumentException ignored)
        {
            // Invalid texture data leaves the configured item usable as a plain head.
        }
        if (Main.inst != null) Main.inst.getLogger().warning("Invalid head-texture in balls.yml.");
        return "";
    }
}
