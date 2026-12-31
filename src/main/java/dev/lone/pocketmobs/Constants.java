package dev.lone.pocketmobs;

import org.bukkit.NamespacedKey;

import java.util.Locale;

/**
 * 插件常量类
 * 统一管理所有常量、魔法数字和硬编码字符串
 */
public final class Constants
{
    private Constants() {}
    
    // 插件命名空间
    public static final String NAMESPACE = "pocketmobs";
    
    // Bound the item payload in bytes. Old SNBT balls retain the previous read limit.
    public static final int MAX_DATA_SIZE = 128 * 1024;
    public static final int MAX_UNCOMPRESSED_SIZE = 1024 * 1024;
    public static final int MAX_LEGACY_DATA_SIZE = 1024 * 1024;

    // 最大命令数量
    public static final int MAX_COMMAND_AMOUNT = 64;
    
    // 最大球名称长度
    public static final int MAX_BALL_NAME_LENGTH = 50;

    // 权限节点
    public static final class Permissions
    {
        public static final String ADMIN_GET = "pocketmob.admin.get";
        public static final String ADMIN_GIVE = "pocketmob.admin.give";
        public static final String ADMIN_RELOAD = "pocketmob.admin.reload";
        public static final String ADMIN_DEBUG = "pocketmob.admin.debug";
        public static final String USER_CRAFT = "pocketmob.user.craft";
        public static final String USER_RECIPES = "pocketmob.user.recipes";
        public static final String USER_BUY = "pocketmob.user.buy";
        public static final String USER_CATCH = "pocketmob.user.catch";
        public static final String USER_RELEASE = "pocketmob.user.release";
    }
    
    // 创建NamespacedKey的工具方法
    public static NamespacedKey key(String key)
    {
        return new NamespacedKey(NAMESPACE, key.toLowerCase(Locale.ROOT));
    }
}
