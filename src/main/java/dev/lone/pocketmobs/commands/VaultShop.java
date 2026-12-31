package dev.lone.pocketmobs.commands;

import dev.lone.pocketmobs.Main;
import dev.lone.pocketmobs.data.Ball;
import dev.lone.pocketmobs.utils.CustomConfigFile;
import dev.lone.pocketmobs.utils.InvUtil;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.logging.Level;

/** Loaded only when Vault is available. All steps run on the purchasing player's thread. */
final class VaultShop
{
    private VaultShop() {}

    static String purchase(Player player, Ball ball, CustomConfigFile lang)
    {
        Economy economy = Bukkit.getServicesManager().load(Economy.class);
        if (economy == null || economy != Main.economy) return lang.getColored("economy-not-available");
        double price = ball.buyPrice;
        String success = lang.getColored("successfully-bought").replace("{name}", ball.displayName);
        ItemStack stack = ball.getItemStack();
        if (!player.isOnline() || InvUtil.planDelivery(player.getInventory(), stack, ball.buyAmount) == null)
            return lang.getColored("inventory-full");

        try
        {
            double balance = economy.getBalance(player);
            if (!Double.isFinite(balance) || balance < 0) return lang.getColored("balance-query-failed");
            if (balance < price) return lang.getColored("insufficient-money");
            if (!economy.withdrawPlayer(player, price).transactionSuccess())
                return lang.getColored("withdraw-failed");
        }
        catch (RuntimeException ex)
        {
            Main.inst.getLogger().log(Level.WARNING, "Vault payment failed for " + player.getUniqueId(), ex);
            return lang.getColored("withdraw-failed");
        }

        // A provider can change the inventory during withdrawal. Plan again on current
        // storage slots, then deliver the entire purchase or refund without dropping items.
        try
        {
            ItemStack[] plan = InvUtil.planDelivery(player.getInventory(), stack, ball.buyAmount);
            if (plan != null && player.isOnline())
            {
                player.getInventory().setStorageContents(plan);
                return success;
            }
        }
        catch (RuntimeException ex)
        {
            Main.inst.getLogger().log(Level.WARNING, "Shop delivery failed for " + player.getUniqueId(), ex);
        }
        try
        {
            if (!economy.depositPlayer(player, price).transactionSuccess())
                Main.inst.getLogger().severe("Refund of " + price + " failed for " + player.getUniqueId());
        }
        catch (RuntimeException ex)
        {
            Main.inst.getLogger().log(Level.SEVERE, "Could not refund " + price + " to " + player.getUniqueId(), ex);
        }
        return lang.getColored("purchase-delivery-failed");
    }
}
