package com.sonnn.litematicaflow.mixin;

import fi.dy.masa.litematica.render.schematic.ChunkRenderDispatcherLitematica;
import fi.dy.masa.litematica.render.schematic.ChunkRendererSchematicVbo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = ChunkRenderDispatcherLitematica.class, remap = false)
public interface ChunkRenderDispatcherLitematicaInvoker {
    @Invoker("updateChunkNow")
    boolean litematicaflow$invokeUpdateChunkNow(ChunkRendererSchematicVbo chunkRenderer);
}
