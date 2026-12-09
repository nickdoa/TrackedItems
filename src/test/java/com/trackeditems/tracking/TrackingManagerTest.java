package com.trackeditems.tracking;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.platform.ServerTasks;
import com.trackeditems.util.ItemKeys;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

class TrackingManagerTest {
    private final TrackedItemsPlugin plugin = mock(TrackedItemsPlugin.class);
    private final DataManager data = mock(DataManager.class);
    private final TrackingManager tracking = new TrackingManager(plugin, mock(PluginConfig.class), data, mock(ItemKeys.class));

    @Test
    void transferDuringRemoveLeavesTheNewOwnersItemAlone() {
        UUID alex = UUID.randomUUID();
        TrackedItem item = new TrackedItem(1, alex, "Alex", 1, alex, "Alex", 1, "", "Emerald");
        when(data.get(1)).thenReturn(item);
        var checkedOwner = item.getOwnership();
        item.setCurrentOwner(UUID.randomUUID(), "Steve");

        assertNull(tracking.removeTracked(1, checkedOwner));
        verify(data, never()).remove(anyInt());
        verify(data, never()).save();
    }

    @Test
    void cancelledScanDoesNotBlockAPlayerWhoRejoins() {
        ServerTasks tasks = mock(ServerTasks.class);
        when(plugin.getTasks()).thenReturn(tasks);
        when(plugin.isEnabled()).thenReturn(true);
        Player player = mock(Player.class);
        Player rejoined = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(rejoined.getUniqueId()).thenReturn(id);

        tracking.scheduleProcess(player);
        tracking.scheduleProcess(player);
        var retired = ArgumentCaptor.forClass(Runnable.class);
        verify(tasks).nextTick(eq(player), any(), retired.capture());
        retired.getValue().run();
        tracking.scheduleProcess(rejoined);
        verify(tasks).nextTick(eq(rejoined), any(), any());
    }
}
