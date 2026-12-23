package com.sonnn.litematicaflow.storage;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Purely client-side container observer: pairs the player's right-click on a container block
 * (from useItemOn RETURN) with the opened container screen and saves its contents to StorageIndex.
 * Zero extra packets sent!
 */
public final class ContainerObserver {
    private static final long PENDING_TIMEOUT_MS = 3000L;
    private static final int MAX_PENDING = 4;

    private record Pending(BlockPos pos, long at) {}

    private static final ArrayDeque<Pending> PENDING = new ArrayDeque<>();
    private static AbstractContainerMenu activeMenu = null;
    private static BlockPos activePos = null;
    private static String activeScope = null;
    private static int activeContainerSlots = 0;

    private ContainerObserver() {}

    public static void onUseItemOnReturned(LocalPlayer player, BlockPos pos, InteractionResult result) {
        if (!result.consumesAction()) {
            return;
        }
        boolean handsOccupied = !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty();
        boolean opensScreen = !(player.isSecondaryUseActive() && handsOccupied);
        if (!opensScreen) {
            PENDING.clear();
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (!StorageIndex.isRecordable(mc, pos)) {
            PENDING.clear();
            return;
        }

        BlockPos canonical = StorageIndex.canonicalPos(mc, pos);
        PENDING.removeIf(p -> p.pos().equals(canonical));
        if (PENDING.size() >= MAX_PENDING) {
            PENDING.pollFirst();
        }
        PENDING.addLast(new Pending(canonical, System.currentTimeMillis()));
    }

    public static void onClientTick(Minecraft mc) {
        long now = System.currentTimeMillis();
        PENDING.removeIf(p -> now - p.at() > PENDING_TIMEOUT_MS);

        if (mc.level == null || mc.player == null) {
            clearActive();
            return;
        }

        if (mc.gui == null) {
            return;
        }

        var screen = fi.dy.masa.malilib.util.GuiUtils.getCurrentScreen();
        if (screen instanceof AbstractContainerScreen<?> containerScreen) {
            AbstractContainerMenu menu = containerScreen.getMenu();
            if (menu != activeMenu) {
                // Save previous container if switching directly
                saveActiveSnapshot();
                if (!PENDING.isEmpty()) {
                    Pending last = PENDING.pollLast();
                    PENDING.clear();
                    if (last != null) {
                        activeMenu = menu;
                        activePos = last.pos();
                        activeScope = StorageIndex.currentScope(mc);
                        // Player inventory is always the last 36 slots (27 main + 9 hotbar)
                        activeContainerSlots = Math.max(0, menu.slots.size() - 36);
                    }
                }
            }
        } else if (activeMenu != null) {
            saveActiveSnapshot();
            clearActive();
        }
    }

    public static void saveAndClearActive() {
        saveActiveSnapshot();
        clearActive();
    }

    private static void saveActiveSnapshot() {
        if (activeMenu == null || activePos == null || activeScope == null || activeContainerSlots <= 0) {
            return;
        }
        Map<String, Integer> counts = new HashMap<>();
        int limit = Math.min(activeContainerSlots, activeMenu.slots.size());
        for (int i = 0; i < limit; i++) {
            ItemStack stack = activeMenu.slots.get(i).getItem();
            if (!stack.isEmpty()) {
                StorageIndex.addStackCounts(counts, stack);
            }
        }
        StorageIndex.getInstance().update(activeScope, activePos, counts);
    }

    private static void clearActive() {
        activeMenu = null;
        activePos = null;
        activeScope = null;
        activeContainerSlots = 0;
    }
}
