package com.sonnn.litematicaflow.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import com.sonnn.litematicaflow.replace.BlockReplacementManager;

/**
 * Simple searchable block picker used when clicking a block inside the Materials / Replace tab
 * to replace it in the loaded Litematica schematic (palette-level, preserving facing/half/etc.).
 */
public class BlockReplaceScreen extends Screen {
    private final Screen parent;
    private final Block sourceBlock;
    private EditBox searchBox;
    private List<Block> matches = new ArrayList<>();
    private int scroll = 0;

    public BlockReplaceScreen(Screen parent, Block sourceBlock) {
        super(Component.translatable("litematicaflow.replace.picker_title", sourceBlock.getName()));
        this.parent = parent;
        this.sourceBlock = sourceBlock;
    }

    @Override
    protected void init() {
        clearWidgets();

        int centerX = this.width / 2;
        int boxW = Math.min(340, this.width - 40);
        int x = centerX - boxW / 2;

        String prev = this.searchBox != null ? this.searchBox.getValue() : "";
        this.searchBox = new EditBox(this.font, x, 38, boxW, 20, Component.literal("Search"));
        this.searchBox.setValue(prev);
        this.searchBox.setResponder(text -> {
            this.scroll = 0;
            refreshMatches(text);
            rebuildButtonsOnly();
        });
        addRenderableWidget(this.searchBox);
        setInitialFocus(this.searchBox);

        refreshMatches(prev);
        addListButtons(x, boxW);

        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(centerX - 50, this.height - 28, 100, 20)
                .build());
    }

    private void rebuildButtonsOnly() {
        clearWidgets();
        int centerX = this.width / 2;
        int boxW = Math.min(340, this.width - 40);
        int x = centerX - boxW / 2;
        addRenderableWidget(this.searchBox);
        addListButtons(x, boxW);
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(centerX - 50, this.height - 28, 100, 20)
                .build());
    }

    private void addListButtons(int x, int boxW) {
        int y = 66;
        int maxRows = Math.max(1, (this.height - 104) / 22);
        int end = Math.min(this.matches.size(), this.scroll + maxRows);

        for (int i = this.scroll; i < end; i++) {
            Block target = this.matches.get(i);
            Component label = Component.literal("    ").append(target.getName());
            addRenderableWidget(Button.builder(label, btn -> {
                BlockReplacementManager.getInstance().setReplacement(this.sourceBlock, target);
                onClose();
            }).bounds(x, y, boxW, 20).build());
            y += 22;
        }
    }

    private void refreshMatches(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Block> out = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block == Blocks.AIR || block.asItem() == Items.AIR) {
                continue;
            }
            if (!q.isEmpty()) {
                String name = block.getName().getString().toLowerCase(Locale.ROOT);
                String id = BuiltInRegistries.BLOCK.getKey(block).toString().toLowerCase(Locale.ROOT);
                if (!name.contains(q) && !id.contains(q)) {
                    continue;
                }
            }
            out.add(block);
            if (out.size() >= 120) {
                break;
            }
        }
        this.matches = out;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int maxRows = Math.max(1, (this.height - 104) / 22);
        int maxScroll = Math.max(0, this.matches.size() - maxRows);
        this.scroll = Math.max(0, Math.min(maxScroll, this.scroll - (int) Math.signum(scrollY)));
        rebuildButtonsOnly();
        return true;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0xD8090E1A);
        int centerX = this.width / 2;
        g.centeredText(this.font, this.title, centerX, 16, 0xFF38BDF8);

        super.extractRenderState(g, mouseX, mouseY, partialTick);

        // Draw item icons inside each match row
        int boxW = Math.min(340, this.width - 40);
        int x = centerX - boxW / 2;
        int y = 66;
        int maxRows = Math.max(1, (this.height - 104) / 22);
        int end = Math.min(this.matches.size(), this.scroll + maxRows);
        for (int i = this.scroll; i < end; i++) {
            Block target = this.matches.get(i);
            g.item(new ItemStack(target.asItem()), x + 4, y + 2);
            y += 22;
        }
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }
}
