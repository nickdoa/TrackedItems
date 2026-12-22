package com.trackeditems.integration;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.api.TrackedItemsApi;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CrateRewardsTest {
    @Test
    void savedCopiesSurviveRestartAndCannotBeAccidentallyReplaced(@TempDir Path folder) throws Exception {
        var plugin = mock(TrackedItemsPlugin.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        var api = mock(TrackedItemsApi.class);
        var rewards = new CrateRewards(plugin, api);
        assertEquals("reward-saved", rewards.change("comet", "yaml1:first"));
        assertEquals("reward-exists", rewards.change("comet", "other"));
        assertTrue(Files.readString(folder.resolve("rewards.yml")).contains("yaml1:first"));
        var restarted = new CrateRewards(plugin, api);
        assertEquals(List.of("comet"), restarted.names());
        assertEquals("reward-deleted", restarted.change("comet", null));
        assertTrue(new CrateRewards(plugin, api).names().isEmpty());
    }
}
