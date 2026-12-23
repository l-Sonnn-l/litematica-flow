package com.sonnn.litematicaflow.hud;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacementManager;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement.RequiredEnabled;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.util.SchematicWorldRefresher;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import fi.dy.masa.malilib.util.LayerMode;
import fi.dy.masa.malilib.util.position.IntBoundingBox;
import fi.dy.masa.malilib.util.position.LayerRange;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import com.sonnn.litematicaflow.compat.VoxyBridge;
import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.storage.ItemPalette;
import com.sonnn.litematicaflow.storage.StorageIndex;

/**
 * Tracks materials required for the currently selected Litematica layer / layer range (or whole schematic),
 * player inventory counts, consistent palette colors for HUD/chest/slot matching, pagination,
 * overall completion progress, and nearest missing/wrong block.
 */
public final class LayerMaterialTracker {
    private static final LayerMaterialTracker INSTANCE = new LayerMaterialTracker();

    public record MaterialEntry(Item item, ItemStack icon, int totalInLayer, int missingInLayer, int inInventory, int color) {}

    public record NearestMissing(BlockPos pos, BlockState expectedState, double distance) {}

    private List<MaterialEntry> entries = List.of();
    private Set<Item> missingItemsSet = Set.of();
    private int totalBlocksInLayer = 0;
    private int correctBlocksInLayer = 0;
    private boolean hasActiveSchematic = false;
    private String layerSummaryLabel = "";
    private NearestMissing nearestMissing = null;

    private int page = 0;
    private int tickCounter = 0;
    private String lastLayerSignature = "";
    private boolean lastLayerWasIncomplete = false;

    private LayerMaterialTracker() {}

    public static LayerMaterialTracker getInstance() {
        return INSTANCE;
    }

    public int getPage() {
        return this.page;
    }

    public int getTotalPages(int pageSize, boolean onlyMissing) {
        int count = 0;
        for (MaterialEntry e : this.entries) {
            if (!onlyMissing || e.missingInLayer() > 0) {
                count++;
            }
        }
        return Math.max(1, (count + Math.max(1, pageSize) - 1) / Math.max(1, pageSize));
    }

    public void nextPage() {
        FlowConfig cfg = FlowConfig.get();
        int totalPages = getTotalPages(cfg.materialHudMaxRows, cfg.materialHudOnlyMissing);
        this.page = (this.page + 1) % totalPages;
    }

    public void prevPage() {
        FlowConfig cfg = FlowConfig.get();
        int totalPages = getTotalPages(cfg.materialHudMaxRows, cfg.materialHudOnlyMissing);
        this.page = (this.page - 1 + totalPages) % totalPages;
    }

    public void clampPage() {
        FlowConfig cfg = FlowConfig.get();
        int totalPages = getTotalPages(cfg.materialHudMaxRows, cfg.materialHudOnlyMissing);
        if (this.page >= totalPages) {
            this.page = totalPages - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
    }

    public void onClientTick(Minecraft mc) {
        FlowConfig cfg = FlowConfig.get();
        boolean needed = cfg.materialHudEnabled
                || cfg.chestFinderEnabled
                || cfg.extraLayerProgressHud
                || cfg.extraAutoAdvanceLayer
                || cfg.extraContainerHighlight
                || cfg.extraLocateMissingEnabled;

        if (!needed || mc.level == null || mc.player == null) {
            return;
        }

        LayerRange range = DataManager.getRenderLayerRange();
        String sig = buildLayerSignature(range);
        boolean layerChanged = !sig.equals(this.lastLayerSignature);
        if (layerChanged) {
            this.lastLayerSignature = sig;
            this.lastLayerWasIncomplete = false;
            this.page = 0;
            this.tickCounter = 0;
        }

        // Re-scan every 15 ticks (0.75s) or immediately on layer change
        if (this.tickCounter++ % 15 != 0 && !layerChanged) {
            return;
        }

        recompute(mc, range);
    }

    public void forceRecomputeNow(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            return;
        }
        recompute(mc, DataManager.getRenderLayerRange());
    }

    public boolean isItemMissingInLayer(Item item) {
        return this.missingItemsSet.contains(item);
    }

    public List<MaterialEntry> getEntries() {
        return this.entries;
    }

    public int getTotalBlocksInLayer() {
        return this.totalBlocksInLayer;
    }

    public int getCorrectBlocksInLayer() {
        return this.correctBlocksInLayer;
    }

    public boolean hasActiveSchematic() {
        return this.hasActiveSchematic;
    }

    public String getLayerSummaryLabel() {
        return this.layerSummaryLabel;
    }

    public NearestMissing getNearestMissing() {
        return this.nearestMissing;
    }

    public void announceNearestMissing(Minecraft mc) {
        if (mc.player == null) {
            return;
        }
        forceRecomputeNow(mc);
        if (this.nearestMissing == null) {
            mc.player.sendSystemMessage(Component.translatable("litematicaflow.msg.no_missing"));
        } else {
            BlockPos p = this.nearestMissing.pos();
            String blockName = this.nearestMissing.expectedState().getBlock().getName().getString();
            mc.player.sendSystemMessage(
                    Component.translatable("litematicaflow.msg.nearest_missing",
                            p.getX(), p.getY(), p.getZ(), blockName, this.nearestMissing.distance()));
        }
    }

    private void recompute(Minecraft mc, LayerRange range) {
        WorldSchematic worldSchematic = SchematicWorldHandler.getSchematicWorld();
        if (worldSchematic == null || mc.level == null || mc.player == null) {
            clearData();
            return;
        }

        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        List<SchematicPlacement> activePlacements = new ArrayList<>();
        for (SchematicPlacement p : manager.getAllSchematicsPlacements()) {
            if (p.isEnabled() && p.isRenderingEnabled()) {
                activePlacements.add(p);
            }
        }

        this.layerSummaryLabel = formatLayerLabel(range);
        if (activePlacements.isEmpty()) {
            clearData();
            return;
        }

        this.hasActiveSchematic = true;

        Map<Item, Integer> totalByItem = new HashMap<>();
        Map<Item, Integer> missingByItem = new HashMap<>();
        int totalBlocks = 0;
        int correctBlocks = 0;

        BlockPos playerPos = mc.player.blockPosition();
        double bestDistSq = Double.MAX_VALUE;
        BlockPos bestPos = null;
        BlockState bestState = null;

        final int maxVisitedBlocks = 200_000;
        int visited = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        FlowConfig cfg = FlowConfig.get();
        boolean useVoxy = cfg.voxyLodIntegrationEnabled && cfg.voxyUseLodForMaterials && VoxyBridge.isAvailable();

        try (VoxyBridge.VoxyReader voxyReader = useVoxy ? VoxyBridge.openReader(mc.level) : null) {
            outer:
            for (SchematicPlacement placement : activePlacements) {
                Collection<Box> subRegionBoxes = placement.getSubRegionBoxes(RequiredEnabled.PLACEMENT_ENABLED).values();
                for (Box box : subRegionBoxes) {
                    if (box == null || box.getPos1() == null || box.getPos2() == null) {
                        continue;
                    }

                    int minX = Math.min(box.getPos1().getX(), box.getPos2().getX());
                    int minY = Math.min(box.getPos1().getY(), box.getPos2().getY());
                    int minZ = Math.min(box.getPos1().getZ(), box.getPos2().getZ());
                    int maxX = Math.max(box.getPos1().getX(), box.getPos2().getX());
                    int maxY = Math.max(box.getPos1().getY(), box.getPos2().getY());
                    int maxZ = Math.max(box.getPos1().getZ(), box.getPos2().getZ());

                    IntBoundingBox clamped = range.getClampedRenderBoundingBox(
                            new IntBoundingBox(minX, minY, minZ, maxX, maxY, maxZ));
                    if (clamped == null) {
                        continue;
                    }

                    long lastChunkKey = Long.MIN_VALUE;
                    boolean lastChunkLoaded = false;

                    for (int y = clamped.minY(); y <= clamped.maxY(); y++) {
                        for (int z = clamped.minZ(); z <= clamped.maxZ(); z++) {
                            int cz = z >> 4;
                            for (int x = clamped.minX(); x <= clamped.maxX(); x++) {
                                if (++visited > maxVisitedBlocks) {
                                    break outer;
                                }
                                cursor.set(x, y, z);
                                BlockState schState = worldSchematic.getBlockState(cursor);
                                if (schState.isAir()) {
                                    continue;
                                }

                                Item item = schState.getBlock().asItem();
                                if (item == Items.AIR) {
                                    continue;
                                }

                                totalBlocks++;
                                totalByItem.merge(item, 1, Integer::sum);

                                int cx = x >> 4;
                                long chunkKey = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
                                if (chunkKey != lastChunkKey) {
                                    lastChunkKey = chunkKey;
                                    lastChunkLoaded = mc.level.getChunkSource().hasChunk(cx, cz);
                                }

                                BlockState worldState;
                                if (lastChunkLoaded) {
                                    worldState = mc.level.getBlockState(cursor);
                                } else if (voxyReader != null) {
                                    BlockState lodState = voxyReader.getBlockState(x, y, z);
                                    worldState = lodState != null ? lodState : Blocks.AIR.defaultBlockState();
                                } else {
                                    worldState = Blocks.AIR.defaultBlockState();
                                }

                                boolean matchesBlock = worldState.getBlock() == schState.getBlock();
                                if (matchesBlock) {
                                    correctBlocks++;
                                } else {
                                    missingByItem.merge(item, 1, Integer::sum);
                                }

                                if (!worldState.equals(schState)) {
                                    double dSq = cursor.distSqr(playerPos);
                                    if (dSq < bestDistSq) {
                                        bestDistSq = dSq;
                                        bestPos = cursor.immutable();
                                        bestState = schState;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Map<Item, Integer> invCounts = countPlayerInventory(mc.player.getInventory());
        List<MaterialEntry> result = new ArrayList<>(totalByItem.size());
        Set<Item> missingSet = new HashSet<>();

        for (Map.Entry<Item, Integer> e : totalByItem.entrySet()) {
            Item item = e.getKey();
            int total = e.getValue();
            int missing = missingByItem.getOrDefault(item, 0);
            if (missing > 0) {
                missingSet.add(item);
            }
            int inInv = invCounts.getOrDefault(item, 0);
            int color = ItemPalette.colorForId(StorageIndex.itemId(item));
            result.add(new MaterialEntry(item, new ItemStack(item), total, missing, inInv, color));
        }

        result.sort(Comparator.comparingInt(MaterialEntry::missingInLayer).reversed()
                .thenComparingInt(MaterialEntry::totalInLayer).reversed()
                .thenComparing(entry -> entry.icon().getHoverName().getString()));

        this.entries = result;
        this.missingItemsSet = missingSet;
        this.totalBlocksInLayer = totalBlocks;
        this.correctBlocksInLayer = correctBlocks;
        this.nearestMissing = (bestPos != null && bestState != null)
                ? new NearestMissing(bestPos, bestState, Math.sqrt(bestDistSq))
                : null;
        clampPage();

        // Optional Extra Feature: Auto-Advance to next layer on 100% completion
        boolean isCompleteNow = totalBlocks > 0 && correctBlocks >= totalBlocks;
        if (!isCompleteNow && totalBlocks > 0) {
            this.lastLayerWasIncomplete = true;
        } else if (isCompleteNow && this.lastLayerWasIncomplete && FlowConfig.get().extraAutoAdvanceLayer) {
            this.lastLayerWasIncomplete = false;
            if (range.getLayerMode() == LayerMode.SINGLE_LAYER
                    || range.getLayerMode() == LayerMode.ALL_BELOW
                    || range.getLayerMode() == LayerMode.LAYER_RANGE) {
                range.moveLayer(1);
                SchematicWorldRefresher.INSTANCE.updateAll();
                mc.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.7f, 1.25f);
                mc.player.sendOverlayMessage(Component.translatable("litematicaflow.msg.layer_done"));
            }
        }
    }

    private void clearData() {
        this.hasActiveSchematic = false;
        this.entries = List.of();
        this.missingItemsSet = Set.of();
        this.totalBlocksInLayer = 0;
        this.correctBlocksInLayer = 0;
        this.nearestMissing = null;
        this.page = 0;
    }

    private static Map<Item, Integer> countPlayerInventory(Inventory inv) {
        Map<Item, Integer> counts = new HashMap<>();
        int size = inv.getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty()) {
                StorageIndex.addStackCounts(new HashMap<>(), stack);
                counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
                // Also count items inside shulker boxes/bundles carried in inventory
                StorageIndex.forEachInside(stack, inner -> {
                    if (!inner.isEmpty()) {
                        counts.merge(inner.getItem(), inner.getCount(), Integer::sum);
                    }
                });
            }
        }
        return counts;
    }

    private static String buildLayerSignature(LayerRange range) {
        return range.getLayerMode().name() + ":" + range.getAxis().name()
                + ":" + range.getLayerSingle()
                + ":" + range.getLayerRangeMin() + ".." + range.getLayerRangeMax()
                + ":" + range.getLayerBelow() + ":" + range.getLayerAbove();
    }

    private static String formatLayerLabel(LayerRange range) {
        String axis = range.getAxis().name();
        return switch (range.getLayerMode()) {
            case SINGLE_LAYER -> axis + "=" + range.getLayerSingle();
            case LAYER_RANGE -> axis + "=" + range.getLayerRangeMin() + ".." + range.getLayerRangeMax();
            case ALL_BELOW -> axis + "<=" + range.getLayerBelow();
            case ALL_ABOVE -> axis + ">=" + range.getLayerAbove();
            case ALL -> "whole schematic";
        };
    }
}
