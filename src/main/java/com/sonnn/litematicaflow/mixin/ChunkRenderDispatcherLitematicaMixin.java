package com.sonnn.litematicaflow.mixin;

import fi.dy.masa.litematica.render.schematic.ChunkRenderDispatcherLitematica;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import com.sonnn.litematicaflow.optimization.FlowOptimizationManager;

/**
 * Ensures runChunkUploads respects the smooth frame budget during normal gameplay
 * (while preserving Long.MAX_VALUE flush calls during world unload/shutdown).
 */
@Mixin(value = ChunkRenderDispatcherLitematica.class, remap = false)
public class ChunkRenderDispatcherLitematicaMixin {

    @ModifyVariable(method = "runChunkUploads", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private long litematicaflow$capUploadTime(long finishTimeNano) {
        if (finishTimeNano == Long.MAX_VALUE) {
            // Explicit flush on stopChunkUpdates()
            return finishTimeNano;
        }
        return FlowOptimizationManager.getInstance().computeEffectiveFinishTimeNano(finishTimeNano);
    }
}
