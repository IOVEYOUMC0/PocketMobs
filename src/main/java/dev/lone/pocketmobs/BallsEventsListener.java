package dev.lone.pocketmobs;

import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import dev.lone.pocketmobs.data.Ball;
import dev.lone.pocketmobs.data.BallEffectType;
import dev.lone.pocketmobs.utils.ActionBar;
import dev.lone.pocketmobs.utils.DominionProtectionUtils;
import dev.lone.pocketmobs.utils.PerfectSelfWorldProtectionUtils;
import dev.lone.pocketmobs.utils.PetProtection;
import dev.lone.pocketmobs.utils.ProtectionUtils;
import dev.lone.pocketmobs.utils.Sched;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public final class BallsEventsListener implements Listener
{
    private static final long MAX_FLIGHT_TICKS = 20 * 30;
    private record Flight(Player owner, Snowball projectile, ItemStack original, Ball.Contents contents) {}

    // Removing an entry claims the single ball. Hit, removal, timeout and quit may race on Folia.
    private final Map<UUID, Flight> flights = new ConcurrentHashMap<>();
    private final Map<UUID, Long> craftMessageCooldowns = new ConcurrentHashMap<>();
    private final BallReturns returns = new BallReturns();

    public BallsEventsListener()
    {
        for (Player player : Bukkit.getOnlinePlayers())
            returns.resume(player);
    }

    public void cleanupAll()
    {
        // By onDisable Folia may already have halted every region. Never touch
        // world entities here. The visual snowballs were marked non-persistent.
        flights.forEach((id, flight) -> {
            if (flights.remove(id, flight))
                returns.defer(flight.owner().getUniqueId(), flight.original());
        });
        returns.close();
        CaughtMobSpawnSupport.clearIndex();
        craftMessageCooldowns.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event)
    {
        returns.resume(event.getPlayer());
        migrateBallFormatting(event.getPlayer().getInventory());
        migrateBallFormatting(event.getPlayer().getEnderChest());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event)
    {
        migrateBallFormatting(event.getInventory());
    }

    private static void migrateBallFormatting(Inventory inventory)
    {
        for (int slot = 0; slot < inventory.getSize(); slot++)
        {
            ItemStack item = inventory.getItem(slot);
            if (Ball.removeItalicFormatting(item)) inventory.setItem(slot, item);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event)
    {
        if (!(event.getEntity() instanceof Player)) return;
        ItemStack item = event.getItem().getItemStack();
        if (Ball.removeItalicFormatting(item)) event.getItem().setItemStack(item);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBallPlace(BlockPlaceEvent event)
    {
        if (Ball.is(event.getItemInHand())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event)
    {
        returns.resume(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event)
    {
        Player player = event.getPlayer();
        craftMessageCooldowns.remove(player.getUniqueId());
        interrupt(player, null, true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event)
    {
        interrupt(event.getEntity(), event, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChangedWorld(PlayerChangedWorldEvent event)
    {
        interrupt(event.getPlayer(), null, false);
    }

    private void interrupt(Player player, PlayerDeathEvent death, boolean quitting)
    {
        flights.forEach((id, flight) -> {
            if (flight.owner() != player || !flights.remove(id, flight)) return;
            if (quitting) returns.defer(player.getUniqueId(), flight.original());
            else if (death != null && !death.getKeepInventory()) death.getDrops().add(flight.original());
            else returns.give(player, flight.original());
            Sched.runAtEntity(flight.projectile(), flight.projectile()::remove, null);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRemoved(EntityRemoveFromWorldEvent event)
    {
        Entity entity = event.getEntity();
        if (entity instanceof Mob mob)
        {
            CaughtMobSpawnSupport.clearMarker(mob);
            return;
        }
        if (flights.isEmpty() || !(entity instanceof Snowball snowball)) return;
        Flight flight = flights.remove(snowball.getUniqueId());
        if (flight != null) returns.give(flight.owner(), flight.original());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event)
    {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (!Ball.is(item)) return;
        // An air click may have useInteractedBlock=DENY by default. Respect the independent item result.
        boolean denied = event.useItemInHand() == Event.Result.DENY;
        event.setCancelled(true);
        if (!denied && event.getHand() == EquipmentSlot.HAND) launch(event.getPlayer(), item);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event)
    {
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItem(event.getHand());
        if (!Ball.is(item) || !Ball.hasMob(item)) return;
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) launch(player, item);
    }

    private void launch(Player player, ItemStack stack)
    {
        Settings settings = Settings.get();
        boolean release = Ball.hasMob(stack);
        String permission = release ? Constants.Permissions.USER_RELEASE : Constants.Permissions.USER_CATCH;
        boolean allowedWorld = settings.allows(player.getWorld().getName());
        if (!allowedWorld || !player.hasPermission(permission))
        {
            String error = !allowedWorld ? "world-not-allowed"
                    : release ? "cant-release-here" : "cant-catch-here";
            ActionBar.send(player, settings.lang.getColored(error));
            return;
        }

        int slot = player.getInventory().getHeldItemSlot();
        ItemStack original = stack.asOne();
        Ball.Contents contents = Ball.resolve(original);
        Ball ball = contents == null ? null : settings.balls.byKey(contents.name());
        if (ball == null || (!release && contents.usages() == 0))
        {
            String error = contents == null ? "server-ball-unavailable"
                    : ball == null ? "unknown-ball-type" : "no-usages-left";
            ActionBar.send(player, settings.lang.getColored(error));
            return;
        }
        // The projectile carries the inexpensive visual template only. The full mob stays server-side.
        Snowball projectile = player.launchProjectile(Snowball.class, null, snowball -> {
            snowball.setItem(ball.getProjectileModel());
            snowball.setPersistent(false);
        });
        if (projectile == null || !projectile.isValid()) return; // launch was cancelled

        // A launch listener may have changed the active slot or item. Consume only a matching live stack.
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!player.isOnline() || player.isDead() || player.getInventory().getHeldItemSlot() != slot
                || hand.isEmpty() || !hand.isSimilar(original))
        {
            projectile.remove();
            return;
        }
        player.getInventory().setItemInMainHand(hand.getAmount() == 1 ? null : hand.asQuantity(hand.getAmount() - 1));
        UUID id = projectile.getUniqueId();
        Flight flight = new Flight(player, projectile, original, contents);
        flights.put(id, flight);
        // The entity scheduler is retired with the projectile. No periodic map scan or cross-region reads.
        if (!projectile.getScheduler().execute(Main.inst, () -> {
            if (!flights.remove(id, flight)) return;
            projectile.remove();
            returns.give(player, original);
        }, null, MAX_FLIGHT_TICKS) && flights.remove(id, flight))
            returns.give(player, original);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event)
    {
        if (event.getDamager() instanceof Snowball snowball && flights.containsKey(snowball.getUniqueId()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onHit(ProjectileHitEvent event)
    {
        if (flights.isEmpty() || !(event.getEntity() instanceof Snowball snowball)) return;
        Flight flight = flights.remove(snowball.getUniqueId());
        if (flight == null) return;
        boolean denied = event.isCancelled();
        event.setCancelled(true);
        Location hit = snowball.getLocation();
        snowball.remove();

        Player player = flight.owner();
        ItemStack original = flight.original();
        if (denied || !Bukkit.isOwnedByCurrentRegion(player) || !player.isOnline() || player.isDead()
                || player.getWorld() != hit.getWorld())
        {
            returns.give(player, original);
            return;
        }
        Settings settings = Settings.get();
        Ball ball = settings.balls.byKey(flight.contents().name());
        boolean release = Ball.hasMob(original);
        if (!settings.allows(hit.getWorld().getName()) || ball == null
                || !player.hasPermission(release ? Constants.Permissions.USER_RELEASE : Constants.Permissions.USER_CATCH))
        {
            returns.give(player, original);
            return;
        }

        // Keep the original as the recovery item until a mutation has actually committed.
        ItemStack result = original;
        boolean give = true;
        BallEffectType effect = null;
        String message = null;
        try
        {
            Entity target = event.getHitEntity();
            if (target != null && !Bukkit.isOwnedByCurrentRegion(target)) return;
            if (target != null) hit = target.getLocation();
            if (release)
            {
                if (event.getHitBlock() != null)
                {
                    BlockFace face = event.getHitBlockFace();
                    hit = event.getHitBlock().getLocation().add(0.5, 0, 0.5)
                            .add((face == null ? BlockFace.UP : face).getDirection());
                }
                if (!Bukkit.isOwnedByCurrentRegion(hit) || !ProtectionUtils.canReleaseMob(player, hit.clone())
                        || !Bukkit.isOwnedByCurrentRegion(player) || !player.isOnline() || player.isDead()
                        || player.getWorld() != hit.getWorld())
                {
                    message = "cant-release-here";
                    return;
                }
                CaughtMob saved = flight.contents().mob();
                if (saved == null)
                {
                    effect = BallEffectType.NOT_SPAWNED;
                    message = "failed-to-spawn-mob";
                    return;
                }
                if (!DominionProtectionUtils.canReleaseMob(player, saved.type, hit.clone())
                        || !PerfectSelfWorldProtectionUtils.canReleaseMobType(player, saved.type, hit))
                {
                    message = "cant-release-here";
                    return;
                }
                ItemStack empty = flight.contents().emptyAfterRelease();
                CaughtMobSpawnSupport.Result spawn = CaughtMobSpawnSupport.spawn(saved, hit, player);
                if (spawn.denied())
                {
                    message = "cant-release-here";
                    return;
                }
                if (spawn.mob() == null)
                {
                    effect = BallEffectType.NOT_SPAWNED;
                    message = "failed-to-spawn-mob";
                    return;
                }
                result = empty;
                give = settings.returnToInvFree;
                effect = BallEffectType.FREE;
                return;
            }

            if (ball.depleted(original))
            {
                message = "no-usages-left";
                return;
            }
            if (target != null)
            {
                message = catchRejection(settings, ball, target, player);
                if (message != null) return;
            }

            ItemStack candidate = original.clone();
            if (target == null || !ball.rollDice())
            {
                if (target != null || settings.reduceUsagesOnMiss) Ball.reduceUsages(candidate, 1);
                result = ball.depleted(candidate) ? null : candidate;
                give = target != null || settings.returnToInvCatch;
                effect = BallEffectType.MISSED;
                message = result == null ? "no-usages-left" : target == null ? "missed-catch" : "failed-to-catch";
                return;
            }

            ItemStack filled = Ball.catchMob(candidate, target, true);
            if (filled == null)
            {
                message = "catch-error-retry";
                return;
            }
            // Never dismount a rider, eject passengers or remove the target on a denied/failed attempt.
            try
            {
                target.remove();
            }
            finally
            {
                if (target.isValid()) Ball.discardUnissued(filled);
                else result = filled;
            }
            if (result == original)
            {
                message = "catch-error-retry";
                return;
            }
            give = settings.returnToInvCatch;
            effect = BallEffectType.CATCH;
            message = "caugth-successfully";
        }
        catch (RuntimeException ex)
        {
            Main.inst.getLogger().log(Level.WARNING, "Ball operation failed. Returning the ball.", ex);
            message = release ? "failed-to-spawn-mob" : "catch-error-retry";
        }
        finally
        {
            if (result != null)
            {
                if (give) returns.give(player, result);
                else dropOrReturn(player, result, hit, effect == BallEffectType.CATCH);
            }
            if (message != null) ActionBar.send(player, settings.lang.getColored(message));
            if (effect != null) ball.playEffect(effect, hit);
        }
    }

    private void dropOrReturn(Player player, ItemStack stack, Location location, boolean glowing)
    {
        try
        {
            if (BallReturns.drop(location, stack, null, glowing)) return;
        }
        catch (RuntimeException ex)
        {
            Main.inst.getLogger().log(Level.WARNING, "Ball drop failed. Returning it to the owner.", ex);
        }
        returns.give(player, stack);
    }

    private static boolean canStore(Mob mob)
    {
        return mob.isValid() && !mob.isDead() && mob.isPersistent() && mob.hasAI()
                && !mob.isInvulnerable() && !mob.isInvisible();
    }

    private String catchRejection(Settings settings, Ball ball, Entity target, Player player)
    {
        if (CaughtMob.isBoss(target.getType())) return "boss-entity-not-catchable";
        if (!(target instanceof Mob mob) || !ball.isCatchableMob(target) || !canStore(mob))
            return "cant-catch-with-this-ball";
        String rejection = PetProtection.rejection(settings, player, mob);
        if (rejection != null) return rejection;
        Location checked = mob.getLocation();
        if (!ProtectionUtils.canCatchMob(player, mob, checked.clone())) return "cant-catch-here";
        if (!stillAtTarget(player, mob, checked)) return "catch-error-retry";
        if (!DominionProtectionUtils.canCatchMob(player, mob, checked.clone())) return "cant-catch-other-dominion";
        if (!stillAtTarget(player, mob, checked)) return "catch-error-retry";
        if (!PerfectSelfWorldProtectionUtils.canInteract(player, mob)) return "cant-catch-here";
        if (!stillAtTarget(player, mob, checked)) return "catch-error-retry";
        // A listener may have changed the mob's owner or attached a leash.
        return settings.blockOtherPlayersPets && PetProtection.belongsToOther(player, mob)
                ? "cant-catch-tamed-pet" : null;
    }

    private static boolean stillAtTarget(Player player, Mob mob, Location checked)
    {
        if (!Bukkit.isOwnedByCurrentRegion(mob) || !canStore(mob) || !Bukkit.isOwnedByCurrentRegion(player)
                || !player.isOnline() || player.isDead() || player.getWorld() != checked.getWorld()
                || mob.getWorld() != checked.getWorld() || !mob.getLocation().getBlock().equals(checked.getBlock()))
            return false;
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareCraft(PrepareItemCraftEvent event)
    {
        if (!(event.getView().getPlayer() instanceof Player player)) return;
        if (event.getRecipe() == null || !Ball.is(event.getRecipe().getResult())) return;
        if (!mayCraft(player, event.getRecipe().getResult()))
        {
            event.getInventory().setResult(null);
            long now = System.currentTimeMillis();
            if (now - craftMessageCooldowns.getOrDefault(player.getUniqueId(), 0L) >= 1000L)
            {
                craftMessageCooldowns.put(player.getUniqueId(), now);
                ActionBar.send(player, Settings.get().lang.getColored("no-craft-permission"));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event)
    {
        ItemStack result = event.getRecipe().getResult();
        if (Ball.is(result) && event.getWhoClicked() instanceof Player player && !mayCraft(player, result))
            event.setCancelled(true);
        for (ItemStack ingredient : event.getInventory().getMatrix())
            if (Ball.hasMob(ingredient)) event.setCancelled(true);
    }

    private boolean mayCraft(Player player, ItemStack result)
    {
        Settings settings = Settings.get();
        Ball ball = settings.balls.byItemStack(result);
        return ball != null && ball.recipe != null && settings.allows(player.getWorld().getName())
                && player.hasPermission(Constants.Permissions.USER_CRAFT + "." + ball.name);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event)
    {
        if (Ball.is(event.getResult()) && !Settings.get().allows(event.getBlock().getWorld().getName()))
            event.setCancelled(true);
        if (event.getBlock().getState(false) instanceof Container container)
            for (ItemStack ingredient : container.getInventory().getStorageContents())
                if (Ball.hasMob(ingredient)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event)
    {
        if (!Settings.get().dropperSpawnMob || !Ball.is(event.getItem()) || !Ball.hasMob(event.getItem())) return;
        Block block = event.getBlock();
        Material source = block.getType();
        if (source != Material.DROPPER && source != Material.DISPENSER) return;
        if (!Settings.get().allows(block.getWorld().getName())) return;

        ItemStack original = event.getItem().asOne();
        event.setCancelled(true);
        // Vanilla writes the split stack back after this event. Work on the live inventory next tick.
        Sched.runAtRegion(block.getLocation(), () -> dispense(block, source, original));
    }

    private void dispense(Block block, Material source, ItemStack original)
    {
        Settings settings = Settings.get();
        if (!settings.dropperSpawnMob || !settings.allows(block.getWorld().getName()) || block.getType() != source) return;
        Ball.Contents contents = Ball.resolve(original);
        Ball ball = contents == null ? null : settings.balls.byKey(contents.name());
        if (ball == null) return;
        Location target = block.getLocation().add(0.5, 1, 0.5);
        if (!ProtectionUtils.canDispenseMob(block, target.clone()) || block.getType() != source
                || !(block.getState(false) instanceof Container container)) return;

        CaughtMob saved = contents.mob();
        if (saved == null) return;
        ItemStack empty = contents.emptyAfterRelease();
        Inventory inventory = container.getInventory();
        if (!inventory.removeItem(original.clone()).isEmpty()) return;

        boolean released = false;
        try
        {
            released = saved.spawnEntity(target) != null;
        }
        finally
        {
            if (!released) restoreToContainer(inventory, original, target);
            else if (empty != null && !BallReturns.drop(target, empty, null, false))
                restoreToContainer(inventory, empty, target);
        }
        ball.playEffect(released ? BallEffectType.FREE : BallEffectType.NOT_SPAWNED, target);
    }

    private void restoreToContainer(Inventory inventory, ItemStack stack, Location target)
    {
        for (ItemStack overflow : inventory.addItem(stack.clone()).values())
            if (!BallReturns.drop(target, overflow, null, false))
                Main.inst.getLogger().severe("Could not return a dispensed ball at " + target);
    }
}
