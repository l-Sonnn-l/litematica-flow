package com.sonnn.litematicaflow.mixin;

import java.util.List;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.render.IWorldSchematicRenderer;
import fi.dy.masa.litematica.render.schematic.ChunkMeshDataSchematic;
import fi.dy.masa.litematica.render.schematic.ChunkRenderDataSchematic;
import fi.dy.masa.litematica.render.schematic.ChunkRenderDispatcherBuffers;
import fi.dy.masa.litematica.render.schematic.ChunkRenderGpuDispatcher;
import fi.dy.masa.litematica.render.schematic.ChunkRenderTaskSchematic;
import fi.dy.masa.litematica.render.schematic.ChunkRendererSchematicVbo;
import fi.dy.masa.malilib.util.position.IntBoundingBox;
import fi.dy.masa.malilib.util.position.LayerRange;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.optimization.FlowOptimizationManager;

/**
 * Lossless VRAM optimization on ChunkRendererSchematicVbo:
 * When a schematic chunk finishes rebuilding and has NO visible geometry (e.g. completely built,
 * empty, or outside the current RenderLayerRange), immediately frees its GPU buffers in
 * ChunkRenderGpuDispatcher instead of letting stale vertex/index buffers sit in VRAM.
 */
@Mixin(value = ChunkRendererSchematicVbo.class, remap = false)
public abstract class ChunkRendererSchematicVboMixin {

    @Shadow
    @Final
    protected IWorldSchematicRenderer worldRenderer;

    @Shadow
    protected volatile ChunkRenderDataSchematic chunkRenderData;

    @Shadow
    protected ChunkPos chunkPosition;

    @Shadow
    @Final
    protected List<IntBoundingBox> boxes;

    @Shadow
    protected abstract double getDistanceSq();

    @Shadow
    public abstract boolean needsUpdate();

    @Inject(method = "rebuildChunk", at = @At("HEAD"), cancellable = true)
    private void litematicaflow$fastSkipOffLayerChunk(
            ChunkRenderTaskSchematic task, ChunkRenderDispatcherBuffers pack, CallbackInfo ci) {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.fastSkipOffLayerChunks || this.boxes == null || this.boxes.isEmpty()) {
            return;
        }
        LayerRange range = DataManager.getRenderLayerRange();
        boolean anyIntersects = false;
        synchronized (this.boxes) {
            for (IntBoundingBox box : this.boxes) {
                if (range.getClampedRenderBoundingBox(box) != null) {
                    anyIntersects = true;
                    break;
                }
            }
        }
        if (!anyIntersects) {
            this.chunkRenderData = new ChunkRenderDataSchematic();
            if (cfg.losslessVramCleanup && this.chunkPosition != null) {
                ChunkRenderGpuDispatcher gpuDispatcher = this.worldRenderer.getChunkRendererGpuDispatcher();
                if (gpuDispatcher != null) {
                    long packed = ChunkPos.pack(this.chunkPosition.x(), this.chunkPosition.z());
                    ChunkRenderGpuDispatcherAccessor accessor = (ChunkRenderGpuDispatcherAccessor) gpuDispatcher;
                    if (accessor.litematicaflow$getUploaders().containsKey(packed)) {
                        accessor.litematicaflow$invokeRemoveUploader(this.chunkPosition.x(), this.chunkPosition.z());
                        FlowOptimizationManager.getInstance().recordBufferFreed();
                    }
                }
            }
            ci.cancel();
        }
    }

    @Inject(method = "rebuildChunk", at = @At("TAIL"))
    private void litematicaflow$releaseEmptyChunkGpuBuffers(
            ChunkRenderTaskSchematic task, ChunkRenderDispatcherBuffers pack, CallbackInfo ci) {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.losslessVramCleanup) {
            return;
        }

        if (this.chunkRenderData != null && this.chunkRenderData.isEmpty()
                && !this.needsUpdate() && this.chunkPosition != null) {
            ChunkRenderGpuDispatcher gpuDispatcher = this.worldRenderer.getChunkRendererGpuDispatcher();
            if (gpuDispatcher != null) {
                long packed = ChunkPos.pack(this.chunkPosition.x(), this.chunkPosition.z());
                ChunkRenderGpuDispatcherAccessor accessor = (ChunkRenderGpuDispatcherAccessor) gpuDispatcher;
                if (accessor.litematicaflow$getUploaders().containsKey(packed)) {
                    accessor.litematicaflow$invokeRemoveUploader(this.chunkPosition.x(), this.chunkPosition.z());
                    FlowOptimizationManager.getInstance().recordBufferFreed();
                }
            }
        }
    }

    @Inject(method = "addBlockEntity", at = @At("HEAD"), cancellable = true)
    private <T extends BlockEntity> void litematicaflow$limitDistantBlockEntities(
            BlockState state, BlockPos pos, ChunkMeshDataSchematic chunkMeshData, CallbackInfo ci) {
        int maxDist = FlowConfig.get().blockEntityRenderDistanceBlocks;
        if (maxDist > 0) {
            double maxDistSq = (double) maxDist * (double) maxDist;
            if (this.getDistanceSq() > maxDistSq) {
                ci.cancel();
            }
        }
    }
}
