package com.sonnn.litematicaflow.storage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.hud.LayerMaterialTracker;

/**
 * Matches remembered containers & attached item frames within chestFinderRange (up to 256 blocks)
 * against materials currently missing from the active Litematica layer.
 * Items the player already has enough of in their inventory are skipped automatically.
 */
public final class StorageSearch {
    private static final StorageSearch INSTANCE = new StorageSearch();

    private boolean active = false;
    private Map<BlockPos, List<Integer>> matches = Collections.emptyMap();
    private Map<String, Integer> activeItemColors = Collections.emptyMap();
    private int refreshTicks = 0;

    private StorageSearch() {}

    public static StorageSearch getInstance() {
        return INSTANCE;
    }

    public boolean isActive() {
        return this.active;
    }

    public void toggle(Minecraft mc) {
        this.active = !this.active;
        if (this.active) {
            LayerMaterialTracker.getInstance().forceRecomputeNow(mc);
            refreshNow(mc);
            if (mc.player != null) {
                mc.player.sendOverlayMessage(Component.translatable("litematicaflow.msg.chest_finder_on", this.matches.size()));
            }
        } else {
            this.matches = Collections.emptyMap();
            if (mc.player != null) {
                mc.player.sendOverlayMessage(Component.translatable("litematicaflow.msg.chest_finder_off"));
            }
        }
    }

    public Map<BlockPos, List<Integer>> getMatches() {
        return this.active ? this.matches : Collections.emptyMap();
    }

    public Integer colorForNeeded(ItemStack stack) {
        if (stack.isEmpty() || this.activeItemColors.isEmpty()) {
            return null;
        }
        return this.activeItemColors.get(StorageIndex.itemId(stack));
    }

    public void onClientTick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            this.matches = Collections.emptyMap();
            this.activeItemColors = Collections.emptyMap();
            return;
        }
        if (++this.refreshTicks >= 20) {
            this.refreshTicks = 0;
            refreshNow(mc);
        }
    }

    public void refreshNow(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            return;
        }
        FlowConfig cfg = FlowConfig.get();

        // Build map of items still needed (skipping items player already has enough of in inventory!)
        Map<String, Integer> neededColors = new LinkedHashMap<>();
        List<LayerMaterialTracker.MaterialEntry> entries = LayerMaterialTracker.getInstance().getEntries();
        for (LayerMaterialTracker.MaterialEntry entry : entries) {
            if (entry.missingInLayer() > 0 && entry.inInventory() < entry.missingInLayer()) {
                String id = StorageIndex.itemId(entry.item());
                neededColors.put(id, entry.color());
            }
        }
        this.activeItemColors = neededColors;

        if (!this.active || !cfg.chestFinderEnabled || neededColors.isEmpty()) {
            this.matches = Collections.emptyMap();
            return;
        }

        String scope = StorageIndex.currentScope(mc);
        BlockPos playerPos = mc.player.blockPosition();
        int range = cfg.chestFinderRange;

        Map<BlockPos, List<Integer>> found = new HashMap<>();
        for (StorageIndex.Record rec : StorageIndex.getInstance().recordsInRange(scope, playerPos, range)) {
            if (rec.counts == null) {
                continue;
            }
            List<Integer> colors = new ArrayList<>();
            for (Map.Entry<String, Integer> needed : neededColors.entrySet()) {
                if (rec.counts.getOrDefault(needed.getKey(), 0) > 0) {
                    colors.add(needed.getValue());
                    if (colors.size() >= 6) {
                        break;
                    }
                }
            }
            if (!colors.isEmpty()) {
                found.put(rec.pos(), colors);
            }
        }

        // Also check ItemFrames attached to containers (client-side entities)
        if (cfg.chestFinderScanItemFrames) {
            for (Map.Entry<BlockPos, String> entry : StorageIndex.getInstance()
                    .scanContainerItemFrames(mc, playerPos, range).entrySet()) {
                Integer col = neededColors.get(entry.getValue());
                if (col != null) {
                    List<Integer> list = found.computeIfAbsent(entry.getKey(), k -> new ArrayList<>());
                    if (!list.contains(col) && list.size() < 6) {
                        list.add(col);
                    }
                }
            }
        }

        this.matches = found;
    }
}
