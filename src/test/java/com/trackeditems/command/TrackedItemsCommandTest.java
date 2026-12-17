package com.trackeditems.command;

import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.tracking.TrackingManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class TrackedItemsCommandTest {
    private final CommandSender sender = mock(CommandSender.class);
    private final Command command = mock(Command.class);
    private final PluginConfig config = mock(PluginConfig.class);
    private final DataManager data = mock(DataManager.class);
    private final TrackingManager tracking = mock(TrackingManager.class);
    private final TrackedItemsCommand handler =
            new TrackedItemsCommand(null, config, data, null, tracking, null);

    @BeforeEach
    void setUp() {
        when(sender.hasPermission("trackeditems.admin")).thenReturn(true);
        TrackedItem owned = new TrackedItem(12, UUID.randomUUID(), "Alex", 1,
                UUID.randomUUID(), "Steve", 2, "", "Diamond");
        TrackedItem dropped = new TrackedItem(13, UUID.randomUUID(), "Alex", 1,
                null, null, 2, "", "Emerald");
        when(data.get(12)).thenReturn(owned);
        when(data.get(13)).thenReturn(dropped);
        when(data.getAllSorted()).thenReturn(List.of(owned, dropped));
        when(tracking.removeTracked(12, owned.getOwnership())).thenReturn(owned);
        when(tracking.removeTracked(13, dropped.getOwnership())).thenReturn(dropped);
    }

    @Test
    void rewardCommandsAreRestrictedToAdmins() {
        when(sender.hasPermission("trackeditems.admin")).thenReturn(false);
        handler.onCommand(sender, command, "ti", new String[]{"reward", "give", "Alex", "comet"});
        verify(config).send(sender, "no-permission");
        assertEquals(List.of(), handler.onTabComplete(sender, command, "ti", new String[]{"reward", ""}));
    }

    @Test
    void reloadReportsTheInvalidSettingToTheAdmin() {
        String problem = "In config.yml, set gui.rows to a whole number without quotes.";
        when(config.reloadWithError()).thenReturn(problem);
        handler.onCommand(sender, command, "ti", new String[]{"reload"});
        verify(config).send(sender, "reload-failed", "{error}", problem);
        verifyNoInteractions(tracking);
    }

    @Test
    void originalOwnerCannotBeUsedAfterTransfer() {
        remove("Alex", "12");
        verify(config).send(sender, "remove-owner-mismatch", "{id}", "12", "{player}", "Alex");
        verifyNoInteractions(tracking);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1#2", "##12", "12#", "+12", "2147483648"})
    void malformedIdCannotSelectAnExistingItem(String id) {
        remove("Steve", id);
        verify(config).send(sender, "remove-invalid-id");
        verifyNoInteractions(data, tracking);
    }

    @Test
    void acceptsMixedCaseCurrentOwnerAndHashPrefix() {
        remove("sTeVe", "#12");
        var owner = data.get(12).getOwnership();
        verify(tracking).removeTracked(12, owner);
        verify(config).send(sender, "removed", "{id}", "12", "{name}", "Diamond", "{player}", "Steve");
    }

    @Test
    void dashCompletesAndRemovesOnlyUnownedItems() {
        assertEquals(List.of("-"), handler.onTabComplete(sender, command, "ti", new String[]{"remove", "-"}));
        assertEquals(List.of("13"), handler.onTabComplete(sender, command, "ti", new String[]{"remove", "-", ""}));
        remove("-", "12");
        verifyNoInteractions(tracking);
        remove("-", "13");
        var owner = data.get(13).getOwnership();
        verify(tracking).removeTracked(13, owner);
    }

    @Test
    void nonAdminCannotListOrRemoveItems() {
        when(sender.hasPermission("trackeditems.admin")).thenReturn(false);
        assertEquals(List.of(), handler.onTabComplete(sender, command, "ti", new String[]{"remove", ""}));
        remove("Steve", "12");
        verify(config).send(sender, "no-permission");
        verifyNoInteractions(data, tracking);
    }

    private void remove(String owner, String id) {
        handler.onCommand(sender, command, "ti", new String[]{"remove", owner, id});
    }
}
