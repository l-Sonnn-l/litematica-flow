package com.sonnn.litematicaflow.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FlowConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("LitematicaFlow");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance()
            .getConfigDir()
            .resolve("litematicaflow.json");

    private static FlowConfig INSTANCE;

    public enum HudPosition {
        TOP_RIGHT,
        TOP_LEFT,
        BOTTOM_RIGHT,
        BOTTOM_LEFT
    }

    public enum OptimizationPreset {
        LOSSLESS,
        BALANCED,
        VANILLA
    }

    // --- Lossless Optimization Settings (preserve 100% visual fidelity & render distance by default) ---
    public boolean smoothRebuildBudget = true;
    public int rebuildFrameBudgetMs = 4;
    public int maxImmediateChunksPerFrame = 2;
    public boolean losslessVramCleanup = true;
    public boolean fastSkipOffLayerChunks = true;
    /** 0 = unlimited (preserves full vanilla/Litematica render distance). */
    public int blockEntityRenderDistanceBlocks = 0;

    // --- Per-World Schematic Binding (Multi-Overworld Server Support) ---
    public boolean worldBindingEnabled = true;
    public boolean autoBindNewSchematics = true;
    public boolean useHashedSeedInFingerprint = true;
    public boolean useScoreboardWorldHint = false;
    /** 0 = Auto-detect, 1..5 = Manual profile override */
    public int manualWorldProfile = 0;
    /** placementKey -> worldFingerprint */
    public Map<String, String> placementWorldBindings = new HashMap<>();

    // --- Safe Dig / Cleanup Mode ---
    public boolean safeDigEnabled = false;
    public boolean safeDigStrictBlockState = true;
    public boolean safeDigAllowOutsideSchematic = true;
    public boolean safeDigOnlyActiveLayer = false;
    public boolean safeDigProtectBelowFirstLayer = false;
    public boolean safeDigShowHudBadge = true;

    // --- Layer Materials HUD ---
    public boolean materialHudEnabled = false;
    public boolean materialHudOnlyMissing = true;
    public int materialHudMaxRows = 12;
    public float materialHudOpacity = 0.72f;
    public HudPosition materialHudPosition = HudPosition.TOP_RIGHT;

    // --- Extra Convenience Features (ALL OFF by default per user preference) ---
    public boolean extraLayerProgressHud = false;
    public boolean extraAutoAdvanceLayer = false;
    public boolean extraContainerHighlight = false;
    public boolean extraLocateMissingEnabled = false;

    // --- Voxy LOD Integration (renders schematics & checks blocks in Voxy LOD chunks) ---
    public boolean voxyLodIntegrationEnabled = true;
    public int voxyLodRenderDistanceChunks = 32;
    public boolean voxyUseLodForMaterials = true;

    public static FlowConfig get() {
        if (INSTANCE == null) {
            INSTANCE = load();
        }
        return INSTANCE;
    }

    public void applyPreset(OptimizationPreset preset) {
        switch (preset) {
            case LOSSLESS -> {
                this.smoothRebuildBudget = true;
                this.rebuildFrameBudgetMs = 4;
                this.maxImmediateChunksPerFrame = 2;
                this.losslessVramCleanup = true;
                this.fastSkipOffLayerChunks = true;
                this.blockEntityRenderDistanceBlocks = 0;
            }
            case BALANCED -> {
                this.smoothRebuildBudget = true;
                this.rebuildFrameBudgetMs = 3;
                this.maxImmediateChunksPerFrame = 1;
                this.losslessVramCleanup = true;
                this.fastSkipOffLayerChunks = true;
                this.blockEntityRenderDistanceBlocks = 64;
            }
            case VANILLA -> {
                this.smoothRebuildBudget = false;
                this.rebuildFrameBudgetMs = 16;
                this.maxImmediateChunksPerFrame = 64;
                this.losslessVramCleanup = false;
                this.fastSkipOffLayerChunks = false;
                this.blockEntityRenderDistanceBlocks = 0;
            }
        }
        save();
    }

    public OptimizationPreset detectPreset() {
        if (!smoothRebuildBudget && !losslessVramCleanup && !fastSkipOffLayerChunks && blockEntityRenderDistanceBlocks == 0) {
            return OptimizationPreset.VANILLA;
        }
        if (smoothRebuildBudget && losslessVramCleanup && fastSkipOffLayerChunks && blockEntityRenderDistanceBlocks == 0) {
            return OptimizationPreset.LOSSLESS;
        }
        return OptimizationPreset.BALANCED;
    }

    public static FlowConfig load() {
        if (Files.exists(CONFIG_PATH)) {
            try (Reader reader = Files.newBufferedReader(CONFIG_PATH, StandardCharsets.UTF_8)) {
                FlowConfig loaded = GSON.fromJson(reader, FlowConfig.class);
                if (loaded != null) {
                    if (loaded.placementWorldBindings == null) {
                        loaded.placementWorldBindings = new HashMap<>();
                    }
                    if (loaded.materialHudPosition == null) {
                        loaded.materialHudPosition = HudPosition.TOP_RIGHT;
                    }
                    loaded.clampValues();
                    return loaded;
                }
            } catch (Exception e) {
                LOGGER.warn("Failed to load Litematica Flow config, using defaults: {}", e.getMessage());
            }
        }
        FlowConfig defaults = new FlowConfig();
        defaults.save();
        return defaults;
    }

    public void clampValues() {
        this.rebuildFrameBudgetMs = Math.max(1, Math.min(20, this.rebuildFrameBudgetMs));
        this.maxImmediateChunksPerFrame = Math.max(1, Math.min(64, this.maxImmediateChunksPerFrame));
        this.blockEntityRenderDistanceBlocks = Math.max(0, Math.min(256, this.blockEntityRenderDistanceBlocks));
        this.materialHudMaxRows = Math.max(3, Math.min(30, this.materialHudMaxRows));
        this.materialHudOpacity = Math.max(0.15f, Math.min(1.0f, this.materialHudOpacity));
        this.manualWorldProfile = Math.max(0, Math.min(5, this.manualWorldProfile));
        this.voxyLodRenderDistanceChunks = Math.max(8, Math.min(96, this.voxyLodRenderDistanceChunks));
    }

    public void save() {
        clampValues();
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            LOGGER.error("Failed to save Litematica Flow config: {}", e.getMessage());
        }
    }
}
