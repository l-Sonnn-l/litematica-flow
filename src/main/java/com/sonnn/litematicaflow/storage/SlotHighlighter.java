package com.sonnn.litematicaflow.storage;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Highlights slots inside open containers with the exact same item color as the HUD & through-wall glow.
 * Supports direct items (filled tint + outline) and shulker boxes / bundles containing needed items (outline).
 * Automatically skips items the player already has enough of in their inventory.
 */
public final class SlotHighlighter {
    private SlotHighlighter() {}

    public static void renderSlotHighlight(GuiGraphicsExtractor g, Slot slot) {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.chestFinderHighlightSlots && !cfg.extraContainerHighlight) {
            return;
        }
        if (!slot.hasItem()) {
            return;
        }
        ItemStack stack = slot.getItem();
        StorageSearch search = StorageSearch.getInstance();
        Integer color = search.colorForNeeded(stack);
        int x = slot.x;
        int y = slot.y;

        if (color != null) {
            int fill = (0x66 << 24) | (color & 0xFFFFFF);
            int outline = 0xFF000000 | (color & 0xFFFFFF);
            g.fill(x, y, x + 16, y + 16, fill);
            drawOutline(g, x - 1, y - 1, 18, 18, outline);
            return;
        }

        // Highlight Ender Chest item in inventory / container if remembered Ender Chest holds needed items!
        if (stack.is(Items.ENDER_CHEST)) {
            Integer ecColor = search.getEnderChestMatchColor();
            if (ecColor != null) {
                int fill = (0x44 << 24) | (ecColor & 0xFFFFFF);
                int outline = 0xFF000000 | (ecColor & 0xFFFFFF);
                g.fill(x, y, x + 16, y + 16, fill);
                drawOutline(g, x - 1, y - 1, 18, 18, outline);
                return;
            }
        }

        // Check nested shulker boxes / bundles
        Integer nested = findNestedNeededColor(search, stack);
        if (nested != null) {
            int outline = 0xFF000000 | (nested & 0xFFFFFF);
            drawOutline(g, x - 1, y - 1, 18, 18, outline);
        }
    }

    private static Integer findNestedNeededColor(StorageSearch search, ItemStack stack) {
        Integer[] found = new Integer[1];
        StorageIndex.forEachInside(stack, inner -> {
            if (found[0] == null) {
                found[0] = search.colorForNeeded(inner);
            }
        });
        return found[0];
    }

    private static void drawOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }
}
