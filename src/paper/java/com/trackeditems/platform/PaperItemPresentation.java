package com.trackeditems.platform;

import com.trackeditems.util.ColorUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Only loaded on Paper and its forks, including Folia. */
public final class PaperItemPresentation extends ItemPresentation {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .hexColors().useUnusualXRepeatedCharacterHexFormat().build();
    private static final boolean HAS_EFFECTIVE_NAME = PaperPlatform.hasItemMethod("effectiveName");

    // Early Paper 1.21 builds support component names but lack effectiveName().
    private Component itemName(ItemStack item) {
        if (HAS_EFFECTIVE_NAME) {
            return item.effectiveName();
        }
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            return meta.displayName();
        }
        if (meta != null && meta.hasItemName()) {
            return meta.itemName();
        }
        return Component.translatable(item.translationKey());
    }

    private Component styled(String text) {
        return LEGACY.deserialize(ColorUtil.legacy(text)).decoration(TextDecoration.ITALIC, false);
    }

    @Override
    public String name(ItemStack item) {
        String name = LEGACY.serialize(itemName(item));
        return name.isEmpty() ? super.name(item) : name;
    }

    @Override
    public void prefix(ItemStack item, ItemMeta meta, String prefix) {
        Component base = meta.hasDisplayName() ? meta.displayName() : itemName(item);
        meta.displayName(Component.empty().decoration(TextDecoration.ITALIC, false)
                .append(styled(prefix)).append(base));
    }

    @Override
    public void restore(ItemMeta meta, int id, @Nullable ItemStack snapshot) {
        if (snapshot != null) {
            ItemMeta original = snapshot.getItemMeta();
            meta.displayName(original == null ? null : original.displayName());
        } else if (meta.hasDisplayName()) {
            meta.displayName(withoutPrefix(meta.displayName(), "[#" + id + "] "));
        }
    }

    private static Component withoutPrefix(Component name, String prefix) {
        // An intact wrapper lets us recover the exact component, including translatable names.
        List<Component> children = name.children();
        if (name instanceof TextComponent text && text.content().isEmpty() && children.size() == 2
                && PlainTextComponentSerializer.plainText().serialize(children.getFirst()).equals(prefix)) {
            return children.getLast();
        }
        // Some servers merge adjacent runs. A gradient can still span several text components.
        StringBuilder found = new StringBuilder();
        Component stripped = name.replaceText(config -> config.match("(?s)^.+").replacement((match, builder) -> {
            String value = match.group();
            int take = Math.min(value.length(), prefix.length() - found.length());
            found.append(value, 0, take);
            return builder.content(value.substring(take));
        }));
        return prefix.contentEquals(found) ? stripped : name;
    }

    @Override
    public void displayName(ItemMeta meta, String name) {
        meta.displayName(styled(name));
    }

    @Override
    public void appendLore(ItemMeta meta, List<String> lines) {
        if (lines.isEmpty()) {
            return;
        }
        List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lines.forEach(line -> lore.add(styled(line)));
        meta.lore(lore);
    }

    private Component deathMessage(String format, String playerName, ItemStack item) {
        DeathLine line = splitDeathLine(format, playerName);
        return Component.empty().append(styled(line.before()))
                .append(itemName(item).hoverEvent(item.asHoverEvent()))
                .append(styled(line.after()));
    }

    @Override
    public Consumer<CommandSender> death(String format, String playerName, ItemStack item) {
        Component message = deathMessage(format, playerName, item);
        return recipient -> {
            recipient.sendMessage(Component.empty());
            recipient.sendMessage(message);
            recipient.sendMessage(Component.empty());
        };
    }

    @Override
    public void broadcastDeath(String format, String playerName, ItemStack item) {
        Bukkit.broadcast(Component.empty());
        Bukkit.broadcast(deathMessage(format, playerName, item));
        Bukkit.broadcast(Component.empty());
    }
}
