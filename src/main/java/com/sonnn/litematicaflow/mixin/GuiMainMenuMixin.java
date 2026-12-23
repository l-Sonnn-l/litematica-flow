package com.sonnn.litematicaflow.mixin;

import fi.dy.masa.litematica.gui.GuiMainMenu;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.gui.interfaces.IGuiIcon;
import fi.dy.masa.malilib.render.GuiContext;
import fi.dy.masa.malilib.render.RenderUtils;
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
 * Adds a "Litematica Flow" button with our custom 14x14 sprite-sheet icon
 * directly inside Litematica's Main Menu alongside the other buttons (right under Configuration).
 */
@Mixin(value = GuiMainMenu.class, remap = false)
public abstract class GuiMainMenuMixin {

    @Shadow
    protected abstract int getButtonWidth();

    @Unique
    private static final Identifier FLOW_ICON_TEXTURE =
            Identifier.fromNamespaceAndPath(LitematicaFlowMod.MOD_ID, "textures/gui/flow_button_icon.png");

    @Unique
    private static final IGuiIcon FLOW_ICON = new IGuiIcon() {
        @Override public int getWidth() { return 14; }
        @Override public int getHeight() { return 14; }
        @Override public int getU() { return 0; }
        @Override public int getV() { return 0; }
        @Override public Identifier getTexture() { return FLOW_ICON_TEXTURE; }

        @Override
        public void renderAt(GuiContext ctx, int x, int y, float zLevel, boolean enabled, boolean selected) {
            int u = selected ? 14 : 0;
            RenderUtils.drawTexturedRect(ctx, FLOW_ICON_TEXTURE, x, y, u, 0, 14, 14);
        }
    };

    @Inject(method = "initGui", at = @At("TAIL"))
    private void litematicaflow$addMainMenuButton(CallbackInfo ci) {
        GuiBase screen = (GuiBase) (Object) this;
        int width = this.getButtonWidth();
        // Second column, right underneath Configuration (y=30 -> y=52), matching Litematica's layout!
        int x = 12 + width + 20;
        int y = 52;

        ButtonGeneric btn = new ButtonGeneric(x, y, width, 20, "Litematica Flow", FLOW_ICON);
        screen.addButton(btn, (b, mouseButton) ->
                Minecraft.getInstance().setScreenAndShow(new FlowConfigScreen(screen)));
    }
}
