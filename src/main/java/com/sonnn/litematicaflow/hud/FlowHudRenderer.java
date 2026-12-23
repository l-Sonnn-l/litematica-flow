package com.sonnn.litematicaflow.hud;

import java.util.List;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Renders the Litematica Flow HUD:
 * - Sleek Layer Materials card with progress bar, vertical item color bars (matching chest & slot highlights),
 *   block/stack/shulker counts, color-coded inventory status (green/yellow/red), and Page Up / Page Down footer.
 * - Safe Dig active pill badge.
 * - Optional Layer Progress Bar.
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

            g.fill(x, y, x + pillW, y + pillH, 0xD80F172A);
            drawOutline(g, x, y, pillW, pillH, 0xFF22C55E);
            g.text(font, badgeText, x + 8, y + 4, 0xFF4ADE80, false);
        }

        // 2. Optional Layer Progress Bar (OFF by default)
        if (cfg.extraLayerProgressHud) {
            renderLayerProgressBar(g, font, screenW, cfg.safeDigEnabled && cfg.safeDigShowHudBadge ? 26 : 6);
        }

        // 3. Layer Materials HUD Overlay
        if (cfg.materialHudEnabled) {
            renderMaterialsHud(g, font, screenW, screenH, cfg);
        }
    }

    /**
     * Also renders the Layer Materials HUD on top of open container screens (under carried item / tooltips)
     * so players can flip pages with Page Up / Page Down while looting chests.
     */
    public static void renderOverContainer(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.materialHudEnabled || mc.level == null || mc.player == null) {
            return;
        }
        renderMaterialsHud(g, mc.font, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(), cfg);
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

        g.fill(x, y, x + barW, y + barH, 0xCC0F172A);
        int fillW = (int) ((barW - 2) * pct);
        if (fillW > 0) {
            g.fill(x + 1, y + barH - 3, x + 1 + fillW, y + barH - 1, pct >= 1.0f ? 0xFF22C55E : 0xFF38BDF8);
        }
        g.text(font, label, x + (barW - font.width(label)) / 2, y + 4, 0xFFE2E8F0, false);
    }

    private static void renderMaterialsHud(GuiGraphicsExtractor g, Font font, int screenW, int screenH, FlowConfig cfg) {
        LayerMaterialTracker tracker = LayerMaterialTracker.getInstance();
        List<LayerMaterialTracker.MaterialEntry> filtered = tracker.getEntries().stream()
                .filter(e -> !cfg.materialHudOnlyMissing || e.missingInLayer() > 0)
                .toList();

        int pageSize = Math.max(3, cfg.materialHudMaxRows);
        int totalPages = Math.max(1, (filtered.size() + pageSize - 1) / pageSize);
        int currentPage = Math.min(tracker.getPage(), totalPages - 1);
        int from = currentPage * pageSize;
        int to = Math.min(filtered.size(), from + pageSize);
        List<LayerMaterialTracker.MaterialEntry> visible = from < filtered.size()
                ? filtered.subList(from, to)
                : List.of();

        String headerTitle = Component.translatable("litematicaflow.hud.header").getString();
        String scopeLabel = tracker.getLayerSummaryLabel();

        int totalBlocks = tracker.getTotalBlocksInLayer();
        int placedBlocks = tracker.getCorrectBlocksInLayer();
        float pct = totalBlocks > 0 ? Math.min(1.0f, (float) placedBlocks / (float) totalBlocks) : 0f;
        String progressText = String.format("%d / %d blocks (%d%%)", placedBlocks, totalBlocks, Math.round(pct * 100f));

        int pad = 7;
        int rowH = 18;
        int headerH = 16;
        int progressH = 17;
        int footerH = 14;

        int panelW = Math.max(216, font.width(headerTitle) + font.width(scopeLabel) + pad * 2 + 24);
        panelW = Math.max(panelW, font.width(progressText) + pad * 2 + 8);

        for (LayerMaterialTracker.MaterialEntry entry : visible) {
            String name = trimName(entry.icon().getHoverName().getString(), 20);
            String countStr = formatBreakdown(entry.missingInLayer(), cfg.materialHudShowShulkers);
            int neededW = pad * 2 + 24 + font.width(name) + 14 + font.width(countStr);
            if (neededW > panelW) {
                panelW = Math.min(310, neededW);
            }
        }

        int contentRows = Math.max(1, visible.size());
        int panelH = pad + headerH + progressH + contentRows * rowH + footerH + 4;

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
        int bg = alpha | 0x0C1018;
        int border = 0xAA334155;

        // Main card background & thin crisp border
        g.fill(x, y, x + panelW, y + panelH, bg);
        drawOutline(g, x, y, panelW, panelH, border);

        // Header line: title (left) + active layer/scope tag (right, cyan)
        int curY = y + pad;
        g.text(font, headerTitle, x + pad, curY, 0xFFF8FAFC, false);
        int scopeW = font.width(scopeLabel);
        g.text(font, scopeLabel, x + panelW - pad - scopeW, curY, 0xFF60A5FA, false);
        curY += headerH - 2;

        // Progress bar (sleek Flow accent fill)
        int barX = x + pad;
        int barW = panelW - pad * 2;
        g.fill(barX, curY, barX + barW, curY + 4, 0xFF1E293B);
        int fillW = (int) (barW * pct);
        if (fillW > 0) {
            g.fill(barX, curY, barX + fillW, curY + 4, pct >= 1.0f ? 0xFF4ADE80 : 0xFF60A5FA);
        }
        curY += 6;
        g.text(font, progressText, barX, curY, 0xFF94A3B8, false);
        curY += progressH - 5;

        // Subtle divider
        g.fill(x + pad, curY - 2, x + panelW - pad, curY - 1, 0x44334155);

        // Rows
        if (!tracker.hasActiveSchematic()) {
            String msg = Component.translatable("litematicaflow.hud.no_schematic").getString();
            g.text(font, msg, x + pad, curY + 4, 0xFF94A3B8, false);
            curY += rowH;
        } else if (visible.isEmpty()) {
            boolean emptyLayer = totalBlocks == 0;
            String msg = Component.translatable(emptyLayer
                    ? "litematicaflow.hud.empty_layer"
                    : "litematicaflow.hud.complete").getString();
            g.text(font, msg, x + pad, curY + 4, emptyLayer ? 0xFF94A3B8 : 0xFF4ADE80, false);
            curY += rowH;
        } else {
            for (LayerMaterialTracker.MaterialEntry entry : visible) {
                // Distinct vertical color bar (matches chest glow & container slot highlights!)
                if (cfg.materialHudColorBars) {
                    g.fill(x + pad - 2, curY + 1, x + pad + 1, curY + 15, entry.color());
                }

                // Item icon
                g.item(entry.icon(), x + pad + 3, curY);

                // Item name
                String name = trimName(entry.icon().getHoverName().getString(), 20);
                g.text(font, name, x + pad + 22, curY + 4, 0xFFE2E8F0, false);

                // Count breakdown: green = enough, yellow = some, red = none
                String countStr = formatBreakdown(entry.missingInLayer(), cfg.materialHudShowShulkers);
                int countColor;
                if (entry.missingInLayer() <= 0 || entry.inInventory() >= entry.missingInLayer()) {
                    countColor = 0xFF4ADE80; // green: enough
                } else if (entry.inInventory() > 0) {
                    countColor = 0xFFFACC15; // yellow: some
                } else {
                    countColor = 0xFFF87171; // red: none
                }
                int countW = font.width(countStr);
                g.text(font, countStr, x + panelW - pad - countW, curY + 4, countColor, false);

                curY += rowH;
            }
        }

        // Pagination footer
        String footer = String.format("Page %d/%d (PgUp/PgDn)", currentPage + 1, totalPages);
        g.text(font, footer, x + pad, y + panelH - footerH + 1, 0xFF64748B, false);
    }

    public static String formatBreakdown(int count, boolean showShulkers) {
        if (count <= 0) {
            return "0";
        }
        if (showShulkers && count >= 1728) {
            int sh = count / 1728;
            int rem = count % 1728;
            int st = rem / 64;
            int rest = rem % 64;
            if (rest == 0 && st == 0) {
                return count + " (" + sh + "sb)";
            }
            if (rest == 0) {
                return count + " (" + sh + "sb+" + st + "st)";
            }
            return count + " (" + sh + "sb+" + st + "x64+" + rest + ")";
        }
        if (count >= 64) {
            int st = count / 64;
            int rem = count % 64;
            return rem == 0 ? (count + " (" + st + "x64)") : (count + " (" + st + "x64+" + rem + ")");
        }
        return String.valueOf(count);
    }

    private static String trimName(String s, int max) {
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }

    private static void drawOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }
}
