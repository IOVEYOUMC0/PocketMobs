package dev.lone.pocketmobs.commands;

import dev.lone.pocketmobs.Constants;
import dev.lone.pocketmobs.Main;
import dev.lone.pocketmobs.Settings;
import dev.lone.pocketmobs.data.Ball;
import dev.lone.pocketmobs.utils.ActionBar;
import dev.lone.pocketmobs.utils.Sched;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public final class RecipeCmd implements Listener
{
    private static final int BUY = 49, BACK = 53, CONFIRM = 21, CANCEL = 23;
    private static final int PAGE_SIZE = 45;
    private enum Screen { LIST, RECIPE, CONFIRM }

    /** Identity and selection live with the open inventory, independent of localized titles. */
    private static final class Menu implements InventoryHolder
    {
        final Screen screen;
        final Settings settings;
        final Ball selected;
        final int page;
        final Inventory inventory;
        boolean pending;

        Menu(Screen screen, Settings settings, Ball selected, int page, String title)
        {
            this.screen = screen;
            this.settings = settings;
            this.selected = selected;
            this.page = page;
            inventory = Bukkit.createInventory(this, 54, settings.lang.component(title));
        }

        @Override
        public @NotNull Inventory getInventory() { return inventory; }
    }

    public RecipeCmd()
    {
        Bukkit.getPluginManager().registerEvents(this, Main.inst);
    }

    public void cleanup()
    {
        HandlerList.unregisterAll(this);
    }

    public boolean handle(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args)
    {
        if (!(sender instanceof Player player)) return true;
        if (player.hasPermission(Constants.Permissions.USER_RECIPES))
            showList(player, Settings.get(), 0);
        else
            CommandUtils.denied(player, Constants.Permissions.USER_RECIPES);
        return true;
    }

    private static ItemStack icon(Material material, Component name, String lore)
    {
        ItemStack stack = new ItemStack(material);
        stack.editMeta(meta -> {
            meta.displayName(name.decoration(TextDecoration.ITALIC, false));
            if (lore != null)
                meta.lore(List.of(LegacyComponentSerializer.legacySection().deserialize(lore).decoration(TextDecoration.ITALIC, false)));
        });
        return stack;
    }

    private static void showList(Player player, Settings settings, int page)
    {
        Menu menu = new Menu(Screen.LIST, settings, null, page, "balls");
        List<Ball> balls = settings.balls.balls;
        int first = page * PAGE_SIZE;
        for (int slot = 0; slot < PAGE_SIZE && first + slot < balls.size(); slot++)
            menu.inventory.setItem(slot, balls.get(first + slot).getItemStack());
        if (page > 0) menu.inventory.setItem(45, icon(Material.ARROW, settings.lang.component("previous-page"), null));
        if (first + PAGE_SIZE < balls.size())
            menu.inventory.setItem(53, icon(Material.ARROW, settings.lang.component("next-page"), null));
        player.openInventory(menu.inventory);
    }

    private static boolean canBuy(Player player, Ball ball)
    {
        return ball != null && Main.economy != null && ball.buyAmount > 0 && ball.buyPrice > 0
                && Double.isFinite(ball.buyPrice) && player.hasPermission(Constants.Permissions.USER_BUY + "." + ball.name);
    }

    private static void showRecipe(Player player, Settings settings, int page, Ball ball)
    {
        Menu menu = new Menu(Screen.RECIPE, settings, ball, page, "recipe");
        Inventory gui = menu.inventory;
        ItemStack filler = icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, Component.empty(), null);
        for (int slot = 0; slot < gui.getSize(); slot++) gui.setItem(slot, filler);

        ItemStack result = ball.getItemStack();
        List<ItemStack> ingredients = settings.balls.getRecipeItems(result);
        ItemStack unavailable = icon(Material.BLACK_STAINED_GLASS_PANE, settings.lang.component("no-recipe"), null);
        for (int i = 0; i < 9; i++)
            gui.setItem(10 + i % 3 + (i / 3) * 9, ingredients == null ? unavailable : ingredients.get(i));
        gui.setItem(25, ball.recipe == null ? result : ball.recipe.getResult());
        if (canBuy(player, ball))
            gui.setItem(BUY, icon(Material.EMERALD, settings.lang.component("buy"), settings.lang.getColored("buy-lore")
                    .replace("{price}", Double.toString(ball.buyPrice)).replace("{amount}", Integer.toString(ball.buyAmount))));
        gui.setItem(BACK, icon(Material.SPIDER_EYE, settings.lang.component("back"), null));
        player.openInventory(gui);
    }

    private static void showConfirm(Player player, Menu previous)
    {
        Settings settings = previous.settings;
        Menu menu = new Menu(Screen.CONFIRM, settings, previous.selected, previous.page, "confirm-buy");
        menu.inventory.setItem(CONFIRM, icon(Material.GREEN_STAINED_GLASS_PANE, settings.lang.component("confirm"), null));
        menu.inventory.setItem(CANCEL, icon(Material.RED_STAINED_GLASS_PANE, settings.lang.component("cancel"), null));
        player.openInventory(menu.inventory);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event)
    {
        if (event.getView().getTopInventory().getHolder(false) instanceof Menu) event.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event)
    {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof Menu menu)) return;
        boolean denied = event.isCancelled();
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) return;
        if (denied || menu.pending || slot < 0 || slot >= menu.inventory.getSize()
                || !(event.getWhoClicked() instanceof Player player) || menu.inventory.getItem(slot) == null) return;

        // Bukkit forbids opening/closing a view in InventoryClickEvent. Reject duplicate
        // clicks and stale confirmations if the viewer closes or configuration changes.
        menu.pending = true;
        Sched.runAtEntity(player, () -> {
            menu.pending = false;
            if (player.getOpenInventory().getTopInventory().getHolder(false) != menu) return;
            Settings settings = menu.settings;
            if (settings != Settings.get() || !player.hasPermission(Constants.Permissions.USER_RECIPES))
            {
                player.closeInventory();
                return;
            }
            switch (menu.screen)
            {
                case LIST -> {
                    if (slot == 45 && menu.page > 0) showList(player, settings, menu.page - 1);
                    else if (slot == 53) showList(player, settings, menu.page + 1);
                    else if (slot < PAGE_SIZE)
                    {
                        int index = menu.page * PAGE_SIZE + slot;
                        if (index < settings.balls.balls.size())
                            showRecipe(player, settings, menu.page, settings.balls.balls.get(index));
                    }
                }
                case RECIPE -> {
                    if (slot == BACK) showList(player, settings, menu.page);
                    else if (slot == BUY && canBuy(player, menu.selected)) showConfirm(player, menu);
                }
                case CONFIRM -> {
                    if (slot == CANCEL) showList(player, settings, menu.page);
                    else if (slot == CONFIRM)
                    {
                        player.closeInventory();
                        if (settings != Settings.get() || !canBuy(player, menu.selected)) return;
                        ActionBar.send(player, VaultShop.purchase(player, menu.selected, settings.lang));
                    }
                }
            }
        }, null);
    }
}
