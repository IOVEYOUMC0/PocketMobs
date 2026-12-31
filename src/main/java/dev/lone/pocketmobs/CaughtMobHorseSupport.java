package dev.lone.pocketmobs;

import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Horse;
import org.bukkit.inventory.ItemStack;

final class CaughtMobHorseSupport
{
    private CaughtMobHorseSupport() {}

    static void saveHorseData(CaughtMob mob, AbstractHorse horse)
    {
        StringBuilder data = new StringBuilder();
        if (horse.isTamed()) data.append("tamed:true;");
        ItemStack saddle = horse.getInventory().getSaddle();
        if (saddle != null && !saddle.isEmpty()) data.append("saddled:true;");

        if (horse instanceof Horse h)
        {
            data.append("color:").append(h.getColor().name()).append(';');
            data.append("style:").append(h.getStyle().name()).append(';');
            ItemStack armor = h.getInventory().getArmor();
            if (armor != null && !armor.isEmpty()) data.append("armor:").append(armor.getType().name()).append(';');
        }
        AttributeInstance jump = horse.getAttribute(Attribute.JUMP_STRENGTH);
        if (jump != null) data.append("jump:").append(jump.getBaseValue()).append(';');
        mob.horseData = data.toString();
    }
}
