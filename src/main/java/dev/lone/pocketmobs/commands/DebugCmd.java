package dev.lone.pocketmobs.commands;

import dev.lone.pocketmobs.Constants;
import dev.lone.pocketmobs.Settings;
import org.bukkit.Bukkit;
import dev.lone.pocketmobs.data.Ball;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

public class DebugCmd
{
    public boolean handle(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args)
    {
        if (!(sender instanceof Player player)) return true;

        if (player.hasPermission(Constants.Permissions.ADMIN_DEBUG))
        {
            ItemStack heldItem = player.getInventory().getItemInMainHand();
            if (heldItem.isEmpty())
            {
                player.sendMessage(Settings.get().lang.component("debug-hold-item"));
                return true;
            }

            // Avoid writing mob contents, player names or large binary arrays to the log.
            String summary = heldItem.getType() + " x" + heldItem.getAmount();
            if (Ball.is(heldItem))
            {
                Ball.Contents contents = Ball.resolve(heldItem);
                summary += " storage=" + (Ball.isReference(heldItem) ? "server" : "item")
                        + (contents == null ? " unavailable" : " ball=" + contents.name() + " uses=" + contents.usages())
                        + " filled=" + Ball.hasMob(heldItem) + " bytes=" + heldItem.serializeAsBytes().length;
            }
            Bukkit.getConsoleSender().sendMessage("[PocketMobs] " + summary);
            player.sendMessage(Settings.get().lang.component("debug-printed"));
        }
        else
        {
            CommandUtils.denied(player, Constants.Permissions.ADMIN_DEBUG);
        }
        return true;
    }
}
