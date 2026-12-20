package com.sonnn.litematicaflow.mixin;

import fi.dy.masa.litematica.schematic.placement.SchematicPlacementManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.sonnn.litematicaflow.compat.VoxyBridge;
import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Keeps schematic chunks loaded and rendered inside Voxy LOD range:
 * 1. Allows canHandleChunk() within voxyLodRenderDistanceChunks.
 * 2. Prevents onClientChunkUnload() from deleting schematic chunks when the server unloads a strip
 *    at the edge of server render distance (fixes the missing 1-chunk line bug!).
 * 3. Expands checkNearbyChunksAreLoaded() so PlacementManagerTaskFixer loads distant Voxy chunks
 *    even after rejoining the server.
 */
@Mixin(value = SchematicPlacementManager.class, remap = false)
public abstract class SchematicPlacementManagerMixin {

    @Shadow
    public abstract void markChunkForRebuild(int chunkX, int chunkZ);

    @Inject(method = "canHandleChunk", at = @At("RETURN"), cancellable = true)
    private void litematicaflow$allowVoxyLodChunks(
            ClientLevel clientWorld, int chunkX, int chunkZ, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue()) {
            return;
        }
        if (litematicaflow$isWithinVoxyRange(chunkX, chunkZ)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "onClientChunkUnload", at = @At("HEAD"), cancellable = true)
    private void litematicaflow$keepSchematicChunkInVoxyRange(int chunkX, int chunkZ, CallbackInfo ci) {
        if (litematicaflow$isWithinVoxyRange(chunkX, chunkZ)) {
            // Cancel unloading this schematic chunk! Instead, rebuild it so it seamlessly switches
            // from real client chunks to Voxy LOD comparison without leaving a missing chunk strip.
            this.markChunkForRebuild(chunkX, chunkZ);
            ci.cancel();
        }
    }

    @ModifyVariable(method = "checkNearbyChunksAreLoaded", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int litematicaflow$expandFixerRangeForVoxy(int offset) {
        FlowConfig cfg = FlowConfig.get();
        if (cfg.voxyLodIntegrationEnabled && VoxyBridge.isAvailable()) {
            return Math.max(offset, cfg.voxyLodRenderDistanceChunks);
        }
        return offset;
    }

    private static boolean litematicaflow$isWithinVoxyRange(int chunkX, int chunkZ) {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.voxyLodIntegrationEnabled || !VoxyBridge.isAvailable()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        int playerCx = mc.player.blockPosition().getX() >> 4;
        int playerCz = mc.player.blockPosition().getZ() >> 4;
        int maxDist = cfg.voxyLodRenderDistanceChunks;
        return Math.abs(chunkX - playerCx) <= maxDist && Math.abs(chunkZ - playerCz) <= maxDist;
    }
}
