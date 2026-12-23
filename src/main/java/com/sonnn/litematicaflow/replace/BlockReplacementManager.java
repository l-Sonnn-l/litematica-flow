package com.sonnn.litematicaflow.replace;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.schematic.container.ILitematicaBlockStatePalette;
import fi.dy.masa.litematica.schematic.container.LitematicaBlockStateContainer;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.util.SchematicWorldRefresher;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.hud.LayerMaterialTracker;

/**
 * Instant, lossless in-memory block replacement for loaded Litematica schematics.
 * Rewrites ONLY each region's block-state palette (leaving the .litematic file on disk untouched!),
 * preserving matching properties such as facing, half, axis, waterlogged, etc.
 * Original palettes are cached so any replacement can be reverted in one click.
 */
public final class BlockReplacementManager {
    private static final BlockReplacementManager INSTANCE = new BlockReplacementManager();

    /** Stores original palette state array per LitematicaBlockStateContainer so resets are 100% exact. */
    private final Map<LitematicaBlockStateContainer, BlockState[]> originalPalettes =
            Collections.synchronizedMap(new WeakHashMap<>());

    private BlockReplacementManager() {}

    public static BlockReplacementManager getInstance() {
        return INSTANCE;
    }

    public Map<String, String> getReplacements() {
        return FlowConfig.get().blockReplacements;
    }

    public String getReplacementFor(Block block) {
        String id = BuiltInRegistries.BLOCK.getKey(block).toString();
        return FlowConfig.get().blockReplacements.get(id);
    }

    public void setReplacement(Block fromBlock, Block toBlock) {
        if (fromBlock == null || toBlock == null || fromBlock == Blocks.AIR || toBlock == Blocks.AIR) {
            return;
        }
        String fromId = BuiltInRegistries.BLOCK.getKey(fromBlock).toString();
        String toId = BuiltInRegistries.BLOCK.getKey(toBlock).toString();
        FlowConfig cfg = FlowConfig.get();
        if (fromId.equals(toId)) {
            cfg.blockReplacements.remove(fromId);
        } else {
            cfg.blockReplacements.put(fromId, toId);
        }
        cfg.save();
        applyAllToLoadedSchematics();
    }

    public void removeReplacement(String fromBlockId) {
        FlowConfig cfg = FlowConfig.get();
        if (cfg.blockReplacements.remove(fromBlockId) != null) {
            cfg.save();
            applyAllToLoadedSchematics();
        }
    }

    public void clearAllReplacements() {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.blockReplacements.isEmpty()) {
            cfg.blockReplacements.clear();
            cfg.save();
            applyAllToLoadedSchematics();
        }
    }

    public void applyAllToLoadedSchematics() {
        Map<String, String> rules = FlowConfig.get().blockReplacements;
        Map<Block, Block> blockMap = new IdentityHashMap<>();
        for (Map.Entry<String, String> entry : rules.entrySet()) {
            Identifier fromId = Identifier.tryParse(entry.getKey());
            Identifier toId = Identifier.tryParse(entry.getValue());
            if (fromId == null || toId == null) {
                continue;
            }
            Block from = BuiltInRegistries.BLOCK.getOptional(fromId).orElse(null);
            Block to = BuiltInRegistries.BLOCK.getOptional(toId).orElse(null);
            if (from != null && to != null && from != Blocks.AIR && to != Blocks.AIR) {
                blockMap.put(from, to);
            }
        }

        boolean changedAny = false;
        Map<LitematicaSchematic, Boolean> seen = new IdentityHashMap<>();

        for (SchematicPlacement placement : DataManager.getSchematicPlacementManager().getAllSchematicsPlacements()) {
            LitematicaSchematic schematic = placement.getSchematic();
            if (schematic == null || seen.put(schematic, Boolean.TRUE) != null) {
                continue;
            }
            for (String regionName : schematic.getAreas().keySet()) {
                LitematicaBlockStateContainer container = schematic.getSubRegionContainer(regionName);
                if (container == null) {
                    continue;
                }
                if (applyToContainer(container, blockMap)) {
                    changedAny = true;
                }
            }
        }

        if (changedAny) {
            SchematicWorldRefresher.INSTANCE.updateAll();
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null) {
                LayerMaterialTracker.getInstance().forceRecomputeNow(mc);
            }
        }
    }

    private boolean applyToContainer(LitematicaBlockStateContainer container, Map<Block, Block> blockMap) {
        ILitematicaBlockStatePalette palette = container.getPalette();
        int size = palette.getPaletteSize();
        if (size <= 0) {
            return false;
        }

        BlockState[] orig = this.originalPalettes.computeIfAbsent(container, c -> {
            BlockState[] snapshot = new BlockState[palette.getPaletteSize()];
            for (int i = 0; i < snapshot.length; i++) {
                snapshot[i] = palette.getBlockState(i);
            }
            return snapshot;
        });

        // If palette grew since snapshot, extend original array with newly added entries
        if (orig.length < size) {
            BlockState[] extended = new BlockState[size];
            System.arraycopy(orig, 0, extended, 0, orig.length);
            for (int i = orig.length; i < size; i++) {
                extended[i] = palette.getBlockState(i);
            }
            orig = extended;
            this.originalPalettes.put(container, orig);
        }

        boolean modified = false;
        List<BlockState> desiredList = new ArrayList<>(orig.length);
        for (int i = 0; i < orig.length; i++) {
            BlockState base = orig[i];
            BlockState current = palette.getBlockState(i);
            if (base == null) {
                desiredList.add(current);
                continue;
            }
            Block target = blockMap.get(base.getBlock());
            BlockState desired = (target != null) ? carryProperties(base, target) : base;
            desiredList.add(desired);
            if (desired != current && !desired.equals(current)) {
                modified = true;
            }
        }
        if (modified) {
            palette.setMapping(desiredList);
        }
        return modified;
    }

    /**
     * Copies all matching block-state properties (facing, half, axis, waterlogged, etc.)
     * from {@code from} onto {@code to}'s default state.
     */
    public static BlockState carryProperties(BlockState from, Block to) {
        if (from.getBlock() == to) {
            return from;
        }
        BlockState out = to.defaultBlockState();
        for (Property<?> prop : from.getProperties()) {
            Property<?> targetProp = to.getStateDefinition().getProperty(prop.getName());
            if (targetProp != null) {
                out = copyValue(out, targetProp, getValueName(from, prop));
            }
        }
        return out;
    }

    private static <T extends Comparable<T>> String getValueName(BlockState state, Property<T> prop) {
        return prop.getName(state.getValue(prop));
    }

    private static <T extends Comparable<T>> BlockState copyValue(BlockState state, Property<T> prop, String valueName) {
        Optional<T> parsed = prop.getValue(valueName);
        return parsed.isPresent() ? state.setValue(prop, parsed.get()) : state;
    }
}
