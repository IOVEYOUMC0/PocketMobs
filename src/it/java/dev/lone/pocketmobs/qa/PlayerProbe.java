package dev.lone.pocketmobs.qa;

import dev.lone.pocketmobs.Main;
import dev.lone.pocketmobs.Settings;
import dev.lone.pocketmobs.data.Ball;
import dev.lone.pocketmobs.utils.ProtectionUtils.MobCatchEvent;
import dev.lone.pocketmobs.utils.ProtectionUtils.MobReleaseEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;
import java.util.Queue;
import java.util.logging.Level;

import static dev.lone.pocketmobs.qa.PocketMobsProbe.referenceId;

/** A loopback client sends the actual use-item packets. Server-side menu events use that player's view. */
final class PlayerProbe implements Listener {
    private final JavaPlugin plugin;
    private final Queue<Runnable> steps = new ArrayDeque<>();
    private Player player;
    private Pig pig;
    private Wolf wolf;
    private Location pos;
    private Ball qa;
    private int checks;
    private int launches;
    private int interactions;
    private boolean denyLaunch;
    private boolean denyCapture;
    private boolean denyRelease;
    private ItemStack filled;
    private Snowball lastProjectile;
    private boolean freeze;
    private boolean denyHit;
    private boolean denyDrops;
    private boolean removeTarget;
    private boolean checkHeadModel;
    private boolean dirtyModel;
    private boolean revokeOnLaunch;
    private boolean switchOnLaunch;
    private PermissionAttachment denyPermission;
    private long nextDelay;
    private int expectedInteractions;
    private volatile boolean reloading;

    PlayerProbe(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        player = event.getPlayer();
        pos = new Location(player.getWorld(), 8.5, 90, 8.5, 0, 0);
        player.setGravity(false);
        player.teleportAsync(pos).thenAccept(success -> {
            if (success) player.getScheduler().execute(plugin, this::start, null, 12);
            else fail(new AssertionError("QA player teleport failed"));
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void track(PlayerInteractEvent event) {
        if (Ball.is(event.getItem())) {
            interactions++;
            plugin.getLogger().info("PM_CLICK " + event.getAction() + " use=" + event.useItemInHand());
        }
    }

    @EventHandler
    public void launch(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof Snowball snowball) {
            launches++;
            lastProjectile = snowball;
            if (freeze) {
                snowball.setGravity(false);
                snowball.setVelocity(new Vector());
            }
            if (checkHeadModel) {
                ItemStack model = snowball.getItem();
                dirtyModel |= model.getType() != Material.PLAYER_HEAD || Ball.is(model) || Ball.hasMob(model)
                        || model.getItemMeta().hasLore();
            }
            if (revokeOnLaunch) denyPermission = player.addAttachment(plugin, "pocketmob.user.catch", false);
            if (switchOnLaunch) player.getInventory().setHeldItemSlot(1);
            if (denyLaunch) event.setCancelled(true);
            plugin.getLogger().info("PM_LAUNCH " + launches + " item=" + snowball.getItem().getType());
        }
    }

    @EventHandler
    public void protect(MobCatchEvent event) {
        if (denyCapture) event.setCancelled(true);
        if (removeTarget) event.getTarget().remove();
    }

    @EventHandler
    public void veto(ProjectileHitEvent event) {
        if (denyHit) event.setCancelled(true);
    }

    @EventHandler
    public void drop(ItemSpawnEvent event) {
        if (denyDrops) event.setCancelled(true);
    }

    @EventHandler
    public void protect(MobReleaseEvent event) {
        if (denyRelease) event.setCancelled(true);
    }

    private void start() {
        try {
            String phase = System.getProperty("pocketmobs.restart");
            if (phase != null) {
                restartChecks(phase);
                return;
            }
            player.getInventory().clear();
            player.getInventory().setHeldItemSlot(0);
            qa = Settings.get().balls.byKey("qa");
            check(Main.economy != null && qa.buyAmount == 5, "fixture economy");
            check(player.getLocation().distance(pos) < 0.3, "test position");
            arena(true);
            pos.getWorld().getNearbyEntitiesByType(org.bukkit.entity.Item.class, pos, 10)
                    .forEach(org.bukkit.entity.Item::remove);
            for (Pig stale : pos.getWorld().getNearbyEntitiesByType(Pig.class, pos, 10)) stale.remove();
            pig = pos.getWorld().spawn(pos.clone().add(0, 1, 4), Pig.class);
            pig.setGravity(false);
            pig.customName(Component.text("ProbePig"));
            pig.setAware(false);
            player.getInventory().setItemInMainHand(qa.getItemStack());

            steps.add(() -> {
                denyLaunch = true;
                use();
            });
            steps.add(() -> {
                check(interactions == 1 && launches == 1, "real right click and launch");
                check(held().equals(qa.getItemStack()), "cancelled launch keeps ball");
                denyLaunch = false;
                denyCapture = true;
                use();
            });
            steps.add(() -> {
                check(held().equals(qa.getItemStack()) && pig.isValid(), "capture veto returns ball");
                denyCapture = false;
                use();
            });
            steps.add(() -> {
                check(!pig.isValid() && Ball.hasMob(held()), "throw captured pig and delivered ball");
                filled = held().clone();
                check(referenceId(filled, "ProbePig") != null && Ball.getStoredMobType(filled) == EntityType.PIG,
                        "player sees only a UUID and static appearance");
                check(Ball.getUsages(filled) == -1, "unlimited ball did not lose uses");
                denyRelease = true;
                use();
            });
            steps.add(() -> {
                check(held().equals(filled), "release veto preserves full item");
                check(referenceId(filled, "ProbePig").equals(referenceId(held(), "ProbePig"))
                        && Ball.getStoredMob(held()) != null, "veto retains the live reference");
                denyRelease = false;
                use();
            });
            steps.add(() -> {
                check(held().equals(qa.getItemStack()), "release returns empty ball");
                var pigs = pos.getWorld().getNearbyEntitiesByType(Pig.class, pos, 10);
                check(pigs.size() == 1, "one released pig");
                check(pigs.stream().allMatch(target -> target.customName() != null
                        && target.customName().toString().contains("ProbePig")), "referenced pig name restored");
                pigs.forEach(Pig::remove);
                check(Ball.getStoredMob(filled) == null && Ball.freeMob(filled, pos.clone().add(0, 1, 4)) == null,
                        "a copy cannot release the captured pig twice");
                plugin.getLogger().info("PM_STORAGE_PLAYER_OK reference=" + referenceId(filled, "ProbePig"));
                use();
            });
            steps.add(() -> {
                check(held().equals(qa.getItemStack()), "miss returned unlimited ball to inventory");
                var drops = pos.getWorld().getNearbyEntitiesByType(org.bukkit.entity.Item.class, pos, 10).stream()
                        .filter(it -> it.getItemStack().isSimilar(qa.getItemStack())).toList();
                check(drops.isEmpty(), "no duplicate after inventory return");
                player.getInventory().clear();
                plugin.getLogger().info("PM_GIVE_ITEM");
            });
            steps.add(() -> {
                check(held().getAmount() == 64 && "farm_ball".equals(Ball.getName(held())), "give command delivery");
                player.getInventory().clear();
                showList();
            });
            addShopSteps();
            addReturnSteps();
            addReloadSteps();
            if (Boolean.getBoolean("pocketmobs.extended")) addGroundSteps();
            steps.add(() -> {
                player.getInventory().clear();
                player.setGravity(true);
                plugin.getLogger().info("PM_PROBE_PASS player checks=" + checks + " throws=" + launches);
            });
            runNext();
        } catch (Throwable t) {
            fail(t);
        }
    }

    private void addShopSteps() {
        steps.add(() -> {
            check(Ball.is(top().getItem(10)), "selectable QA item");
            click(54);
            click(10, ClickType.SHIFT_LEFT);
            click(10);
        });
        steps.add(() -> {
            check(top().getItem(49).getType() == Material.EMERALD, "buy icon");
            click(49);
        });
        steps.add(() -> {
            check(top().getItem(21).getType() == Material.GREEN_STAINED_GLASS_PANE, "confirm icon");
            click(21);
            click(21);
        });
        steps.add(() -> {
            check(balance() == 90, "only one debit on repeated confirmation");
            check(held().isSimilar(qa.getItemStack()) && held().getAmount() == 5, "purchase delivered exactly once");
            for (int i = 0; i < 36; i++) player.getInventory().setItem(i, new ItemStack(Material.STONE, 64));
            showList();
        });
        addPurchase();
        steps.add(() -> {
            check(balance() == 90, "full storage never charged");
            player.getInventory().clear();
            showList();
        });
        addPurchase();
        steps.add(() -> {
            check(balance() == 90 && held().getType() == Material.STONE, "refund after provider filled storage");
            player.getInventory().clear();
            showList();
        });
        steps.add(() -> {
            int farmSlot = top().first(Settings.get().balls.byKey("farm_ball").getItemStack());
            check(farmSlot >= 0, "farm ball in recipe menu");
            click(farmSlot);
        });
        steps.add(() -> {
            check(top().getItem(10) == null && top().getItem(11).getType() == Material.WHEAT
                    && top().getItem(20).getType() == Material.EGG, "recipe layout");
            player.closeInventory();
            check(launches == 6, "initial player throw count");
        });
    }

    private void addReturnSteps() {
        steps.add(() -> {
            player.getInventory().clear();
            player.getInventory().setItemInMainHand(qa.getItemStack());
            denyPermission = player.addAttachment(plugin, "pocketmob.user.catch", false);
            use();
        });
        steps.add(() -> {
            check(launches == 6 && held().equals(qa.getItemStack()), "catch permission enforced");
            player.removeAttachment(denyPermission);
            denyHit = true;
            use();
        });
        steps.add(() -> {
            check(launches == 7 && held().equals(qa.getItemStack()), "projectile hit veto");
            denyHit = false;
            freeze = true;
            use();
        });
        steps.add(() -> {
            check(held().isEmpty() && lastProjectile.isValid(), "ball in flight");
            lastProjectile.remove();
        });
        steps.add(() -> {
            check(held().equals(qa.getItemStack()), "removed projectile refunded once");
            use();
        });
        steps.add(() -> {
            check(held().isEmpty() && lastProjectile.isValid(), "second interruption");
            for (int i = 0; i < 36; i++) player.getInventory().setItem(i, new ItemStack(Material.STONE, 64));
            denyDrops = true;
            lastProjectile.remove();
            freeze = false;
        });
        steps.add(() -> {
            check(held().getType() == Material.STONE, "full storage not overwritten");
            denyDrops = false;
            player.getInventory().clear();
            nextDelay = 104;
        });
        steps.add(() -> {
            check(held().equals(qa.getItemStack()), "retry after drop cancelled and slot freed");
            spawnTarget();
            removeTarget = true;
            use();
        });
        steps.add(() -> {
            check(!pig.isValid() && held().equals(qa.getItemStack()), "target removed by protection plugin");
            removeTarget = false;
            spawnTarget();
            player.getInventory().setItemInMainHand(Settings.get().balls.byKey("never").getItemStack());
            use();
        });
        steps.add(() -> {
            check(pig.isValid() && Ball.getUsages(held()) == 1 && !Ball.hasMob(held()), "zero chance costs one use");
            player.getInventory().setItemInMainHand(Settings.get().balls.byKey("single_use").getItemStack());
            use();
        });
        steps.add(() -> {
            check(!pig.isValid() && Ball.hasMob(held()) && Ball.getUsages(held()) == 0, "last use still stores mob");
            filled = held().clone();
            denyPermission = player.addAttachment(plugin, "pocketmob.user.release", false);
            use();
        });
        steps.add(() -> {
            check(held().equals(filled) && launches == 12, "release permission enforced");
            player.removeAttachment(denyPermission);
            use();
        });
        steps.add(() -> {
            var released = pos.getWorld().getNearbyEntitiesByType(Pig.class, pos, 10);
            check(released.size() == 1 && held().isEmpty(), "last release succeeds and consumes ball");
            released.forEach(Pig::remove);
            check(launches == 13 && interactions == 15, "all interactions accounted for");
            wolf = pos.getWorld().spawn(pos.clone().add(0, 1, 4), Wolf.class);
            wolf.setOwner(Bukkit.getOfflinePlayer(new java.util.UUID(42, 43)));
            wolf.setGravity(false);
            wolf.setAware(false);
            player.getInventory().setItemInMainHand(qa.getItemStack());
            use();
        });
        steps.add(() -> {
            check(wolf.isValid() && held().equals(qa.getItemStack()), "foreign pet protected and ball refunded");
            wolf.setOwner(player);
            use();
        });
        steps.add(() -> {
            check(!wolf.isValid() && Ball.hasMob(held())
                    && Ball.getStoredMobType(held()) == org.bukkit.entity.EntityType.WOLF, "own wolf captured");
            player.getInventory().clear();
            plugin.getLogger().info("PM_PET_OK");
            arena(false);
            showList();
        });
    }

    private void addReloadSteps() {
        steps.add(() -> click(10));
        steps.add(() -> click(49));
        steps.add(() -> {
            check(top().getItem(21).getType() == Material.GREEN_STAINED_GLASS_PANE, "confirmation before reload");
            reloading = true;
            Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
                try {
                    var file = Main.inst.getDataFolder().toPath().resolve("config.yml");
                    String original = Files.readString(file);
                    try {
                        var config = new YamlConfiguration();
                        config.load(file.toFile());
                        config.set("storage.mode", "server");
                        config.set("world-filter.whitelist.worlds", java.util.List.of("other_world"));
                        config.save(file.toFile());
                        Main.inst.reloadSettings();
                    } finally {
                        Files.writeString(file, original);
                    }
                } catch (Throwable t) {
                    fail(t);
                } finally {
                    reloading = false;
                }
            });
        });
        steps.add(() -> {
            check(!Settings.get().allows(player.getWorld().getName()), "new whitelist published");
            click(21);
        });
        steps.add(() -> {
            check(balance() == 90 && held().isEmpty(), "stale confirmation rejected");
            player.getInventory().setItemInMainHand(Settings.get().balls.byKey("farm_ball").getItemStack());
            use();
        });
        steps.add(() -> {
            check(launches == 15 && interactions == 18 && Ball.is(held()), "blocked world kept ball");
            player.getInventory().clear();
        });
    }

    private void arena(boolean active) {
        for (int z = 7; z <= 15; z++)
            for (int x = 7; x <= 9; x++)
                for (int y = 89; y <= 93; y++)
                    pos.getWorld().getBlockAt(x, y, z).setType(active && (y == 89 || z == 15) ? Material.STONE : Material.AIR);
    }

    private ItemStack collectDrop(boolean filledBall, int uses) {
        var drops = pos.getWorld().getNearbyEntitiesByType(Item.class, pos, 10).stream()
                .filter(item -> Ball.is(item.getItemStack())).toList();
        check(drops.size() == 1, "exactly one dropped ball, got " + drops.size());
        Item item = drops.getFirst();
        ItemStack stack = item.getItemStack().clone();
        check(stack.getAmount() == 1 && Ball.hasMob(stack) == filledBall && Ball.getUsages(stack) == uses
                && item.isGlowing() == filledBall && item.getPickupDelay() == 0, "ground ball state");
        item.remove();
        return stack;
    }

    private void addGroundSteps() {
        // Test both ground return settings. Eliminate random failure for this phase only.
        steps.add(() -> {
            reloading = true;
            Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
                try {
                    var file = Main.inst.getDataFolder().toPath().resolve("balls.yml");
                    var settingsFile = file.resolveSibling("config.yml");
                    String original = Files.readString(file);
                    String originalSettings = Files.readString(settingsFile);
                    try {
                        var balls = new YamlConfiguration();
                        balls.load(file.toFile());
                        balls.set("balls.farm_ball.catch-success", 100);
                        balls.save(file.toFile());
                        var settings = new YamlConfiguration();
                        settings.loadFromString(originalSettings);
                        settings.set("storage.mode", "server");
                        settings.set("logic.ball-behaviour.return-to-inventory.on-catch-mob", false);
                        settings.set("logic.ball-behaviour.return-to-inventory.on-free-mob", false);
                        settings.save(settingsFile.toFile());
                        Main.inst.reloadSettings();
                    } finally {
                        Files.writeString(file, original);
                        Files.writeString(settingsFile, originalSettings);
                    }
                } catch (Throwable t) {
                    fail(t);
                } finally {
                    reloading = false;
                }
            });
        });
        steps.add(() -> {
            check(!Settings.get().returnToInvCatch && !Settings.get().returnToInvFree, "configured ground route");
            arena(true);
            spawnTarget();
            pig.customName(Component.text("GroundPig"));
            qa = Settings.get().balls.byKey("farm_ball");
            player.getInventory().setItemInMainHand(qa.getItemStack().asQuantity(3));
            checkHeadModel = true;
            use();
        });
        steps.add(() -> {
            check(!pig.isValid() && held().equals(qa.getItemStack().asQuantity(2)), "stack spent one ball");
            player.getInventory().setItem(1, held().clone());
            filled = collectDrop(true, 3);
            check(referenceId(filled, "GroundPig") != null, "ground drop hides the pig behind a UUID");
            player.getInventory().setItemInMainHand(filled.clone());
            denyDrops = true;
            use();
        });
        steps.add(() -> {
            denyDrops = false;
            var pigs = pos.getWorld().getNearbyEntitiesByType(Pig.class, pos, 10);
            check(pigs.size() == 1 && Ball.is(held()) && !Ball.hasMob(held()) && Ball.getUsages(held()) == 3,
                    "empty ball refunded on cancelled drop");
            check(Ball.getStoredMob(filled) == null && pigs.stream().allMatch(target -> target.customName() != null
                    && target.customName().toString().contains("GroundPig")), "ground reference consumed once");
            pigs.forEach(Pig::remove);
            spawnTarget();
            pig.customName(Component.text("GroundPig"));
            use();
        });
        steps.add(() -> {
            check(held().isEmpty() && !pig.isValid(), "second capture went to ground");
            ItemStack next = collectDrop(true, 2);
            check(referenceId(next, "GroundPig") != null && !next.equals(filled), "new ground capture has a fresh UUID");
            player.getInventory().setItemInMainHand(next);
            use();
        });
        steps.add(() -> {
            var pigs = pos.getWorld().getNearbyEntitiesByType(Pig.class, pos, 10);
            check(held().isEmpty() && pigs.size() == 1, "ordinary release to ground");
            pigs.forEach(Pig::remove);
            player.getInventory().setItemInMainHand(collectDrop(false, 2));
            use();
        });
        steps.add(() -> {
            check(held().isEmpty(), "ordinary miss went to ground");
            player.getInventory().setItemInMainHand(collectDrop(false, 1));
            spawnTarget();
            revokeOnLaunch = true;
            use();
        });
        steps.add(() -> {
            check(pig.isValid() && Ball.getUsages(held()) == 1 && !Ball.hasMob(held()), "permission revoked mid-flight");
            player.removeAttachment(denyPermission);
            revokeOnLaunch = false;
            switchOnLaunch = true;
            use();
        });
        steps.add(() -> {
            check(player.getInventory().getHeldItemSlot() == 1 && held().equals(qa.getItemStack().asQuantity(2)),
                    "slot change did not consume replacement");
            player.getInventory().setHeldItemSlot(0);
            check(!lastProjectile.isValid() && Ball.getUsages(held()) == 1 && pig.isValid(), "slot change aborted launch");
            switchOnLaunch = false;
            pig.remove();
            freeze = true;
            use();
        });
        steps.add(() -> {
            check(held().isEmpty() && lastProjectile.isValid(), "timeout setup");
            nextDelay = 605;
        });
        steps.add(() -> {
            check(!lastProjectile.isValid() && Ball.is(held()) && Ball.getUsages(held()) == 1, "timeout returned ball");
            int total = Arrays.stream(player.getInventory().getStorageContents())
                    .filter(Ball::is).mapToInt(ItemStack::getAmount).sum();
            check(total == 3 && interactions == 26 && launches == 23 && !dirtyModel,
                    "ground flow preserved count and used visual heads only");
            arena(false);
            plugin.getLogger().info("PM_GROUND_OK");
        });
    }

    private void spawnTarget() {
        pig = pos.getWorld().spawn(pos.clone().add(0, 1, 4), Pig.class);
        pig.setGravity(false);
        pig.setAware(false);
    }

    private void restartChecks(String phase) {
        if (phase.equals("seed")) {
            player.getInventory().clear();
            player.getInventory().setHeldItemSlot(0);
            spawnTarget();
            pig.customName(Component.text("SavedDuringFlight"));
            filled = Ball.catchMob(Settings.get().balls.byKey("farm_ball").getItemStack(), pig, true);
            check(filled != null, "seed full ball");
            pig.remove();
            String id = referenceId(filled, "SavedDuringFlight");
            check(id != null && Ball.getUsages(filled) == 3 && Ball.getStoredMobType(filled) == EntityType.PIG,
                    "seed live private reference");
            player.getInventory().setItemInMainHand(filled);
            freeze = true;
            steps.add(this::use);
            steps.add(() -> {
                check(held().isEmpty() && lastProjectile.isValid(), "shut down with a live throw");
                plugin.getLogger().info("PM_RETURNS_SEED reference=" + id);
                plugin.getLogger().info("PM_PROBE_PASS seed checks=" + checks);
            });
            runNext();
            return;
        }
        check(phase.equals("recover") || phase.equals("verify"), "known recovery phase");
        int count = Arrays.stream(player.getInventory().getStorageContents())
                .filter(Ball::hasMob).mapToInt(ItemStack::getAmount).sum();
        check(count == 1 && Ball.hasMob(held()), "returned a single filled ball");
        String id = referenceId(held(), "SavedDuringFlight");
        check(id != null, "returned private reference");
        check(Ball.getStoredMobType(held()) == EntityType.PIG && Ball.getUsages(held()) == 3
                && "farm_ball".equals(Ball.getName(held())), "reference still resolves after restart");
        if (phase.equals("verify")) {
            ItemStack copy = held().clone();
            Pig restored = (Pig) Ball.freeMob(held(), pos.clone().add(0, 1, 4));
            check(restored != null && restored.customName().toString().contains("SavedDuringFlight"), "recovered mob released");
            restored.remove();
            check(Ball.freeMob(copy, pos.clone().add(0, 1, 4)) == null && Ball.getStoredMob(copy) == null,
                    "returned reference only works once");
            player.getInventory().clear();
            player.setGravity(true);
        }
        plugin.getLogger().info("PM_RETURNS_" + phase.toUpperCase(Locale.ROOT) + " reference=" + id);
        plugin.getLogger().info("PM_PROBE_PASS " + phase + " checks=" + checks);
    }

    private void addPurchase() {
        steps.add(() -> click(10));
        steps.add(() -> click(49));
        steps.add(() -> click(21));
    }

    private double balance() {
        try {
            return (Double) Main.economy.getClass().getMethod("getBalance", org.bukkit.OfflinePlayer.class)
                    .invoke(Main.economy, player);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private void showList() {
        Main.inst.getCommand("pocketmob").execute(player, "pocketmob", new String[]{"recipes"});
    }

    private void click(int slot) {
        click(slot, ClickType.LEFT);
    }

    private void click(int slot, ClickType type) {
        InventoryClickEvent event = new InventoryClickEvent(player.getOpenInventory(), InventoryType.SlotType.CONTAINER,
                slot, type, type == ClickType.SHIFT_LEFT ? InventoryAction.MOVE_TO_OTHER_INVENTORY : InventoryAction.PICKUP_ALL);
        event.callEvent();
        check(event.isCancelled(), "GUI click cancelled at " + slot);
    }

    private org.bukkit.inventory.Inventory top() {
        return player.getOpenInventory().getTopInventory();
    }

    private ItemStack held() {
        return player.getInventory().getItemInMainHand();
    }

    private void use() {
        expectedInteractions = interactions + 1;
        nextDelay = 12;
        plugin.getLogger().info("PM_USE_ITEM");
    }

    private void runNext() {
        try {
            if (reloading || interactions < expectedInteractions) {
                player.getScheduler().execute(plugin, this::runNext, null, 10);
                return;
            }
            nextDelay = 6;
            steps.remove().run();
            if (!steps.isEmpty()) player.getScheduler().execute(plugin, this::runNext, null, nextDelay);
        } catch (Throwable error) {
            fail(error);
        }
    }

    private void check(boolean condition, String text) {
        if (!condition) throw new AssertionError(text);
        checks++;
    }

    private void fail(Throwable error) {
        plugin.getLogger().log(Level.SEVERE, "PM_PROBE_FAIL player after " + checks + " checks", error);
    }
}
