package com.sonnn.litematicaflow;

import com.mojang.blaze3d.platform.InputConstants;
import fi.dy.masa.malilib.util.GuiUtils;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.gui.FlowConfigScreen;
import com.sonnn.litematicaflow.hud.FlowHudRenderer;
import com.sonnn.litematicaflow.hud.LayerMaterialTracker;
import com.sonnn.litematicaflow.safedig.SafeDigManager;
import com.sonnn.litematicaflow.worldbinding.WorldBindingManager;

public class LitematicaFlowMod implements ClientModInitializer {
    public static final String MOD_ID = "litematicaflow";
    public static final Logger LOGGER = LoggerFactory.getLogger("LitematicaFlow");

    private static final KeyMapping.Category KEY_CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "general"));

    private static KeyMapping keyOpenMenu;
    private static KeyMapping keyToggleSafeDig;
    private static KeyMapping keyToggleMaterialHud;
    private static KeyMapping keyBindWorld;
    private static KeyMapping keyLocateMissing;

    @Override
    public void onInitializeClient() {
        FlowConfig.get();

        keyOpenMenu = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematicaflow.open_menu",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_F8,
                KEY_CATEGORY));

        keyToggleSafeDig = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematicaflow.toggle_safe_dig",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_F7,
                KEY_CATEGORY));

        keyToggleMaterialHud = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematicaflow.toggle_material_hud",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_F10,
                KEY_CATEGORY));

        keyBindWorld = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematicaflow.bind_world",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KEY_CATEGORY));

        keyLocateMissing = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematicaflow.locate_missing",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KEY_CATEGORY));

        HudElementRegistry.attachElementAfter(
                VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(MOD_ID, "hud"),
                FlowHudRenderer::render);

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
                WorldBindingManager.getInstance().onDisconnect());

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (keyOpenMenu.consumeClick()) {
                if (GuiUtils.getCurrentScreen() == null) {
                    mc.setScreenAndShow(new FlowConfigScreen(null));
                }
            }

            while (keyToggleSafeDig.consumeClick()) {
                SafeDigManager.toggle(mc);
            }

            while (keyToggleMaterialHud.consumeClick()) {
                FlowConfig cfg = FlowConfig.get();
                cfg.materialHudEnabled = !cfg.materialHudEnabled;
                cfg.save();
                if (cfg.materialHudEnabled) {
                    LayerMaterialTracker.getInstance().forceRecomputeNow(mc);
                }
                if (mc.player != null) {
                    mc.player.sendOverlayMessage(
                            Component.translatable(cfg.materialHudEnabled
                                    ? "litematicaflow.msg.hud_on"
                                    : "litematicaflow.msg.hud_off"));
                }
            }

            while (keyBindWorld.consumeClick()) {
                WorldBindingManager.getInstance().bindSelectedPlacementToCurrentWorld(mc);
            }

            while (keyLocateMissing.consumeClick()) {
                if (FlowConfig.get().extraLocateMissingEnabled) {
                    LayerMaterialTracker.getInstance().announceNearestMissing(mc);
                }
            }

            WorldBindingManager.getInstance().onClientTick(mc);
            LayerMaterialTracker.getInstance().onClientTick(mc);
        });

        LOGGER.info("Litematica Flow initialized (by Son_n_n)");
    }
}
