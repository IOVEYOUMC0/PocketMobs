package dev.lone.pocketmobs;

import org.bukkit.entity.Villager;

/** The native payload stores trades and reputation. Only these details appear in the lore. */
final class CaughtMobVillagerSupport {
    private CaughtMobVillagerSupport() {
    }

    static void saveVillagerData(CaughtMob mob, Villager villager) {
        mob.villagerData = "profession:" + villager.getProfession().getKey().getKey()
                + ";type:" + villager.getVillagerType().getKey().getKey()
                + ";level:" + villager.getVillagerLevel() + ";";
    }
}
