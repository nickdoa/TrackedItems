package com.trackeditems.integration;

import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import com.trackeditems.api.TrackedItemEvent;
import com.trackeditems.api.TrackedItemsApi;
import com.trackeditems.config.Integrations;
import com.trackeditems.config.PluginConfig;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DiscordAnnouncementsTest {
    @Test
    void sendsJsonInOrderWithMentionsDisabledAndNoRecursiveFormatting() throws Exception {
        var received = new LinkedBlockingQueue<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            received.add(new String(request.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            request.sendResponseHeaders(204, -1);
            request.close();
        });
        server.start();
        var config = mock(PluginConfig.class);
        var target = new Integrations.Discord(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "Survival", Map.of(TrackedItemEvent.Cause.ASSIGNED, "{server} {item} #{id} {player}"));
        when(config.integrations()).thenReturn(new Integrations(target, Map.of(), null));
        try (var sender = new DiscordAnnouncements(config, Logger.getAnonymousLogger())) {
            var item = new TrackedItemsApi.Item(5, "§6\"Sword\" @everyone {player}\n", UUID.randomUUID(),
                    "Alex", 0, null, null, 0);
            sender.announce(new TrackedItemEvent(TrackedItemEvent.Cause.DROPPED, item, "Ignored"));
            for (String name : new String[]{"Alex", "Sam"}) {
                sender.announce(new TrackedItemEvent(TrackedItemEvent.Cause.ASSIGNED, item, name));
            }
            for (String name : new String[]{"Alex", "Sam"}) {
                var body = JsonParser.parseString(received.poll(5, TimeUnit.SECONDS)).getAsJsonObject();
                assertEquals("Survival \"Sword\" @everyone {player}  #5 " + name, body.get("content").getAsString());
                assertTrue(body.getAsJsonObject("allowed_mentions").getAsJsonArray("parse").isEmpty());
            }
        } finally {
            server.stop(0);
        }
    }
}
