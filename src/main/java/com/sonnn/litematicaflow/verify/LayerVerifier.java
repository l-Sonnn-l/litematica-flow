package com.sonnn.litematicaflow.verify;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement.RequiredEnabled;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import fi.dy.masa.malilib.util.LayerMode;
import fi.dy.masa.malilib.util.position.IntBoundingBox;
import fi.dy.masa.malilib.util.position.LayerRange;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import com.sonnn.litematicaflow.compat.VoxyBridge;
import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Lightweight, FPS-friendly client-side verifier that detects wrong blocks inside the active
 * Litematica layer range within verifierRange (up to verifierMaxBoxes total):
 * 🔴 MISSING · 🟠 WRONG_BLOCK · 🟡 WRONG_STATE · 🔵 EXTRA
 */
public final class LayerVerifier {
    public enum Category {
        MISSING(0xFFFF5555),
        WRONG_BLOCK(0xFFFFA030),
        WRONG_STATE(0xFFFFE050),
        EXTRA(0xFF55AAFF);

        public final int color;

        Category(int color) {
            this.color = color;
        }

        public boolean isEnabled(FlowConfig cfg) {
            return switch (this) {
                case MISSING -> cfg.verifierMissing;
                case WRONG_BLOCK -> cfg.verifierWrongBlock;
                case WRONG_STATE -> cfg.verifierWrongState;
                case EXTRA -> cfg.verifierExtra;
            };
        }
    }

    private static final LayerVerifier INSTANCE = new LayerVerifier();

    private final EnumMap<Category, List<BlockPos>> visible = new EnumMap<>(Category.class);
    private int tickCounter = 0;

    private LayerVerifier() {
        for (Category c : Category.values()) {
            this.visible.put(c, new ArrayList<>());
        }
    }

    public static LayerVerifier getInstance() {
        return INSTANCE;
    }

    public Map<Category, List<BlockPos>> getVisible() {
        return this.visible;
    }

    public void onClientTick(Minecraft mc) {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.verifierEnabled || mc.level == null || mc.player == null) {
            clear();
            return;
        }
        // Scan every 20 ticks (1s) to keep FPS rock-solid
        if (this.tickCounter++ % 20 == 0) {
            scan(mc, cfg);
        }
    }

    public void scanNow(Minecraft mc) {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.verifierEnabled || mc.level == null || mc.player == null) {
            clear();
            return;
        }
        scan(mc, cfg);
    }

    private void scan(Minecraft mc, FlowConfig cfg) {
        clear();
        WorldSchematic worldSchematic = SchematicWorldHandler.getSchematicWorld();
        if (worldSchematic == null || mc.level == null || mc.player == null) {
            return;
        }

        LayerRange range = DataManager.getRenderLayerRange();
        BlockPos playerPos = mc.player.blockPosition();
        int r = cfg.verifierRange;
        int pMinX = playerPos.getX() - r;
        int pMaxX = playerPos.getX() + r;
        int pMinY = playerPos.getY() - r;
        int pMaxY = playerPos.getY() + r;
        int pMinZ = playerPos.getZ() - r;
        int pMaxZ = playerPos.getZ() + r;

        int maxBoxes = cfg.verifierMaxBoxes;
        int foundTotal = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        boolean useVoxy = cfg.voxyLodIntegrationEnabled && VoxyBridge.isAvailable();

        try (VoxyBridge.VoxyReader voxyReader = useVoxy ? VoxyBridge.openReader(mc.level) : null) {
            outer:
            for (SchematicPlacement placement : DataManager.getSchematicPlacementManager().getAllSchematicsPlacements()) {
                if (!placement.isEnabled() || !placement.isRenderingEnabled()) {
                    continue;
                }
                Collection<Box> boxes = placement.getSubRegionBoxes(RequiredEnabled.PLACEMENT_ENABLED).values();
                for (Box box : boxes) {
                    if (box == null || box.getPos1() == null || box.getPos2() == null) {
                        continue;
                    }
                    int minX = Math.max(pMinX, Math.min(box.getPos1().getX(), box.getPos2().getX()));
                    int minY = Math.max(pMinY, Math.min(box.getPos1().getY(), box.getPos2().getY()));
                    int minZ = Math.max(pMinZ, Math.min(box.getPos1().getZ(), box.getPos2().getZ()));
                    int maxX = Math.min(pMaxX, Math.max(box.getPos1().getX(), box.getPos2().getX()));
                    int maxY = Math.min(pMaxY, Math.max(box.getPos1().getY(), box.getPos2().getY()));
                    int maxZ = Math.min(pMaxZ, Math.max(box.getPos1().getZ(), box.getPos2().getZ()));
                    if (minX > maxX || minY > maxY || minZ > maxZ) {
                        continue;
                    }

                    IntBoundingBox full = new IntBoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
                    IntBoundingBox clamped = (range.getLayerMode() == LayerMode.ALL)
                            ? full
                            : range.getClampedRenderBoundingBox(full);
                    if (clamped == null) {
                        continue;
                    }

                    for (int y = clamped.minY(); y <= clamped.maxY(); y++) {
                        for (int z = clamped.minZ(); z <= clamped.maxZ(); z++) {
                            int cz = z >> 4;
                            for (int x = clamped.minX(); x <= clamped.maxX(); x++) {
                                int cx = x >> 4;
                                if (!worldSchematic.getChunkSource().hasChunk(cx, cz)) {
                                    continue;
                                }
                                boolean realLoaded = mc.level.getChunkSource().hasChunk(cx, cz);
                                if (!realLoaded && voxyReader == null) {
                                    continue;
                                }
                                cursor.set(x, y, z);
                                BlockState sch = worldSchematic.getBlockState(cursor);
                                BlockState real;
                                if (realLoaded) {
                                    real = mc.level.getBlockState(cursor);
                                } else {
                                    BlockState lod = voxyReader.getBlockState(x, y, z);
                                    real = lod != null ? lod : Blocks.AIR.defaultBlockState();
                                }

                                Category cat = classify(sch, real);
                                if (cat != null && cat.isEnabled(cfg)) {
                                    this.visible.get(cat).add(cursor.immutable());
                                    if (++foundTotal >= maxBoxes) {
                                        break outer;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static Category classify(BlockState sch, BlockState real) {
        boolean schAir = sch.isAir();
        boolean realAir = real.isAir();
        if (schAir && realAir) {
            return null;
        }
        if (schAir) {
            return Category.EXTRA;
        }
        if (realAir) {
            return Category.MISSING;
        }
        if (sch.getBlock() != real.getBlock()) {
            return Category.WRONG_BLOCK;
        }
        if (!sch.equals(real)) {
            return Category.WRONG_STATE;
        }
        return null;
    }

    private void clear() {
        for (List<BlockPos> list : this.visible.values()) {
            list.clear();
        }
    }
}
