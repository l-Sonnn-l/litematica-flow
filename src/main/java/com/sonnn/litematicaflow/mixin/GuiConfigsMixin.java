package com.sonnn.litematicaflow.mixin;

import fi.dy.masa.litematica.gui.GuiConfigs;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.sonnn.litematicaflow.gui.FlowConfigScreen;

/**
 * Adds a "Litematica Flow" button directly inside Litematica's own GuiConfigs menu
 * so users can open Litematica Flow without needing a dedicated menu hotkey.
 */
@Mixin(value = GuiConfigs.class, remap = false)
public abstract class GuiConfigsMixin {

    @Inject(method = "initGui", at = @At("TAIL"))
    private void litematicaflow$addFlowMenuButton(CallbackInfo ci) {
        GuiBase screen = (GuiBase) (Object) this;
        String label = "Litematica Flow";
        int btnW = screen.getStringWidth(label) + 16;
        int x = screen.width - btnW - 10;
        int y = 10;

        ButtonGeneric btn = new ButtonGeneric(x, y, btnW, 20, label);
        screen.addButton(btn, (b, mouseButton) ->
                Minecraft.getInstance().setScreenAndShow(new FlowConfigScreen(screen)));
    }
}
