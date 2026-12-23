package com.sonnn.litematicaflow;

import com.mojang.blaze3d.platform.InputConstants;
import fi.dy.masa.malilib.util.GuiUtils;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.gui.FlowConfigScreen;
import com.sonnn.litematicaflow.hud.FlowHudRenderer;
import com.sonnn.litematicaflow.hud.LayerMaterialTracker;
import com.sonnn.litematicaflow.replace.BlockReplacementManager;
import com.sonnn.litematicaflow.safedig.SafeDigManager;
import com.sonnn.litematicaflow.storage.ContainerObserver;
import com.sonnn.litematicaflow.storage.StorageHighlightRenderer;
import com.sonnn.litematicaflow.storage.StorageIndex;
import com.sonnn.litematicaflow.storage.StorageSearch;
import com.sonnn.litematicaflow.verify.LayerVerifier;
import com.sonnn.litematicaflow.verify.LayerVerifyRenderer;
import com.sonnn.litematicaflow.worldbinding.WorldBindingManager;

public class LitematicaFlowMod implements ClientModInitializer {
    public static final String MOD_ID = "litematicaflow";
    public static final Logger LOGGER = LoggerFactory.getLogger("LitematicaFlow");

    private static final KeyMapping.Category KEY_CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "general"));

    private static KeyMapping keyOpenMenu;
    private static KeyMapping keyToggleSafeDig;
    private static KeyMapping keyToggleMaterialHud;
    private static KeyMapping keyToggleChestFinder;
    private static KeyMapping keyToggleVerifier;
    private static KeyMapping keyPageUp;
    private static KeyMapping keyPageDown;
    private static KeyMapping keyBindWorld;
    private static KeyMapping keyLocateMissing;

    private static int replaceApplyTicks = 0;

    @Override
    public void onInitializeClient() {
        FlowConfig.get();
        StorageIndex.getInstance().load();

        // Menu opens via Litematica's Configs menu by default (no default hotkey, bindable if desired)
        keyOpenMenu = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematicaflow.open_menu",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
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

        keyToggleChestFinder = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematicaflow.toggle_chest_finder",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_U,
                KEY_CATEGORY));

        keyToggleVerifier = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematicaflow.toggle_verifier",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KEY_CATEGORY));

        keyPageUp = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematicaflow.page_up",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_PAGEUP,
                KEY_CATEGORY));

        keyPageDown = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematicaflow.page_down",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_PAGEDOWN,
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

        LevelRenderEvents.BEFORE_GIZMOS.register(context -> {
            StorageHighlightRenderer.render();
            LayerVerifyRenderer.render();
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
                replaceApplyTicks = 30);

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            ContainerObserver.saveAndClearActive();
            WorldBindingManager.getInstance().onDisconnect();
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            ContainerObserver.saveAndClearActive();
            StorageIndex.getInstance().flush();
        });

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

            while (keyToggleChestFinder.consumeClick()) {
                StorageSearch.getInstance().toggle(mc);
            }

            while (keyToggleVerifier.consumeClick()) {
                FlowConfig cfg = FlowConfig.get();
                cfg.verifierEnabled = !cfg.verifierEnabled;
                cfg.save();
                if (cfg.verifierEnabled) {
                    LayerVerifier.getInstance().scanNow(mc);
                }
                if (mc.player != null) {
                    mc.player.sendOverlayMessage(
                            Component.translatable(cfg.verifierEnabled
                                    ? "litematicaflow.msg.verifier_on"
                                    : "litematicaflow.msg.verifier_off"));
                }
            }

            while (keyPageUp.consumeClick()) {
                if (FlowConfig.get().materialHudEnabled) {
                    LayerMaterialTracker.getInstance().prevPage();
                }
            }

            while (keyPageDown.consumeClick()) {
                if (FlowConfig.get().materialHudEnabled) {
                    LayerMaterialTracker.getInstance().nextPage();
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

            if (replaceApplyTicks > 0 && --replaceApplyTicks == 0) {
                BlockReplacementManager.getInstance().applyAllToLoadedSchematics();
            }

            BlockReplacementManager.getInstance().onClientTick();
            WorldBindingManager.getInstance().onClientTick(mc);
            LayerMaterialTracker.getInstance().onClientTick(mc);
            ContainerObserver.onClientTick(mc);
            StorageSearch.getInstance().onClientTick(mc);
            LayerVerifier.getInstance().onClientTick(mc);
        });

        LOGGER.info("Litematica Flow initialized (by Son_n_n)");
    }
}
