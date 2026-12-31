package dev.lone.pocketmobs;

import org.bukkit.entity.EntityType;

import java.util.ArrayList;
import java.util.List;

final class CaughtMobDisplaySupport
{
    private CaughtMobDisplaySupport()
    {
    }

    static String getDisplayName(CaughtMob mob)
    {
        DisplayDetails details = buildDisplayDetails(mob);

        if (details.status.isEmpty() && details.variant.isEmpty() && details.extra.isEmpty())
        {
            return details.name;
        }

        List<String> summary = new ArrayList<>();
        summary.addAll(details.status);
        summary.addAll(details.variant);
        summary.addAll(details.extra);
        return details.name + " [" + String.join(", ", summary) + "]";
    }

    static List<String> getDisplayLoreLines(CaughtMob mob)
    {
        DisplayDetails details = buildDisplayDetails(mob);
        List<String> lines = new ArrayList<>();
        if (!details.status.isEmpty())
        {
            lines.add(Settings.get().lang.getColored("mob-status-line").replace("{value}", String.join(", ", details.status)));
        }
        if (!details.variant.isEmpty())
        {
            lines.add(Settings.get().lang.getColored("mob-variant-line").replace("{value}", String.join(", ", details.variant)));
        }
        if (!details.extra.isEmpty())
        {
            lines.add(Settings.get().lang.getColored("mob-extra-line").replace("{value}", String.join(", ", details.extra)));
        }
        return lines;
    }

    private static DisplayDetails buildDisplayDetails(CaughtMob mob)
    {
        DisplayDetails details = new DisplayDetails(formatDisplayToken(mob.type));
        appendDetails(details, mob.villagerData);
        appendDetails(details, mob.horseData);
        appendDetails(details, mob.variantData);
        return details;
    }

    private static void appendDetails(DisplayDetails details, String data)
    {
        if (data == null || data.isEmpty()) return;
        boolean tamed = false;
        for (String part : data.split(";"))
        {
            int separator = part.indexOf(':');
            if (separator < 1) continue;
            String value = part.substring(separator + 1);
            String key = part.substring(0, separator);
            switch (key)
            {
                case "tamed", "sitting", "saddled", "angry" -> {
                    if (key.equals("tamed")) tamed = Boolean.parseBoolean(value);
                    if (Boolean.parseBoolean(value) && (!key.equals("sitting") || tamed))
                        details.status.add(localizeDetailKey("status", key));
                }
                // The individual variant names occur on 2.0 balls.
                case "variant", "profession", "color", "style", "cat_type", "parrot_variant", "rabbit_type",
                        "fox_type", "fish_pattern", "axolotl_variant", "frog_variant", "llama_color" ->
                        details.variant.add(localizeDetailValue(value));
                case "level" -> details.extra.add("Lv." + value);
                case "type", "armor" -> details.extra.add(localizeDetailValue(value));
                case "jump" -> details.extra.add(localizeTemplate("mob-detail.jump", trimDecimal(value)));
                case "collar" -> {
                    if (tamed) details.extra.add(localizeTemplate("mob-detail.collar", localizeDetailValue(value)));
                }
                case "main_gene" -> details.variant.add(localizeTemplate("mob-detail.main-gene", localizeDetailValue(value)));
                case "hidden_gene", "body_color", "pattern_color" ->
                        details.extra.add(localizeTemplate("mob-detail." + key.replace('_', '-'), localizeDetailValue(value)));
                default -> { /* Ignore traits added in newer lore formats. */ }
            }
        }
    }

    private static String localizeDetailValue(String raw)
    {
        return localizeDetailKey("value", raw);
    }

    private static String localizeDetailKey(String group, String keySuffix)
    {
        String key = "mob-detail." + group + "." + normalizeDetailKey(keySuffix);
        String localized = Settings.get().lang.getString(key);
        if (localized == null || localized.isEmpty() || localized.equals(key))
        {
            return formatDisplayToken(keySuffix);
        }
        return Settings.get().lang.getColored(key);
    }

    private static String localizeTemplate(String key, String value)
    {
        String localized = Settings.get().lang.getString(key);
        if (localized == null || localized.isEmpty() || localized.equals(key))
        {
            return value;
        }
        return Settings.get().lang.getColored(key).replace("{value}", value);
    }

    private static String normalizeDetailKey(String raw)
    {
        return raw == null ? "" : raw.trim().toLowerCase(java.util.Locale.ROOT).replace(' ', '_').replace('-', '_');
    }

    private static String trimDecimal(String raw)
    {
        try
        {
            double value = Double.parseDouble(raw);
            if (value == Math.rint(value))
            {
                return String.valueOf((int) value);
            }
            return String.format(java.util.Locale.ROOT, "%.2f", value);
        }
        catch (NumberFormatException ignored)
        {
            return raw;
        }
    }

    private static String formatDisplayToken(String raw)
    {
        if (raw == null || raw.isEmpty())
        {
            return "";
        }

        String normalized = raw.replace(':', ' ').replace('_', ' ').replace('-', ' ').trim();
        if (normalized.isEmpty())
        {
            return raw;
        }

        String[] words = normalized.split("\\s+");
        StringBuilder builder = new StringBuilder();
        for (String word : words)
        {
            if (word.isEmpty())
            {
                continue;
            }
            if (builder.length() > 0)
            {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1)
            {
                builder.append(word.substring(1).toLowerCase(java.util.Locale.ROOT));
            }
        }
        return builder.toString();
    }

    private static String formatDisplayToken(EntityType type)
    {
        return formatDisplayToken(type.name());
    }

    private static final class DisplayDetails
    {
        private final String name;
        private final List<String> status = new ArrayList<>();
        private final List<String> variant = new ArrayList<>();
        private final List<String> extra = new ArrayList<>();

        private DisplayDetails(String name)
        {
            this.name = name;
        }
    }
}
