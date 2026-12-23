package com.sonnn.litematicaflow.storage;

/**
 * Curated vibrant color palette for material rows, chest highlights, and container slot outlines.
 * Ensures every material has a consistent, readable color across HUD, world glow, and open containers.
 */
public final class ItemPalette {
    private static final int[] PALETTE = {
            0xFF38BDF8, // Sky cyan
            0xFFFACC15, // Sun gold
            0xFF4ADE80, // Emerald
            0xFFF472B6, // Rose pink
            0xFFA78BFA, // Violet
            0xFFFB923C, // Amber orange
            0xFF2DD4BF, // Teal
            0xFFE879F9, // Orchid
            0xFF60A5FA, // Azure
            0xFFA3E635, // Lime
            0xFFF87171, // Coral
            0xFF818CF8  // Indigo
    };

    private ItemPalette() {}

    public static int colorForIndex(int index) {
        if (index < 0) {
            index = -index;
        }
        return PALETTE[index % PALETTE.length];
    }

    public static int colorForId(String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return PALETTE[0];
        }
        return colorForIndex(itemId.hashCode());
    }
}
