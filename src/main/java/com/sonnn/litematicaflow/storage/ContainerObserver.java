package com.sonnn.litematicaflow.storage;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

import fi.dy.masa.malilib.util.GuiUtils;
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
 * Updates both while open (once items arrive from the server) and on close. Zero extra packets sent!
 */
public final class ContainerObserver {
    private static final long PENDING_TIMEOUT_MS = 4000L;
    private static final int MAX_PENDING = 4;

    private record Pending(BlockPos pos, boolean isEnderChest, long at) {}

    private static final ArrayDeque<Pending> PENDING = new ArrayDeque<>();
    private static AbstractContainerMenu activeMenu = null;
    private static BlockPos activePos = null;
    private static String activeScope = null;
    private static String activeServerKey = null;
    private static boolean activeIsEnderChest = false;
    private static int activeContainerSlots = 0;
    private static int liveSaveTicks = 0;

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

        boolean ender = StorageIndex.isEnderChest(mc, pos);
        BlockPos canonical = ender ? pos.immutable() : StorageIndex.canonicalPos(mc, pos);
        PENDING.removeIf(p -> p.pos().equals(canonical));
        if (PENDING.size() >= MAX_PENDING) {
            PENDING.pollFirst();
        }
        PENDING.addLast(new Pending(canonical, ender, System.currentTimeMillis()));
    }

    public static void onClientTick(Minecraft mc) {
        long now = System.currentTimeMillis();
        PENDING.removeIf(p -> now - p.at() > PENDING_TIMEOUT_MS);

        if (mc.level == null || mc.player == null) {
            clearActive();
            return;
        }

        var screen = GuiUtils.getCurrentScreen();
        if (screen instanceof AbstractContainerScreen<?> containerScreen) {
            AbstractContainerMenu menu = containerScreen.getMenu();
            if (menu != activeMenu) {
                saveActiveSnapshot(true);
                if (!PENDING.isEmpty()) {
                    Pending last = PENDING.pollLast();
                    PENDING.clear();
                    if (last != null) {
                        activeMenu = menu;
                        activePos = last.pos();
                        activeScope = StorageIndex.currentScope(mc);
                        activeServerKey = StorageIndex.serverKey(mc);
                        activeIsEnderChest = last.isEnderChest();
                        // Player inventory is always the last 36 slots (27 main + 9 hotbar)
                        activeContainerSlots = Math.max(0, menu.slots.size() - 36);
                        liveSaveTicks = 0;
                    }
                }
            } else if (activeMenu != null && ++liveSaveTicks >= 10) {
                liveSaveTicks = 0;
                // Periodically persist once server sends container contents
                saveActiveSnapshot(false);
            }
        } else if (activeMenu != null) {
            saveActiveSnapshot(true);
            clearActive();
            StorageSearch.getInstance().refreshNow(mc);
        }
    }

    public static void saveAndClearActive() {
        saveActiveSnapshot(true);
        clearActive();
    }

    private static void saveActiveSnapshot(boolean allowEmptyOverwrite) {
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
        if (allowEmptyOverwrite || !counts.isEmpty()) {
            if (activeIsEnderChest && activeServerKey != null) {
                StorageIndex.getInstance().updateEnderChest(activeServerKey, counts);
            } else {
                StorageIndex.getInstance().update(activeScope, activePos, counts);
            }
        }
    }

    private static void clearActive() {
        activeMenu = null;
        activePos = null;
        activeScope = null;
        activeServerKey = null;
        activeIsEnderChest = false;
        activeContainerSlots = 0;
        liveSaveTicks = 0;
    }
}
