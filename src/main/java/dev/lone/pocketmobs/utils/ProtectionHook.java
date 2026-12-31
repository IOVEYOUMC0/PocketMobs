package dev.lone.pocketmobs.utils;

import dev.lone.pocketmobs.Main;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.atomic.AtomicBoolean;

/** Cache API bindings by plugin class, never the answer to a permission check. */
final class ProtectionHook<T>
{
    interface Resolver<T>
    {
        T bind(ClassLoader loader) throws ReflectiveOperationException;
    }

    interface Check<T>
    {
        boolean allows(T api) throws ReflectiveOperationException;
    }

    private final String pluginName;
    private final ClassValue<T> bindings;
    private final AtomicBoolean warned = new AtomicBoolean();

    ProtectionHook(String pluginName, Resolver<T> resolver)
    {
        this.pluginName = pluginName;
        bindings = new ClassValue<>()
        {
            @Override
            protected T computeValue(Class<?> pluginClass)
            {
                try
                {
                    return resolver.bind(pluginClass.getClassLoader());
                }
                catch (ReflectiveOperationException | RuntimeException | LinkageError ex)
                {
                    warn(ex);
                    return null;
                }
            }
        };
    }

    Plugin activePlugin()
    {
        Plugin plugin = Bukkit.getPluginManager().getPlugin(pluginName);
        return plugin != null && plugin.isEnabled() ? plugin : null;
    }

    boolean allows(Check<T> check)
    {
        Plugin plugin = activePlugin();
        if (plugin == null) return true;
        try
        {
            T api = bindings.get(plugin.getClass());
            return api != null && check.allows(api);
        }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ex)
        {
            warn(ex);
            return false;
        }
    }

    void warn(Throwable error)
    {
        if (warned.compareAndSet(false, true))
            Main.inst.getLogger().warning(pluginName + " is enabled but its protection check failed. "
                    + "Affected operations will be denied. " + error);
    }
}
