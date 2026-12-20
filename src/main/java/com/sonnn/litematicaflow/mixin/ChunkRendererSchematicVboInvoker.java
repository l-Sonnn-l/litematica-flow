package com.sonnn.litematicaflow.mixin;

import fi.dy.masa.litematica.render.schematic.ChunkRendererSchematicVbo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = ChunkRendererSchematicVbo.class, remap = false)
public interface ChunkRendererSchematicVboInvoker {
    @Invoker("clearNeedsUpdate")
    void litematicaflow$invokeClearNeedsUpdate();
}
