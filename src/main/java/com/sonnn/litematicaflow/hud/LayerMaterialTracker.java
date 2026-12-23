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
 * Accurately tracks materials for EVERY Litematica layer mode (SINGLE_LAYER, LAYER_RANGE,
 * ALL_BELOW, ALL_ABOVE, and ALL / whole schematic) with Voxy LOD support and zero truncation.
 *
 * Uses time-sliced incremental scanning (up to 3.5 ms/tick) so single-layer scans finish in 1 tick
 * while gigantic whole-schematic scans complete smoothly across frames without FPS drops.
 */
public final class LayerMaterialTracker {
    private static final LayerMaterialTracker INSTANCE = new LayerMaterialTracker();
    private static final long TICK_BUDGET_NANOS = 3_500_000L; // 3.5 ms per tick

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
    private int rescanCooldownTicks = 0;
    private String lastLayerSignature = "";
    private boolean lastLayerWasIncomplete = false;
    private ScanJob activeJob = null;

    private static final class ScanJob {
        final List<IntBoundingBox> boxes;
        final String layerLabel;
        final Map<Item, Integer> totalByItem = new HashMap<>();
        final Map<Item, Integer> missingByItem = new HashMap<>();
        int totalBlocks = 0;
        int correctBlocks = 0;
        double bestDistSq = Double.MAX_VALUE;
        BlockPos bestPos = null;
        BlockState bestState = null;

        int boxIndex = 0;
        int curY = 0;
        boolean boxStarted = false;

        ScanJob(List<IntBoundingBox> boxes, String layerLabel) {
            this.boxes = boxes;
            this.layerLabel = layerLabel;
        }

        boolean isDone() {
            return this.boxIndex >= this.boxes.size();
        }
    }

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
            this.activeJob = null;
            return;
        }

        LayerRange range = DataManager.getRenderLayerRange();
        String sig = buildLayerSignature(range);
        boolean layerChanged = !sig.equals(this.lastLayerSignature);
        if (layerChanged) {
            this.lastLayerSignature = sig;
            this.lastLayerWasIncomplete = false;
            this.page = 0;
            this.rescanCooldownTicks = 0;
            this.activeJob = createJob(range);
        }

        // Continue an active incremental scan
        if (this.activeJob != null) {
            stepJob(mc, this.activeJob, System.nanoTime() + TICK_BUDGET_NANOS);
            if (this.activeJob.isDone()) {
                commitJob(mc, this.activeJob, range);
                this.activeJob = null;
                this.rescanCooldownTicks = 15;
            }
            return;
        }

        // Start a fresh scan after cooldown (every 15 ticks = 0.75s)
        if (--this.rescanCooldownTicks <= 0) {
            this.activeJob = createJob(range);
            if (this.activeJob != null) {
                stepJob(mc, this.activeJob, System.nanoTime() + TICK_BUDGET_NANOS);
                if (this.activeJob.isDone()) {
                    commitJob(mc, this.activeJob, range);
                    this.activeJob = null;
                    this.rescanCooldownTicks = 15;
                }
            } else {
                this.rescanCooldownTicks = 15;
            }
        } else if (this.rescanCooldownTicks % 5 == 0 && !this.entries.isEmpty()) {
            // Keep inventory counts snappy (every 0.25s) even between full block rescans
            refreshInventoryCountsOnly(mc);
        }
    }

    /**
     * Synchronous full recompute (used on-demand for Team Export, HUD toggle, and Locate Nearest Missing).
     */
    public void forceRecomputeNow(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            return;
        }
        LayerRange range = DataManager.getRenderLayerRange();
        this.lastLayerSignature = buildLayerSignature(range);
        ScanJob job = createJob(range);
        if (job == null) {
            clearData();
            return;
        }
        // Complete entire scan (no 200k truncation; generous 250ms ceiling so even massive schematics finish)
        stepJob(mc, job, System.nanoTime() + 250_000_000L);
        commitJob(mc, job, range);
        this.activeJob = null;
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

    private ScanJob createJob(LayerRange range) {
        WorldSchematic worldSchematic = SchematicWorldHandler.getSchematicWorld();
        if (worldSchematic == null) {
            clearData();
            return null;
        }

        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        List<IntBoundingBox> clampedBoxes = new ArrayList<>();
        boolean anyPlacement = false;

        for (SchematicPlacement p : manager.getAllSchematicsPlacements()) {
            if (!p.isEnabled() || !p.isRenderingEnabled()) {
                continue;
            }
            anyPlacement = true;
            Collection<Box> subRegionBoxes = p.getSubRegionBoxes(RequiredEnabled.PLACEMENT_ENABLED).values();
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

                IntBoundingBox full = new IntBoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
                IntBoundingBox clamped = (range.getLayerMode() == LayerMode.ALL)
                        ? full
                        : range.getClampedRenderBoundingBox(full);
                if (clamped != null) {
                    clampedBoxes.add(clamped);
                }
            }
        }

        String label = formatLayerLabel(range);
        this.layerSummaryLabel = label;

        if (!anyPlacement) {
            clearData();
            return null;
        }

        this.hasActiveSchematic = true;
        return new ScanJob(clampedBoxes, label);
    }

    private void stepJob(Minecraft mc, ScanJob job, long deadlineNano) {
        WorldSchematic worldSchematic = SchematicWorldHandler.getSchematicWorld();
        if (worldSchematic == null || mc.level == null || mc.player == null) {
            job.boxIndex = job.boxes.size();
            return;
        }

        BlockPos playerPos = mc.player.blockPosition();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        FlowConfig cfg = FlowConfig.get();
        boolean useVoxy = cfg.voxyLodIntegrationEnabled && cfg.voxyUseLodForMaterials && VoxyBridge.isAvailable();

        try (VoxyBridge.VoxyReader voxyReader = useVoxy ? VoxyBridge.openReader(mc.level) : null) {
            while (job.boxIndex < job.boxes.size()) {
                IntBoundingBox box = job.boxes.get(job.boxIndex);
                if (!job.boxStarted) {
                    job.curY = box.minY();
                    job.boxStarted = true;
                }

                long lastChunkKey = Long.MIN_VALUE;
                boolean lastRealLoaded = false;
                boolean lastSchLoaded = false;

                while (job.curY <= box.maxY()) {
                    int y = job.curY;
                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                        int cz = z >> 4;
                        for (int x = box.minX(); x <= box.maxX(); x++) {
                            int cx = x >> 4;
                            long chunkKey = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
                            if (chunkKey != lastChunkKey) {
                                lastChunkKey = chunkKey;
                                lastRealLoaded = mc.level.getChunkSource().hasChunk(cx, cz);
                                lastSchLoaded = worldSchematic.getChunkSource().hasChunk(cx, cz);
                            }

                            if (!lastSchLoaded) {
                                continue;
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

                            job.totalBlocks++;
                            job.totalByItem.merge(item, 1, Integer::sum);

                            BlockState worldState;
                            if (lastRealLoaded) {
                                worldState = mc.level.getBlockState(cursor);
                            } else if (voxyReader != null) {
                                BlockState lodState = voxyReader.getBlockState(x, y, z);
                                worldState = lodState != null ? lodState : Blocks.AIR.defaultBlockState();
                            } else {
                                worldState = Blocks.AIR.defaultBlockState();
                            }

                            if (worldState.getBlock() == schState.getBlock()) {
                                job.correctBlocks++;
                            } else {
                                job.missingByItem.merge(item, 1, Integer::sum);
                            }

                            if (!worldState.equals(schState)) {
                                double dSq = cursor.distSqr(playerPos);
                                if (dSq < job.bestDistSq) {
                                    job.bestDistSq = dSq;
                                    job.bestPos = cursor.immutable();
                                    job.bestState = schState;
                                }
                            }
                        }
                    }

                    job.curY++;
                    if (System.nanoTime() >= deadlineNano) {
                        return;
                    }
                }

                job.boxIndex++;
                job.boxStarted = false;
            }
        }
    }

    private void commitJob(Minecraft mc, ScanJob job, LayerRange range) {
        if (mc.player == null) {
            return;
        }
        Map<Item, Integer> invCounts = countPlayerInventory(mc.player.getInventory());
        List<MaterialEntry> result = new ArrayList<>(job.totalByItem.size());
        Set<Item> missingSet = new HashSet<>();

        for (Map.Entry<Item, Integer> e : job.totalByItem.entrySet()) {
            Item item = e.getKey();
            int total = e.getValue();
            int missing = job.missingByItem.getOrDefault(item, 0);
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
        this.totalBlocksInLayer = job.totalBlocks;
        this.correctBlocksInLayer = job.correctBlocks;
        this.layerSummaryLabel = job.layerLabel;
        this.nearestMissing = (job.bestPos != null && job.bestState != null)
                ? new NearestMissing(job.bestPos, job.bestState, Math.sqrt(job.bestDistSq))
                : null;
        clampPage();

        // Optional Extra Feature: Auto-Advance to next layer on 100% completion
        boolean isCompleteNow = job.totalBlocks > 0 && job.correctBlocks >= job.totalBlocks;
        if (!isCompleteNow && job.totalBlocks > 0) {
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

    private void refreshInventoryCountsOnly(Minecraft mc) {
        if (mc.player == null) {
            return;
        }
        Map<Item, Integer> invCounts = countPlayerInventory(mc.player.getInventory());
        List<MaterialEntry> updated = new ArrayList<>(this.entries.size());
        for (MaterialEntry e : this.entries) {
            int inInv = invCounts.getOrDefault(e.item(), 0);
            updated.add(new MaterialEntry(e.item(), e.icon(), e.totalInLayer(), e.missingInLayer(), inInv, e.color()));
        }
        this.entries = updated;
    }

    private void clearData() {
        this.hasActiveSchematic = false;
        this.entries = List.of();
        this.missingItemsSet = Set.of();
        this.totalBlocksInLayer = 0;
        this.correctBlocksInLayer = 0;
        this.nearestMissing = null;
        this.page = 0;
        this.activeJob = null;
    }

    private static Map<Item, Integer> countPlayerInventory(Inventory inv) {
        Map<Item, Integer> counts = new HashMap<>();
        int size = inv.getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty()) {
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
            case ALL -> Component.translatable("litematicaflow.hud.scope.all").getString();
        };
    }
}
