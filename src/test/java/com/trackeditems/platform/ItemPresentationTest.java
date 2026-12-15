package com.trackeditems.platform;

import com.trackeditems.util.ColorUtil;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class ItemPresentationTest {
    private final ItemPresentation text = new ItemPresentation();

    @Test
    void removesOnlyTheGradientPrefixOnRetiredItemsWithoutSnapshots() {
        ItemMeta meta = mock(ItemMeta.class);
        when(meta.hasDisplayName()).thenReturn(true);
        String prefix = ColorUtil.numberPrefix("&l<gradient:#FF6600:#FFCC88>", 23);
        when(meta.getDisplayName()).thenReturn(ColorUtil.legacy(prefix + "&r&bRelic"));
        text.restore(meta, 23, null);
        verify(meta).setDisplayName("§bRelic");
    }

    @Test
    void leavesManuallyRenamedItemsAndUnrelatedNumbersAlone() {
        ItemMeta meta = mock(ItemMeta.class);
        when(meta.hasDisplayName()).thenReturn(true);
        when(meta.getDisplayName()).thenReturn("§7[#234] Relic", "§dSword");
        text.restore(meta, 23, null);
        text.restore(meta, 23, null);
        verify(meta, never()).setDisplayName(any());
    }
}
