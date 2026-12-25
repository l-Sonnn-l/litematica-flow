package com.sonnn.litematicaflow.storage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Draws glowing through-wall container highlights matching the user's reference screenshot:
 * - Soft translucent horizontal color bands inside the chest shape (double chests unified)
 * - Multi-layered breathing halo outline + crisp inner border
 * - Floating colored billboard text labels above each chest showing item names (auto-stacked to prevent overlap)
 */
public final class StorageHighlightRenderer {
    private static final double LABEL_DISTANCE_SQ = 48.0 * 48.0;
    private static final double LABEL_SPACING = 0.27;
    private static final double LABEL_GAP = 0.42;
    private static final double LABEL_CLEARANCE = 2.0;
    private static final int LABEL_MAX_LINES = 5;

    private static final long PULSE_MS = 2400L;
    private static final double[] HALO_INFLATE = { 0.035, 0.085, 0.145 };
    private static final float[] HALO_WIDTH = { 2.5F, 4.0F, 6.0F };
    private static final float[] HALO_ALPHA = { 0.55F, 0.26F, 0.11F };

    private record LabelStack(double x, double z, double bottom, double top) {}

    private StorageHighlightRenderer() {}

    public static void render() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.chestFinderEnabled) {
            return;
        }
        Map<BlockPos, List<StorageSearch.MatchEntry>> matches = StorageSearch.getInstance().getMatches();
        if (matches.isEmpty()) {
            return;
        }

        float strength = cfg.chestFinderGlowStrength / 100.0F;
        double phase = (Util.getMillis() % PULSE_MS) / (double) PULSE_MS;
        float pulse = (float) (0.5 + 0.5 * Math.sin(phase * Math.PI * 2.0));
        float breathe = 0.85F + 0.15F * pulse;
        boolean showLabels = cfg.chestFinderShowLabels;
        Vec3 playerPos = mc.player.position();

        List<Map.Entry<BlockPos, List<StorageSearch.MatchEntry>>> sorted = new ArrayList<>(matches.entrySet());
        sorted.sort(Comparator
                .comparingInt((Map.Entry<BlockPos, List<StorageSearch.MatchEntry>> e) -> e.getKey().getY())
                .thenComparingInt(e -> e.getKey().getX())
                .thenComparingInt(e -> e.getKey().getZ()));

        List<LabelStack> placed = new ArrayList<>();

        for (Map.Entry<BlockPos, List<StorageSearch.MatchEntry>> entry : sorted) {
            BlockPos pos = entry.getKey();
            List<StorageSearch.MatchEntry> items = entry.getValue();
            if (items.isEmpty()) {
                continue;
            }
            // Instant frame-level check: if the container was just broken, stop rendering immediately
            if (mc.level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                    && !StorageIndex.isRecordable(mc, pos)) {
                continue;
            }
            AABB box = shapeOf(mc, pos);
            drawGlow(box, items, strength, breathe);

            if (showLabels && playerPos.distanceToSqr(box.getCenter()) <= LABEL_DISTANCE_SQ) {
                drawLabels(items, (box.minX + box.maxX) / 2.0, (box.minZ + box.maxZ) / 2.0,
                        box.maxY + LABEL_GAP, placed);
            }
        }
    }

    private static AABB shapeOf(Minecraft mc, BlockPos pos) {
        AABB union = null;
        for (BlockPos part : StorageIndex.physicalBlocks(mc, pos)) {
            AABB box;
            try {
                BlockState state = mc.level.getBlockState(part);
                VoxelShape shape = state.getShape(mc.level, part);
                box = shape.isEmpty() ? new AABB(part) : shape.bounds().move(part);
            } catch (RuntimeException e) {
                box = new AABB(part);
            }
            union = (union == null) ? box : union.minmax(box);
        }
        return union != null ? union : new AABB(pos);
    }

    private static void drawGlow(AABB box, List<StorageSearch.MatchEntry> items, float strength, float breathe) {
        int count = items.size();
        int halo = soft(blend(items));

        // Soft translucent horizontal bands inside the chest (bottom -> top)
        float fillAlpha = (0.14F + 0.24F * strength) * breathe;
        double h = (box.maxY - box.minY) / count;
        for (int i = 0; i < count; i++) {
            AABB band = new AABB(box.minX, box.minY + h * i, box.minZ, box.maxX, box.minY + h * (i + 1), box.maxZ);
            Gizmos.cuboid(band.deflate(0.002), GizmoStyle.fill(withAlpha(soft(items.get(i).color()), fillAlpha)))
                    .setAlwaysOnTop();
        }

        // Layered soft breathing halo outlines
        for (int i = 0; i < HALO_INFLATE.length; i++) {
            float alpha = HALO_ALPHA[i] * (0.45F + 0.55F * strength) * breathe;
            Gizmos.cuboid(box.inflate(HALO_INFLATE[i]), GizmoStyle.stroke(withAlpha(halo, alpha), HALO_WIDTH[i]))
                    .setAlwaysOnTop();
        }

        // Crisp bright inner border
        Gizmos.cuboid(box.inflate(0.004), GizmoStyle.stroke(withAlpha(lighten(halo, 0.28F), 0.80F + 0.20F * strength), 1.5F))
                .setAlwaysOnTop();
    }

    private static void drawLabels(
            List<StorageSearch.MatchEntry> items,
            double x, double z, double naturalBottom,
            List<LabelStack> placed) {
        int shown = Math.min(items.size(), LABEL_MAX_LINES);
        int totalLines = items.size() > LABEL_MAX_LINES ? shown + 1 : shown;
        double height = totalLines * LABEL_SPACING;
        double bottom = naturalBottom;

        for (boolean moved = true; moved; ) {
            moved = false;
            for (LabelStack other : placed) {
                boolean near = Math.abs(other.x() - x) < LABEL_CLEARANCE && Math.abs(other.z() - z) < LABEL_CLEARANCE;
                if (near && bottom < other.top() && bottom + height > other.bottom()) {
                    bottom = other.top() + LABEL_SPACING * 0.45;
                    moved = true;
                }
            }
        }

        placed.add(new LabelStack(x, z, bottom, bottom + height));

        if (bottom > naturalBottom + 0.01) {
            int leaderColor = (items.getFirst().color() & 0x00FFFFFF) | 0x70000000;
            Gizmos.line(new Vec3(x, naturalBottom - LABEL_GAP * 0.5, z),
                    new Vec3(x, bottom - LABEL_SPACING * 0.4, z), leaderColor, 1.0F).setAlwaysOnTop();
        }

        for (int i = 0; i < shown; i++) {
            StorageSearch.MatchEntry item = items.get(i);
            Gizmos.billboardText(item.label(), new Vec3(x, bottom + i * LABEL_SPACING, z),
                    TextGizmo.Style.forColorAndCentered(soft(item.color()))).setAlwaysOnTop();
        }
        if (items.size() > LABEL_MAX_LINES) {
            Gizmos.billboardText("+" + (items.size() - LABEL_MAX_LINES),
                    new Vec3(x, bottom + shown * LABEL_SPACING, z),
                    TextGizmo.Style.forColorAndCentered(0xFFFFFFFF)).setAlwaysOnTop();
        }
    }

    private static int soft(int color) {
        return lighten(color, 0.16F);
    }

    private static int lighten(int color, float amount) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        r += Math.round((255 - r) * amount);
        g += Math.round((255 - g) * amount);
        b += Math.round((255 - b) * amount);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int blend(List<StorageSearch.MatchEntry> items) {
        int r = 0, g = 0, b = 0;
        for (StorageSearch.MatchEntry item : items) {
            int c = item.color();
            r += (c >> 16) & 0xFF;
            g += (c >> 8) & 0xFF;
            b += c & 0xFF;
        }
        int n = items.size();
        return 0xFF000000 | ((r / n) << 16) | ((g / n) << 8) | (b / n);
    }

    private static int withAlpha(int rgb, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }
}
