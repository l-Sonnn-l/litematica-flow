package com.sonnn.litematicaflow.storage;

import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Draws glowing through-wall container highlights (double chests unified, multi-color horizontal bands
 * when a chest holds multiple needed items, subtle breathing halo) using MC 26.3's native Gizmos API.
 */
public final class StorageHighlightRenderer {
    private static final long PULSE_MS = 2400L;
    private static final double[] HALO_INFLATE = { 0.035, 0.085, 0.14 };
    private static final float[] HALO_WIDTH = { 2.5F, 4.0F, 5.5F };
    private static final float[] HALO_ALPHA = { 0.55F, 0.26F, 0.11F };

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
        Map<BlockPos, List<Integer>> matches = StorageSearch.getInstance().getMatches();
        if (matches.isEmpty()) {
            return;
        }

        float strength = cfg.chestFinderGlowStrength / 100.0F;
        double phase = (Util.getMillis() % PULSE_MS) / (double) PULSE_MS;
        float pulse = (float) (0.5 + 0.5 * Math.sin(phase * Math.PI * 2.0));
        float breathe = 0.85F + 0.15F * pulse;

        for (Map.Entry<BlockPos, List<Integer>> entry : matches.entrySet()) {
            BlockPos pos = entry.getKey();
            List<Integer> colors = entry.getValue();
            if (colors.isEmpty()) {
                continue;
            }
            AABB box = shapeOf(mc, pos);
            drawGlow(box, colors, strength, breathe);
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

    private static void drawGlow(AABB box, List<Integer> colors, float strength, float breathe) {
        int count = colors.size();
        int halo = blend(colors);

        // Multi-color horizontal bands fill
        float fillAlpha = (0.12F + 0.22F * strength) * breathe;
        double h = (box.maxY - box.minY) / count;
        for (int i = 0; i < count; i++) {
            AABB band = new AABB(box.minX, box.minY + h * i, box.minZ, box.maxX, box.minY + h * (i + 1), box.maxZ);
            Gizmos.cuboid(band.deflate(0.002), GizmoStyle.fill(withAlpha(colors.get(i), fillAlpha))).setAlwaysOnTop();
        }

        // Layered soft breathing halo
        for (int i = 0; i < HALO_INFLATE.length; i++) {
            float alpha = HALO_ALPHA[i] * (0.45F + 0.55F * strength) * breathe;
            Gizmos.cuboid(box.inflate(HALO_INFLATE[i]), GizmoStyle.stroke(withAlpha(halo, alpha), HALO_WIDTH[i]))
                    .setAlwaysOnTop();
        }

        // Crisp inner outline
        Gizmos.cuboid(box.inflate(0.004), GizmoStyle.stroke(withAlpha(halo, 0.85F), 1.5F)).setAlwaysOnTop();
    }

    private static int blend(List<Integer> colors) {
        int r = 0, g = 0, b = 0;
        for (int c : colors) {
            r += (c >> 16) & 0xFF;
            g += (c >> 8) & 0xFF;
            b += c & 0xFF;
        }
        int n = colors.size();
        return 0xFF000000 | ((r / n) << 16) | ((g / n) << 8) | (b / n);
    }

    private static int withAlpha(int rgb, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }
}
