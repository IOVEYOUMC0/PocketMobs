package dev.lone.pocketmobs.commands;

import dev.lone.pocketmobs.Constants;
import dev.lone.pocketmobs.Settings;
import dev.lone.pocketmobs.data.Ball;
import dev.lone.pocketmobs.utils.InvUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Shared helpers for the ball-dispensing commands ({@code get} / {@code give}),
 * which otherwise duplicated ball-name validation, amount clamping and the
 * stack-batched give loop.
 */
final class CommandUtils
{
    static final int MAX_AMOUNT = Constants.MAX_COMMAND_AMOUNT;

    private CommandUtils()
    {
    }

    static void denied(CommandSender sender, String node)
    {
        sender.sendMessage(Settings.get().lang.component("no-permission").append(Component.text(node, NamedTextColor.WHITE)));
    }

    static void usage(CommandSender sender, String command)
    {
        sender.sendMessage(Settings.get().lang.component("wrong-command-usage").append(Component.text(command, NamedTextColor.AQUA)));
    }

    /** Return the exact definition that will be given even if the catalog reloads. */
    static Ball findBall(CommandSender sender, String name)
    {
        Ball ball = Settings.get().balls.byKey(name);
        if (ball == null)
            sender.sendMessage(Settings.get().lang.getColored("item-not-found").replace("{item}", name));
        return ball;
    }

    /**
     * Parses an optional amount argument, clamping it to [1, {@link #MAX_AMOUNT}]
     * and warning {@code sender} when the value was clamped down.
     */
    static int parseAmount(CommandSender sender, String amountArg)
    {
        int amount;
        try
        {
            amount = Integer.parseInt(amountArg);
        }
        catch (NumberFormatException e)
        {
            return 1;
        }
        if (amount > MAX_AMOUNT)
        {
            sender.sendMessage(Settings.get().lang.getColored("amount-clamped").replace("{value}", String.valueOf(MAX_AMOUNT)));
            amount = MAX_AMOUNT;
        }
        return Math.max(1, amount);
    }

    static String giveBalls(Player target, Ball ball, int amount)
    {
        ItemStack template = ball.getItemStack();
        int maxStackSize = Math.max(1, template.getMaxStackSize());
        int remaining = amount;
        while (remaining > 0)
        {
            ItemStack batch = template.clone();
            int count = Math.min(remaining, maxStackSize);
            batch.setAmount(count);
            InvUtil.giveItem(target, batch);
            remaining -= count;
        }

        return ball.displayName != null && !ball.displayName.isEmpty() ? ball.displayName : ball.name;
    }
}
