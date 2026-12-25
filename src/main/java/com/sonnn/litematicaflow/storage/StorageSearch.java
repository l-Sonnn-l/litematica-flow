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
 * Stores both item color and display name so StorageHighlightRenderer draws matching glowing bands
 * AND floating colored text labels right above each container (just like the reference screenshot).
 */
public final class StorageSearch {
    public record MatchEntry(int color, String label) {}

    private static final StorageSearch INSTANCE = new StorageSearch();

    private boolean active = true;
    private Map<BlockPos, List<MatchEntry>> matches = Collections.emptyMap();
    private Map<String, Integer> activeItemColors = Collections.emptyMap();
    private Integer enderChestMatchColor = null;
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

    public Map<BlockPos, List<MatchEntry>> getMatches() {
        return this.active ? this.matches : Collections.emptyMap();
    }

    public Integer colorForNeeded(ItemStack stack) {
        if (stack.isEmpty() || this.activeItemColors.isEmpty()) {
            return null;
        }
        return this.activeItemColors.get(StorageIndex.itemId(stack));
    }

    public Integer getEnderChestMatchColor() {
        return this.enderChestMatchColor;
    }

    public void onClientTick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            this.matches = Collections.emptyMap();
            this.activeItemColors = Collections.emptyMap();
            return;
        }
        if (++this.refreshTicks >= 15) {
            this.refreshTicks = 0;
            refreshNow(mc);
        }
    }

    public void refreshNow(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            return;
        }
        FlowConfig cfg = FlowConfig.get();

        // Build map of items still missing (skipping items player already has enough of in inventory!)
        Map<String, MatchEntry> needed = new LinkedHashMap<>();
        Map<String, Integer> colorsOnly = new LinkedHashMap<>();
        List<LayerMaterialTracker.MaterialEntry> entries = LayerMaterialTracker.getInstance().getEntries();
        for (LayerMaterialTracker.MaterialEntry entry : entries) {
            if (entry.missingInLayer() > 0 && entry.inInventory() < entry.missingInLayer()) {
                String id = StorageIndex.itemId(entry.item());
                String name = entry.icon().getHoverName().getString();
                needed.put(id, new MatchEntry(entry.color(), name));
                colorsOnly.put(id, entry.color());
            }
        }
        this.activeItemColors = colorsOnly;

        // Check remembered global Ender Chest contents for this server (always known once opened!)
        String serverKey = StorageIndex.serverKey(mc);
        Map<String, Integer> enderCounts = StorageIndex.getInstance().getEnderChestCounts(serverKey);
        List<MatchEntry> enderMatches = new ArrayList<>();
        if (!enderCounts.isEmpty() && !needed.isEmpty()) {
            for (Map.Entry<String, MatchEntry> n : needed.entrySet()) {
                if (enderCounts.getOrDefault(n.getKey(), 0) > 0) {
                    enderMatches.add(n.getValue());
                    if (enderMatches.size() >= 6) {
                        break;
                    }
                }
            }
        }
        this.enderChestMatchColor = enderMatches.isEmpty() ? null : enderMatches.getFirst().color();

        if (!this.active || !cfg.chestFinderEnabled || needed.isEmpty()) {
            this.matches = Collections.emptyMap();
            return;
        }

        String scope = StorageIndex.currentScope(mc);
        BlockPos playerPos = mc.player.blockPosition();
        int range = cfg.chestFinderRange;

        Map<BlockPos, List<MatchEntry>> found = new HashMap<>();

        // 1. Remembered opened containers in current world & server
        List<BlockPos> staleToRemove = new ArrayList<>();
        for (StorageIndex.Record rec : StorageIndex.getInstance().recordsInRange(scope, playerPos, range)) {
            if (rec.counts == null) {
                continue;
            }
            BlockPos recPos = rec.pos();
            // If the chunk is loaded and the container (e.g. ender chest / shulker / chest) was broken,
            // prune the stale record immediately so it never keeps glowing!
            if (mc.level.getChunkSource().hasChunk(rec.x >> 4, rec.z >> 4) && !StorageIndex.isRecordable(mc, recPos)) {
                staleToRemove.add(recPos);
                continue;
            }
            List<MatchEntry> list = new ArrayList<>();
            for (Map.Entry<String, MatchEntry> n : needed.entrySet()) {
                if (rec.counts.getOrDefault(n.getKey(), 0) > 0) {
                    list.add(n.getValue());
                    if (list.size() >= 6) {
                        break;
                    }
                }
            }
            if (!list.isEmpty()) {
                found.put(recPos, list);
            }
        }
        for (BlockPos stalePos : staleToRemove) {
            StorageIndex.getInstance().remove(scope, stalePos);
        }

        // 2. Any placed Ender Chest in loaded chunks within range (uses global remembered Ender Chest contents!)
        if (!enderMatches.isEmpty()) {
            for (BlockPos ecPos : StorageIndex.getInstance().findLoadedEnderChests(mc, playerPos, range)) {
                found.put(ecPos, new ArrayList<>(enderMatches));
            }
        }

        // 3. Client-side ItemFrames attached to containers (works even before opening the chest!)
        if (cfg.chestFinderScanItemFrames) {
            for (Map.Entry<BlockPos, String> entry : StorageIndex.getInstance()
                    .scanContainerItemFrames(mc, playerPos, range).entrySet()) {
                MatchEntry match = needed.get(entry.getValue());
                if (match != null) {
                    List<MatchEntry> list = found.computeIfAbsent(entry.getKey(), k -> new ArrayList<>());
                    boolean exists = false;
                    for (MatchEntry m : list) {
                        if (m.label().equals(match.label())) {
                            exists = true;
                            break;
                        }
                    }
                    if (!exists && list.size() < 6) {
                        list.add(match);
                    }
                }
            }
        }

        this.matches = found;
    }
}
