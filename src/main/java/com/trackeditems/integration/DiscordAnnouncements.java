package com.trackeditems.integration;

import com.google.gson.Gson;
import com.trackeditems.api.TrackedItemEvent;
import com.trackeditems.config.Integrations.Discord;
import com.trackeditems.config.PluginConfig;
import org.bukkit.ChatColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One bounded queue preserves local event order and never runs HTTP on a game thread. */
public final class DiscordAnnouncements implements Listener, AutoCloseable {
    private static final Pattern VARIABLE = Pattern.compile("\\{(id|server|item|player)}");
    private static final Gson JSON = new Gson();
    private final PluginConfig config;
    private final Logger logger;
    private final AtomicLong nextWarning = new AtomicLong();
    private final ThreadPoolExecutor queue = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(100), Thread.ofPlatform().daemon().name("TrackedItems-Discord").factory());
    private volatile HttpClient client;

    public DiscordAnnouncements(PluginConfig config, Logger logger) {
        this.config = config;
        this.logger = logger;
    }

    @EventHandler
    public void announce(TrackedItemEvent event) {
        Discord target = config.integrations().discord();
        if (target.webhook() == null || target.messages().getOrDefault(event.getCause(), "").isBlank()) {
            return;
        }
        String content = format(target, event);
        if (content.isBlank()) {
            return;
        }
        try {
            queue.execute(() -> send(target, content));
        } catch (RejectedExecutionException ex) {
            warn("Announcement queue is full or closing.");
        }
    }

    static String format(Discord target, TrackedItemEvent event) {
        var item = event.getItem();
        String template = target.messages().get(event.getCause());
        String message = VARIABLE.matcher(template).replaceAll(match -> Matcher.quoteReplacement(switch (match.group(1)) {
            case "id" -> Integer.toString(item.id());
            case "server" -> target.server();
            case "player" -> plain(event.getPlayerName());
            default -> plain(item.name());
        }));
        if (message.length() <= 2000) {
            return message;
        }
        int end = Character.isHighSurrogate(message.charAt(1998)) ? 1998 : 1999;
        return message.substring(0, end) + "…";
    }

    private static String plain(String value) {
        String name = ChatColor.stripColor(Objects.toString(value, "Unknown"));
        return name.replaceAll("[\\r\\n]+", " ").replaceAll("([\\\\*_~`<>|\\[\\]])", "\\\\$1");
    }

    private void send(Discord target, String content) {
        if (config.integrations().discord() != target) {
            return; // A reload may have revoked the destination.
        }
        try {
            if (client == null) {
                client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
            }
            String json = JSON.toJson(Map.of("content", content, "allowed_mentions", Map.of("parse", List.of())));
            var request = HttpRequest.newBuilder(target.webhook()).timeout(Duration.ofSeconds(6))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build();
            for (int attempt = 0; attempt < 2; attempt++) {
                var response = client.send(request, HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() == 429 && attempt == 0) {
                    double seconds = Double.parseDouble(response.headers().firstValue("Retry-After").orElse("2"));
                    Thread.sleep((long) Math.clamp(seconds * 1000, 1000, 30000));
                    if (config.integrations().discord() != target) {
                        return;
                    }
                    continue;
                }
                if (response.statusCode() / 100 != 2) {
                    warn("Discord returned HTTP " + response.statusCode() + ".");
                }
                return;
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            // Exception messages may contain the webhook secret.
            warn("Delivery failed (" + ex.getClass().getSimpleName() + ").");
        }
    }

    private void warn(String reason) {
        long now = System.currentTimeMillis();
        long next = nextWarning.get();
        if (now >= next && nextWarning.compareAndSet(next, now + 60000)) {
            logger.warning("Discord announcement skipped. " + reason);
        }
    }

    @Override public void close() {
        queue.shutdownNow();
        if (client != null) {
            client.shutdownNow();
        }
    }
}
