package dev.lone.pocketmobs;

import dev.lone.pocketmobs.utils.CustomConfigFile;
import dev.lone.pocketmobs.utils.Sched;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** Pending throws remain owned by the player until their inventory or a live drop accepts them. */
final class BallReturns
{
    // encoded is present only for entries recovered from a previous clean shutdown.
    private record Pending(UUID owner, ItemStack item, String encoded) {}
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    private final Main plugin = Main.inst;
    private final Path file = plugin.getDataFolder().toPath().resolve("pending-returns.yml");
    private boolean closed;

    BallReturns()
    {
        if (!Files.exists(file)) return;
        try
        {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(file.toFile());
            for (String id : yaml.getKeys(false))
            {
                UUID owner = UUID.fromString(yaml.getString(id + ".owner"));
                String encoded = yaml.getString(id + ".item");
                ItemStack item = ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded));
                if (item.isEmpty() || item.getAmount() != 1) throw new IllegalArgumentException("Invalid return " + id);
                pending.put(UUID.fromString(id), new Pending(owner, item, encoded));
            }
        }
        catch (IOException | InvalidConfigurationException | RuntimeException ex)
        {
            throw new IllegalStateException("Cannot read pending-returns.yml. Preserve the file for recovery.", ex);
        }
    }

    void defer(UUID owner, ItemStack item)
    {
        pending.put(UUID.randomUUID(), new Pending(owner, item, null));
    }

    void give(Player player, ItemStack item)
    {
        boolean local = Bukkit.isOwnedByCurrentRegion(player);
        if (local && deliver(player, item)) return;
        UUID id = UUID.randomUUID();
        pending.put(id, new Pending(player.getUniqueId(), item, null));
        // A remote delivery must run on the recipient's region. When storage and drops
        // are both blocked, allow time to free a slot, then retry on the next login.
        player.getScheduler().execute(plugin, () -> retry(player, id), null, local ? 100L : 1L);
    }

    void resume(Player player)
    {
        if (pending.isEmpty()) return;
        Sched.runAtEntity(player, () -> {
            boolean recovered = false;
            for (var entry : pending.entrySet())
                if (entry.getValue().owner().equals(player.getUniqueId()))
                    recovered |= retry(player, entry.getKey());
            if (recovered) Bukkit.getAsyncScheduler().runNow(plugin, task -> flush(false));
        }, null);
    }

    private boolean retry(Player player, UUID id)
    {
        // Attempts for this owner run on their entity thread. Removing a restored
        // record requires refreshing the old file. New deliveries never touch disk here.
        Pending entry = pending.get(id);
        if (entry == null || !deliver(player, entry.item())) return false;
        pending.remove(id, entry);
        return entry.encoded() != null;
    }

    private boolean deliver(Player player, ItemStack item)
    {
        if (!player.isOnline() || player.isDead()) return false;
        try
        {
            if (player.getInventory().addItem(item.clone()).isEmpty()) return true;
            return drop(player.getLocation(), item, player.getUniqueId(), false);
        }
        catch (RuntimeException ex)
        {
            plugin.getLogger().log(Level.WARNING, "Could not return a ball to " + player.getUniqueId(), ex);
            return false;
        }
    }

    static boolean drop(Location location, ItemStack stack, UUID owner, boolean glowing)
    {
        if (!location.isWorldLoaded() || !Bukkit.isOwnedByCurrentRegion(location) || !location.isChunkLoaded()
                || location.getY() < location.getWorld().getMinHeight()
                || location.getY() >= location.getWorld().getMaxHeight()) return false;
        Item drop = location.getWorld().dropItem(location, stack, item -> {
            item.setPickupDelay(0);
            if (owner != null) item.setOwner(owner);
            item.setGlowing(glowing);
        });
        return drop.isValid();
    }

    void close()
    {
        flush(true);
    }

    private synchronized void flush(boolean shutdown)
    {
        if (closed) return;
        closed = shutdown;
        try
        {
            YamlConfiguration yaml = new YamlConfiguration();
            pending.forEach((id, entry) -> {
                String encoded = entry.encoded();
                if (encoded == null)
                {
                    if (!shutdown) return; // Never persist an in-progress scheduled return.
                    encoded = Base64.getEncoder().encodeToString(entry.item().serializeAsBytes());
                }
                yaml.set(id + ".owner", entry.owner().toString());
                yaml.set(id + ".item", encoded);
            });
            if (yaml.getKeys(false).isEmpty()) Files.deleteIfExists(file);
            else CustomConfigFile.saveAtomically(yaml, file);
        }
        catch (IOException | RuntimeException ex)
        {
            plugin.getLogger().log(Level.SEVERE, "Could not save pending ball returns", ex);
        }
    }
}
