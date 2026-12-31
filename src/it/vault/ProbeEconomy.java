package dev.lone.pocketmobs.qa;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Proxy;

/** Test double, packaged separately with the Vault API for local integration tests only. */
public final class ProbeEconomy extends JavaPlugin
{
    private double balance = 100;
    private int payments;

    @Override
    public void onEnable()
    {
        if (!Boolean.getBoolean("pocketmobs.player") || !Bukkit.getIp().equals("127.0.0.1"))
            throw new IllegalStateException("Test-only plugin");
        Economy provider = (Economy) Proxy.newProxyInstance(getClassLoader(), new Class<?>[]{Economy.class},
                (proxy, method, args) -> switch (method.getName())
                {
                    case "getBalance" -> balance;
                    case "getName", "toString" -> "TestEconomy";
                    case "isEnabled" -> true;
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "withdrawPlayer", "depositPlayer" -> {
                        boolean debit = method.getName().equals("withdrawPlayer");
                        double amount = (double) args[1];
                        balance += debit ? -amount : amount;
                        if (debit && ++payments == 2)
                        {
                            // Simulate a provider changing storage between withdrawal and delivery.
                            Player player = (Player) args[0];
                            for (int slot = 0; slot < 36; slot++)
                                player.getInventory().setItem(slot, new ItemStack(Material.STONE, 64));
                        }
                        getLogger().info("PM_ECONOMY " + method.getName() + " balance=" + balance);
                        yield new EconomyResponse(amount, balance, EconomyResponse.ResponseType.SUCCESS, null);
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        getServer().getServicesManager().register(Economy.class, provider, this, ServicePriority.Normal);
    }
}
