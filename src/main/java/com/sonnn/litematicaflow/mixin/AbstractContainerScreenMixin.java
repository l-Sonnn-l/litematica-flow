package com.sonnn.litematicaflow.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.hud.LayerMaterialTracker;

/**
 * Optional convenience feature (OFF by default):
 * Highlights items inside chests/containers that are currently missing in the active schematic layer.
 */
@Mixin(AbstractContainerScreen.class)
public class AbstractContainerScreenMixin {

    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void litematicaflow$highlightNeededSlot(GuiGraphicsExtractor guiGraphics, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        if (!FlowConfig.get().extraContainerHighlight) {
            return;
        }
        ItemStack stack = slot.getItem();
        if (stack.isEmpty()) {
            return;
        }
        if (LayerMaterialTracker.getInstance().isItemMissingInLayer(stack.getItem())) {
            int x = slot.x;
            int y = slot.y;
            // Subtle emerald glow behind needed items
            guiGraphics.fill(x, y, x + 16, y + 16, 0x5522C55E);
            guiGraphics.fill(x, y, x + 16, y + 1, 0xCC4ADE80);
            guiGraphics.fill(x, y + 15, x + 16, y + 16, 0xCC4ADE80);
            guiGraphics.fill(x, y, x + 1, y + 16, 0xCC4ADE80);
            guiGraphics.fill(x + 15, y, x + 16, y + 16, 0xCC4ADE80);
        }
    }
}
