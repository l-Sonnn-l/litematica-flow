package com.sonnn.litematicaflow.worldbinding;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacementManager;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement.RequiredEnabled;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;

import com.sonnn.litematicaflow.compat.VoxyBridge;
import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Distinguishes multiple worlds on the same server (including 2+ overworlds on Velocity/BungeeCord/Multiverse)
 * using a composite fingerprint: server address + dimension ID + hashed world seed + optional scoreboard title
 * (or a manual profile override when a proxy masks seeds).
 */
public final class WorldBindingManager {
    private static final WorldBindingManager INSTANCE = new WorldBindingManager();

    private long currentHashedSeed = 0L;
    private String lastFingerprint = "";
    private final Set<String> knownPlacementKeys = new HashSet<>();
    private int pendingApplyTicks = 0;
    private int pendingVoxyLoadTicks = 0;
    private int voxyScanCooldownTicks = 0;

    private WorldBindingManager() {}

    public static WorldBindingManager getInstance() {
        return INSTANCE;
    }

    public void onLoginOrRespawn(long hashedSeed) {
        this.currentHashedSeed = hashedSeed;
        // Wait a few ticks for ClientLevel and Litematica placements to finish initializing
        this.pendingApplyTicks = 6;
        // Also schedule Voxy distant schematic chunk loader after rejoin (once placements & Voxy finish init)
        this.pendingVoxyLoadTicks = 25;
    }

    public void onDisconnect() {
        this.currentHashedSeed = 0L;
        this.lastFingerprint = "";
        this.knownPlacementKeys.clear();
        this.pendingApplyTicks = 0;
        this.pendingVoxyLoadTicks = 0;
        this.voxyScanCooldownTicks = 0;
    }

    public void onClientTick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            return;
        }

        FlowConfig cfg = FlowConfig.get();

        // Ensure distant schematic chunks inside Voxy LOD range are loaded after server rejoin
        // and periodically as the player moves around
        if (cfg.voxyLodIntegrationEnabled && VoxyBridge.isAvailable()) {
            if (this.pendingVoxyLoadTicks > 0) {
                this.pendingVoxyLoadTicks--;
                if (this.pendingVoxyLoadTicks == 0) {
                    ensureVoxyRangeSchematicChunksLoaded(mc, cfg.voxyLodRenderDistanceChunks);
                }
            } else if (++this.voxyScanCooldownTicks >= 60) {
                this.voxyScanCooldownTicks = 0;
                ensureVoxyRangeSchematicChunksLoaded(mc, cfg.voxyLodRenderDistanceChunks);
            }
        }

        if (!cfg.worldBindingEnabled) {
            return;
        }

        if (this.pendingApplyTicks > 0) {
            this.pendingApplyTicks--;
            if (this.pendingApplyTicks == 0) {
                evaluateWorldChange(mc, true);
            }
            return;
        }

        String currentFp = computeCurrentFingerprint(mc);
        if (!Objects.equals(currentFp, this.lastFingerprint)) {
            evaluateWorldChange(mc, false);
        } else if (cfg.autoBindNewSchematics) {
            checkForNewlyAddedPlacements(currentFp);
        }
    }

    public String computeCurrentFingerprint(Minecraft mc) {
        FlowConfig cfg = FlowConfig.get();
        if (mc.level == null) {
            return "none";
        }

        String serverKey;
        if (mc.isLocalServer() && mc.getSingleplayerServer() != null) {
            serverKey = "sp:" + mc.getSingleplayerServer().getWorldData().getLevelName();
        } else {
            ServerData serverData = mc.getCurrentServer();
            serverKey = serverData != null ? "mp:" + serverData.ip.toLowerCase() : "mp:unknown";
        }

        String dimKey = mc.level.dimension().identifier().toString();

        if (cfg.manualWorldProfile > 0) {
            return serverKey + "|" + dimKey + "|profile:" + cfg.manualWorldProfile;
        }

        StringBuilder sb = new StringBuilder();
        sb.append(serverKey).append('|').append(dimKey);

        if (cfg.useHashedSeedInFingerprint) {
            sb.append("|seed:").append(Long.toHexString(this.currentHashedSeed));
        }

        if (cfg.useScoreboardWorldHint) {
            String sbHint = extractScoreboardHint(mc);
            if (!sbHint.isEmpty()) {
                sb.append("|sb:").append(sbHint);
            }
        }

        return sb.toString();
    }

    public String getShortFingerprintDisplay(Minecraft mc) {
        FlowConfig cfg = FlowConfig.get();
        if (mc.level == null) {
            return "-";
        }
        String dim = mc.level.dimension().identifier().getPath();
        if (cfg.manualWorldProfile > 0) {
            return dim + " [Profile #" + cfg.manualWorldProfile + "]";
        }
        String seedShort = Long.toHexString(this.currentHashedSeed);
        if (seedShort.length() > 6) {
            seedShort = seedShort.substring(0, 6);
        }
        return dim + " #" + seedShort;
    }

    public void forceReapply(Minecraft mc) {
        if (mc.level == null) {
            return;
        }
        this.lastFingerprint = "";
        evaluateWorldChange(mc, true);
    }

    public boolean bindSelectedPlacementToCurrentWorld(Minecraft mc) {
        if (mc.level == null) {
            return false;
        }
        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        SchematicPlacement selected = manager.getSelectedSchematicPlacement();
        if (selected == null) {
            return false;
        }
        String fp = computeCurrentFingerprint(mc);
        String key = getPlacementKey(selected);
        FlowConfig cfg = FlowConfig.get();
        cfg.placementWorldBindings.put(key, fp);
        cfg.save();
        if (!selected.isEnabled()) {
            selected.setEnabled(true);
        }
        if (mc.player != null) {
            mc.player.sendOverlayMessage(
                    Component.translatable("litematicaflow.msg.bound", selected.getName()));
        }
        return true;
    }

    public int bindAllEnabledPlacementsToCurrentWorld(Minecraft mc) {
        if (mc.level == null) {
            return 0;
        }
        String fp = computeCurrentFingerprint(mc);
        FlowConfig cfg = FlowConfig.get();
        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        int count = 0;
        for (SchematicPlacement placement : manager.getAllSchematicsPlacements()) {
            if (placement.isEnabled()) {
                cfg.placementWorldBindings.put(getPlacementKey(placement), fp);
                count++;
            }
        }
        cfg.save();
        if (mc.player != null) {
            mc.player.sendOverlayMessage(
                    Component.translatable("litematicaflow.msg.bound_all", count));
        }
        return count;
    }

    public void clearAllBindings() {
        FlowConfig cfg = FlowConfig.get();
        cfg.placementWorldBindings.clear();
        cfg.save();
    }

    private void evaluateWorldChange(Minecraft mc, boolean notify) {
        String currentFp = computeCurrentFingerprint(mc);
        this.lastFingerprint = currentFp;

        FlowConfig cfg = FlowConfig.get();
        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        List<SchematicPlacement> placements = manager.getAllSchematicsPlacements();

        boolean anyChanged = false;
        this.knownPlacementKeys.clear();

        for (SchematicPlacement placement : placements) {
            String key = getPlacementKey(placement);
            this.knownPlacementKeys.add(key);

            String boundFp = cfg.placementWorldBindings.get(key);
            if (boundFp == null) {
                // First time seeing this enabled placement while auto-bind is on: bind it to current world
                if (cfg.autoBindNewSchematics && placement.isEnabled()) {
                    cfg.placementWorldBindings.put(key, currentFp);
                    cfg.save();
                }
                continue;
            }

            boolean shouldBeEnabled = currentFp.equals(boundFp);
            if (placement.isEnabled() != shouldBeEnabled) {
                placement.setEnabled(shouldBeEnabled);
                anyChanged = true;
            }
        }

        if (anyChanged) {
            manager.setVisibleSubChunksNeedsUpdate();
            if (notify && mc.player != null) {
                mc.player.sendOverlayMessage(
                        Component.translatable("litematicaflow.msg.world_switched", getShortFingerprintDisplay(mc)));
            }
        }
    }

    private void checkForNewlyAddedPlacements(String currentFp) {
        FlowConfig cfg = FlowConfig.get();
        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        boolean dirty = false;

        for (SchematicPlacement placement : manager.getAllSchematicsPlacements()) {
            String key = getPlacementKey(placement);
            if (this.knownPlacementKeys.add(key)) {
                if (placement.isEnabled() && !cfg.placementWorldBindings.containsKey(key)) {
                    cfg.placementWorldBindings.put(key, currentFp);
                    dirty = true;
                }
            }
        }

        if (dirty) {
            cfg.save();
        }
    }

    public static String getPlacementKey(SchematicPlacement placement) {
        UUID hash = placement.getHashId();
        if (hash != null) {
            return hash.toString();
        }
        return placement.getName() + "@" + placement.getOrigin().toShortString();
    }

    private static void ensureVoxyRangeSchematicChunksLoaded(Minecraft mc, int maxDistChunks) {
        if (mc.level == null || mc.player == null) {
            return;
        }
        WorldSchematic worldSchematic = SchematicWorldHandler.getSchematicWorld();
        if (worldSchematic == null) {
            return;
        }

        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        int playerCx = mc.player.blockPosition().getX() >> 4;
        int playerCz = mc.player.blockPosition().getZ() >> 4;
        boolean queuedAny = false;

        for (SchematicPlacement placement : manager.getAllSchematicsPlacements()) {
            if (!placement.isEnabled() || !placement.isRenderingEnabled()) {
                continue;
            }
            Set<ChunkPos> touched = placement.getTouchedChunks(RequiredEnabled.PLACEMENT_ENABLED);
            for (ChunkPos cp : touched) {
                if (Math.abs(cp.x() - playerCx) <= maxDistChunks && Math.abs(cp.z() - playerCz) <= maxDistChunks) {
                    if (!worldSchematic.getChunkSource().hasChunk(cp.x(), cp.z())) {
                        manager.markChunkForRebuild(cp);
                        queuedAny = true;
                    }
                }
            }
        }

        if (queuedAny) {
            manager.setVisibleSubChunksNeedsUpdate();
        }
    }

    private static String extractScoreboardHint(Minecraft mc) {
        if (mc.level == null) {
            return "";
        }
        Scoreboard scoreboard = mc.level.getScoreboard();
        Objective sidebar = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (sidebar == null) {
            return "";
        }
        String raw = sidebar.getDisplayName().getString().trim();
        // Keep alphanumeric / Cyrillic / basic punctuation, max 24 chars
        String cleaned = raw.replaceAll("[^\\p{L}\\p{N}_\\- ]", "").trim();
        return cleaned.length() > 24 ? cleaned.substring(0, 24) : cleaned;
    }
}
