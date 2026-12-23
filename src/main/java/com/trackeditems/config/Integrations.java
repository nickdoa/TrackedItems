package com.trackeditems.config;

import com.trackeditems.api.TrackedItemEvent.Cause;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.net.URI;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public record Integrations(Discord discord, Map<String, String> crateRewards, StorageSettings storage) {
    static Map<String, String> mappings(YamlConfiguration yaml) throws InvalidConfigurationException {
        Map<String, String> mappings = new java.util.HashMap<>();
        for (String entry : yaml.getStringList("crates.excellentcrates")) {
            String[] pair = entry.toLowerCase(Locale.ROOT).trim().split("=", -1);
            if (pair.length != 2 || !pair[0].matches("[a-z0-9_.-]+:[a-z0-9_.-]+")
                    || !pair[1].matches("[a-z0-9_-]{1,48}") || mappings.put(pair[0], pair[1]) != null) {
                throw new InvalidConfigurationException("In integrations.yml, give each crates.excellentcrates "
                        + "entry a unique crate:reward=key mapping.");
            }
        }
        return Map.copyOf(mappings);
    }

    public record Discord(URI webhook, String server, Map<Cause, String> messages) {
        @Override public String toString() { return "Discord[enabled=" + (webhook != null) + "]"; }
    }

    static Integrations read(YamlConfiguration yaml) throws InvalidConfigurationException {
        String url = Objects.requireNonNullElse(System.getenv("TRACKEDITEMS_DISCORD_WEBHOOK"),
                yaml.getString("discord.webhook", "")).trim();
        URI webhook = null;
        if (yaml.getBoolean("discord.enabled")) {
            if (!url.matches("https://(?:canary\\.|ptb\\.)?discord\\.com/api/(?:v[0-9]+/)?webhooks/[0-9]+/[A-Za-z0-9._-]+")) {
                throw new InvalidConfigurationException("Check discord.webhook in integrations.yml or "
                        + "TRACKEDITEMS_DISCORD_WEBHOOK. Use an HTTPS Discord webhook URL.");
            }
            webhook = URI.create(url);
        }
        Map<Cause, String> messages = new EnumMap<>(Cause.class);
        for (Cause cause : Cause.values()) {
            messages.put(cause, yaml.getString("discord.messages." + cause.name().toLowerCase(Locale.ROOT), ""));
        }
        return new Integrations(new Discord(webhook, yaml.getString("discord.server", ""), Map.copyOf(messages)),
                mappings(yaml), StorageSettings.read(yaml));
    }
}
