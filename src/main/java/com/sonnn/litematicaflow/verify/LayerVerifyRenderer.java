package com.sonnn.litematicaflow.verify;

import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;

import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Renders through-wall verification boxes (🔴 missing · 🟠 wrong block · 🟡 wrong state · 🔵 extra)
 * using MC 26.3's native Gizmos API.
 */
public final class LayerVerifyRenderer {
    private LayerVerifyRenderer() {}

    public static void render() {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.verifierEnabled || Minecraft.getInstance().player == null) {
            return;
        }

        boolean seeThrough = cfg.verifierSeeThrough;
        boolean fill = cfg.verifierFill;
        Map<LayerVerifier.Category, List<BlockPos>> visible = LayerVerifier.getInstance().getVisible();

        for (Map.Entry<LayerVerifier.Category, List<BlockPos>> entry : visible.entrySet()) {
            List<BlockPos> positions = entry.getValue();
            if (positions.isEmpty()) {
                continue;
            }
            int color = entry.getKey().color;
            GizmoStyle style = fill
                    ? GizmoStyle.strokeAndFill(color, 2.0F, (0x40 << 24) | (color & 0xFFFFFF))
                    : GizmoStyle.stroke(color, 2.0F);

            for (BlockPos pos : positions) {
                AABB box = new AABB(pos.getX(), pos.getY(), pos.getZ(),
                        pos.getX() + 1.0, pos.getY() + 1.0, pos.getZ() + 1.0).inflate(0.002);
                GizmoProperties gizmo = Gizmos.cuboid(box, style);
                if (seeThrough) {
                    gizmo.setAlwaysOnTop();
                }
            }
        }
    }
}
