package com.sonnn.litematicaflow.safedig;

import java.util.Collection;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacementManager;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement.RequiredEnabled;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import fi.dy.masa.malilib.util.LayerMode;
import fi.dy.masa.malilib.util.position.LayerRange;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Client-side Safe Dig / Cleanup Mode (works on all multiplayer servers):
 * Prevents the client from starting, continuing, or completing block breaking on blocks
 * that already match the active schematic, while allowing extra or wrongly placed blocks to be mined.
 */
public final class SafeDigManager {
    private SafeDigManager() {}

    public static void toggle(Minecraft mc) {
        FlowConfig cfg = FlowConfig.get();
        cfg.safeDigEnabled = !cfg.safeDigEnabled;
        cfg.save();

        if (mc.player != null) {
            mc.player.sendOverlayMessage(
                    Component.translatable(cfg.safeDigEnabled
                            ? "litematicaflow.msg.safedig_on"
                            : "litematicaflow.msg.safedig_off"));
        }
    }

    /**
     * @return true if mining at {@code pos} should be BLOCKED (protected), false if mining is allowed.
     */
    public static boolean shouldBlockMining(BlockPos pos) {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.safeDigEnabled) {
            return false;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return false;
        }

        WorldSchematic worldSchematic = SchematicWorldHandler.getSchematicWorld();
        if (worldSchematic == null) {
            return false;
        }

        BlockState worldState = mc.level.getBlockState(pos);
        if (worldState.isAir()) {
            return false;
        }

        // Optional foliage/clutter bypass (ON by default): lets players clear flowers, leaves, grass, vines, etc.
        if (cfg.safeDigAllowFoliage && isFoliageOrClutter(worldState)) {
            return false;
        }

        if (cfg.safeDigOnlyActiveLayer) {
            LayerRange range = DataManager.getRenderLayerRange();
            if (!range.isPositionWithinRange(pos)) {
                return true;
            }
        }

        if (cfg.safeDigProtectBelowFirstLayer) {
            if (isBelowFirstVisibleLayer(mc, worldSchematic, pos)) {
                return true;
            }
        }

        boolean insideSchematic = isPositionInsideAnyEnabledPlacement(pos);
        if (!insideSchematic) {
            return !cfg.safeDigAllowOutsideSchematic;
        }

        BlockState schematicState = worldSchematic.getBlockState(pos);
        if (schematicState.isAir()) {
            // Schematic wants air here -> any real block is an EXTRA block -> allow mining!
            return false;
        }

        if (cfg.safeDigStrictBlockState) {
            // Exact state match -> protect; wrong rotation/state -> allow mining!
            return worldState.equals(schematicState);
        } else {
            // Block type match -> protect; different block -> allow mining!
            return worldState.getBlock() == schematicState.getBlock();
        }
    }

    /**
     * MC 26.3 foliage & clutter detection for Safe Dig mode.
     * Matches flowers, leaves, saplings, grass, ferns, bushes, vines, moss carpets, snow layers, crops, etc.
     * Uses vanilla block tags + registry path checks so all MC 26.3 variants are handled cleanly.
     */
    public static boolean isFoliageOrClutter(BlockState state) {
        if (state.isAir()) {
            return false;
        }
        if (state.is(BlockTags.FLOWERS)
                || state.is(BlockTags.LEAVES)
                || state.is(BlockTags.SAPLINGS)
                || state.is(BlockTags.CROPS)
                || state.is(BlockTags.REPLACEABLE_BY_TREES)
                || state.is(BlockTags.CLIMBABLE)) {
            // Exclude ladders and scaffolding from climbable clutter
            if (state.is(Blocks.LADDER) || state.is(Blocks.SCAFFOLDING)) {
                return false;
            }
            return true;
        }
        Block block = state.getBlock();
        if (block == Blocks.SHORT_GRASS
                || block == Blocks.TALL_GRASS
                || block == Blocks.FERN
                || block == Blocks.LARGE_FERN
                || block == Blocks.DEAD_BUSH
                || block == Blocks.SUGAR_CANE
                || block == Blocks.BAMBOO_SAPLING
                || block == Blocks.MOSS_CARPET
                || block == Blocks.SNOW
                || block == Blocks.COBWEB
                || block == Blocks.GLOW_LICHEN
                || block == Blocks.HANGING_ROOTS
                || block == Blocks.SEAGRASS
                || block == Blocks.TALL_SEAGRASS
                || block == Blocks.KELP
                || block == Blocks.KELP_PLANT
                || block == Blocks.BROWN_MUSHROOM
                || block == Blocks.RED_MUSHROOM
                || block == Blocks.SWEET_BERRY_BUSH
                || block == Blocks.SPORE_BLOSSOM
                || block == Blocks.BIG_DRIPLEAF
                || block == Blocks.SMALL_DRIPLEAF
                || block == Blocks.AZALEA
                || block == Blocks.FLOWERING_AZALEA) {
            return true;
        }
        String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
        return path.contains("flower")
                || path.contains("grass") && !path.equals("grass_block")
                || path.contains("fern")
                || path.contains("bush")
                || path.contains("leaves")
                || path.contains("petal")
                || path.contains("leaf_litter")
                || path.contains("moss_carpet")
                || path.contains("vine")
                || path.contains("sapling")
                || path.contains("lily_pad")
                || path.contains("seagrass")
                || path.contains("kelp");
    }

    private static boolean isPositionInsideAnyEnabledPlacement(BlockPos pos) {
        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        for (SchematicPlacement placement : manager.getAllSchematicsPlacements()) {
            if (!placement.isEnabled() || !placement.isRenderingEnabled()) {
                continue;
            }
            Collection<Box> boxes = placement.getSubRegionBoxes(RequiredEnabled.PLACEMENT_ENABLED).values();
            for (Box box : boxes) {
                if (box == null || box.getPos1() == null || box.getPos2() == null) {
                    continue;
                }
                int minX = Math.min(box.getPos1().getX(), box.getPos2().getX());
                int minY = Math.min(box.getPos1().getY(), box.getPos2().getY());
                int minZ = Math.min(box.getPos1().getZ(), box.getPos2().getZ());
                int maxX = Math.max(box.getPos1().getX(), box.getPos2().getX());
                int maxY = Math.max(box.getPos1().getY(), box.getPos2().getY());
                int maxZ = Math.max(box.getPos1().getZ(), box.getPos2().getZ());

                if (pos.getX() >= minX && pos.getX() <= maxX
                        && pos.getY() >= minY && pos.getY() <= maxY
                        && pos.getZ() >= minZ && pos.getZ() <= maxZ) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Protects blocks strictly beneath the first visible layer:
     * - In ALL_BELOW / LAYER_RANGE / SINGLE_LAYER / ALL_ABOVE: only the outermost visible layer of the
     *   active LayerRange can be mined; layers beneath it are protected.
     * - In ALL mode: checks if there are still unmined extra/wrong blocks on the layer directly above
     *   in the immediate 3x3 neighborhood around {@code pos} (so holding left-click won't punch through
     *   into the next layer underneath while clearing the current surface layer).
     */
    private static boolean isBelowFirstVisibleLayer(Minecraft mc, WorldSchematic worldSchematic, BlockPos pos) {
        LayerRange range = DataManager.getRenderLayerRange();
        LayerMode mode = range.getLayerMode();
        Direction.Axis axis = range.getAxis();
        int coord = switch (axis) {
            case X -> pos.getX();
            case Y -> pos.getY();
            case Z -> pos.getZ();
        };

        switch (mode) {
            case SINGLE_LAYER -> {
                return coord != range.getLayerSingle();
            }
            case ALL_BELOW -> {
                return coord < range.getLayerBelow();
            }
            case LAYER_RANGE -> {
                return coord < range.getLayerRangeMax();
            }
            case ALL_ABOVE -> {
                return coord > range.getLayerAbove();
            }
            case ALL -> {
                if (mc.level == null) {
                    return false;
                }
                // Check the 3x3 neighborhood one block above pos (Y+1):
                // If any adjacent block on the layer above still exists and is mineable (extra/wrong),
                // then pos is on the next layer underneath -> protect it!
                int aboveY = pos.getY() + 1;
                BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dz == 0) {
                            continue;
                        }
                        cursor.set(pos.getX() + dx, aboveY, pos.getZ() + dz);
                        BlockState aboveWorld = mc.level.getBlockState(cursor);
                        if (aboveWorld.isAir()) {
                            continue;
                        }
                        // If the layer directly above still has a non-matching (extra or wrong) block,
                        // keep this lower layer protected until the upper layer is cleared.
                        BlockState aboveSch = worldSchematic.getBlockState(cursor);
                        if (aboveSch.isAir() || !aboveWorld.equals(aboveSch)) {
                            return true;
                        }
                    }
                }
                return false;
            }
        }
        return false;
    }
}
