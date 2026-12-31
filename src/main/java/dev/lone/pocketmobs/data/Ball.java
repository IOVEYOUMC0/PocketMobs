package dev.lone.pocketmobs.data;

import dev.lone.pocketmobs.CaughtMob;
import dev.lone.pocketmobs.Constants;
import dev.lone.pocketmobs.Main;
import dev.lone.pocketmobs.Settings;
import dev.lone.pocketmobs.storage.MobStore;
import dev.lone.pocketmobs.utils.CustomConfigFile;
import dev.lone.pocketmobs.utils.HeadUtils;
import io.papermc.paper.persistence.PersistentDataContainerView;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Fish;
import org.bukkit.entity.Item;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.WaterMob;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class Ball
{
    private static final NamespacedKey NAME = Constants.key("pbname");
    private static final NamespacedKey MARKER = Constants.key("pbispokeyball");
    private static final NamespacedKey MAX_USES = Constants.key("pbmaxusages");
    private static final NamespacedKey USES = Constants.key("pbusages");
    private static final NamespacedKey CHANCE = Constants.key("pbcatchsuccess");
    private static final NamespacedKey MOB = Constants.key("pbmobdata");
    private static final NamespacedKey MOB_ID = Constants.key("pbmobid");
    private static final NamespacedKey UNIQUE = Constants.key("pbantistackrandom");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    public final String name;
    public String displayName;
    public final String headTexture;
    public Material itemMaterial = Material.PLAYER_HEAD;
    public int customModelData = -1;
    private final Set<String> catchableEntities = new LinkedHashSet<>();
    private final Set<String> blacklistedEntities = new LinkedHashSet<>();

    public int maxUsages = 1;
    public boolean unlimitedUsages;
    public double catchSuccessPercentage = 100;
    public double buyPrice = -1;
    public int buyAmount = -1;
    public BallEffect catchEffect;
    public BallEffect freeEffect;
    public BallEffect missedEffect;
    public BallEffect notSpawnedEffect;
    public ShapedRecipe recipe;

    private final UUID textureUuid;
    private List<Component> catchableLore = List.of();
    private List<String> configuredLore = List.of();
    private List<String> configuredFilledLore = List.of();
    private BallLore emptyTemplate;
    private BallLore filledTemplate;
    private ItemStack template;
    private ItemStack projectileModel;

    public Ball(String name, String headTexture)
    {
        this.name = name;
        this.headTexture = headTexture == null ? "" : headTexture;
        this.displayName = name;
        textureUuid = UUID.nameUUIDFromBytes(("PocketMobs:" + name).getBytes(StandardCharsets.UTF_8));
    }

    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public void setConfiguredLore(List<String> lore) { configuredLore = List.copyOf(lore); }
    public void setConfiguredFilledLore(List<String> lore) { configuredFilledLore = List.copyOf(lore); }
    public void setItemMaterial(Material material) { itemMaterial = material; }
    public int getCustomModelData() { return customModelData; }
    public void setCustomModelData(int value) { customModelData = value; }
    public void setRecipe(ShapedRecipe recipe) { this.recipe = recipe; }
    public void setMaxUsages(int value) { maxUsages = value; }
    public void setUnlimitedUsages(boolean value) { unlimitedUsages = value; }
    public void setCatchSuccessPercentage(double value)
    {
        catchSuccessPercentage = Double.isFinite(value) ? Math.clamp(value, 0.0, 100.0) : 0.0;
    }
    public void setBuyPrice(double value) { buyPrice = value; }

    public void addCatchableEntity(String type)
    {
        catchableEntities.add(normalize(type));
    }

    public void addBlacklistedEntity(String type)
    {
        blacklistedEntities.add(normalize(type));
    }

    private static String normalize(String name)
    {
        return name.trim().toUpperCase(Locale.ROOT).replaceFirst("^MINECRAFT:", "");
    }

    public void initLore()
    {
        initLore(Settings.get().lang);
    }

    // Fully build the template before publishing the catalog. Give each caller its own copy.
    public void initLore(CustomConfigFile lang)
    {
        List<Component> lines = new ArrayList<>();
        for (String entry : catchableEntities)
        {
            String category = switch (entry)
            {
                case "ALL_ANIMALS" -> "all-animals";
                case "ALL_MONSTERS" -> "all-monsters";
                case "ALL_FISH" -> "all-fish";
                case "ALL_WATER_MOBS" -> "all-water-mobs";
                case "ALL_MOBS" -> "all-mobs";
                default -> null;
            };
            if (category != null)
            {
                lines.add(line(lang.getColored(category)));
                continue;
            }
            try
            {
                EntityType type = EntityType.valueOf(entry);
                if (type != EntityType.UNKNOWN)
                    lines.add(line("§7- ").append(Component.translatable(type.translationKey()).color(NamedTextColor.GRAY)));
            }
            catch (IllegalArgumentException ex)
            {
                // A shared configuration may name mobs that only exist on a newer server.
                Main.inst.getLogger().warning("Skipping unknown mob '" + entry + "' in " + name);
            }
        }
        catchableLore = List.copyOf(lines);
        emptyTemplate = configuredLore.isEmpty() ? null : new BallLore(configuredLore, lang::component, false);
        filledTemplate = configuredFilledLore.isEmpty() ? null : new BallLore(configuredFilledLore, lang::component, true);
        template = new ItemStack(itemMaterial);
        if (itemMaterial == Material.PLAYER_HEAD && !headTexture.isEmpty())
            HeadUtils.setSkullOwner(template, textureUuid, headTexture);
        ItemMeta meta = template.getItemMeta();
        meta.displayName(line(displayName));
        if (customModelData >= 0)
        {
            var model = meta.getCustomModelDataComponent();
            model.setFloats(List.of((float) customModelData));
            meta.setCustomModelDataComponent(model);
        }
        // A snowball only needs its appearance. Do not synchronize lore, ball
        // identifiers, usage counters or any captured entity data to every observer.
        projectileModel = template.clone();
        projectileModel.setItemMeta(meta);
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(NAME, PersistentDataType.STRING, name);
        pdc.set(MARKER, PersistentDataType.BOOLEAN, true);
        pdc.set(MAX_USES, PersistentDataType.INTEGER, maxUsages);
        pdc.set(USES, PersistentDataType.INTEGER, maxUsages);
        pdc.set(CHANCE, PersistentDataType.DOUBLE, catchSuccessPercentage);
        meta.lore(emptyLore(lang, maxUsages, maxUsages, catchSuccessPercentage, this));
        template.setItemMeta(meta);
    }

    public ItemStack getItemStack()
    {
        if (template == null) throw new IllegalStateException("Ball has not been initialized: " + name);
        return template.clone();
    }

    public ItemStack getProjectileModel()
    {
        return projectileModel.clone();
    }

    private static PersistentDataContainerView view(ItemStack stack)
    {
        return stack == null || stack.isEmpty() ? null : stack.getPersistentDataContainer();
    }

    private static <P, T> T read(ItemStack item, NamespacedKey key, PersistentDataType<P, T> type, T fallback)
    {
        PersistentDataContainerView pdc = view(item);
        return pdc != null && pdc.has(key, type) ? pdc.get(key, type) : fallback;
    }

    public static boolean isReference(ItemStack item)
    {
        PersistentDataContainerView pdc = view(item);
        return pdc != null && pdc.has(MOB_ID);
    }

    /** Resolve once per throw. Never expose an inline copy of a server-backed ball. */
    public static final class Contents
    {
        private final ItemStack item;
        private final MobStore.Snapshot record;

        private Contents(ItemStack item, MobStore.Snapshot record)
        {
            this.item = item;
            this.record = record;
        }

        public String name() { return read(item, NAME, PersistentDataType.STRING, null); }
        public int maxUsages() { return read(item, MAX_USES, PersistentDataType.INTEGER, 1); }
        public int usages()
        {
            // Older unlimited balls can have a stale zero counter.
            return maxUsages() == -1 ? -1 : Math.max(0, read(item, USES, PersistentDataType.INTEGER, 1));
        }

        public CaughtMob mob()
        {
            if (item.getAmount() != 1) return null;
            return CaughtMob.readFrom(read(item, MOB, PersistentDataType.TAG_CONTAINER, null), record);
        }

        public ItemStack emptyAfterRelease()
        {
            return usages() == 0 ? null : clearMob(item.clone());
        }
    }

    public static Contents resolve(ItemStack item)
    {
        PersistentDataContainerView pdc = view(item);
        if (pdc == null) return null;
        if (!pdc.has(MOB_ID)) return new Contents(item, null);
        if (!pdc.has(MOB_ID, PersistentDataType.STRING) || pdc.getKeys().stream()
                .anyMatch(key -> key.getNamespace().equals(Constants.NAMESPACE) && !key.equals(MOB_ID)))
            return null;
        try
        {
            String value = pdc.get(MOB_ID, PersistentDataType.STRING);
            if (value == null || value.length() != 36) return null;
            UUID id = UUID.fromString(value);
            if (!id.toString().equals(value)) return null;
            MobStore.Snapshot record = Main.inst.mobStore().snapshot(id);
            ItemStack stored = ItemStack.deserializeBytes(record.data());
            return validRecord(stored) ? new Contents(stored, record) : null;
        }
        catch (IOException | RuntimeException ex)
        {
            if (Settings.get().debug) Main.inst.getLogger().warning("Cannot read server ball record ("
                    + ex.getClass().getSimpleName() + ").");
            return null;
        }
    }

    // Apply identical checks before removing a mob and when reading the record back.
    private static boolean validRecord(ItemStack item)
    {
        PersistentDataContainerView data = view(item);
        return data != null && item.getAmount() == 1 && !data.has(MOB_ID)
                && read(item, MARKER, PersistentDataType.BOOLEAN, false)
                && data.has(NAME, PersistentDataType.STRING) && data.has(MOB, PersistentDataType.TAG_CONTAINER)
                && data.has(USES, PersistentDataType.INTEGER) && data.has(MAX_USES, PersistentDataType.INTEGER);
    }

    public static String getName(ItemStack item)
    {
        Contents contents = resolve(item);
        return contents == null ? null : contents.name();
    }
    public static int getMaxUsages(ItemStack item)
    {
        Contents contents = resolve(item);
        return contents == null ? 1 : contents.maxUsages();
    }
    public static int getUsages(ItemStack item)
    {
        Contents contents = resolve(item);
        return contents == null ? 1 : contents.usages();
    }
    public static double getCatchSuccess(ItemStack item)
    {
        Contents contents = resolve(item);
        return contents == null ? 100.0 : read(contents.item, CHANCE, PersistentDataType.DOUBLE, 100.0);
    }
    public static boolean is(ItemStack item)
    {
        PersistentDataContainerView pdc = view(item);
        return pdc != null && (pdc.has(MOB_ID) || (pdc.has(MARKER, PersistentDataType.BOOLEAN)
                && Boolean.TRUE.equals(pdc.get(MARKER, PersistentDataType.BOOLEAN))));
    }

    /** Repair implicit italics on old items without rebuilding their lore or decoding the mob. */
    public static boolean removeItalicFormatting(ItemStack item)
    {
        if (!is(item)) return false;
        ItemMeta meta = item.getItemMeta();
        boolean changed = false;
        Component name = meta.displayName();
        if (name != null && name.decoration(TextDecoration.ITALIC) == TextDecoration.State.NOT_SET)
        {
            meta.displayName(name.decoration(TextDecoration.ITALIC, false));
            changed = true;
        }
        List<Component> lore = meta.lore();
        if (lore != null && lore.stream().anyMatch(text -> text.decoration(TextDecoration.ITALIC) == TextDecoration.State.NOT_SET))
        {
            meta.lore(lore.stream().map(text -> text.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)).toList());
            changed = true;
        }
        return changed && item.setItemMeta(meta);
    }

    public static boolean hasMob(ItemStack item)
    {
        PersistentDataContainerView pdc = view(item);
        // A corrupt or unknown payload must never be overwritten by a fresh capture.
        return pdc != null && (pdc.has(MOB) || pdc.has(MOB_ID));
    }

    public boolean depleted(ItemStack item)
    {
        return getUsages(item) == 0;
    }

    public static ItemStack reduceUsages(ItemStack stack, int amount)
    {
        return reduceUsages(stack, amount, null);
    }

    public static ItemStack reduceUsages(ItemStack stack, int amount, Entity target)
    {
        if (!is(stack) || isReference(stack)) return stack;
        int previous = getUsages(stack);
        int remaining = remainingUses(previous, amount);
        return previous == remaining ? stack : updateLore(stack, target, null, remaining);
    }

    static int remainingUses(int current, int spent)
    {
        return spent <= 0 || current < 0 ? current : Math.max(0, current - spent);
    }

    public static ItemStack catchMob(ItemStack stack, Entity target)
    {
        return catchMob(stack, target, false);
    }

    /** A successful throw applies its usage cost and full lore in one meta edit. */
    public static ItemStack catchMob(ItemStack stack, Entity target, boolean spendUse)
    {
        if (!is(stack) || stack.getAmount() != 1 || hasMob(stack)) return null;
        int uses = getUsages(stack);
        if (spendUse && uses == 0) return null;
        if (spendUse) uses = remainingUses(uses, 1);
        CaughtMob saved = new CaughtMob(target);
        int bytes = saved.approxDataSize();
        if (bytes > Constants.MAX_DATA_SIZE || !saved.validPayload())
        {
            Main.inst.getLogger().warning("Skipping oversized or unreadable " + target.getType() + " payload (" + bytes + " bytes).");
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        PersistentDataContainer sub = pdc.getAdapterContext().newPersistentDataContainer();
        saved.writeTo(sub);
        pdc.set(MOB, PersistentDataType.TAG_CONTAINER, sub);
        pdc.set(UNIQUE, PersistentDataType.STRING, UUID.randomUUID().toString());
        pdc.set(USES, PersistentDataType.INTEGER, uses);
        Settings settings = Settings.get();
        Ball original = settings.balls.byItemStack(stack);
        double chance = refreshChance(pdc, stack, original);
        if (settings.storageMode == Settings.StorageMode.SERVER)
        {
            if (original == null) return null;
            ItemStack stored = stack.clone();
            // Only the original ball metadata and mob payload are needed for restoration.
            meta.lore(null);
            if (!stored.setItemMeta(meta) || !validRecord(stored)) return null;
            return original.store(stored, settings.lang);
        }
        meta.lore(filledLore(settings.lang, uses, getMaxUsages(stack), chance, original, target, saved));
        return stack.setItemMeta(meta) ? stack : null;
    }

    private ItemStack store(ItemStack stored, CustomConfigFile lang)
    {
        ItemStack reference = getProjectileModel();
        ItemMeta appearance = reference.getItemMeta();
        appearance.lore(List.of(line(lang.getColored("server-ball-lore"))));
        UUID id = null;
        try
        {
            id = Main.inst.mobStore().save(stored.serializeAsBytes());
            appearance.getPersistentDataContainer().set(MOB_ID, PersistentDataType.STRING, id.toString());
            if (!reference.setItemMeta(appearance)) throw new IllegalStateException("Cannot prepare reference");
            return reference;
        }
        catch (IOException | RuntimeException ex)
        {
            if (id != null) discard(id);
            Main.inst.getLogger().warning("Could not save captured mob (" + ex.getClass().getSimpleName()
                    + "). Check the PocketMobs/mobs directory and available disk space.");
            return null;
        }
    }

    /** Only for a newly captured ball that was never given to a player. */
    public static void discardUnissued(ItemStack stack)
    {
        String value = read(stack, MOB_ID, PersistentDataType.STRING, null);
        if (value != null) discard(UUID.fromString(value));
    }

    private static void discard(UUID id)
    {
        try (MobStore.Claim claim = Main.inst.mobStore().claim(id)) { claim.commit(); }
        catch (IOException | RuntimeException ex)
        {
            Main.inst.getLogger().warning("Could not clean up an unissued ball record (" + ex.getClass().getSimpleName() + ").");
        }
    }

    public static CaughtMob getStoredMob(ItemStack stack)
    {
        if (!is(stack) || stack.getAmount() != 1) return null;
        Contents contents = resolve(stack);
        return contents == null ? null : contents.mob();
    }

    public static EntityType getStoredMobType(ItemStack stack)
    {
        CaughtMob saved = getStoredMob(stack);
        return saved == null ? null : saved.type;
    }

    /** Only the caller commits the empty ball, and only if this returns a live mob. */
    public static Entity freeMob(ItemStack stack, Location location)
    {
        CaughtMob saved = getStoredMob(stack);
        return saved == null ? null : saved.spawnEntity(location);
    }

    public static Entity freeMob(Item drop, Location location)
    {
        return drop == null ? null : freeMob(drop.getItemStack(), location);
    }

    public static ItemStack removeMob(ItemStack stack)
    {
        if (!is(stack)) return stack;
        Contents contents = resolve(stack);
        if (contents == null) return stack;
        return clearMob(contents.record == null ? stack : contents.item.clone());
    }

    private static ItemStack clearMob(ItemStack stack)
    {
        ItemMeta meta = stack.getItemMeta();
        meta.getPersistentDataContainer().remove(MOB);
        meta.getPersistentDataContainer().remove(UNIQUE);
        Settings settings = Settings.get();
        Ball original = settings.balls.byItemStack(stack);
        double chance = refreshChance(meta.getPersistentDataContainer(), stack, original);
        meta.lore(emptyLore(settings.lang, getUsages(stack), getMaxUsages(stack), chance, original));
        if (!stack.setItemMeta(meta)) throw new IllegalStateException("Could not prepare empty ball");
        return stack;
    }

    private static double refreshChance(PersistentDataContainer pdc, ItemStack stack, Ball original)
    {
        if (original == null) return getCatchSuccess(stack);
        pdc.set(CHANCE, PersistentDataType.DOUBLE, original.catchSuccessPercentage);
        return original.catchSuccessPercentage;
    }

    public static ItemStack updateLore(ItemStack stack)
    {
        return updateLore(stack, null);
    }

    public static ItemStack updateLore(ItemStack stack, Entity target)
    {
        return updateLore(stack, target, null);
    }

    public static ItemStack updateLore(ItemStack stack, Entity target, CaughtMob saved)
    {
        if (isReference(stack)) return stack;
        return updateLore(stack, target, saved, getUsages(stack));
    }

    private static ItemStack updateLore(ItemStack stack, Entity target, CaughtMob saved, int uses)
    {
        if (!is(stack)) return stack;
        Settings settings = Settings.get();
        Ball original = settings.balls.byItemStack(stack);
        ItemMeta meta = stack.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(USES, PersistentDataType.INTEGER, uses);
        double chance = refreshChance(pdc, stack, original);
        if (pdc.has(MOB))
        {
            if (saved == null) saved = CaughtMob.readFrom(read(stack, MOB, PersistentDataType.TAG_CONTAINER, null));
            if (saved == null) return stack;
            meta.lore(filledLore(settings.lang, uses, getMaxUsages(stack), chance, original, target, saved));
        }
        else meta.lore(emptyLore(settings.lang, uses, getMaxUsages(stack), chance, original));
        if (!stack.setItemMeta(meta)) throw new IllegalStateException("Could not update ball lore");
        return stack;
    }

    private static Component line(String text)
    {
        return LEGACY.deserialize(text).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static List<Component> commonLore(CustomConfigFile lang, int uses, double chance)
    {
        List<Component> lines = new ArrayList<>();
        lines.add(line(lang.getColored("usages").replace("{value}", uses < 0 ? "∞" : Integer.toString(uses))));
        lines.add(line(lang.getColored("catch-chance").replace("{value}", chance + "%")));
        return lines;
    }

    private static List<Component> emptyLore(CustomConfigFile lang, int uses, int maximum, double chance, Ball original)
    {
        if (original != null && original.emptyTemplate != null)
            return original.emptyTemplate.render(uses, maximum, chance, Component.empty(), 0, original.catchableLore);
        List<Component> lines = commonLore(lang, uses, chance);
        lines.add(line(lang.getColored("catchable-mobs")));
        if (original != null) lines.addAll(original.catchableLore);
        return lines;
    }

    private static List<Component> filledLore(CustomConfigFile lang, int uses, int maximum, double chance,
                                             Ball original, Entity target, CaughtMob saved)
    {
        Component name = target == null ? null : target.customName();
        if (original != null && original.filledTemplate != null)
        {
            if (name == null) name = Component.translatable(saved.type.translationKey()).color(NamedTextColor.GRAY);
            return original.filledTemplate.render(uses, maximum, chance, name, saved.getLife(),
                    saved.getDisplayLoreLines().stream().map(Ball::line).toList());
        }
        List<Component> lines = commonLore(lang, uses, chance);
        if (name == null)
            lines.add(line(lang.getColored("mob-name-prefix"))
                    .append(Component.translatable(saved.type.translationKey()).color(NamedTextColor.GRAY)));
        else
            lines.add(line(lang.getColored("mob-name-line").replace("{value}", LEGACY.serialize(name))));
        for (String detail : saved.getDisplayLoreLines()) lines.add(line(detail));
        if (saved.getLife() > 0)
            lines.add(line(lang.getColored("mob-life").replace("{value}", Double.toString(saved.getLife()))));
        return lines;
    }

    public boolean isCatchableMob(Entity entity)
    {
        return entity instanceof Mob && !matches(blacklistedEntities, entity) && matches(catchableEntities, entity);
    }

    private static boolean matches(Set<String> rules, Entity entity)
    {
        return rules.contains("ALL_MOBS") || rules.contains(entity.getType().name())
                || entity instanceof Monster && rules.contains("ALL_MONSTERS")
                || entity instanceof Animals && rules.contains("ALL_ANIMALS")
                || entity instanceof Fish && rules.contains("ALL_FISH")
                || entity instanceof WaterMob && rules.contains("ALL_WATER_MOBS");
    }

    public void playEffect(BallEffectType type, Location location)
    {
        BallEffect effect = switch (type)
        {
            case CATCH -> catchEffect;
            case FREE -> freeEffect;
            case MISSED -> missedEffect;
            case NOT_SPAWNED -> notSpawnedEffect;
        };
        if (effect == null || location.getWorld() == null) return;
        if (effect.particleData() != null) effect.particleData().spawn(location);
        SoundData sound = effect.soundData();
        if (sound != null) location.getWorld().playSound(location, sound.sound, sound.volume, sound.pitch);
    }

    public boolean rollDice()
    {
        return succeeds(catchSuccessPercentage, ThreadLocalRandom.current().nextDouble(100.0));
    }

    static boolean succeeds(double chance, double roll)
    {
        return roll < chance;
    }
}
