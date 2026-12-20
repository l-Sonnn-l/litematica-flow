package com.sonnn.litematicaflow.mixin;

import fi.dy.masa.litematica.render.schematic.ChunkRenderGpuUploader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = ChunkRenderGpuUploader.class, remap = false)
public interface ChunkRenderGpuUploaderAccessor {
    @Invoker("clear")
    void litematicaflow$invokeClear();
}
