package dev.lone.pocketmobs.utils;

import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

public final class InvUtil
{
    private InvUtil() {}

    /** Plan a purchase in storage slots only. Do not mutate live stacks while checking space. */
    public static ItemStack[] planDelivery(Inventory inventory, ItemStack template, int amount)
    {
        if (amount <= 0 || template == null || template.isEmpty()) return null;
        ItemStack[] plan = inventory.getStorageContents().clone();
        int max = Math.min(inventory.getMaxStackSize(), template.getMaxStackSize());
        for (int i = 0; i < plan.length && amount > 0; i++)
        {
            ItemStack slot = plan[i];
            if (slot == null || slot.isEmpty() || slot.getAmount() >= max || !slot.isSimilar(template)) continue;
            int count = Math.min(amount, max - slot.getAmount());
            plan[i] = slot.asQuantity(slot.getAmount() + count);
            amount -= count;
        }
        for (int i = 0; i < plan.length && amount > 0; i++)
        {
            if (plan[i] != null && !plan[i].isEmpty()) continue;
            int count = Math.min(amount, max);
            plan[i] = template.asQuantity(count);
            amount -= count;
        }
        return amount == 0 ? plan : null;
    }

    public static void giveItem(Player player, ItemStack stack)
    {
        for (ItemStack overflow : player.getInventory().addItem(stack).values())
        {
            player.getWorld().dropItem(player.getLocation(), overflow, item -> {
                item.setOwner(player.getUniqueId());
                item.setPickupDelay(0);
            });
        }
    }
}
