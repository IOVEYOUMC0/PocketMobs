package dev.lone.pocketmobs.utils;

import dev.lone.pocketmobs.Settings;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;

import java.lang.reflect.Method;
import java.util.Optional;

/** MyPet-managed mobs must stay with their plugin, even if the thrower owns them. */
public final class PetProtection
{
    private static final ProtectionHook<MyPet> MY_PET = new ProtectionHook<>("MyPet", MyPet::bind);

    private PetProtection() {}

    public static String rejection(Settings settings, Player player, Mob mob)
    {
        if (settings.blockOtherPlayersPets && belongsToOther(player, mob))
            return "cant-catch-tamed-pet";
        if (settings.blockPetPluginPets && isPetPluginMob(mob))
            return "cant-catch-plugin-pet";
        return null;
    }

    public static boolean belongsToOther(Player player, Mob mob)
    {
        if (mob instanceof Tameable tameable && tameable.isTamed()
                && !player.getUniqueId().equals(tameable.getOwnerUniqueId())) return true;
        return mob.isLeashed() && mob.getLeashHolder() instanceof Player holder
                && !player.getUniqueId().equals(holder.getUniqueId());
    }

    public static boolean isPetPluginMob(Entity entity)
    {
        return entity != null && !MY_PET.allows(api -> api.canCatch(entity));
    }

    record MyPet(Class<?> marker, Method manager, Method petFromEntity)
    {
        static MyPet bind(ClassLoader loader) throws ReflectiveOperationException
        {
            Class<?> marker = null;
            try
            {
                marker = loader.loadClass("de.Keyle.MyPet.api.entity.MyPetBukkitEntity");
            }
            catch (ClassNotFoundException ignored)
            {
                // MyPet 4 uses a manager lookup in place of the 3.x entity interface.
            }
            try
            {
                Method manager = loader.loadClass("de.Keyle.MyPet.MyPetApi").getMethod("getPetManager");
                Method lookup = manager.getReturnType().getMethod("getPetFromEntity", Entity.class);
                return new MyPet(marker, manager, lookup);
            }
            catch (ReflectiveOperationException ex)
            {
                if (marker == null) throw ex;
                return new MyPet(marker, null, null);
            }
        }

        boolean canCatch(Entity entity) throws ReflectiveOperationException
        {
            if (marker != null && marker.isInstance(entity)) return false;
            if (manager == null) return true;
            Object pets = manager.invoke(null);
            if (pets == null) throw new IllegalStateException("MyPet manager unavailable");
            Object pet = petFromEntity.invoke(pets, entity);
            return pet == null || pet instanceof Optional<?> value && value.isEmpty();
        }
    }
}
