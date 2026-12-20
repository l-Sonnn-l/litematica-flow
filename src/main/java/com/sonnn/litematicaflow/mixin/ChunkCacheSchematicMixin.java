package com.sonnn.litematicaflow.mixin;

import fi.dy.masa.litematica.render.schematic.ChunkCacheSchematic;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.sonnn.litematicaflow.compat.VoxyBridge;
import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * When Litematica's clientWorldView queries a block in a chunk that is outside vanilla render distance
 * (unloaded on the client, rendered by Voxy LODs), falls back to Voxy's LOD voxel data so Litematica
 * accurately knows which blocks are already built vs missing in distant Voxy chunks.
 */
@Mixin(value = ChunkCacheSchematic.class, remap = false)
public class ChunkCacheSchematicMixin {

    @Shadow
    @Final
    protected Level world;

    @Shadow
    @Final
    protected ClientLevel worldClient;

    @Unique
    private long litematicaflow$lastUnloadedChunkKey = Long.MIN_VALUE;

    @Unique
    private boolean litematicaflow$lastChunkWasLoaded = true;

    @Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
    private void litematicaflow$fallbackToVoxyLod(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        // Only intercept reads against the real client world (never the schematic world)
        if (this.world != this.worldClient || this.worldClient == null) {
            return;
        }

        FlowConfig cfg = FlowConfig.get();
        if (!cfg.voxyLodIntegrationEnabled || !VoxyBridge.isAvailable()) {
            return;
        }

        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        long chunkKey = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        boolean loaded;
        if (chunkKey == this.litematicaflow$lastUnloadedChunkKey) {
            loaded = this.litematicaflow$lastChunkWasLoaded;
        } else {
            loaded = this.worldClient.getChunkSource().hasChunk(cx, cz);
            this.litematicaflow$lastUnloadedChunkKey = chunkKey;
            this.litematicaflow$lastChunkWasLoaded = loaded;
        }

        if (!loaded) {
            BlockState voxyState = VoxyBridge.getBlockState(this.worldClient, pos.getX(), pos.getY(), pos.getZ());
            if (voxyState != null) {
                cir.setReturnValue(voxyState);
            }
        }
    }
}
