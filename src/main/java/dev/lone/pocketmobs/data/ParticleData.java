package dev.lone.pocketmobs.data;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;

import java.util.Locale;

public final class ParticleData
{
    private final Particle particle;
    private final int amount;
    private final Object data;

    public ParticleData(String name, int amount)
    {
        this(name, amount, null);
    }

    public ParticleData(String name, int amount, String hex)
    {
        particle = Particle.valueOf(name.trim().toUpperCase(Locale.ROOT));
        this.amount = Math.clamp(amount, 0, 1000);
        Color color = parseColor(hex);
        Class<?> type = particle.getDataType();
        if (type == Void.class) data = null;
        else if (type == Color.class && color != null) data = color;
        else if (type == Particle.DustOptions.class && color != null) data = new Particle.DustOptions(color, 1f);
        else if (type == Particle.DustTransition.class && color != null) data = new Particle.DustTransition(color, color, 1f);
        else throw new IllegalArgumentException(particle + " requires " + type.getSimpleName());
    }

    static Color parseColor(String value)
    {
        if (value == null || value.isBlank()) return null;
        String hex = value.trim().replaceFirst("^(#|0[xX])", "");
        if (hex.matches("[0-9a-fA-F]{6}")) return Color.fromRGB(Integer.parseInt(hex, 16));
        if (hex.matches("[0-9a-fA-F]{8}")) return Color.fromARGB(Integer.parseUnsignedInt(hex, 16));
        throw new IllegalArgumentException("Expected RGB or ARGB color: " + value);
    }

    public void spawn(Location location)
    {
        World world = location.getWorld();
        if (world == null || amount == 0) return;
        world.spawnParticle(particle, location, amount, 0, 0, 0, 0, data);
    }
}
