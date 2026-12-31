package dev.lone.pocketmobs.utils;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;

import java.lang.reflect.Method;
import java.util.UUID;

/** Optional Dominion checks for player throws. Use the API's declared DTO types. */
public final class DominionProtectionUtils
{
    private static final ProtectionHook<Api> DOMINION = new ProtectionHook<>("Dominion", Api::bind);

    private DominionProtectionUtils() {}

    public static boolean canCatchMob(Player player, Entity target, Location location)
    {
        return DOMINION.allows(api -> api.allows(player, location, target instanceof Villager,
                target instanceof Monster, false));
    }

    public static boolean canReleaseMob(Player player, EntityType type, Location location)
    {
        return DOMINION.allows(api -> api.allows(player, location, type == EntityType.VILLAGER,
                isMonster(type), true));
    }

    static boolean isMonster(EntityType type)
    {
        Class<?> entity = type.getEntityClass();
        return entity != null && Monster.class.isAssignableFrom(entity);
    }

    record Api(Method instance, Method claimAt, Method check, Method owner, Method member, Method group,
               Method groupFlag, Object animalFlag, Object monsterFlag, Object villagerFlag)
    {
        static Api bind(ClassLoader loader) throws ReflectiveOperationException
        {
            Class<?> api = loader.loadClass("cn.lunadeer.dominion.api.DominionAPI");
            Class<?> flag = loader.loadClass("cn.lunadeer.dominion.api.dtos.flag.PriFlag");
            Class<?> flags = loader.loadClass("cn.lunadeer.dominion.api.dtos.flag.Flags");
            Method claim = api.getMethod("getDominion", Location.class);
            Method member = api.getMethod("getMember", claim.getReturnType(), Player.class);
            Method group = api.getMethod("getGroup", member.getReturnType());
            return new Api(api.getMethod("getInstance"), claim,
                    api.getMethod("checkPrivilegeFlag", Location.class, flag, Player.class),
                    claim.getReturnType().getMethod("getOwner"), member, group,
                    group.getReturnType().getMethod("getFlagValue", flag),
                    flags.getField("ANIMAL_KILLING").get(null),
                    flags.getField("MONSTER_KILLING").get(null),
                    flags.getField("VILLAGER_KILLING").get(null));
        }

        boolean allows(Player player, Location location, boolean villager, boolean monster, boolean release)
                throws ReflectiveOperationException
        {
            Object api = instance.invoke(null);
            Object claim = claimAt.invoke(api, location);
            if (claim == null) return true;
            if (monster && release && !mayReleaseMonster(api, claim, player, player.getUniqueId())) return false;
            Object flag = villager ? villagerFlag : monster ? monsterFlag : animalFlag;
            return Boolean.TRUE.equals(check.invoke(api, location, flag, player));
        }

        // A visitor's ordinary killing privilege alone never permits monster release.
        boolean mayReleaseMonster(Object api, Object claim, Player player, UUID playerId) throws ReflectiveOperationException
        {
            if (playerId.equals(owner.invoke(claim))) return true;
            Object membership = member.invoke(api, claim, player);
            if (membership == null) return false;
            Object assignedGroup = group.invoke(api, membership);
            return assignedGroup != null && Boolean.TRUE.equals(groupFlag.invoke(assignedGroup, monsterFlag));
        }
    }
}
