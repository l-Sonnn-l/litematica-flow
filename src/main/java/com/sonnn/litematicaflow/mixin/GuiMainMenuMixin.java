package com.sonnn.litematicaflow.mixin;

import fi.dy.masa.litematica.gui.GuiMainMenu;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.gui.interfaces.IGuiIcon;
import fi.dy.masa.malilib.render.GuiContext;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.sonnn.litematicaflow.LitematicaFlowMod;
import com.sonnn.litematicaflow.gui.FlowConfigScreen;

/**
 * Adds a sleek "Litematica Flow" button with a crisp custom blueprint-cube icon
 * directly inside Litematica's Main Menu alongside the other buttons (right under Configuration).
 */
@Mixin(value = GuiMainMenu.class, remap = false)
public abstract class GuiMainMenuMixin {

    @Shadow
    protected abstract int getButtonWidth();

    @Unique
    private static final IGuiIcon FLOW_ICON = new IGuiIcon() {
        private final Identifier dummyTex = Identifier.fromNamespaceAndPath(LitematicaFlowMod.MOD_ID, "icon.png");

        @Override public int getWidth() { return 12; }
        @Override public int getHeight() { return 12; }
        @Override public int getU() { return 0; }
        @Override public int getV() { return 0; }
        @Override public Identifier getTexture() { return dummyTex; }

        @Override
        public void renderAt(GuiContext ctx, int x, int y, float zLevel, boolean enabled, boolean selected) {
            // Crisp minimalist blueprint-cube + flow-line icon drawn natively (sharp at every GUI scale)
            int bg = selected ? 0xFF0F2942 : 0xFF0B1526;
            int cyan = selected ? 0xFF7DD3FC : 0xFF38BDF8;
            int glow = 0xFF0EA5E9;

            ctx.fill(x, y, x + 12, y + 12, bg);
            // Outer thin frame
            ctx.fill(x, y, x + 12, y + 1, cyan);
            ctx.fill(x, y + 11, x + 12, y + 12, cyan);
            ctx.fill(x, y, x + 1, y + 12, cyan);
            ctx.fill(x + 11, y, x + 12, y + 12, cyan);

            // Inner isometric schematic layers (3 sleek horizontal flow bars)
            ctx.fill(x + 3, y + 3, x + 9, y + 4, 0xFFBAE6FD);
            ctx.fill(x + 2, y + 6, x + 10, y + 7, cyan);
            ctx.fill(x + 4, y + 9, x + 8, y + 10, glow);
        }
    };

    @Inject(method = "initGui", at = @At("TAIL"))
    private void litematicaflow$addMainMenuButton(CallbackInfo ci) {
        GuiBase screen = (GuiBase) (Object) this;
        int width = this.getButtonWidth();
        // Second column, right underneath Configuration (y=30 -> y=52), matching Litematica's own button layout!
        int x = 12 + width + 20;
        int y = 52;

        ButtonGeneric btn = new ButtonGeneric(x, y, width, 20, "Litematica Flow", FLOW_ICON);
        screen.addButton(btn, (b, mouseButton) ->
                Minecraft.getInstance().setScreenAndShow(new FlowConfigScreen(screen)));
    }
}
