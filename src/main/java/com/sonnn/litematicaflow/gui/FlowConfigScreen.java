package com.sonnn.litematicaflow.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;

import com.sonnn.litematicaflow.compat.VoxyBridge;
import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.export.TeamExportManager;
import com.sonnn.litematicaflow.hud.LayerMaterialTracker;
import com.sonnn.litematicaflow.optimization.FlowOptimizationManager;
import com.sonnn.litematicaflow.replace.BlockReplacementManager;
import com.sonnn.litematicaflow.storage.StorageSearch;
import com.sonnn.litematicaflow.verify.LayerVerifier;
import com.sonnn.litematicaflow.worldbinding.WorldBindingManager;

/**
 * Modern flat-dark settings UI for Litematica Flow v2.0 (by Son_n_n):
 * Opened directly from Litematica's Configs menu (no forced default hotkey).
 * Includes: Optimization, World Binding, Safe Dig (+ Foliage toggle), Materials HUD & Block Replace,
 * Chest Finder, Verifier, Team Export (Excel & Google Sheets only), Voxy LOD, and Extra Tools.
 */
public class FlowConfigScreen extends Screen {
    private enum Tab {
        OPTIMIZATION("litematicaflow.tab.optimization", "litematicaflow.tab.optimization.desc"),
        WORLD_BINDING("litematicaflow.tab.world_binding", "litematicaflow.tab.world_binding.desc"),
        SAFE_DIG("litematicaflow.tab.safe_dig", "litematicaflow.tab.safe_dig.desc"),
        MATERIALS_HUD("litematicaflow.tab.materials_hud", "litematicaflow.tab.materials_hud.desc"),
        CHEST_FINDER("litematicaflow.tab.chest_finder", "litematicaflow.tab.chest_finder.desc"),
        VERIFIER("litematicaflow.tab.verifier", "litematicaflow.tab.verifier.desc"),
        REPLACE("litematicaflow.tab.replace", "litematicaflow.tab.replace.desc"),
        EXPORT("litematicaflow.tab.export", "litematicaflow.tab.export.desc"),
        VOXY("litematicaflow.tab.voxy", "litematicaflow.tab.voxy.desc"),
        EXTRAS("litematicaflow.tab.extras", "litematicaflow.tab.extras.desc");

        final String titleKey;
        final String descKey;

        Tab(String titleKey, String descKey) {
            this.titleKey = titleKey;
            this.descKey = descKey;
        }
    }

    private final Screen parent;
    private Tab activeTab = Tab.OPTIMIZATION;
    private int replacePage = 0;
    private final List<TooltipCarrier> tooltipCarriers = new ArrayList<>();

    private static final int SIDEBAR_W = 162;
    private static final int TOP_BAR_H = 42;
    private static final int BOTTOM_BAR_H = 36;

    private static final int COL_BG = 0xDC090E1A;
    private static final int COL_SIDEBAR = 0xEE0F172A;
    private static final int COL_HEADER = 0xF50B1120;
    private static final int COL_CARD = 0xE0131C2E;
    private static final int COL_CARD_HOVER = 0xEB1B2840;
    private static final int COL_BORDER = 0x802A3950;
    private static final int COL_ACCENT = 0xFF38BDF8;
    private static final int COL_ACCENT_SOFT = 0x2638BDF8;
    private static final int COL_ON = 0xFF22C55E;
    private static final int COL_OFF = 0xFF475569;
    private static final int COL_TEXT = 0xFFF1F5F9;
    private static final int COL_MUTED = 0xFF94A3B8;

    public FlowConfigScreen(Screen parent) {
        super(Component.translatable("litematicaflow.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        clearWidgets();
        this.tooltipCarriers.clear();

        // Compact sidebar tabs (fits all 10 cleanly even on 720p)
        int tabY = TOP_BAR_H + 8;
        int tabH = 20;
        int tabStep = 22;
        for (Tab tab : Tab.values()) {
            SidebarTabWidget tabWidget = new SidebarTabWidget(
                    8, tabY, SIDEBAR_W - 16, tabH,
                    Component.translatable(tab.titleKey),
                    Component.translatable(tab.descKey),
                    tab == this.activeTab,
                    () -> {
                        this.activeTab = tab;
                        rebuildWidgets();
                    });
            addRenderableWidget(tabWidget);
            this.tooltipCarriers.add(tabWidget);
            tabY += tabStep;
        }

        int contentX = SIDEBAR_W + 20;
        int contentW = Math.min(410, this.width - contentX - 20);
        int y = TOP_BAR_H + 54;
        int rowStep = 25;

        FlowConfig cfg = FlowConfig.get();

        switch (this.activeTab) {
            case OPTIMIZATION -> {
                addValueCard(contentX, y, contentW,
                        "litematicaflow.opt.preset", "litematicaflow.opt.preset.desc",
                        presetLabel(cfg.detectPreset()).getString(),
                        () -> {
                            FlowConfig.OptimizationPreset next = switch (cfg.detectPreset()) {
                                case LOSSLESS -> FlowConfig.OptimizationPreset.BALANCED;
                                case BALANCED -> FlowConfig.OptimizationPreset.VANILLA;
                                case VANILLA -> FlowConfig.OptimizationPreset.LOSSLESS;
                            };
                            cfg.applyPreset(next);
                            rebuildWidgets();
                        });
                y += rowStep + 3;

                addToggleCard(contentX, y, contentW, "litematicaflow.opt.smooth_rebuild", "litematicaflow.opt.smooth_rebuild.desc",
                        cfg.smoothRebuildBudget, v -> { cfg.smoothRebuildBudget = v; cfg.save(); });
                y += rowStep;
                addCycleIntCard(contentX, y, contentW, "litematicaflow.opt.frame_budget_ms", "litematicaflow.opt.frame_budget_ms.desc",
                        cfg.rebuildFrameBudgetMs, new int[]{2, 3, 4, 6, 8, 12}, " ms", v -> { cfg.rebuildFrameBudgetMs = v; cfg.save(); });
                y += rowStep;
                addCycleIntCard(contentX, y, contentW, "litematicaflow.opt.max_immediate", "litematicaflow.opt.max_immediate.desc",
                        cfg.maxImmediateChunksPerFrame, new int[]{1, 2, 3, 4, 8, 16}, "", v -> { cfg.maxImmediateChunksPerFrame = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.opt.vram_cleanup", "litematicaflow.opt.vram_cleanup.desc",
                        cfg.losslessVramCleanup, v -> { cfg.losslessVramCleanup = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.opt.skip_off_layer", "litematicaflow.opt.skip_off_layer.desc",
                        cfg.fastSkipOffLayerChunks, v -> { cfg.fastSkipOffLayerChunks = v; cfg.save(); });
                y += rowStep;
                addCycleIntCard(contentX, y, contentW, "litematicaflow.opt.block_entity_distance", "litematicaflow.opt.block_entity_distance.desc",
                        cfg.blockEntityRenderDistanceBlocks, new int[]{0, 32, 48, 64, 96, 128}, "m", v -> { cfg.blockEntityRenderDistanceBlocks = v; cfg.save(); });
            }

            case WORLD_BINDING -> {
                addToggleCard(contentX, y, contentW, "litematicaflow.world.enabled", "litematicaflow.world.enabled.desc",
                        cfg.worldBindingEnabled, v -> {
                            cfg.worldBindingEnabled = v; cfg.save();
                            if (v) WorldBindingManager.getInstance().forceReapply(Minecraft.getInstance());
                        });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.world.auto_bind_new", "litematicaflow.world.auto_bind_new.desc",
                        cfg.autoBindNewSchematics, v -> { cfg.autoBindNewSchematics = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.world.use_hashed_seed", "litematicaflow.world.use_hashed_seed.desc",
                        cfg.useHashedSeedInFingerprint, v -> {
                            cfg.useHashedSeedInFingerprint = v; cfg.save();
                            WorldBindingManager.getInstance().forceReapply(Minecraft.getInstance());
                        });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.world.use_scoreboard", "litematicaflow.world.use_scoreboard.desc",
                        cfg.useScoreboardWorldHint, v -> {
                            cfg.useScoreboardWorldHint = v; cfg.save();
                            WorldBindingManager.getInstance().forceReapply(Minecraft.getInstance());
                        });
                y += rowStep;
                String profileVal = cfg.manualWorldProfile == 0 ? "AUTO" : ("#" + cfg.manualWorldProfile);
                addValueCard(contentX, y, contentW, "litematicaflow.world.profile", "litematicaflow.world.profile.desc",
                        profileVal, () -> {
                            cfg.manualWorldProfile = (cfg.manualWorldProfile + 1) % 6; cfg.save();
                            WorldBindingManager.getInstance().forceReapply(Minecraft.getInstance());
                            rebuildWidgets();
                        });
                y += rowStep + 6;
                int halfW = (contentW - 8) / 2;
                addActionButton(contentX, y, halfW, "litematicaflow.world.bind_all", "litematicaflow.world.bind_all.desc", true,
                        () -> WorldBindingManager.getInstance().bindAllEnabledPlacementsToCurrentWorld(Minecraft.getInstance()));
                addActionButton(contentX + halfW + 8, y, halfW, "litematicaflow.world.unbind_all", "litematicaflow.world.unbind_all.desc", false,
                        () -> WorldBindingManager.getInstance().clearAllBindings());
            }

            case SAFE_DIG -> {
                addToggleCard(contentX, y, contentW, "litematicaflow.safedig.enabled", "litematicaflow.safedig.enabled.desc",
                        cfg.safeDigEnabled, v -> { cfg.safeDigEnabled = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.safedig.allow_foliage", "litematicaflow.safedig.allow_foliage.desc",
                        cfg.safeDigAllowFoliage, v -> { cfg.safeDigAllowFoliage = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.safedig.strict_state", "litematicaflow.safedig.strict_state.desc",
                        cfg.safeDigStrictBlockState, v -> { cfg.safeDigStrictBlockState = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.safedig.allow_outside", "litematicaflow.safedig.allow_outside.desc",
                        cfg.safeDigAllowOutsideSchematic, v -> { cfg.safeDigAllowOutsideSchematic = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.safedig.only_active_layer", "litematicaflow.safedig.only_active_layer.desc",
                        cfg.safeDigOnlyActiveLayer, v -> { cfg.safeDigOnlyActiveLayer = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.safedig.protect_below_first", "litematicaflow.safedig.protect_below_first.desc",
                        cfg.safeDigProtectBelowFirstLayer, v -> { cfg.safeDigProtectBelowFirstLayer = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.safedig.show_badge", "litematicaflow.safedig.show_badge.desc",
                        cfg.safeDigShowHudBadge, v -> { cfg.safeDigShowHudBadge = v; cfg.save(); });
            }

            case MATERIALS_HUD -> {
                addToggleCard(contentX, y, contentW, "litematicaflow.hud.enabled", "litematicaflow.hud.enabled.desc",
                        cfg.materialHudEnabled, v -> {
                            cfg.materialHudEnabled = v; cfg.save();
                            if (v) LayerMaterialTracker.getInstance().forceRecomputeNow(Minecraft.getInstance());
                        });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.hud.only_missing", "litematicaflow.hud.only_missing.desc",
                        cfg.materialHudOnlyMissing, v -> { cfg.materialHudOnlyMissing = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.hud.show_shulkers", "litematicaflow.hud.show_shulkers.desc",
                        cfg.materialHudShowShulkers, v -> { cfg.materialHudShowShulkers = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.hud.color_bars", "litematicaflow.hud.color_bars.desc",
                        cfg.materialHudColorBars, v -> { cfg.materialHudColorBars = v; cfg.save(); });
                y += rowStep;
                addCycleIntCard(contentX, y, contentW, "litematicaflow.hud.max_rows", "litematicaflow.hud.max_rows.desc",
                        cfg.materialHudMaxRows, new int[]{6, 8, 10, 12, 16, 20}, "", v -> { cfg.materialHudMaxRows = v; cfg.save(); });
                y += rowStep;
                int opacityPct = Math.round(cfg.materialHudOpacity * 100f);
                addCycleIntCard(contentX, y, contentW, "litematicaflow.hud.opacity", "litematicaflow.hud.opacity.desc",
                        opacityPct, new int[]{40, 60, 80, 90, 95}, "%", v -> { cfg.materialHudOpacity = v / 100.0f; cfg.save(); });
                y += rowStep;
                addValueCard(contentX, y, contentW, "litematicaflow.hud.position", "litematicaflow.hud.position.desc",
                        positionLabel(cfg.materialHudPosition).getString(), () -> {
                            FlowConfig.HudPosition[] vals = FlowConfig.HudPosition.values();
                            cfg.materialHudPosition = vals[(cfg.materialHudPosition.ordinal() + 1) % vals.length];
                            cfg.save(); rebuildWidgets();
                        });
            }

            case CHEST_FINDER -> {
                addToggleCard(contentX, y, contentW, "litematicaflow.chest.enabled", "litematicaflow.chest.enabled.desc",
                        cfg.chestFinderEnabled, v -> { cfg.chestFinderEnabled = v; cfg.save(); });
                y += rowStep;
                addCycleIntCard(contentX, y, contentW, "litematicaflow.chest.range", "litematicaflow.chest.range.desc",
                        cfg.chestFinderRange, new int[]{32, 64, 96, 128, 192, 256}, "m", v -> { cfg.chestFinderRange = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.chest.highlight_slots", "litematicaflow.chest.highlight_slots.desc",
                        cfg.chestFinderHighlightSlots, v -> { cfg.chestFinderHighlightSlots = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.chest.item_frames", "litematicaflow.chest.item_frames.desc",
                        cfg.chestFinderScanItemFrames, v -> { cfg.chestFinderScanItemFrames = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.chest.show_labels", "litematicaflow.chest.show_labels.desc",
                        cfg.chestFinderShowLabels, v -> { cfg.chestFinderShowLabels = v; cfg.save(); });
                y += rowStep;
                addCycleIntCard(contentX, y, contentW, "litematicaflow.chest.glow", "litematicaflow.chest.glow.desc",
                        cfg.chestFinderGlowStrength, new int[]{30, 50, 75, 100}, "%", v -> { cfg.chestFinderGlowStrength = v; cfg.save(); });
                y += rowStep + 6;
                addActionButton(contentX, y, contentW, "litematicaflow.chest.toggle_now", "litematicaflow.chest.toggle_now.desc",
                        StorageSearch.getInstance().isActive(),
                        () -> {
                            StorageSearch.getInstance().toggle(Minecraft.getInstance());
                            rebuildWidgets();
                        });
            }

            case VERIFIER -> {
                addToggleCard(contentX, y, contentW, "litematicaflow.verify.enabled", "litematicaflow.verify.enabled.desc",
                        cfg.verifierEnabled, v -> {
                            cfg.verifierEnabled = v; cfg.save();
                            if (v) LayerVerifier.getInstance().scanNow(Minecraft.getInstance());
                        });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.verify.see_through", "litematicaflow.verify.see_through.desc",
                        cfg.verifierSeeThrough, v -> { cfg.verifierSeeThrough = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.verify.fill", "litematicaflow.verify.fill.desc",
                        cfg.verifierFill, v -> { cfg.verifierFill = v; cfg.save(); });
                y += rowStep;
                addCycleIntCard(contentX, y, contentW, "litematicaflow.verify.range", "litematicaflow.verify.range.desc",
                        cfg.verifierRange, new int[]{16, 32, 48, 64, 96, 128}, "m", v -> { cfg.verifierRange = v; cfg.save(); });
                y += rowStep;
                addCycleIntCard(contentX, y, contentW, "litematicaflow.verify.max_boxes", "litematicaflow.verify.max_boxes.desc",
                        cfg.verifierMaxBoxes, new int[]{500, 1000, 2000, 4000, 8000}, "", v -> { cfg.verifierMaxBoxes = v; cfg.save(); });
                y += rowStep;
                int halfW = (contentW - 8) / 2;
                addToggleCard(contentX, y, halfW, "litematicaflow.verify.missing", "litematicaflow.verify.enabled.desc",
                        cfg.verifierMissing, v -> { cfg.verifierMissing = v; cfg.save(); });
                addToggleCard(contentX + halfW + 8, y, halfW, "litematicaflow.verify.wrong_block", "litematicaflow.verify.enabled.desc",
                        cfg.verifierWrongBlock, v -> { cfg.verifierWrongBlock = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, halfW, "litematicaflow.verify.wrong_state", "litematicaflow.verify.enabled.desc",
                        cfg.verifierWrongState, v -> { cfg.verifierWrongState = v; cfg.save(); });
                addToggleCard(contentX + halfW + 8, y, halfW, "litematicaflow.verify.extra", "litematicaflow.verify.enabled.desc",
                        cfg.verifierExtra, v -> { cfg.verifierExtra = v; cfg.save(); });
            }

            case REPLACE -> {
                Minecraft mc = Minecraft.getInstance();
                List<Block> allBlocks = BlockReplacementManager.getInstance().getAllBlocksInLoadedSchematics();

                int perPage = 6;
                int totalPages = Math.max(1, (allBlocks.size() + perPage - 1) / perPage);
                if (this.replacePage >= totalPages) {
                    this.replacePage = totalPages - 1;
                }
                if (this.replacePage < 0) {
                    this.replacePage = 0;
                }

                int start = this.replacePage * perPage;
                int end = Math.min(allBlocks.size(), start + perPage);

                for (int i = start; i < end; i++) {
                    Block block = allBlocks.get(i);
                    String id = BuiltInRegistries.BLOCK.getKey(block).toString();
                    String mapped = BlockReplacementManager.getInstance().getReplacementFor(block);

                    int rowW = mapped != null ? (contentW - 28) : contentW;
                    String rightText = mapped != null ? ("→ " + shortId(mapped)) : "Replace";
                    addValueCardRaw(contentX, y, rowW,
                            block.getName(),
                            Component.translatable("litematicaflow.replace.row.desc"),
                            rightText,
                            () -> mc.setScreenAndShow(new BlockReplaceScreen(this, block)));

                    if (mapped != null) {
                        ActionCardWidget resetBtn = new ActionCardWidget(
                                contentX + rowW + 4, y, 24, 22,
                                Component.literal("↺"),
                                Component.translatable("litematicaflow.replace.reset.desc"),
                                false,
                                () -> {
                                    BlockReplacementManager.getInstance().removeReplacement(id);
                                    rebuildWidgets();
                                });
                        addRenderableWidget(resetBtn);
                        this.tooltipCarriers.add(resetBtn);
                    }
                    y += rowStep;
                }

                // Paging bar for browsing all blocks in the entire schematic
                if (totalPages > 1) {
                    int btnW = 68;
                    int midW = contentW - btnW * 2 - 12;
                    addActionButton(contentX, y + 2, btnW, "litematicaflow.ui.prev", "litematicaflow.tab.replace.desc", false, () -> {
                        this.replacePage = (this.replacePage - 1 + totalPages) % totalPages;
                        rebuildWidgets();
                    });
                    addValueCardRaw(contentX + btnW + 6, y + 2, midW,
                            Component.literal("Page " + (this.replacePage + 1) + " / " + totalPages),
                            Component.translatable("litematicaflow.tab.replace.desc"),
                            allBlocks.size() + " blocks", () -> {});
                    addActionButton(contentX + btnW + midW + 12, y + 2, btnW, "litematicaflow.ui.next", "litematicaflow.tab.replace.desc", false, () -> {
                        this.replacePage = (this.replacePage + 1) % totalPages;
                        rebuildWidgets();
                    });
                    y += rowStep + 4;
                }

                if (!BlockReplacementManager.getInstance().getReplacements().isEmpty()) {
                    addActionButton(contentX, y + 4, contentW,
                            "litematicaflow.replace.clear_all", "litematicaflow.replace.clear_all.desc", false,
                            () -> {
                                BlockReplacementManager.getInstance().clearAllReplacements();
                                rebuildWidgets();
                            });
                }
            }

            case EXPORT -> {
                Minecraft mc = Minecraft.getInstance();
                addActionButton(contentX, y, contentW,
                        "litematicaflow.export.excel", "litematicaflow.export.excel.desc", true,
                        () -> TeamExportManager.exportCurrentMaterials(mc, TeamExportManager.ExportTarget.EXCEL));
                y += rowStep + 6;
                addActionButton(contentX, y, contentW,
                        "litematicaflow.export.gsheets", "litematicaflow.export.gsheets.desc", true,
                        () -> TeamExportManager.exportCurrentMaterials(mc, TeamExportManager.ExportTarget.GOOGLE_SHEETS));
            }

            case VOXY -> {
                String statusStr = Component.translatable(VoxyBridge.isAvailable()
                        ? "litematicaflow.voxy.status.detected"
                        : "litematicaflow.voxy.status.missing").getString();
                addValueCard(contentX, y, contentW, "litematicaflow.voxy.status", "litematicaflow.tab.voxy.desc",
                        statusStr, () -> {});
                y += rowStep + 3;
                addToggleCard(contentX, y, contentW, "litematicaflow.voxy.enabled", "litematicaflow.voxy.enabled.desc",
                        cfg.voxyLodIntegrationEnabled, v -> { cfg.voxyLodIntegrationEnabled = v; cfg.save(); });
                y += rowStep;
                addCycleIntCard(contentX, y, contentW, "litematicaflow.voxy.distance", "litematicaflow.voxy.distance.desc",
                        cfg.voxyLodRenderDistanceChunks, new int[]{16, 24, 32, 48, 64, 96}, " ch", v -> { cfg.voxyLodRenderDistanceChunks = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.voxy.materials", "litematicaflow.voxy.materials.desc",
                        cfg.voxyUseLodForMaterials, v -> { cfg.voxyUseLodForMaterials = v; cfg.save(); });
            }

            case EXTRAS -> {
                addToggleCard(contentX, y, contentW, "litematicaflow.extra.layer_progress", "litematicaflow.extra.layer_progress.desc",
                        cfg.extraLayerProgressHud, v -> { cfg.extraLayerProgressHud = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.extra.auto_next_layer", "litematicaflow.extra.auto_next_layer.desc",
                        cfg.extraAutoAdvanceLayer, v -> { cfg.extraAutoAdvanceLayer = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.extra.container_highlight", "litematicaflow.extra.container_highlight.desc",
                        cfg.extraContainerHighlight, v -> { cfg.extraContainerHighlight = v; cfg.save(); });
                y += rowStep;
                addToggleCard(contentX, y, contentW, "litematicaflow.extra.locate_missing_hint", "litematicaflow.extra.locate_missing_hint.desc",
                        cfg.extraLocateMissingEnabled, v -> { cfg.extraLocateMissingEnabled = v; cfg.save(); });
            }
        }

        ActionCardWidget doneBtn = new ActionCardWidget(
                this.width - 104, this.height - 28, 88, 20,
                Component.translatable("gui.done"), null, true, this::onClose);
        addRenderableWidget(doneBtn);
    }

    private static String shortId(String id) {
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    private void addToggleCard(int x, int y, int w, String labelKey, String descKey, boolean current, Consumer<Boolean> setter) {
        ToggleCardWidget widget = new ToggleCardWidget(
                x, y, w, 22,
                Component.translatable(labelKey),
                Component.translatable(descKey),
                current,
                () -> { setter.accept(!current); rebuildWidgets(); });
        addRenderableWidget(widget);
        this.tooltipCarriers.add(widget);
    }

    private void addValueCard(int x, int y, int w, String labelKey, String descKey, String valueText, Runnable onPress) {
        addValueCardRaw(x, y, w, Component.translatable(labelKey), Component.translatable(descKey), valueText, onPress);
    }

    private void addValueCardRaw(int x, int y, int w, Component label, Component desc, String valueText, Runnable onPress) {
        ValueCardWidget widget = new ValueCardWidget(x, y, w, 22, label, desc, valueText, onPress);
        addRenderableWidget(widget);
        this.tooltipCarriers.add(widget);
    }

    private void addCycleIntCard(int x, int y, int w, String labelKey, String descKey, int current, int[] options, String suffix, IntConsumer setter) {
        String display = (current == 0 && suffix.equals("m")) ? "OFF" : (current + suffix);
        addValueCard(x, y, w, labelKey, descKey, display, () -> {
            int next = options[0];
            for (int i = 0; i < options.length; i++) {
                if (options[i] == current) {
                    next = options[(i + 1) % options.length];
                    break;
                }
            }
            setter.accept(next);
            rebuildWidgets();
        });
    }

    private void addActionButton(int x, int y, int w, String labelKey, String descKey, boolean primary, Runnable onPress) {
        ActionCardWidget widget = new ActionCardWidget(
                x, y, w, 22,
                Component.translatable(labelKey),
                Component.translatable(descKey),
                primary, onPress);
        addRenderableWidget(widget);
        this.tooltipCarriers.add(widget);
    }

    private Component presetLabel(FlowConfig.OptimizationPreset preset) {
        return switch (preset) {
            case LOSSLESS -> Component.translatable("litematicaflow.opt.preset.lossless");
            case BALANCED -> Component.translatable("litematicaflow.opt.preset.balanced");
            case VANILLA -> Component.translatable("litematicaflow.opt.preset.vanilla");
        };
    }

    private Component positionLabel(FlowConfig.HudPosition pos) {
        return switch (pos) {
            case TOP_RIGHT -> Component.translatable("litematicaflow.hud.pos.top_right");
            case TOP_LEFT -> Component.translatable("litematicaflow.hud.pos.top_left");
            case BOTTOM_RIGHT -> Component.translatable("litematicaflow.hud.pos.bottom_right");
            case BOTTOM_LEFT -> Component.translatable("litematicaflow.hud.pos.bottom_left");
        };
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // Clean modern translucent dark-slate window frame
        g.fill(0, 0, this.width, this.height, 0xCC060911);
        g.fill(0, 0, this.width, TOP_BAR_H, 0xFA0B1220);
        // Subtle cyan accent line under header
        g.fill(0, TOP_BAR_H - 1, this.width, TOP_BAR_H, 0xBB38BDF8);
        g.fill(0, TOP_BAR_H, this.width, TOP_BAR_H + 2, 0x2238BDF8);

        // Modern sidebar
        g.fill(0, TOP_BAR_H, SIDEBAR_W, this.height - BOTTOM_BAR_H, 0xF20D1526);
        g.fill(SIDEBAR_W, TOP_BAR_H, SIDEBAR_W + 1, this.height - BOTTOM_BAR_H, 0x9924344D);

        // Modern footer bar
        g.fill(0, this.height - BOTTOM_BAR_H, this.width, this.height, 0xFA0B1220);
        g.fill(0, this.height - BOTTOM_BAR_H, this.width, this.height - BOTTOM_BAR_H + 1, 0x7724344D);

        // Miniature vector Flow logo badge beside title
        int lx = 12, ly = 11;
        g.fill(lx, ly, lx + 18, ly + 18, 0xFF0E1F38);
        drawBorder(g, lx, ly, 18, 18, COL_ACCENT);
        g.fill(lx + 4, ly + 4, lx + 14, ly + 6, 0xFFBAE6FD);
        g.fill(lx + 3, ly + 8, lx + 15, ly + 10, COL_ACCENT);
        g.fill(lx + 5, ly + 12, lx + 13, ly + 14, 0xFF0EA5E9);

        g.text(this.font, Component.translatable("litematicaflow.title"), 36, 10, COL_TEXT, true);
        g.text(this.font, Component.translatable("litematicaflow.subtitle"), 36, 22, COL_MUTED, false);

        int contentX = SIDEBAR_W + 20;
        int contentW = Math.min(410, this.width - contentX - 20);
        g.text(this.font, Component.translatable(this.activeTab.titleKey), contentX, 16, COL_TEXT, true);
        // Subtle pill badge showing version
        String verTag = "v2.2.1 · 26.3";
        int verW = this.font.width(verTag) + 10;
        int vx = this.width - verW - 14;
        g.fill(vx, 12, vx + verW, 28, 0x2638BDF8);
        drawBorder(g, vx, 12, verW, 16, 0x8838BDF8);
        g.text(this.font, verTag, vx + 5, 16, COL_ACCENT, false);

        // Category description banner (sleek soft card with left glow stripe)
        int bannerY = TOP_BAR_H + 8;
        int bannerH = 38;
        g.fill(contentX, bannerY, contentX + contentW, bannerY + bannerH, 0xD8121E33);
        g.fill(contentX, bannerY + 4, contentX + 3, bannerY + bannerH - 4, COL_ACCENT);
        drawBorder(g, contentX, bannerY, contentW, bannerH, 0x7729405E);

        Component catDesc = Component.translatable(this.activeTab.descKey);
        List<FormattedCharSequence> descLines = this.font.split(catDesc, contentW - 18);
        int lineY = bannerY + (descLines.size() <= 1 ? 15 : 8);
        for (int i = 0; i < Math.min(2, descLines.size()); i++) {
            g.text(this.font, descLines.get(i), contentX + 10, lineY + i * 11, 0xFFCBD5E1, false);
        }

        // Live telemetry footer
        FlowOptimizationManager opt = FlowOptimizationManager.getInstance();
        String worldShort = WorldBindingManager.getInstance().getShortFingerprintDisplay(Minecraft.getInstance());
        String telemetry = String.format("GPU Chunks: %d  ·  VRAM Freed: %d  ·  Queue: %d  ·  World: %s",
                opt.getLastActiveGpuUploaders(),
                opt.getTotalBuffersFreed(),
                opt.getLastQueuedRebuilds(),
                worldShort);
        g.text(this.font, telemetry, 14, this.height - 21, COL_MUTED, false);

        super.extractRenderState(g, mouseX, mouseY, partialTick);

        Component hoveredTooltip = null;
        for (TooltipCarrier carrier : this.tooltipCarriers) {
            if (carrier.isHoveredAt(mouseX, mouseY) && carrier.getTooltipText() != null) {
                hoveredTooltip = carrier.getTooltipText();
                break;
            }
        }
        if (hoveredTooltip != null) {
            renderFloatingTooltip(g, hoveredTooltip, mouseX, mouseY);
        }
    }

    private void renderFloatingTooltip(GuiGraphicsExtractor g, Component tooltip, int mouseX, int mouseY) {
        int maxW = Math.min(260, this.width - 24);
        List<FormattedCharSequence> lines = this.font.split(tooltip, maxW - 14);
        int boxW = 0;
        for (FormattedCharSequence line : lines) {
            boxW = Math.max(boxW, this.font.width(line));
        }
        boxW += 16;
        int boxH = lines.size() * 11 + 12;

        int tx = mouseX + 12;
        int ty = mouseY + 12;
        if (tx + boxW > this.width - 8) tx = mouseX - boxW - 10;
        if (tx < 8) tx = 8;
        if (ty + boxH > this.height - BOTTOM_BAR_H - 4) ty = mouseY - boxH - 10;
        if (ty < TOP_BAR_H + 4) ty = TOP_BAR_H + 4;

        g.fill(tx, ty, tx + boxW, ty + boxH, 0xF50B1120);
        drawBorder(g, tx, ty, boxW, boxH, COL_ACCENT);
        for (int i = 0; i < lines.size(); i++) {
            g.text(this.font, lines.get(i), tx + 8, ty + 6 + i * 11, COL_TEXT, false);
        }
    }

    private static void drawBorder(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
        // Subtle modern corner accents
        g.fill(x, y, x + 1, y + 1, 0xFF0A101D);
        g.fill(x + w - 1, y, x + w, y + 1, 0xFF0A101D);
        g.fill(x, y + h - 1, x + 1, y + h, 0xFF0A101D);
        g.fill(x + w - 1, y + h - 1, x + w, y + h, 0xFF0A101D);
    }

    private static void drawLargeArrow(GuiGraphicsExtractor g, int x, int centerY, int color) {
        for (int col = 0; col < 5; col++) {
            int halfH = 4 - col;
            g.fill(x + col, centerY - halfH, x + col + 1, centerY + halfH + 1, color);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (this.activeTab == Tab.REPLACE && scrollY != 0.0) {
            this.replacePage += (scrollY < 0.0 ? 1 : -1);
            rebuildWidgets();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        FlowConfig.get().save();
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }

    private interface TooltipCarrier {
        boolean isHoveredAt(int mouseX, int mouseY);
        Component getTooltipText();
    }

    private abstract class BaseFlowWidget extends AbstractWidget implements TooltipCarrier {
        protected final Component tooltip;
        protected final Runnable onPress;

        protected BaseFlowWidget(int x, int y, int w, int h, Component message, Component tooltip, Runnable onPress) {
            super(x, y, w, h, message);
            this.tooltip = tooltip;
            this.onPress = onPress;
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (this.onPress != null) {
                playButtonClickSound(Minecraft.getInstance().getSoundManager());
                this.onPress.run();
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narration) {}

        @Override
        public boolean isHoveredAt(int mouseX, int mouseY) {
            return mouseX >= getX() && mouseX <= getX() + getWidth()
                    && mouseY >= getY() && mouseY <= getY() + getHeight();
        }

        @Override
        public Component getTooltipText() {
            return this.tooltip;
        }
    }

    private final class SidebarTabWidget extends BaseFlowWidget {
        private final boolean selected;

        SidebarTabWidget(int x, int y, int w, int h, Component title, Component desc, boolean selected, Runnable onPress) {
            super(x, y, w, h, title, desc, onPress);
            this.selected = selected;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hovered = isHovered();
            int bg = selected ? 0xE616263E : (hovered ? 0xCC132036 : 0x00000000);
            if (bg != 0) g.fill(x, y, x + w, y + h, bg);
            if (selected) {
                g.fill(x, y + 2, x + 3, y + h - 2, COL_ACCENT);
                drawBorder(g, x, y, w, h, 0x8838BDF8);
                drawLargeArrow(g, x + 8, y + h / 2, COL_ACCENT);
                g.text(FlowConfigScreen.this.font, getMessage(), x + 19, y + (h - 8) / 2, COL_TEXT, true);
            } else {
                if (hovered) drawBorder(g, x, y, w, h, COL_BORDER);
                g.text(FlowConfigScreen.this.font, getMessage(), x + 12, y + (h - 8) / 2, hovered ? COL_TEXT : COL_MUTED, false);
            }
        }
    }

    private final class ToggleCardWidget extends BaseFlowWidget {
        private final boolean value;

        ToggleCardWidget(int x, int y, int w, int h, Component label, Component desc, boolean value, Runnable onPress) {
            super(x, y, w, h, label, desc, onPress);
            this.value = value;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hovered = isHovered();
            g.fill(x, y, x + w, y + h, hovered ? COL_CARD_HOVER : COL_CARD);
            drawBorder(g, x, y, w, h, hovered ? COL_ACCENT : COL_BORDER);
            g.text(FlowConfigScreen.this.font, getMessage(), x + 10, y + (h - 8) / 2, COL_TEXT, false);

            int swW = 28, swH = 12;
            int swX = x + w - swW - 8;
            int swY = y + (h - swH) / 2;
            g.fill(swX, swY, swX + swW, swY + swH, value ? COL_ON : COL_OFF);
            int knobX = value ? (swX + swW - 10) : (swX + 2);
            g.fill(knobX, swY + 2, knobX + 8, swY + swH - 2, 0xFFF8FAFC);
        }
    }

    private final class ValueCardWidget extends BaseFlowWidget {
        private final String valueText;

        ValueCardWidget(int x, int y, int w, int h, Component label, Component desc, String valueText, Runnable onPress) {
            super(x, y, w, h, label, desc, onPress);
            this.valueText = valueText;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hovered = isHovered();
            g.fill(x, y, x + w, y + h, hovered ? COL_CARD_HOVER : COL_CARD);
            drawBorder(g, x, y, w, h, hovered ? COL_ACCENT : COL_BORDER);
            Font font = FlowConfigScreen.this.font;
            g.text(font, getMessage(), x + 10, y + (h - 8) / 2, COL_TEXT, false);

            int valW = font.width(valueText) + 12;
            int pillX = x + w - valW - 8;
            int pillY = y + 3;
            int pillH = h - 6;
            g.fill(pillX, pillY, pillX + valW, pillY + pillH, COL_ACCENT_SOFT);
            drawBorder(g, pillX, pillY, valW, pillH, 0x8838BDF8);
            g.text(font, valueText, pillX + 6, pillY + (pillH - 8) / 2, COL_ACCENT, false);
        }
    }

    private final class ActionCardWidget extends BaseFlowWidget {
        private final boolean primary;

        ActionCardWidget(int x, int y, int w, int h, Component label, Component desc, boolean primary, Runnable onPress) {
            super(x, y, w, h, label, desc, onPress);
            this.primary = primary;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hovered = isHovered();
            int bg = primary ? (hovered ? 0xFF0EA5E9 : 0xFF0284C7) : (hovered ? COL_CARD_HOVER : COL_CARD);
            int border = primary ? COL_ACCENT : (hovered ? COL_ACCENT : COL_BORDER);
            g.fill(x, y, x + w, y + h, bg);
            drawBorder(g, x, y, w, h, border);
            Font font = FlowConfigScreen.this.font;
            int textW = font.width(getMessage());
            g.text(font, getMessage(), x + (w - textW) / 2, y + (h - 8) / 2, COL_TEXT, primary);
        }
    }
}
