package dev.lone.pocketmobs.utils;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Contract doubles for the optional integrations. No external plugin is loaded. */
class ProtectionIntegrationTest {
    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID MEMBER = UUID.randomUUID();
    private static final UUID GUEST = UUID.randomUUID();

    private static ClassLoader classes(Map<String, Class<?>> classes) {
        return new ClassLoader() {
            @Override
            public Class<?> loadClass(String name) throws ClassNotFoundException {
                Class<?> type = classes.get(name);
                if (type == null) throw new ClassNotFoundException(name);
                return type;
            }
        };
    }

    @Test
    void myPetUsesTheMarkerOrLiveManagerAndRejectsMissingApis() throws Exception {
        var legacy = PetProtection.MyPet.bind(classes(Map.of("de.Keyle.MyPet.api.entity.MyPetBukkitEntity", MobMarker.class)));
        assertSame(MobMarker.class, legacy.marker());
        assertNull(legacy.manager());

        var modern = PetProtection.MyPet.bind(classes(Map.of("de.Keyle.MyPet.MyPetApi", PetApi.class)));
        PetApi.pet = null;
        assertTrue(modern.canCatch(null));
        PetApi.pet = Optional.empty();
        assertTrue(modern.canCatch(null));
        PetApi.pet = new Object();
        assertFalse(modern.canCatch(null));
        assertThrows(ClassNotFoundException.class, () -> PetProtection.MyPet.bind(classes(Map.of())));
    }

    private DominionProtectionUtils.Api dominion() throws Exception {
        return DominionProtectionUtils.Api.bind(classes(Map.of(
                "cn.lunadeer.dominion.api.DominionAPI", Dominion.class,
                "cn.lunadeer.dominion.api.dtos.flag.PriFlag", Flag.class,
                "cn.lunadeer.dominion.api.dtos.flag.Flags", Flag.class)));
    }

    @Test
    void dominionChecksTheCorrectLivePrivilege() throws Exception {
        var api = dominion();
        Dominion.INSTANCE.allowed = Flag.VILLAGER_KILLING;
        assertTrue(api.allows(null, null, true, false, false));
        assertFalse(api.allows(null, null, false, false, false));
        Dominion.INSTANCE.allowed = Flag.ANIMAL_KILLING;
        assertTrue(api.allows(null, null, false, false, true));
        assertFalse(api.allows(null, null, false, true, false));
        Dominion.INSTANCE.allowed = Flag.MONSTER_KILLING;
        assertTrue(api.allows(null, null, false, true, false));
    }

    @Test
    void dominionMonsterReleaseRequiresOwnerOrPrivilegedGroup() throws Exception {
        var api = dominion();
        var plugin = new Dominion();
        Claim claim = new Claim(OWNER);
        assertTrue(api.mayReleaseMonster(plugin, claim, null, OWNER));
        assertFalse(api.mayReleaseMonster(plugin, claim, null, GUEST));
        plugin.group = new Group(false);
        assertFalse(api.mayReleaseMonster(plugin, claim, null, MEMBER));
        plugin.group = new Group(true);
        assertTrue(api.mayReleaseMonster(plugin, claim, null, MEMBER));
    }

    @Test
    void homeIndexChecksTheCorrectWorldAndMember() throws Exception {
        assertTrue(PerfectSelfWorldProtectionUtils.permits(Home.class, GUEST, "world"));
        assertTrue(PerfectSelfWorldProtectionUtils.permits(Home.class, OWNER, "home"));
        assertTrue(PerfectSelfWorldProtectionUtils.permits(Home.class, MEMBER, "home_nether"));
        assertFalse(PerfectSelfWorldProtectionUtils.permits(Home.class, GUEST, "home"));
        assertThrows(NoSuchFieldException.class,
                () -> PerfectSelfWorldProtectionUtils.permits(Object.class, GUEST, "home"));
    }

    public enum Flag {MONSTER_KILLING, VILLAGER_KILLING, ANIMAL_KILLING}

    interface MobMarker {
    }

    public static class PetApi {
        static Object pet;

        public static PetApi getPetManager() {
            return new PetApi();
        }

        public Object getPetFromEntity(Entity entity) {
            return pet;
        }
    }

    public record Claim(UUID owner) {
        public UUID getOwner() {
            return owner;
        }
    }

    public record Group(boolean enabled) {
        public boolean getFlagValue(Flag flag) {
            return flag == Flag.MONSTER_KILLING && enabled;
        }
    }

    public static class Dominion {
        static final Dominion INSTANCE = new Dominion();
        Group group;
        Flag allowed;

        public static Dominion getInstance() {
            return INSTANCE;
        }

        public Claim getDominion(Location location) {
            return new Claim(OWNER);
        }

        public String getMember(Claim claim, Player player) {
            return group == null ? null : "member";
        }

        public Group getGroup(String member) {
            return group;
        }

        public boolean checkPrivilegeFlag(Location location, Flag flag, Player player) {
            return flag == allowed;
        }
    }

    public static class Home {
        public static final Home statusManager = new Home();
        public static final Home playerInfoManager = statusManager;
        private final Map<UUID, Home> worldIndexes = Map.of(OWNER, this);
        private final Map<Integer, List<String>> worlds = Map.of(5, List.of("home", "home_nether"));

        public Home getWorldInfo(String owner, int id) {
            return owner.equals(OWNER.toString()) && id == 5 ? this : null;
        }

        public boolean isMember(String player) {
            return MEMBER.toString().equals(player);
        }
    }
}
