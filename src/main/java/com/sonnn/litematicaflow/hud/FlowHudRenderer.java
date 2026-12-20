package com.sonnn.litematicaflow.hud;

import java.util.List;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Renders the compact Layer Materials HUD overlay, Safe Dig active badge,
 * and optional Layer Progress Bar.
 */
public final class FlowHudRenderer {
    private FlowHudRenderer() {}

    public static void render(GuiGraphicsExtractor g, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }

        FlowConfig cfg = FlowConfig.get();
        Font font = mc.font;
        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();

        // 1. Safe Dig active status pill (top-center)
        if (cfg.safeDigEnabled && cfg.safeDigShowHudBadge) {
            String badgeText = "SAFE DIG: ON";
            int textW = font.width(badgeText);
            int pillW = textW + 16;
            int pillH = 16;
            int x = (screenW - pillW) / 2;
            int y = 6;

            g.fill(x, y, x + pillW, y + pillH, 0xCC111827);
            g.fill(x, y, x + pillW, y + 1, 0xFF22C55E);
            g.fill(x, y + pillH - 1, x + pillW, y + pillH, 0xFF22C55E);
            g.fill(x, y, x + 1, y + pillH, 0xFF22C55E);
            g.fill(x + pillW - 1, y, x + pillW, y + pillH, 0xFF22C55E);
            g.text(font, badgeText, x + 8, y + 4, 0xFF4ADE80, false);
        }

        // 2. Optional Layer Progress Bar (OFF by default)
        if (cfg.extraLayerProgressHud) {
            renderLayerProgressBar(g, font, screenW, cfg.safeDigEnabled && cfg.safeDigShowHudBadge ? 26 : 6);
        }

        // 3. Compact Layer Materials HUD Overlay
        if (cfg.materialHudEnabled) {
            renderMaterialsHud(g, font, screenW, screenH, cfg);
        }
    }

    private static void renderLayerProgressBar(GuiGraphicsExtractor g, Font font, int screenW, int y) {
        LayerMaterialTracker tracker = LayerMaterialTracker.getInstance();
        if (!tracker.hasActiveSchematic() || tracker.getTotalBlocksInLayer() <= 0) {
            return;
        }

        int total = tracker.getTotalBlocksInLayer();
        int correct = tracker.getCorrectBlocksInLayer();
        int remaining = Math.max(0, total - correct);
        float pct = Math.min(1.0f, (float) correct / (float) total);

        String label = String.format("%s · %.0f%% (%d left)", tracker.getLayerSummaryLabel(), pct * 100f, remaining);
        int barW = Math.max(150, font.width(label) + 18);
        int barH = 18;
        int x = (screenW - barW) / 2;

        g.fill(x, y, x + barW, y + barH, 0xB80F172A);
        int fillW = (int) ((barW - 2) * pct);
        if (fillW > 0) {
            g.fill(x + 1, y + barH - 3, x + 1 + fillW, y + barH - 1, pct >= 1.0f ? 0xFF22C55E : 0xFF38BDF8);
        }
        g.text(font, label, x + (barW - font.width(label)) / 2, y + 4, 0xFFE2E8F0, false);
    }

    private static void renderMaterialsHud(GuiGraphicsExtractor g, Font font, int screenW, int screenH, FlowConfig cfg) {
        LayerMaterialTracker tracker = LayerMaterialTracker.getInstance();
        List<LayerMaterialTracker.MaterialEntry> allEntries = tracker.getEntries();

        List<LayerMaterialTracker.MaterialEntry> visible = allEntries.stream()
                .filter(e -> !cfg.materialHudOnlyMissing || e.missingInLayer() > 0)
                .limit(cfg.materialHudMaxRows)
                .toList();

        String headerTitle = Component.translatable("litematicaflow.hud.header").getString();
        String layerTag = tracker.getLayerSummaryLabel();
        String fullHeader = layerTag.isEmpty() ? headerTitle : headerTitle + " [" + layerTag + "]";

        int rowH = 18;
        int headerH = 20;
        int pad = 7;
        int panelW = Math.max(185, font.width(fullHeader) + pad * 2 + 12);

        for (LayerMaterialTracker.MaterialEntry entry : visible) {
            String name = entry.icon().getHoverName().getString();
            if (name.length() > 18) {
                name = name.substring(0, 17) + "…";
            }
            String countStr = formatCount(entry.missingInLayer(), entry.totalInLayer());
            int neededW = pad * 2 + 20 + font.width(name) + 12 + font.width(countStr);
            if (neededW > panelW) {
                panelW = Math.min(265, neededW);
            }
        }

        int contentRows = visible.isEmpty() ? 1 : visible.size();
        int panelH = headerH + contentRows * rowH + pad;

        int margin = 8;
        int x = switch (cfg.materialHudPosition) {
            case TOP_LEFT, BOTTOM_LEFT -> margin;
            case TOP_RIGHT, BOTTOM_RIGHT -> screenW - panelW - margin;
        };
        int y = switch (cfg.materialHudPosition) {
            case TOP_LEFT, TOP_RIGHT -> margin;
            case BOTTOM_LEFT, BOTTOM_RIGHT -> screenH - panelH - margin;
        };

        int alpha = ((int) (cfg.materialHudOpacity * 255.0f) & 0xFF) << 24;
        int bgColor = alpha | 0x0F172A;
        int headerBg = Math.min(0xEE, (int) (cfg.materialHudOpacity * 255.0f) + 28) << 24 | 0x1E293B;
        int border = 0x9938BDF8;

        // Background & sleek accent border
        g.fill(x, y, x + panelW, y + panelH, bgColor);
        g.fill(x, y, x + panelW, y + headerH, headerBg);
        g.fill(x, y, x + panelW, y + 1, border);
        g.fill(x, y + panelH - 1, x + panelW, y + panelH, 0x66334155);
        g.fill(x, y, x + 1, y + panelH, 0x66334155);
        g.fill(x + panelW - 1, y, x + panelW, y + panelH, 0x66334155);

        g.text(font, fullHeader, x + pad, y + 6, 0xFF38BDF8, false);

        int rowY = y + headerH + 3;
        if (!tracker.hasActiveSchematic()) {
            String msg = Component.translatable("litematicaflow.hud.no_schematic").getString();
            g.text(font, msg, x + pad, rowY + 3, 0xFF94A3B8, false);
            return;
        }

        if (visible.isEmpty()) {
            boolean emptyLayer = tracker.getTotalBlocksInLayer() == 0;
            String msg = Component.translatable(emptyLayer
                    ? "litematicaflow.hud.empty_layer"
                    : "litematicaflow.hud.complete").getString();
            g.text(font, msg, x + pad, rowY + 3, emptyLayer ? 0xFF94A3B8 : 0xFF4ADE80, false);
            return;
        }

        for (LayerMaterialTracker.MaterialEntry entry : visible) {
            // Item icon
            g.item(entry.icon(), x + pad, rowY);

            String name = entry.icon().getHoverName().getString();
            if (name.length() > 18) {
                name = name.substring(0, 17) + "…";
            }
            g.text(font, name, x + pad + 20, rowY + 4, 0xFFE2E8F0, false);

            String countStr = formatCount(entry.missingInLayer(), entry.totalInLayer());
            int countColor;
            if (entry.missingInLayer() <= 0) {
                countColor = 0xFF4ADE80; // Complete (green)
            } else if (entry.inInventory() >= entry.missingInLayer()) {
                countColor = 0xFF38BDF8; // Enough in inventory (cyan)
            } else if (entry.inInventory() > 0) {
                countColor = 0xFFFACC15; // Partially in inventory (amber)
            } else {
                countColor = 0xFFF87171; // Missing from inventory (coral red)
            }

            int countW = font.width(countStr);
            g.text(font, countStr, x + panelW - pad - countW, rowY + 4, countColor, false);

            rowY += rowH;
        }
    }

    private static String formatCount(int missing, int total) {
        if (missing <= 0) {
            return "0 / " + total;
        }
        if (missing >= 64) {
            int stacks = missing / 64;
            int rem = missing % 64;
            return rem == 0 ? (stacks + "st") : (stacks + "st+" + rem);
        }
        return missing + " / " + total;
    }
}
