package com.trackeditems.gui;

import com.trackeditems.config.PluginConfig;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.Mockito.*;

class GuiListenerTest {
    private final PluginConfig config = mock(PluginConfig.class);
    private final GuiManager gui = mock(GuiManager.class);
    private final GuiListener listener = new GuiListener(config, gui);
    private final Player player = mock(Player.class);
    private final InventoryClickEvent click = mock(InventoryClickEvent.class);
    private final PluginConfig.GuiSettings settings = mock(PluginConfig.GuiSettings.class);
    private final CatalogLayout layout = CatalogLayout.resolve(2, 4, 5, 3, List.of(17), List.of(2));
    private final TrackedItemsHolder holder = new TrackedItemsHolder(settings);

    @BeforeEach
    void openFirstPage() {
        var view = mock(InventoryView.class);
        var top = mock(Inventory.class);
        when(settings.layout()).thenReturn(layout);
        when(click.getView()).thenReturn(view);
        when(click.getWhoClicked()).thenReturn(player);
        when(view.getTopInventory()).thenReturn(top);
        when(top.getHolder()).thenReturn(holder);
        when(top.getSize()).thenReturn(18);
        holder.updatePage(layout.page(0, 2));
    }

    @Test
    void protectsDecorationsItemsAndThePlayersInventory() {
        for (int slot : List.of(2, 17, 19)) {
            when(click.getRawSlot()).thenReturn(slot);
            listener.onClick(click);
        }
        verify(click, times(3)).setCancelled(true);
        verifyNoInteractions(gui, config);
    }

    @Test
    void clickingACustomArrowSwitchesInPlace() {
        when(click.getRawSlot()).thenReturn(5);
        doAnswer(call -> {
            holder.updatePage(layout.page(1, 2));
            return null;
        }).when(gui).showPage(holder, 1);
        listener.onClick(click);
        verify(click).setCancelled(true);
        verify(gui).showPage(holder, 1);
        verify(config).playSound(player, "page");
        verifyNoMoreInteractions(config);
    }

    @Test
    void unavailableButtonsOnlyRespondWhenVisible() {
        when(click.getRawSlot()).thenReturn(3);
        when(settings.hideArrowsWhenUnavailable()).thenReturn(true, false);
        listener.onClick(click);
        verifyNoInteractions(gui, config);
        listener.onClick(click);
        verify(config).send(player, "no-previous-page");
        verify(config).playSound(player, "unavailable");
        verifyNoInteractions(gui);
    }
}
