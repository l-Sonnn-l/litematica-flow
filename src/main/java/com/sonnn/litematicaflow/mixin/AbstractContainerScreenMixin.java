package com.sonnn.litematicaflow.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.hud.FlowHudRenderer;
import com.sonnn.litematicaflow.hud.LayerMaterialTracker;
import com.sonnn.litematicaflow.storage.SlotHighlighter;

/**
 * Integrates Litematica Flow with open container screens:
 * - Highlights matching slots (direct items + shulker boxes + bundles) in the exact HUD palette color.
 * - Renders the Layer Materials HUD while browsing chests.
 * - Allows flipping material HUD pages with Page Up / Page Down even while a chest is open.
 */
@Mixin(AbstractContainerScreen.class)
public class AbstractContainerScreenMixin {

    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void litematicaflow$highlightNeededSlot(
            GuiGraphicsExtractor guiGraphics, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        SlotHighlighter.renderSlotHighlight(guiGraphics, slot);
    }

    @Inject(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;extractCarriedItem(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V"),
            require = 0
    )
    private void litematicaflow$renderHudOverContainer(
            GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        FlowHudRenderer.renderOverContainer(guiGraphics);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true, require = 0)
    private void litematicaflow$pageHudInContainer(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (!FlowConfig.get().materialHudEnabled) {
            return;
        }
        Screen self = (Screen) (Object) this;
        if (self.getFocused() instanceof EditBox) {
            return;
        }
        int key = event.key();
        if (key == InputConstants.KEY_PAGEUP) {
            LayerMaterialTracker.getInstance().prevPage();
            cir.setReturnValue(true);
        } else if (key == InputConstants.KEY_PAGEDOWN) {
            LayerMaterialTracker.getInstance().nextPage();
            cir.setReturnValue(true);
        }
    }
}
