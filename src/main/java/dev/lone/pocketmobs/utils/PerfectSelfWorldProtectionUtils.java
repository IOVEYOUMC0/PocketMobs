package dev.lone.pocketmobs.utils;

import org.bukkit.Location;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventException;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** PerfectSelfWorld checks the damage privilege and, for monster release, home membership. */
public final class PerfectSelfWorldProtectionUtils
{
    private static final ProtectionHook<Class<?>> HOMES = new ProtectionHook<>("PerfectSelfWorld",
            loader -> loader.loadClass("com.yxmax.perfectSelfWorld.util.NodeUtil"));

    private PerfectSelfWorldProtectionUtils() {}

    public static boolean enabled()
    {
        return HOMES.activePlugin() != null;
    }

    @SuppressWarnings("removal")
    public static boolean canInteract(Player player, Entity target)
    {
        Plugin homes = HOMES.activePlugin();
        if (homes == null) return true;
        try
        {
            // Ask only the home plugin. A synthetic attack must not trigger unrelated
            // combat listeners. No actual damage is dealt to the mob.
            EntityDamageByEntityEvent probe = new EntityDamageByEntityEvent(player, target,
                    EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                    DamageSource.builder(DamageType.PLAYER_ATTACK).withCausingEntity(player)
                            .withDirectEntity(player).withDamageLocation(target.getLocation()).build(),
                    1.0);
            for (RegisteredListener listener : probe.getHandlers().getRegisteredListeners())
                if (listener.getPlugin() == homes) listener.callEvent(probe);
            return !probe.isCancelled();
        }
        catch (EventException | RuntimeException | LinkageError ex)
        {
            HOMES.warn(ex);
            return false;
        }
    }

    public static boolean canReleaseMobType(Player player, EntityType type, Location target)
    {
        return !DominionProtectionUtils.isMonster(type) || canReleaseMonster(player, target);
    }

    public static boolean canReleaseMonster(Player player, Location target)
    {
        return HOMES.allows(node -> permits(node, player.getUniqueId(), target.getWorld().getName()));
    }

    static boolean permits(Class<?> node, UUID player, String worldName) throws ReflectiveOperationException
    {
        Object status = node.getField("statusManager").get(null);
        Map<?, ?> indexes = lookup(status, "worldIndexes");
        for (var entry : indexes.entrySet())
        {
            if (!(entry.getKey() instanceof UUID owner) || entry.getValue() == null) continue;
            for (var home : lookup(entry.getValue(), "worlds").entrySet())
            {
                if (!(home.getValue() instanceof Collection<?> worlds) || !worlds.contains(worldName)) continue;
                if (player.equals(owner)) return true;
                if (!(home.getKey() instanceof Number number)) return false;
                Object manager = node.getField("playerInfoManager").get(null);
                Object info = manager.getClass().getMethod("getWorldInfo", String.class, int.class)
                        .invoke(manager, owner.toString(), number.intValue());
                return info != null && Boolean.TRUE.equals(info.getClass().getMethod("isMember", String.class)
                        .invoke(info, player.toString()));
            }
        }
        return true; // Ordinary world, outside the home index.
    }

    private static Map<?, ?> lookup(Object source, String name) throws ReflectiveOperationException
    {
        Field field = source.getClass().getDeclaredField(name);
        if (!field.trySetAccessible()) throw new IllegalAccessException(name);
        if (field.get(source) instanceof Map<?, ?> map) return map;
        throw new IllegalStateException("Expected a map for " + name);
    }
}
