package com.trackeditems.gui;

import java.util.ArrayList;
import java.util.List;

/** One validated layout shared by all viewers of the same configuration. */
public record CatalogLayout(int info, int next, int previous, List<Integer> itemSlots, List<Integer> fillerSlots) {
    public CatalogLayout {
        itemSlots = List.copyOf(itemSlots);
        fillerSlots = List.copyOf(fillerSlots);
    }

    public static CatalogLayout resolve(int rows, int info, int next, int previous,
                                        List<Integer> itemSlots, List<Integer> decorationSlots) {
        if (rows < 2 || rows > 6) {
            throw new IllegalArgumentException("Choose between 2 and 6 catalog rows.");
        }
        int bottom = (rows - 1) * 9;
        String[] used = new String[rows * 9];
        for (int slot : decorationSlots) {
            reserve(used, slot, "a decoration");
        }

        boolean custom = !itemSlots.isEmpty();
        if (!custom) {
            itemSlots = new ArrayList<>();
            for (int slot = 0; slot < bottom; slot++) {
                if (used[slot] == null) {
                    itemSlots.add(slot);
                }
            }
        }
        if (itemSlots.isEmpty()) {
            throw new IllegalArgumentException("Leave at least one slot available for tracked items.");
        }
        for (int slot : itemSlots) {
            reserve(used, slot, "a tracked item");
        }

        // Reserve explicit choices first. Legacy layouts automatically relocate invalid or clashing controls.
        info = control(used, info, "the info button", custom);
        next = control(used, next, "the next button", custom);
        previous = control(used, previous, "the previous button", custom);
        if (info == -1) {
            info = available(used, bottom, 4);
        }
        int row = info - info % 9;
        if (next == -1) {
            next = available(used, row, info % 9 + 1);
        }
        if (previous == -1) {
            previous = available(used, row, info % 9 - 1);
        }

        List<Integer> filler = new ArrayList<>();
        for (int slot = 0; slot < used.length; slot++) {
            if (used[slot] == null) {
                filler.add(slot);
            }
        }
        return new CatalogLayout(info, next, previous, itemSlots, filler);
    }

    private static void reserve(String[] used, int slot, String purpose) {
        if (slot < 0 || slot >= used.length) {
            throw new IllegalArgumentException("Slot " + slot + " for " + purpose
                    + " is outside the catalog (0-" + (used.length - 1) + ").");
        }
        if (used[slot] != null) {
            throw new IllegalArgumentException("Cannot place " + purpose + " in slot " + slot
                    + " because it is already used by " + used[slot] + ".");
        }
        used[slot] = purpose;
    }

    private static int control(String[] used, int slot, String purpose, boolean custom) {
        if (slot == -1 || (!custom && (slot < 0 || slot >= used.length || used[slot] != null))) {
            return -1;
        }
        reserve(used, slot, purpose);
        return slot;
    }

    private static int available(String[] used, int row, int column) {
        // Wrap within the preferred row before considering other rows in a custom layout.
        for (int offset = 0; offset < used.length; offset += 9) {
            int start = (row + offset) % used.length;
            for (int i = 0; i < 9; i++) {
                int slot = start + Math.floorMod(column + i, 9);
                if (used[slot] == null) {
                    used[slot] = "a button";
                    return slot;
                }
            }
        }
        throw new IllegalArgumentException("Leave three slots available for the info and page buttons.");
    }

    public int capacity() {
        return itemSlots.size();
    }

    Page page(int requested, int total) {
        int last = Math.max(0, total - 1) / capacity();
        return new Page(Math.clamp(requested, 0, last), last + 1, total);
    }

    record Page(int index, int pages, int total) {
        boolean hasNext() {
            return index + 1 < pages;
        }

        String format(String text) {
            return text.replace("{page}", Integer.toString(index + 1))
                    .replace("{pages}", Integer.toString(pages))
                    .replace("{total}", Integer.toString(total));
        }
    }
}
