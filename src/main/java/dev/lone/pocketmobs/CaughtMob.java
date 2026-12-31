package dev.lone.pocketmobs;

import dev.lone.pocketmobs.storage.MobStore;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Villager;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** One Paper entity payload plus small, display-only fields. Never load an entity to render lore. */
public final class CaughtMob
{
    private static final NamespacedKey K_TYPE = Constants.key("mob_type");
    private static final NamespacedKey K_BYTES = Constants.key("mob_bytes");
    private static final NamespacedKey K_VERSION = Constants.key("mob_version");
    private static final NamespacedKey K_NBT = Constants.key("mob_nbt"); // 2.0 SNBT
    private static final NamespacedKey K_HEALTH = Constants.key("mob_health");
    private static final NamespacedKey K_VILLAGER = Constants.key("mob_villager");
    private static final NamespacedKey K_HORSE = Constants.key("mob_horse");
    private static final NamespacedKey K_VARIANT = Constants.key("mob_variant");

    public final EntityType type;
    final byte[] data;
    final CompoundBinaryTag decoded;
    final String legacySnbt;
    final MobStore.Snapshot record;
    private final int dataVersion;
    private final double health;
    String villagerData;
    String horseData;
    String variantData;

    public CaughtMob(Entity entity)
    {
        if (!(entity instanceof Mob mob) || !isSupported(mob.getType()) || !mob.isValid()
                || mob.isDead() || !mob.isPersistent())
            throw new IllegalArgumentException("Cannot store this entity");

        type = mob.getType();
        health = mob.getHealth();
        dataVersion = CaughtMobSpawnSupport.dataVersion();
        data = CaughtMobSpawnSupport.serialize(mob);
        decoded = MobDataCodec.decode(data, type.getKey().toString(), dataVersion);
        legacySnbt = null;
        record = null;

        try
        {
            if (mob instanceof Villager villager) CaughtMobVillagerSupport.saveVillagerData(this, villager);
            if (mob instanceof AbstractHorse horse) CaughtMobHorseSupport.saveHorseData(this, horse);
            CaughtMobVariantSupport.saveVariantData(this, mob);
        }
        catch (RuntimeException ex)
        {
            Main.inst.getLogger().warning("Could not read optional lore for " + type + ": " + ex.getClass().getSimpleName());
        }
        if (Settings.get().debug) Main.inst.getLogger().info("Serialized " + type + " (" + data.length + " bytes)");
    }

    private CaughtMob(EntityType type, byte[] data, String legacySnbt, int version, double health,
                      PersistentDataContainer sub, MobStore.Snapshot record)
    {
        this.record = record;
        this.type = type;
        this.data = data;
        this.legacySnbt = legacySnbt;
        this.dataVersion = version;
        decoded = data == null ? null : MobDataCodec.decode(data, type.getKey().toString(), version);
        this.health = health;
        villagerData = sub.get(K_VILLAGER, PersistentDataType.STRING);
        horseData = sub.get(K_HORSE, PersistentDataType.STRING);
        variantData = sub.get(K_VARIANT, PersistentDataType.STRING);
    }

    static boolean isBoss(EntityType type)
    {
        return switch (type)
        {
            case ENDER_DRAGON, WITHER, ELDER_GUARDIAN, RAVAGER, WARDEN -> true;
            default -> false;
        };
    }

    static boolean isSupported(EntityType type)
    {
        Class<? extends Entity> clazz = type.getEntityClass();
        return clazz != null && Mob.class.isAssignableFrom(clazz) && !isBoss(type);
    }

    public double getLife()
    {
        return health;
    }

    public String getDisplayName()
    {
        return CaughtMobDisplaySupport.getDisplayName(this);
    }

    public List<String> getDisplayLoreLines()
    {
        return CaughtMobDisplaySupport.getDisplayLoreLines(this);
    }

    public EntityType getType()
    {
        return type;
    }

    public int approxDataSize()
    {
        return (data != null ? data.length : size(legacySnbt))
                + size(villagerData) + size(horseData) + size(variantData);
    }

    private static int size(String text)
    {
        return text == null ? 0 : text.getBytes(StandardCharsets.UTF_8).length;
    }

    public boolean validPayload()
    {
        return data == null || decoded != null;
    }

    public void writeTo(PersistentDataContainer sub)
    {
        if (record != null) throw new IllegalStateException("Cannot embed a server-backed mob in an item");
        sub.set(K_TYPE, PersistentDataType.STRING, type.name());
        if (data != null)
        {
            sub.set(K_BYTES, PersistentDataType.BYTE_ARRAY, data);
            sub.set(K_VERSION, PersistentDataType.INTEGER, dataVersion);
            sub.set(K_HEALTH, PersistentDataType.DOUBLE, health);
        }
        else
        {
            sub.set(K_NBT, PersistentDataType.STRING, legacySnbt);
        }
        putString(sub, K_VILLAGER, villagerData);
        putString(sub, K_HORSE, horseData);
        putString(sub, K_VARIANT, variantData);
    }

    private static void putString(PersistentDataContainer sub, NamespacedKey key, String value)
    {
        if (value != null && !value.isEmpty())
            sub.set(key, PersistentDataType.STRING, value);
    }

    /** Reject ambiguous or unreadable data. The caller retains the original filled item. */
    public static CaughtMob readFrom(PersistentDataContainer sub)
    {
        return readFrom(sub, null);
    }

    public static CaughtMob readFrom(PersistentDataContainer sub, MobStore.Snapshot record)
    {
        if (sub == null) return null;
        try
        {
            String name = sub.get(K_TYPE, PersistentDataType.STRING);
            if (name == null || sub.has(K_BYTES) == sub.has(K_NBT)) return null;
            EntityType type = EntityType.valueOf(name);
            if (!isSupported(type)) return null;

            int version = sub.getOrDefault(K_VERSION, PersistentDataType.INTEGER, 0);
            if (version > CaughtMobSpawnSupport.dataVersion() || (sub.has(K_BYTES) && version <= 0)) return null;
            byte[] data = sub.get(K_BYTES, PersistentDataType.BYTE_ARRAY);
            String legacy = sub.get(K_NBT, PersistentDataType.STRING);
            if (data == null ? legacy == null || legacy.isBlank() : data.length == 0) return null;
            double health = sub.getOrDefault(K_HEALTH, PersistentDataType.DOUBLE, 0.0);
            CaughtMob mob = new CaughtMob(type, data, legacy, version, health, sub, record);
            int limit = data == null ? Constants.MAX_LEGACY_DATA_SIZE : Constants.MAX_DATA_SIZE;
            return mob.approxDataSize() <= limit && mob.validPayload() ? mob : null;
        }
        catch (IllegalArgumentException | ClassCastException ex)
        {
            return null;
        }
    }

    public Entity spawnEntity(Location location)
    {
        return CaughtMobSpawnSupport.spawn(this, location);
    }
}
