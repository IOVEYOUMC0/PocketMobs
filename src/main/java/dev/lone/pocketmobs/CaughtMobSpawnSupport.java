package dev.lone.pocketmobs;

import dev.lone.pocketmobs.storage.MobStore;
import dev.lone.pocketmobs.utils.PerfectSelfWorldProtectionUtils;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.ListBinaryTag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.util.Vector;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Paper's raw entity API stores DataVersion and applies the server's data converter on upgrade. */
@SuppressWarnings("deprecation")
final class CaughtMobSpawnSupport
{
    private static final String MARKER = "SpawnedWithPB";
    // Bukkit indexes metadata by UUID even after a mob leaves the world. Track
    // only our live releases so ordinary mob despawns don't need a metadata lookup.
    private static final Set<UUID> markedMobs = ConcurrentHashMap.newKeySet();

    private CaughtMobSpawnSupport() {}

    static void clearMarker(Mob mob)
    {
        if (!markedMobs.isEmpty() && markedMobs.remove(mob.getUniqueId()))
            mob.removeMetadata(MARKER, Main.inst);
    }

    static void clearIndex()
    {
        markedMobs.clear();
    }

    static int dataVersion()
    {
        return Bukkit.getUnsafe().getDataVersion();
    }

    static byte[] serialize(Mob mob)
    {
        // Default flags omit passengers and refuse players and non-persistent entities.
        return Bukkit.getUnsafe().serializeEntity(mob);
    }

    private static Entity deserialize(CaughtMob saved, Location target, boolean keepUuid, boolean checkHome) throws IOException
    {
        World world = target.getWorld();
        CompoundBinaryTag tag = saved.decoded;
        if (saved.data == null)
            tag = MobDataCodec.legacy(saved.legacySnbt, saved.type.getKey().toString(), dataVersion());
        if (tag == null) return null;

        ListBinaryTag pos = tag.getList("Pos");
        byte[] bytes = saved.data;
        if (checkHome || bytes == null || pos.size() != 3 || !Bukkit.isOwnedByCurrentRegion(world,
                (int) Math.floor(pos.getDouble(0)) >> 4, (int) Math.floor(pos.getDouble(2)) >> 4))
            bytes = MobDataCodec.encodeAt(tag, target.getX(), target.getY(), target.getZ());
        return Bukkit.getUnsafe().deserializeEntity(bytes, world, keepUuid, false);
    }

    static Entity spawn(CaughtMob saved, Location target)
    {
        return spawn(saved, target, null).mob();
    }

    record Result(Mob mob, boolean denied) {}
    private static final Result FAILED = new Result(null, false);
    private static final Result DENIED = new Result(null, true);

    static Result spawn(CaughtMob saved, Location target, Player player)
    {
        if (target == null || !target.isWorldLoaded() || !Bukkit.isOwnedByCurrentRegion(target)) return FAILED;
        World world = target.getWorld();
        if (target.getY() < world.getMinHeight() || target.getY() >= world.getMaxHeight()
                || !world.getWorldBorder().isInside(target) || !target.isChunkLoaded()) return FAILED;

        if (saved.record == null) return spawnAt(saved, target, player, world);
        try (MobStore.Claim claim = saved.record.claim())
        {
            Result result = spawnAt(saved, target, player, world);
            if (result.mob() != null)
            {
                // The world change is committed. Never restore a spent ball if cleanup fails.
                try { claim.commit(); }
                catch (IOException | RuntimeException ex)
                {
                    Main.inst.getLogger().warning("Released mob, but could not delete its spent .claim file ("
                            + ex.getClass().getSimpleName() + ").");
                }
            }
            return result;
        }
        catch (IOException | RuntimeException ex)
        {
            Main.inst.getLogger().warning("Mob record unavailable (" + ex.getClass().getSimpleName()
                    + "). Keeping the filled ball.");
            return FAILED;
        }
    }

    private static Result spawnAt(CaughtMob saved, Location target, Player player, World world)
    {
        try
        {
            Settings settings = Settings.get();
            boolean checkHome = player != null && PerfectSelfWorldProtectionUtils.enabled();
            Entity entity = deserialize(saved, target, settings.keepEntityUuid, checkHome);
            if (!(entity instanceof Mob mob) || mob.getType() != saved.type || !mob.getPassengers().isEmpty()
                    || !Double.isFinite(mob.getHealth()) || mob.getHealth() <= 0 || target.getY() + mob.getHeight() > world.getMaxHeight()
                    || mob.collidesAt(target)) return FAILED;

            if (settings.keepEntityUuid && Bukkit.getEntity(mob.getUniqueId()) != null) return FAILED;

            // When PerfectSelfWorld is active, the detached mob was decoded at the
            // destination so its permission listener sees the correct home before spawn.
            if (player != null && (!canRelease(player, world) || (checkHome
                    && (!PerfectSelfWorldProtectionUtils.canInteract(player, mob) || !canRelease(player, world)))))
                return DENIED;

            // Do all preparation before the single, cancellable spawn. A veto must leave
            // the original ball loaded. There is no second spawn or synchronous teleport.
            mob.setVelocity(new Vector(0, 0.1, 0));
            mob.setFallDistance(0);
            if (settings.restoreFullHealthOnRelease)
            {
                AttributeInstance max = mob.getAttribute(Attribute.MAX_HEALTH);
                if (max != null && max.getValue() > 0) mob.setHealth(max.getValue());
            }
            mob.setMetadata(MARKER, new FixedMetadataValue(Main.inst, true));
            markedMobs.add(mob.getUniqueId());
            boolean spawned = false;
            try
            {
                spawned = mob.spawnAt(target, CreatureSpawnEvent.SpawnReason.CUSTOM);
                return spawned ? new Result(mob, false) : FAILED;
            }
            finally
            {
                if (!spawned) clearMarker(mob);
            }
        }
        catch (RuntimeException | IOException ex)
        {
            // Parser errors can contain the entire SNBT. Do not print player data in logs.
            Main.inst.getLogger().warning("Could not restore " + saved.type + " (" + ex.getClass().getSimpleName()
                    + "). Keeping the filled ball.");
            return FAILED;
        }
    }

    private static boolean canRelease(Player player, World world)
    {
        return Bukkit.isOwnedByCurrentRegion(player) && player.isOnline() && !player.isDead()
                && player.getWorld() == world && player.hasPermission(Constants.Permissions.USER_RELEASE);
    }
}
