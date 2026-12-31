package dev.lone.pocketmobs.qa;

import dev.lone.pocketmobs.Constants;
import dev.lone.pocketmobs.Main;
import dev.lone.pocketmobs.Settings;
import dev.lone.pocketmobs.data.Ball;
import dev.lone.pocketmobs.data.BallEffectType;
import dev.lone.pocketmobs.utils.ProtectionUtils.MobDispenseEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Dispenser;
import org.bukkit.block.Dropper;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/** Run exclusively on a disposable, loopback-only server. This class is never in the release jar. */
public final class PocketMobsProbe extends JavaPlugin implements Listener {
    private static final NamespacedKey MARK = new NamespacedKey("pmprobe", "test");
    private static final NamespacedKey MOB = Constants.key("pbmobdata");
    private static final NamespacedKey MOB_ID = Constants.key("pbmobid");
    private static final UUID OWNER = new UUID(42, 43);
    private final boolean extended = Boolean.getBoolean("pocketmobs.extended");
    private boolean vetoSpawn;
    private boolean vetoDispense;
    private int spawnAttempts;
    private boolean spawnMarkerSeen;
    private int checks;
    private Location pos;
    private ItemStack pigBall;
    private UUID pigId;
    private int dispenseAttempts;
    private long snbtBytes, nativeBytes, snbtItemBytes, nativeItemBytes;

    static String referenceId(ItemStack item, String hiddenName) {
        var pdc = item.getPersistentDataContainer();
        if (!pdc.has(MOB_ID, PersistentDataType.STRING) || pdc.getKeys().stream().anyMatch(key ->
                key.getNamespace().equals(MOB_ID.getNamespace()) && !key.equals(MOB_ID))) return null;
        String id = pdc.get(MOB_ID, PersistentDataType.STRING);
        String visible = item.getItemMeta().displayName() + " " + item.lore();
        return UUID.fromString(id).toString().equals(id) && !visible.contains(id) && !visible.contains(hiddenName) ? id : null;
    }

    @Override
    public void onEnable() {
        if (!Boolean.getBoolean("pocketmobs.integration") || !Bukkit.getIp().equals("127.0.0.1"))
            throw new IllegalStateException("Run only inside the isolated PocketMobs test harness.");
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getGlobalRegionScheduler().runDelayed(this, task -> {
            try {
                configChecks();
                if (Boolean.getBoolean("pocketmobs.player")) {
                    Bukkit.getPluginManager().registerEvents(new PlayerProbe(this), this);
                    getLogger().info("PM_PLAYER_READY");
                    return;
                }
                World world = Bukkit.getWorlds().getFirst();
                pos = new Location(world, 8.5, 90, 8.5);
                world.getChunkAtAsync(0, 0).thenRun(() -> Bukkit.getRegionScheduler().run(this, pos, ignored -> {
                    try {
                        testEntities(world);
                    } catch (Throwable error) {
                        fail(error);
                    }
                })).exceptionally(error -> {
                    fail(error);
                    return null;
                });
            } catch (Throwable error) {
                fail(error);
            }
        }, 5);
    }

    private void configChecks() throws Exception {
        Path folder = Main.inst.getDataFolder().toPath();
        Path config = folder.resolve("config.yml");
        Path definitions = folder.resolve("balls.yml");
        String initial = Files.readString(config);
        String balls = Files.readString(definitions);
        Settings previous = Settings.get();
        check(previous.balls.balls.size() == 10, "10 default balls");
        check(Bukkit.getRecipe(Constants.key("farm_ball")) == null, "crafting disabled by default");
        check(previous.returnToInvCatch && previous.returnToInvFree && previous.restoreFullHealthOnRelease
                && previous.blockOtherPlayersPets && previous.blockPetPluginPets, "2.1.4 defaults");
        try {
            YamlConfiguration enabled = new YamlConfiguration();
            enabled.loadFromString(initial);
            enabled.set("logic.craft.enabled", true);
            enabled.save(config.toFile());
            Main.inst.reloadSettings();
            previous = Settings.get();
            check(Bukkit.getRecipe(Constants.key("farm_ball")) != null, "farm recipe registered");
            Files.writeString(config, "worlds: world\n");
            boolean invalidWorlds = false;
            try {
                Main.inst.reloadSettings();
            } catch (IllegalArgumentException expected) {
                invalidWorlds = true;
            }
            check(invalidWorlds && Settings.get() == previous, "invalid worlds rejected");
            Files.writeString(config, initial);
            Files.writeString(definitions, "balls: [unterminated\n");
            boolean rejected = false;
            try {
                Main.inst.reloadSettings();
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected && Settings.get() == previous, "failed reload retains old config");
            check(Bukkit.getRecipe(Constants.key("farm_ball")) != null, "failed reload retains recipe");
            Files.writeString(definitions, balls);
            Files.writeString(config, "config-version: 2\nlang: zh\ndebug: true\n");
            Main.inst.reloadSettings();
            YamlConfiguration migrated = new YamlConfiguration();
            migrated.load(config.toFile());
            check(migrated.getInt("config-version") == 5 && Settings.get().debug, "config migration retains overrides");
            check(!migrated.getBoolean("world-filter.whitelist.enabled")
                    && Settings.get().allows("custom_world"), "migration preserves missing world whitelist");
            Files.writeString(config, "config-version: 3\nworlds: [my_world]\n");
            Main.inst.reloadSettings();
            check(Settings.get().allows("my_world") && !Settings.get().allows("world"), "2.0 whitelist migration");
            Files.writeString(config, """
                    config-version: 5
                    world-filter:
                      whitelist: {enabled: true, worlds: [a, b]}
                      blacklist: {enabled: true, worlds: [a]}
                    logic:
                      catch-protection: {block-other-players-pets: false, block-pet-plugin-pets: true}
                    """);
            Main.inst.reloadSettings();
            check(!Settings.get().allows("a") && Settings.get().allows("b") && !Settings.get().allows("c")
                    && !Settings.get().blockOtherPlayersPets && Settings.get().blockPetPluginPets, "2.1.4 world and pet rules");
            Files.writeString(definitions, """
                    balls:
                      farm_ball:
                        display-name: MyBall
                        lore: ["custom {usages}"]
                        max-usages: 9
                        catchable-entities: [PIG]
                    """);
            Main.inst.reloadSettings();
            YamlConfiguration restored = new YamlConfiguration();
            restored.load(definitions.toFile());
            check(restored.getInt("balls-config-version") == 2 && restored.isList("balls.farm_ball.filled-lore")
                            && Settings.get().balls.balls.size() == 1
                            && hasText(Settings.get().balls.byKey("farm_ball").getItemStack(), "custom 9"),
                    "ball migration fills only missing lore, preserves custom rules and deleted balls");
            getLogger().info("PM_CONFIG_OK");
            Files.writeString(config, initial);
            Files.writeString(definitions, balls + """
                      qa:
                        unlimited-usages: true
                        buy:
                          enabled: true
                          price: 10
                          amount: 5
                        item-material: PAPER
                        custom-model-data: 718
                        catchable-entities: [ALL_MOBS]
                        blacklisted-entities: [ALL_MONSTERS]
                        craft-recipe:
                          enabled: true
                          pattern: ['AM']
                          ingredients:
                            A: APPLE
                      catalog_all:
                        catchable-entities: [ALL_MOBS]
                      single_use:
                        max-usages: 1
                        catch-success: 100
                        catchable-entities: [PIG]
                      never:
                        max-usages: 2
                        catch-success: 0
                        catchable-entities: [PIG]
                    """);
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(config.toFile());
            yaml.set("logic.ball-behaviour.dropper-spawns-mob", true);
            yaml.set("logic.craft.enabled", true);
            yaml.set("logic.ball-behaviour.restore-full-health.on-free-mob", false);
            yaml.set("lang", "en");
            yaml.set("storage.mode", Boolean.getBoolean("pocketmobs.player") ? "server" : "item");
            if (Boolean.getBoolean("pocketmobs.player")) {
                yaml.set("logic.buy.enabled", true);
                yaml.set("logic.ball-behaviour.return-to-inventory.on-catch-mob", true);
                yaml.set("logic.ball-behaviour.return-to-inventory.on-free-mob", true);
            }
            yaml.save(config.toFile());
            Main.inst.reloadSettings();
            check(Settings.get().lang.getStripped("recipe").equals("Recipe"), "English reload");
            Ball qa = Settings.get().balls.byKey("qa");
            check(qa != null && qa.recipe == null, "bad recipe skipped");
            check(!qa.depleted(qa.getItemStack()), "unlimited ball");
            ItemStack staleUnlimited = qa.getItemStack();
            staleUnlimited.editPersistentDataContainer(p -> p.set(Constants.key("pbusages"), PersistentDataType.INTEGER, 0));
            check(Ball.getUsages(staleUnlimited) == -1 && !qa.depleted(staleUnlimited), "recover 2.0 unlimited counter");
            check(Settings.get().allows("world") && !Settings.get().allows("blocked"), "world whitelist");
            check(Settings.get().balls.byKey("single_use").rollDice() && !Settings.get().balls.byKey("never").rollDice(),
                    "0 and 100 percent endpoints");
            check(qa.getProjectileModel().getItemMeta().getCustomModelDataComponent().getFloats().equals(List.of(718f)),
                    "projectile model data");
            check(qa.getItemStack().getItemMeta().getCustomModelDataComponent().getFloats().equals(List.of(718f)),
                    "custom model data");
            check(Settings.get().balls.getRecipeItems(Settings.get().balls.byKey("farm_ball").getItemStack()).size() == 9,
                    "recipe size");
        } finally {
            Files.writeString(config, initial);
            Files.writeString(definitions, balls);
        }
    }

    private void testEntities(World world) throws IOException {
        check(Bukkit.isOwnedByCurrentRegion(pos), "region owned");
        world.addPluginChunkTicket(0, 0, this);
        world.getNearbyEntitiesByType(Pig.class, pos, 3).forEach(Entity::remove);
        world.getNearbyEntitiesByType(Item.class, pos, 5).forEach(Entity::remove);
        Ball farm = Settings.get().balls.byKey("farm_ball");
        ItemStack template = farm.getItemStack();
        check(Ball.is(template) && !Ball.hasMob(template), "fresh empty ball");
        check(!Ball.is(farm.getProjectileModel()) && !farm.getProjectileModel().getItemMeta().hasLore()
                        && ((SkullMeta) farm.getProjectileModel().getItemMeta()).getOwnerProfile().getTextures().getSkin() != null,
                "projectile carries head appearance without live item data");
        check(((SkullMeta) template.getItemMeta()).getOwnerProfile().getTextures().getSkin() != null, "skull texture");
        check(template.lore().stream().noneMatch(line -> line.toString().contains("§")), "styled lore without literal codes");
        check(hasText(template, "Catch Chance") && hasText(template, "4/4")
                && template.lore().stream().allMatch(line -> line.decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC)
                == net.kyori.adventure.text.format.TextDecoration.State.FALSE), "localized non-italic empty lore");
        for (BallEffectType type : BallEffectType.values()) farm.playEffect(type, pos);

        Pig pig = world.spawn(pos, Pig.class);
        pigId = pig.getUniqueId();
        pig.setVariant(Pig.Variant.WARM);
        pig.setHealth(4.5);
        pig.customName(Component.text("小猪 Pig"));
        pig.getPersistentDataContainer().set(MARK, PersistentDataType.STRING, "口袋🐖");
        pig.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 600, 2));
        check(farm.isCatchableMob(pig), "farm accepts pig");
        pigBall = capture(pig, farm);
        check(hasText(pigBall, "Warm"), "warm pig lore");
        check(hasText(pigBall, "小猪 Pig") && !hasText(pigBall, "{mob-"), "resolved filled lore");
        check(!pigBall.isSimilar(template) && !Ball.hasMob(farm.getItemStack()), "template isolated");
        check(Ball.removeMob(pigBall.clone()).isSimilar(template), "empty stack compatibility");
        check(!Ball.hasMob(template), "unmodified template");
        vetoSpawn = true;
        spawnAttempts = 0;
        ItemStack before = pigBall.clone();
        check(Ball.freeMob(pigBall, pos) == null, "cancelled spawn");
        check(spawnAttempts == 1 && pigBall.equals(before), "no second attempt or item mutation on cancel");
        check(spawnMarkerSeen, "PocketMobs metadata visible during spawn callback");
        vetoSpawn = false;
        pos.getBlock().setType(Material.STONE);
        check(Ball.freeMob(pigBall, pos) == null && pigBall.equals(before), "solid block protection");
        pos.getBlock().setType(Material.AIR);
        Pig restored = (Pig) Ball.freeMob(pigBall, pos);
        check(restored != null && restored.isValid(), "real pig spawned");
        check(restored.getVariant().equals(Pig.Variant.WARM), "warm pig restored");
        check(restored.getHealth() == 4.5 && restored.hasPotionEffect(PotionEffectType.SPEED), "health and effect");
        check("口袋🐖".equals(restored.getPersistentDataContainer().get(MARK, PersistentDataType.STRING)), "PDC round trip");
        check(restored.customName() != null && restored.customName().toString().contains("小猪"), "custom name");
        check(!restored.getUniqueId().equals(pig.getUniqueId()), "new UUID by default");
        check(restored.hasMetadata("SpawnedWithPB"), "spawn marker retained while loaded");
        restored.setMetadata("SpawnedWithPB", new org.bukkit.metadata.FixedMetadataValue(this, "different plugin"));
        restored.remove();

        check(Ball.freeMob(pigBall, pos.clone().add(0, 400, 0)) == null, "outside height");
        check(Ball.freeMob(pigBall.asQuantity(2), pos) == null, "stacked filled item rejected");
        check(Ball.freeMob(withPayload(template, "WITHER", "{id:'minecraft:wither'}"), pos) == null, "boss rejected");
        invalidNativeData();
        later(() -> {
            var values = restored.getMetadata("SpawnedWithPB");
            long own = values.stream().filter(value -> value.getOwningPlugin() == Main.inst).count();
            long other = values.stream().filter(value -> value.getOwningPlugin() == this).count();
            restored.removeMetadata("SpawnedWithPB", this);
            getLogger().info("PM_METADATA removedMob retained=" + own + " other=" + other);
            check(own == 0 && other == 1, "removed mob releases only PocketMobs metadata");
            testVariants(world, farm);
        });
    }

    private void testVariants(World world, Ball farm) {
        ItemStack template = farm.getItemStack();
        variantChecks(world, farm);
        ItemStack invalid = withPayload(template, "PIG", "bad snbt");
        check(Ball.freeMob(invalid, pos) == null && Ball.hasMob(invalid), "invalid SNBT retained");
        check(Ball.freeMob(withPayload(template, "ZOMBIE", "{id:\"minecraft:pig\"}"), pos) == null, "mismatched type");
        check(Ball.freeMob(withPayload(template, "NOT_A_MOB", "{}"), pos) == null, "unknown type");
        ItemStack wrong = template.clone();
        wrong.editPersistentDataContainer(pdc -> pdc.set(MOB, PersistentDataType.STRING, "broken"));
        check(Ball.freeMob(wrong, pos) == null && Ball.hasMob(wrong), "wrong PDC type retained");
        Pig old = world.spawn(pos, Pig.class);
        old.setHealth(3);
        ItemStack legacy = withPayload(template, "PIG", old.getAsString());
        old.remove();
        Pig previous = (Pig) Ball.freeMob(legacy, pos);
        check(previous != null && previous.getHealth() == 3, "2.0 SNBT");
        previous.remove();

        later(() -> testEquipment(world));
    }

    private void testEquipment(World world) throws IOException {
        Horse horse = world.spawn(pos, Horse.class);
        horse.setColor(Horse.Color.BLACK);
        horse.setTamed(true);
        horse.getInventory().setSaddle(new ItemStack(Material.SADDLE));
        horse.getInventory().setArmor(new ItemStack(Material.DIAMOND_HORSE_ARMOR));
        Horse horseBack = (Horse) Ball.freeMob(capture(horse, Settings.get().balls.byKey("horse_ball")), pos);
        check(horseBack.getColor() == Horse.Color.BLACK && horseBack.isTamed(), "tamed horse color");
        check(horseBack.getInventory().getSaddle().getType() == Material.SADDLE, "saddle");
        check(horseBack.getInventory().getArmor().getType() == Material.DIAMOND_HORSE_ARMOR, "horse armor");
        horseBack.remove();
        Donkey donkey = world.spawn(pos, Donkey.class);
        donkey.setTamed(true);
        donkey.setCarryingChest(true);
        int slot = donkey.getInventory().getSize() - 1;
        ItemStack treasure = new ItemStack(Material.DIAMOND, 17);
        // Some 1.21.5 builds mis-index the final storage cell via setItem/getItem.
        // Bulk contents include both equipment slots and all fifteen storage slots.
        ItemStack[] contents = donkey.getInventory().getContents();
        contents[slot] = treasure.clone();
        donkey.getInventory().setContents(contents);
        check(treasure.equals(donkey.getInventory().getContents()[slot]), "donkey cargo prepared");
        Donkey pack = (Donkey) Ball.freeMob(capture(donkey, Settings.get().balls.byKey("horse_ball")), pos);
        check(pack.isCarryingChest() && treasure.equals(pack.getInventory().getContents()[slot]), "donkey chest contents");
        pack.remove();
        check(world.getNearbyEntitiesByType(Item.class, pos, 3).stream()
                .noneMatch(item -> item.getItemStack().isSimilar(treasure)), "no extra cargo dropped");

        Wolf wolf = world.spawn(pos, Wolf.class);
        wolf.setOwner(Bukkit.getOfflinePlayer(OWNER));
        wolf.setCollarColor(DyeColor.ORANGE);
        wolf.setVariant(Wolf.Variant.ASHEN);
        ItemStack wolfBall = capture(wolf, Settings.get().balls.byKey("friend_ball"));
        check(hasText(wolfBall, "Ashen Wolf"), "wolf variant in lore");
        Wolf pet = (Wolf) Ball.freeMob(wolfBall, pos);
        check(pet.getVariant().equals(Wolf.Variant.ASHEN), "wolf variant restored");
        check(pet.isTamed() && OWNER.equals(pet.getOwnerUniqueId()) && pet.getCollarColor() == DyeColor.ORANGE,
                "wolf ownership and collar");
        pet.remove();

        Villager villager = world.spawn(pos, Villager.class);
        villager.setProfession(Villager.Profession.LIBRARIAN);
        villager.setVillagerLevel(3);
        MerchantRecipe trade = new MerchantRecipe(new ItemStack(Material.BOOK, 3), 2, 9, true);
        trade.setIngredients(List.of(new ItemStack(Material.EMERALD, 5)));
        villager.setRecipes(List.of(trade));
        villager.getPersistentDataContainer().set(MARK, PersistentDataType.STRING, "carry");
        ItemStack tradeBall = capture(villager, Settings.get().balls.byKey("villager_ball"));
        checkTrade(tradeBall);
        Path carry = Path.of("carry.bin");
        if (Bukkit.getMinecraftVersion().equals("1.21.5")) Files.write(carry, tradeBall.serializeAsBytes());
        else if (Files.exists(carry)) {
            checkTrade(ItemStack.deserializeBytes(Files.readAllBytes(carry)));
            getLogger().info("PM_MIGRATION_OK 1.21.5 -> " + Bukkit.getMinecraftVersion());
        }

        later(() -> testPayloadLimits(world));
    }

    private void testPayloadLimits(World world) {
        ItemStack template = Settings.get().balls.byKey("farm_ball").getItemStack();
        Pig large = world.spawn(pos, Pig.class);
        byte[] bytes = new byte[150000];
        new java.util.Random(42).nextBytes(bytes);
        large.getPersistentDataContainer().set(MARK, PersistentDataType.BYTE_ARRAY, bytes);
        check(Ball.catchMob(template.clone(), large) == null && large.isValid(), "oversize rejected");
        large.getPersistentDataContainer().set(MARK, PersistentDataType.BYTE_ARRAY,
                new byte[Constants.MAX_UNCOMPRESSED_SIZE + 1]);
        check(Ball.catchMob(template.clone(), large) == null && large.isValid(), "oversized compressed data rejected");
        large.remove();
        later(() -> {
            legacyChecks();
            later(this::startCatalog);
        });
    }

    private boolean hasText(ItemStack item, String text) {
        return item.lore().stream().map(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()::serialize)
                .anyMatch(line -> line.contains(text));
    }

    private void invalidNativeData() {
        for (String fault : List.of("future", "wrong-id", "truncated", "mixed")) {
            ItemStack bad = pigBall.clone();
            bad.editPersistentDataContainer(p -> {
                var sub = p.get(MOB, PersistentDataType.TAG_CONTAINER);
                switch (fault) {
                    case "future" ->
                            sub.set(Constants.key("mob_version"), PersistentDataType.INTEGER, Integer.MAX_VALUE);
                    case "wrong-id" -> sub.set(Constants.key("mob_type"), PersistentDataType.STRING, "COW");
                    case "truncated" ->
                            sub.set(Constants.key("mob_bytes"), PersistentDataType.BYTE_ARRAY, new byte[]{1});
                    case "mixed" ->
                            sub.set(Constants.key("mob_nbt"), PersistentDataType.STRING, "{id:'minecraft:pig'}");
                }
                p.set(MOB, PersistentDataType.TAG_CONTAINER, sub);
            });
            ItemStack before = bad.clone();
            check(Ball.freeMob(bad, pos) == null && bad.equals(before), fault + " payload retained");
        }
    }

    private void variantChecks(World world, Ball farm) {
        Cow cow = world.spawn(pos, Cow.class);
        cow.setVariant(Cow.Variant.COLD);
        ItemStack cowBall = capture(cow, farm);
        Cow cowBack = (Cow) Ball.freeMob(cowBall, pos);
        check(cowBack.getVariant().equals(Cow.Variant.COLD) && hasText(cowBall, "Cold"), "cold cow and lore");
        cowBack.remove();
        Chicken chicken = world.spawn(pos, Chicken.class);
        chicken.setVariant(Chicken.Variant.TEMPERATE);
        ItemStack chickenBall = capture(chicken, farm);
        Chicken chickenBack = (Chicken) Ball.freeMob(chickenBall, pos);
        check(chickenBack.getVariant().equals(Chicken.Variant.TEMPERATE) && hasText(chickenBall, "Temperate"), "chicken and lore");
        chickenBack.remove();
        Sheep sheep = world.spawn(pos, Sheep.class);
        sheep.setColor(DyeColor.MAGENTA);
        ItemStack sheepBall = capture(sheep, farm);
        Sheep sheepBack = (Sheep) Ball.freeMob(sheepBall, pos);
        check(sheepBack.getColor() == DyeColor.MAGENTA && hasText(sheepBall, "Magenta"), "sheep and lore");
        sheepBack.remove();
        Zombie monster = world.spawn(pos, Zombie.class);
        check(!Settings.get().balls.byKey("qa").isCatchableMob(monster), "blacklist overrides ALL_MOBS");
        check(Settings.get().balls.byKey("monster_ball").isCatchableMob(monster), "explicit monster");
        monster.remove();
    }

    private void startCatalog() {
        var excluded = Set.of(EntityType.ENDER_DRAGON, EntityType.WITHER, EntityType.ELDER_GUARDIAN,
                EntityType.WARDEN, EntityType.RAVAGER);
        Queue<EntityType> types = new ArrayDeque<>();
        for (EntityType type : EntityType.values()) {
            if (type.getEntityClass() != null && Mob.class.isAssignableFrom(type.getEntityClass())
                    && type.isSpawnable() && !excluded.contains(type))
                types.add(type);
        }
        check(types.size() > 60, "expected a mob catalog");
        runCatalogBatch(types, new ArrayList<>());
    }

    private void runCatalogBatch(Queue<EntityType> types, List<String> checked) {
        World world = pos.getWorld();
        for (int i = 0; i < 4 && !types.isEmpty(); i++) {
            EntityType type = types.remove();
            Mob original = (Mob) world.spawnEntity(pos, type, false);
            original.getPersistentDataContainer().set(MARK, PersistentDataType.STRING, type.name());
            try {
                Ball ball = Settings.get().balls.balls.stream().filter(b -> b.isCatchableMob(original))
                        .findFirst().orElseThrow(() -> new AssertionError("No positive test rule for " + type));
                String snbt = extended ? original.getAsString() : null;
                ItemStack filled = capture(original, ball);
                if (extended) measurePayload(snbt, filled);
                Entity restored = Ball.freeMob(filled, pos);
                check(restored != null && restored.isValid() && restored.getType() == type
                                && type.name().equals(restored.getPersistentDataContainer().get(MARK, PersistentDataType.STRING)),
                        "entity catalog round trip " + type);
                restored.remove();
                checked.add(type.name());
            } catch (Throwable ex) {
                if (original.isValid()) original.remove();
                throw new AssertionError("Catalog failure for " + type, ex);
            }
        }
        if (!types.isEmpty()) later(() -> runCatalogBatch(types, checked));
        else {
            getLogger().info("PM_CATALOG_OK count=" + checked.size() + " " + String.join(",", checked));
            if (extended)
                getLogger().info("PM_SIZES samples=" + checked.size() + " snbt=" + snbtBytes + " native=" + nativeBytes
                        + " snbtItem=" + snbtItemBytes + " nativeItem=" + nativeItemBytes);
            later(this::dispenserChecks);
        }
    }

    // Compare only the entity representation. Keep the same template, lore, identity and counters.
    // ItemStack.serializeAsBytes applies another compression pass, so report it separately.
    private void measurePayload(String snbt, ItemStack filled) {
        ItemStack textVariant = filled.clone();
        textVariant.editPersistentDataContainer(pdc -> {
            PersistentDataContainer tag = pdc.get(MOB, PersistentDataType.TAG_CONTAINER);
            byte[] binary = tag.get(Constants.key("mob_bytes"), PersistentDataType.BYTE_ARRAY);
            if (binary == null || binary.length == 0 || snbt == null || snbt.isBlank())
                throw new AssertionError("Missing entity representation");
            snbtBytes += snbt.getBytes(StandardCharsets.UTF_8).length;
            nativeBytes += binary.length;
            tag.remove(Constants.key("mob_bytes"));
            tag.remove(Constants.key("mob_version"));
            tag.remove(Constants.key("mob_health"));
            tag.set(Constants.key("mob_nbt"), PersistentDataType.STRING, snbt);
            pdc.set(MOB, PersistentDataType.TAG_CONTAINER, tag);
        });
        snbtItemBytes += textVariant.serializeAsBytes().length;
        nativeItemBytes += filled.serializeAsBytes().length;
    }

    private ItemStack old(String key) throws IOException {
        return ItemStack.deserializeBytes(Files.readAllBytes(Path.of("old-" + key + ".bin")));
    }

    private void legacyChecks() throws IOException {
        Horse horse = (Horse) Ball.freeMob(old("horse_ball"), pos);
        check(horse != null && horse.isTamed() && horse.getHealth() == 3.5, "2.0 old horse");
        check(horse.getInventory().getSaddle() != null && horse.getInventory().getArmor() != null
                && horse.getInventory().getArmor().getType() == Material.DIAMOND_HORSE_ARMOR, "2.0 old horse equipment");
        check("carry".equals(horse.getPersistentDataContainer().get(MARK, PersistentDataType.STRING)), "2.0 horse PDC");
        check(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(horse.customName()).equals("2.0 中文 🐾 \"&\""), "2.0 old JSON custom name");
        horse.remove();
        Wolf wolf = (Wolf) Ball.freeMob(old("friend_ball"), pos);
        check(wolf != null && OWNER.equals(wolf.getOwnerUniqueId()) && wolf.getCollarColor() == DyeColor.ORANGE,
                "2.0 wolf owner and collar");
        wolf.remove();
        Pig pig = (Pig) Ball.freeMob(old("farm_ball"), pos);
        check(pig != null && pig.hasSaddle(), "2.0 old pig saddle");
        pig.remove();
        checkTrade(old("villager_ball"));
        getLogger().info("PM_LEGACY_OK 2.0.0 / 1.21.4 -> " + Bukkit.getMinecraftVersion());
    }

    private void checkTrade(ItemStack ball) {
        Villager mob = (Villager) Ball.freeMob(ball, pos);
        check(mob != null && mob.getProfession() == Villager.Profession.LIBRARIAN && mob.getVillagerLevel() == 3,
                "villager profession and level");
        check(mob.getRecipeCount() == 1 && mob.getRecipe(0).getResult().equals(new ItemStack(Material.BOOK, 3))
                && mob.getRecipe(0).getUses() == 2 && mob.getRecipe(0).getMaxUses() == 9, "trade and remaining uses");
        check("carry".equals(mob.getPersistentDataContainer().get(MARK, PersistentDataType.STRING)), "villager PDC");
        mob.remove();
    }

    private ItemStack capture(Mob entity, Ball ball) {
        ItemStack stack = Ball.catchMob(ball.getItemStack(), entity);
        check(stack != null && Ball.hasMob(stack), "captured " + entity.getType());
        entity.remove();
        return ItemStack.deserializeBytes(stack.serializeAsBytes());
    }

    private ItemStack withPayload(ItemStack template, String name, String nbt) {
        ItemStack stack = template.clone();
        stack.editPersistentDataContainer(pdc -> {
            PersistentDataContainer sub = pdc.getAdapterContext().newPersistentDataContainer();
            sub.set(Constants.key("mob_type"), PersistentDataType.STRING, name);
            sub.set(Constants.key("mob_nbt"), PersistentDataType.STRING, nbt);
            pdc.set(MOB, PersistentDataType.TAG_CONTAINER, sub);
        });
        return stack;
    }

    @EventHandler
    public void spawn(CreatureSpawnEvent event) {
        if (vetoSpawn) {
            spawnAttempts++;
            spawnMarkerSeen = event.getEntity().hasMetadata("SpawnedWithPB");
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void dispense(MobDispenseEvent event) {
        dispenseAttempts++;
        if (vetoDispense) event.setCancelled(true);
    }

    private void dispenserChecks() {
        var block = pos.clone().add(0, -1, 0).getBlock();
        block.setType(Material.DROPPER);
        Dropper source = (Dropper) block.getState();
        source.getInventory().setItem(0, pigBall.clone());
        vetoDispense = true;
        fire(source);
        later(() -> {
            check(source.getInventory().containsAtLeast(pigBall, 1), "protected dropper keeps full ball");
            vetoDispense = false;
            vetoSpawn = true;
            fire(source);
            later(() -> {
                check(source.getInventory().containsAtLeast(pigBall, 1), "spawn failure restores dropper ball");
                vetoSpawn = false;
                fire(source);
                source.getInventory().clear();
                later(() -> {
                    check(pos.getWorld().getNearbyEntitiesByType(Pig.class, pos, 3).isEmpty(), "moved ball cannot duplicate");
                    source.getInventory().setItem(0, pigBall.clone());
                    int before = dispenseAttempts;
                    source.drop();
                    later(() -> {
                        check(dispenseAttempts == before + 1, "vanilla dropper triggered event");
                        check(source.getInventory().isEmpty(), "successful dispense consumed once");
                        var pigs = pos.getWorld().getNearbyEntitiesByType(Pig.class, pos, 3);
                        check(pigs.size() == 1, "single animal dispensed: count=" + pigs.size() + " chunk=" + pos.isChunkLoaded());
                        pigs.forEach(Entity::remove);
                        block.setType(Material.DISPENSER);
                        Dispenser dispenser = (Dispenser) block.getState();
                        dispenser.getInventory().setItem(0, pigBall.clone());
                        dispenser.dispense();
                        later(() -> {
                            var animals = pos.getWorld().getNearbyEntitiesByType(Pig.class, pos, 3);
                            check(dispenser.getInventory().isEmpty() && animals.size() == 1, "real dispenser releases exactly once");
                            animals.forEach(Entity::remove);
                            block.setType(Material.AIR);
                            pos.getWorld().removePluginChunkTicket(0, 0, this);
                            Bukkit.getGlobalRegionScheduler().run(this, ignored -> configureRemoteRelease());
                        });
                    });
                });
            });
        });
    }

    private void configureRemoteRelease() {
        try {
            Path file = Main.inst.getDataFolder().toPath().resolve("config.yml");
            String initial = Files.readString(file);
            try {
                YamlConfiguration yaml = new YamlConfiguration();
                yaml.load(file.toFile());
                yaml.set("keep-entity-uuid", true);
                yaml.set("storage.mode", "item");
                yaml.set("logic.ball-behaviour.restore-full-health.on-free-mob", true);
                yaml.save(file.toFile());
                Main.inst.reloadSettings();
            } finally {
                Files.writeString(file, initial);
            }

            World world = pos.getWorld();
            Location remote = new Location(world, 2056.5, 90, 2056.5);
            world.getChunkAtAsync(128, 128).thenRun(() -> Bukkit.getRegionScheduler().run(this, remote, ignored -> {
                try {
                    check(Bukkit.isOwnedByCurrentRegion(remote), "remote destination region");
                    Pig mob = (Pig) Ball.freeMob(pigBall, remote);
                    check(mob != null && mob.isValid() && mob.getLocation().distance(remote) < .1, "release in distant chunk");
                    check(mob.getUniqueId().equals(pigId), "retained original UUID");
                    check(mob.getHealth() == mob.getAttribute(Attribute.MAX_HEALTH).getValue(), "optional full health");
                    check(Ball.freeMob(pigBall.clone(), remote.clone().add(4, 0, 0)) == null, "refuse duplicate UUID");
                    mob.remove();
                    Horse legacy = (Horse) Ball.freeMob(old("horse_ball"), remote);
                    check(legacy != null && legacy.getInventory().getArmor() != null, "legacy release in distant chunk");
                    legacy.remove();
                    getLogger().info("PM_REMOTE_OK");
                    storageChecks(remote);
                } catch (Throwable error) {
                    fail(error);
                }
            })).exceptionally(error -> {
                fail(error);
                return null;
            });
        } catch (Throwable error) {
            fail(error);
        }
    }

    private void switchStorage(Location at, String mode, Step test) {
        Bukkit.getGlobalRegionScheduler().run(this, ignored -> {
            try {
                Path config = Main.inst.getDataFolder().toPath().resolve("config.yml");
                String initial = Files.readString(config);
                try {
                    var yaml = new YamlConfiguration();
                    yaml.loadFromString(initial);
                    yaml.set("storage.mode", mode);
                    yaml.set("logic.ball-behaviour.dropper-spawns-mob", true);
                    yaml.set("logic.ball-behaviour.restore-full-health.on-free-mob", false);
                    yaml.save(config.toFile());
                    Main.inst.reloadSettings();
                } finally {
                    Files.writeString(config, initial);
                }

                at.getWorld().getChunkAtAsync(at.getBlockX() >> 4, at.getBlockZ() >> 4).thenRun(() ->
                        Bukkit.getRegionScheduler().run(this, at, task -> {
                            try {
                                test.run();
                            } catch (Throwable error) {
                                fail(error);
                            }
                        })).exceptionally(error -> {
                    fail(error);
                    return null;
                });
            } catch (Throwable error) {
                fail(error);
            }
        });
    }

    private void storageChecks(Location at) {
        // Keep the remote chunk ticking across global reloads and region callbacks.
        at.getWorld().addPluginChunkTicket(at.getBlockX() >> 4, at.getBlockZ() >> 4, this);
        int baseline = checks;
        byte[] payload = new byte[12 * 1024];
        new java.util.Random(71).nextBytes(payload);
        Pig pig = at.getWorld().spawn(at, Pig.class);
        ItemStack inline;
        try {
            pig.customName(Component.text("ServerOnlyPig"));
            pig.setHealth(4.75);
            pig.getPersistentDataContainer().set(MARK, PersistentDataType.BYTE_ARRAY, payload);
            inline = Ball.catchMob(Settings.get().balls.byKey("farm_ball").getItemStack(), pig, true);
            check(inline != null && inline.getPersistentDataContainer().has(MOB) && hasText(inline, "ServerOnlyPig"),
                    "item mode embeds the named pig");
        } finally {
            pig.remove();
        }
        byte[] itemBytes = inline.serializeAsBytes();
        switchStorage(at, "server", () -> {
            ItemStack oldItem = ItemStack.deserializeBytes(itemBytes);
            Pig previous = (Pig) Ball.freeMob(oldItem, at);
            check(previous != null && Arrays.equals(payload, previous.getPersistentDataContainer()
                    .get(MARK, PersistentDataType.BYTE_ARRAY)), "server mode releases existing item payload, loaded="
                    + at.isChunkLoaded() + ", type=" + Ball.getStoredMobType(oldItem) + ", spawned=" + (previous != null));
            ItemStack filled;
            try {
                ItemStack empty = Settings.get().balls.byKey("farm_ball").getItemStack();
                ItemStack damaged = empty.clone();
                damaged.editPersistentDataContainer(data -> data.remove(Constants.key("pbmaxusages")));
                check(Ball.catchMob(damaged, previous, true) == null && previous.isValid() && !Ball.hasMob(damaged),
                        "unreadable ball metadata cannot strand a mob");
                Path directory = Main.inst.getDataFolder().toPath().resolve("mobs");
                // First server capture in this isolated world. Simulate an unwritable data directory.
                Files.createFile(directory);
                try {
                    check(Ball.catchMob(empty, previous, true) == null && previous.isValid() && !Ball.hasMob(empty)
                            && Ball.getUsages(empty) == 4, "failed save keeps the target and original ball");
                } finally {
                    Files.delete(directory);
                }
                filled = Ball.catchMob(empty, previous, true);
            } finally {
                previous.remove();
            }
            check(filled != null && Ball.hasMob(filled), "server mode capture");
            referenceDispenser(at, () -> verifyReference(at, filled, payload, itemBytes.length, baseline));
        });
    }

    private void referenceDispenser(Location at, Step continuation) {
        World world = at.getWorld();
        var block = at.clone().add(0, -1, 0).getBlock();
        block.setType(Material.DISPENSER);
        Dispenser dispenser = (Dispenser) block.getState();
        Pig target = world.spawn(at, Pig.class);
        target.customName(Component.text("DispenserPig"));
        ItemStack filled;
        try {
            filled = Ball.catchMob(Settings.get().balls.byKey("farm_ball").getItemStack(), target, true);
        } finally {
            target.remove();
        }
        check(filled != null && referenceId(filled, "DispenserPig") != null, "dispenser uses a private reference");
        dispenser.getInventory().setItem(0, filled.clone());
        spawnAttempts = 0;
        vetoSpawn = true;
        dispenser.dispense();
        later(at, () -> {
            vetoSpawn = false;
            check(spawnAttempts == 1 && dispenser.getInventory().containsAtLeast(filled, 1)
                    && Ball.getStoredMobType(filled) == EntityType.PIG, "failed dispense restores the same UUID ball");
            dispenser.dispense();
            later(at, () -> {
                var pigs = world.getNearbyEntitiesByType(Pig.class, at, 3);
                var drops = world.getNearbyEntitiesByType(Item.class, at, 3);
                try {
                    check(dispenser.getInventory().isEmpty() && pigs.size() == 1 && pigs.stream().allMatch(pig ->
                                    pig.customName() != null && pig.customName().toString().contains("DispenserPig")),
                            "dispenser releases the referenced pig exactly once");
                    check(drops.size() == 1 && drops.stream().allMatch(drop -> Ball.is(drop.getItemStack())
                                    && !Ball.hasMob(drop.getItemStack()) && Ball.getUsages(drop.getItemStack()) == 3),
                            "dispenser returns the empty ball");
                    check(Ball.getStoredMob(filled) == null, "dispenser consumes the reference");
                } finally {
                    pigs.forEach(Entity::remove);
                    drops.forEach(Entity::remove);
                    dispenser.getInventory().clear();
                    block.setType(Material.AIR);
                }
                getLogger().info("PM_STORAGE_DISPENSER_OK");
                continuation.run();
            });
        });
    }

    private void verifyReference(Location at, ItemStack filled, byte[] payload, int itemSize, int baseline) {
        byte[] bytes = filled.serializeAsBytes();
        ItemStack reference = ItemStack.deserializeBytes(bytes);
        var pdc = reference.getPersistentDataContainer();
        String id = pdc.get(MOB_ID, PersistentDataType.STRING);
        check(id != null && UUID.fromString(id).toString().equals(id), "canonical mob reference UUID");
        check(pdc.getKeys().stream().noneMatch(key -> key.getNamespace().equals(MOB_ID.getNamespace())
                && !key.equals(MOB_ID)), "only the reference UUID in PocketMobs item data");
        String visible = reference.getItemMeta().displayName() + " " + reference.lore();
        check(!visible.contains("ServerOnlyPig") && !visible.contains("4.75") && !visible.contains(id)
                && !visible.contains("entity.minecraft.pig"), "reference appearance hides entity details");
        check(itemSize > payload.length && bytes.length * 4 < itemSize, "reference item substantially smaller");
        check(Ball.is(reference) && Ball.hasMob(reference) && "farm_ball".equals(Ball.getName(reference))
                && Ball.getUsages(reference) == 3 && Ball.getMaxUsages(reference) == 4, "reference counters and ID");
        var cached = Ball.getStoredMob(reference);
        check(cached != null && cached.getType() == EntityType.PIG && Ball.getStoredMobType(reference) == EntityType.PIG,
                "resolve referenced mob before release");
        for (String missing : List.of("not-a-uuid", UUID.randomUUID().toString())) {
            ItemStack bad = reference.clone();
            bad.editPersistentDataContainer(data -> data.set(MOB_ID, PersistentDataType.STRING, missing));
            ItemStack before = bad.clone();
            check(Ball.hasMob(bad) && Ball.getStoredMob(bad) == null && Ball.freeMob(bad, at) == null
                    && bad.equals(before), "invalid or absent reference retained");
        }

        ItemStack original = reference.clone();
        ItemStack confused = original.clone();
        confused.editPersistentDataContainer(data -> data.set(MOB_ID, PersistentDataType.INTEGER, 1));
        check(Ball.is(confused) && Ball.hasMob(confused) && Ball.getStoredMob(confused) == null,
                "wrong reference tag type fails closed");
        ItemStack mixed = original.clone();
        mixed.editPersistentDataContainer(data -> data.set(MOB, PersistentDataType.TAG_CONTAINER,
                data.getAdapterContext().newPersistentDataContainer()));
        check(Ball.is(mixed) && Ball.hasMob(mixed) && Ball.getStoredMob(mixed) == null
                && Ball.freeMob(mixed, at) == null, "ambiguous inline and reference item rejected");
        check(Ball.updateLore(original.clone()).equals(original) && Ball.reduceUsages(original.clone(), 1).equals(original),
                "lore updates and use changes cannot add private fields");
        ItemStack empty = Ball.removeMob(reference.clone());
        check(Ball.is(empty) && !Ball.hasMob(empty) && !empty.getPersistentDataContainer().has(MOB_ID)
                        && Ball.getUsages(empty) == 3 && "farm_ball".equals(Ball.getName(empty)),
                "preparing an empty copy restores the original ball");
        spawnAttempts = 0;
        vetoSpawn = true;
        try {
            check(Ball.freeMob(reference, at) == null && spawnAttempts == 1, "reference spawn cancelled once");
        } finally {
            vetoSpawn = false;
        }
        check(reference.equals(original) && Ball.getStoredMob(reference) != null, "cancelled reference retained for retry");
        switchStorage(at, "item", () -> {
            check(Ball.getStoredMobType(reference) == EntityType.PIG && Ball.getUsages(reference) == 3,
                    "item mode still resolves server references");
            Pig restored = (Pig) Ball.freeMob(reference, at);
            check(restored != null && restored.isValid(), "release reference after cancellation and reload");
            try {
                check(restored.customName() != null && restored.customName().toString().contains("ServerOnlyPig")
                                && restored.getHealth() == 4.75 && Arrays.equals(payload,
                                restored.getPersistentDataContainer().get(MARK, PersistentDataType.BYTE_ARRAY)),
                        "reference preserves hidden name, health and binary data");
                ItemStack recaptured = Ball.catchMob(empty, restored, true);
                check(recaptured != null && recaptured.getPersistentDataContainer().has(MOB)
                                && !recaptured.getPersistentDataContainer().has(MOB_ID) && Ball.getUsages(recaptured) == 2,
                        "item mode active again for new captures");
            } finally {
                restored.remove();
            }
            check(Ball.freeMob(original, at) == null && Ball.getStoredMob(original) == null,
                    "copied reference cannot release again");
            check(cached.spawnEntity(at) == null, "cached reference cannot release again");
            at.getWorld().removePluginChunkTicket(at.getBlockX() >> 4, at.getBlockZ() >> 4, this);
            getLogger().info("PM_STORAGE_OK payload=" + payload.length + " item=" + itemSize + " server=" + bytes.length
                    + " checks=" + (checks - baseline));
            getLogger().info("PM_PROBE_PASS checks=" + checks);
        });
    }

    private void fire(Dropper source) {
        BlockDispenseEvent event = new BlockDispenseEvent(source.getBlock(), pigBall.clone(), new Vector());
        event.callEvent();
        check(event.isCancelled(), "dispense deferred");
    }

    private void later(Step run) {
        later(pos, run);
    }

    private void later(Location at, Step run) {
        Bukkit.getRegionScheduler().runDelayed(this, at, task -> {
            try {
                run.run();
            } catch (Throwable error) {
                fail(error);
            }
        }, 3);
    }

    private void check(boolean success, String label) {
        if (!success) throw new AssertionError(label);
        checks++;
    }

    private void fail(Throwable error) {
        getLogger().log(Level.SEVERE, "PM_PROBE_FAIL after " + checks + " checks", error);
    }

    @FunctionalInterface
    private interface Step {
        void run() throws Exception;
    }
}
