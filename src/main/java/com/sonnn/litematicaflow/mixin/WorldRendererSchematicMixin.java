package com.sonnn.litematicaflow.mixin;

import java.util.Set;

import fi.dy.masa.litematica.render.schematic.ChunkRenderDispatcherLitematica;
import fi.dy.masa.litematica.render.schematic.ChunkRenderGpuDispatcher;
import fi.dy.masa.litematica.render.schematic.ChunkRendererSchematicVbo;
import fi.dy.masa.litematica.render.schematic.WorldRendererSchematic;
import net.minecraft.client.Camera;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.sonnn.litematicaflow.compat.VoxyBridge;
import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.optimization.FlowOptimizationManager;

/**
 * Lossless chunk rebuild budgeting for WorldRendererSchematic:
 * Prevents multi-second stalls when loading large schematics by capping how many nearby chunks
 * rebuild synchronously in a single frame, deferring the rest smoothly to subsequent frames
 * with zero visual or render-distance loss.
 */
@Mixin(value = WorldRendererSchematic.class, remap = false)
public abstract class WorldRendererSchematicMixin {

    @Shadow
    private Set<ChunkRendererSchematicVbo> chunksToUpdate;

    @Shadow
    private ChunkRenderGpuDispatcher chunkRendererGpuDispatcher;

    @Inject(method = "setupTerrain", at = @At("HEAD"))
    private void litematicaflow$onSetupTerrainHead(
            Camera camera, Frustum frustum, int frameCount, boolean playerSpectator, ProfilerFiller profiler,
            CallbackInfo ci) {
        FlowOptimizationManager.getInstance().beginFrame();
    }

    @Redirect(
            method = "setupTerrain",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"
            )
    )
    private Object litematicaflow$expandRenderDistanceForVoxy(OptionInstance<?> instance) {
        Object value = instance.get();
        if (value instanceof Integer vanillaDist) {
            FlowConfig cfg = FlowConfig.get();
            if (cfg.voxyLodIntegrationEnabled && VoxyBridge.isAvailable()) {
                return Math.max(vanillaDist, cfg.voxyLodRenderDistanceChunks);
            }
        }
        return value;
    }

    @Redirect(
            method = "setupTerrain",
            at = @At(
                    value = "INVOKE",
                    target = "Lfi/dy/masa/litematica/render/schematic/ChunkRenderDispatcherLitematica;updateChunkNow(Lfi/dy/masa/litematica/render/schematic/ChunkRendererSchematicVbo;)Z"
            )
    )
    private boolean litematicaflow$budgetImmediateRebuild(
            ChunkRenderDispatcherLitematica dispatcher, ChunkRendererSchematicVbo chunkRenderer) {
        if (FlowOptimizationManager.getInstance().tryConsumeImmediateRebuild()) {
            // Within frame budget: let Litematica rebuild immediately as normal
            return ((ChunkRenderDispatcherLitematicaInvoker) dispatcher).litematicaflow$invokeUpdateChunkNow(chunkRenderer);
        }
        // Over per-frame immediate budget: defer smoothly to chunksToUpdate without clearing needsUpdate
        this.chunksToUpdate.add(chunkRenderer);
        return false;
    }

    @Redirect(
            method = "setupTerrain",
            at = @At(
                    value = "INVOKE",
                    target = "Lfi/dy/masa/litematica/render/schematic/ChunkRendererSchematicVbo;clearNeedsUpdate()V"
            )
    )
    private void litematicaflow$preserveNeedsUpdateIfDeferred(ChunkRendererSchematicVbo chunkRenderer) {
        if (!this.chunksToUpdate.contains(chunkRenderer)) {
            ((ChunkRendererSchematicVboInvoker) chunkRenderer).litematicaflow$invokeClearNeedsUpdate();
        }
    }

    @ModifyVariable(method = "updateChunks", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private long litematicaflow$capUpdateChunksFinishTime(long finishTimeNano) {
        int activeUploaders = this.chunkRendererGpuDispatcher != null
                ? ((ChunkRenderGpuDispatcherAccessor) this.chunkRendererGpuDispatcher).litematicaflow$getUploaders().size()
                : 0;
        int queued = this.chunksToUpdate != null ? this.chunksToUpdate.size() : 0;
        FlowOptimizationManager.getInstance().updateStats(activeUploaders, queued);
        return FlowOptimizationManager.getInstance().computeEffectiveFinishTimeNano(finishTimeNano);
    }
}
