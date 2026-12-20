package com.sonnn.litematicaflow.mixin;

import java.util.concurrent.ConcurrentHashMap;

import fi.dy.masa.litematica.render.schematic.ChunkRenderGpuDispatcher;
import fi.dy.masa.litematica.render.schematic.ChunkRenderGpuUploader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = ChunkRenderGpuDispatcher.class, remap = false)
public interface ChunkRenderGpuDispatcherAccessor {
    @Accessor("uploaders")
    ConcurrentHashMap<Long, ChunkRenderGpuUploader> litematicaflow$getUploaders();

    @Invoker("removeUploader")
    void litematicaflow$invokeRemoveUploader(int cx, int cz);
}
