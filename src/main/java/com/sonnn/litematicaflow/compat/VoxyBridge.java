package com.sonnn.litematicaflow.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Soft, reflection-based (MethodHandle) bridge to Voxy (0.2.x).
 * Zero hard dependency: if Voxy is not installed, all queries gracefully return null/false.
 *
 * Allows Litematica Flow to:
 * 1. Read LOD BlockStates for chunks outside vanilla client render distance (at 1:1 lvl 0, falling back to lvl 1/2).
 * 2. Keep schematic chunks visible inside Voxy LOD range.
 */
public final class VoxyBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("LitematicaFlow-Voxy");
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private static final boolean LOADED;
    private static MethodHandle mhOfEngineNullable;
    private static MethodHandle mhGetMapper;
    private static MethodHandle mhAcquireIfExists;
    private static MethodHandle mhUnsafeGetRawData;
    private static MethodHandle mhReleaseSection;
    private static MethodHandle mhGetIndex;
    private static MethodHandle mhGetBlockId;
    private static MethodHandle mhGetBlockStateFromBlockId;

    static {
        boolean ok = false;
        if (FabricLoader.getInstance().isModLoaded("voxy")) {
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> worldIdClass = Class.forName("me.cortex.voxy.commonImpl.WorldIdentifier");
                Class<?> engineClass = Class.forName("me.cortex.voxy.common.world.WorldEngine");
                Class<?> sectionClass = Class.forName("me.cortex.voxy.common.world.WorldSection");
                Class<?> mapperClass = Class.forName("me.cortex.voxy.common.world.other.Mapper");

                mhOfEngineNullable = lookup.findStatic(worldIdClass, "ofEngineNullable",
                        MethodType.methodType(engineClass, Level.class));
                mhGetMapper = lookup.findVirtual(engineClass, "getMapper",
                        MethodType.methodType(mapperClass));
                mhAcquireIfExists = lookup.findVirtual(engineClass, "acquireIfExists",
                        MethodType.methodType(sectionClass, int.class, int.class, int.class, int.class));
                mhUnsafeGetRawData = lookup.findVirtual(sectionClass, "_unsafeGetRawDataArray",
                        MethodType.methodType(long[].class));
                mhReleaseSection = lookup.findVirtual(sectionClass, "release",
                        MethodType.methodType(int.class));
                mhGetIndex = lookup.findStatic(sectionClass, "getIndex",
                        MethodType.methodType(int.class, int.class, int.class, int.class));
                mhGetBlockId = lookup.findStatic(mapperClass, "getBlockId",
                        MethodType.methodType(int.class, long.class));
                mhGetBlockStateFromBlockId = lookup.findVirtual(mapperClass, "getBlockStateFromBlockId",
                        MethodType.methodType(BlockState.class, int.class));

                ok = true;
                LOGGER.info("Voxy detected: enabled LOD bridge for distant schematic rendering & layer material tracking.");
            } catch (Throwable t) {
                LOGGER.warn("Voxy mod is present, but LOD bridge initialization failed: {}", t.toString());
            }
        }
        LOADED = ok;
    }

    private VoxyBridge() {}

    public static boolean isAvailable() {
        return LOADED;
    }

    /**
     * Opens a fast cached reader for a batch of block lookups (e.g. scanning a schematic layer or chunk).
     * Always use with try-with-resources so acquired Voxy WorldSections are properly released.
     */
    public static VoxyReader openReader(Level level) {
        if (!LOADED || level == null) {
            return null;
        }
        try {
            Object engine = mhOfEngineNullable.invoke(level);
            if (engine == null) {
                return null;
            }
            Object mapper = mhGetMapper.invoke(engine);
            if (mapper == null) {
                return null;
            }
            return new VoxyReader(engine, mapper);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Single-block convenience lookup for ChunkCacheSchematic fallback.
     */
    public static BlockState getBlockState(Level level, int x, int y, int z) {
        try (VoxyReader reader = openReader(level)) {
            if (reader == null) {
                return null;
            }
            return reader.getBlockState(x, y, z);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Checks whether Voxy has any LOD data for the given Minecraft chunk column (cx, cz).
     */
    public static boolean hasLodDataForChunk(Level level, int cx, int cz, int sampleY) {
        if (!LOADED || level == null) {
            return false;
        }
        try {
            Object engine = mhOfEngineNullable.invoke(level);
            if (engine == null) {
                return false;
            }
            int bx = cx << 4;
            int bz = cz << 4;
            for (int lvl = 0; lvl <= 2; lvl++) {
                int shift = 5 + lvl;
                Object section = mhAcquireIfExists.invoke(engine, lvl, bx >> shift, sampleY >> shift, bz >> shift);
                if (section != null) {
                    mhReleaseSection.invoke(section);
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static final class VoxyReader implements AutoCloseable {
        private final Object engine;
        private final Object mapper;

        private Object cachedSection = null;
        private long[] cachedData = null;
        private int cachedLevel = -1;
        private int cachedSx = Integer.MIN_VALUE;
        private int cachedSy = Integer.MIN_VALUE;
        private int cachedSz = Integer.MIN_VALUE;
        private boolean cachedMiss = false;

        VoxyReader(Object engine, Object mapper) {
            this.engine = engine;
            this.mapper = mapper;
        }

        /**
         * Returns the Voxy LOD BlockState at (x, y, z), or null if Voxy has no LOD data at this position.
         */
        public BlockState getBlockState(int x, int y, int z) {
            // Try level 0 (exact 1:1 block resolution) first; fall back to level 1 (2x2x2) and level 2 (4x4x4)
            int sx0 = x >> 5;
            int sy0 = y >> 5;
            int sz0 = z >> 5;

            if (this.cachedLevel == 0 && this.cachedSx == sx0 && this.cachedSy == sy0 && this.cachedSz == sz0) {
                if (this.cachedMiss) {
                    return lookupCoarserLevels(x, y, z);
                }
                return readFromCached(x & 31, y & 31, z & 31);
            }

            if (acquireSection(0, sx0, sy0, sz0)) {
                return readFromCached(x & 31, y & 31, z & 31);
            }

            return lookupCoarserLevels(x, y, z);
        }

        private BlockState lookupCoarserLevels(int x, int y, int z) {
            for (int lvl = 1; lvl <= 2; lvl++) {
                int shift = 5 + lvl;
                int sx = x >> shift;
                int sy = y >> shift;
                int sz = z >> shift;
                if (this.cachedLevel == lvl && this.cachedSx == sx && this.cachedSy == sy && this.cachedSz == sz) {
                    if (!this.cachedMiss) {
                        return readFromCached((x >> lvl) & 31, (y >> lvl) & 31, (z >> lvl) & 31);
                    }
                    continue;
                }
                if (acquireSection(lvl, sx, sy, sz)) {
                    return readFromCached((x >> lvl) & 31, (y >> lvl) & 31, (z >> lvl) & 31);
                }
            }
            return null;
        }

        private boolean acquireSection(int level, int sx, int sy, int sz) {
            releaseCurrent();
            this.cachedLevel = level;
            this.cachedSx = sx;
            this.cachedSy = sy;
            this.cachedSz = sz;

            try {
                Object sec = mhAcquireIfExists.invoke(this.engine, level, sx, sy, sz);
                if (sec == null) {
                    this.cachedMiss = true;
                    return false;
                }
                long[] arr = (long[]) mhUnsafeGetRawData.invoke(sec);
                if (arr == null || arr.length == 0) {
                    mhReleaseSection.invoke(sec);
                    this.cachedMiss = true;
                    return false;
                }
                this.cachedSection = sec;
                this.cachedData = arr;
                this.cachedMiss = false;
                return true;
            } catch (Throwable t) {
                this.cachedMiss = true;
                return false;
            }
        }

        private BlockState readFromCached(int lx, int ly, int lz) {
            if (this.cachedData == null) {
                return null;
            }
            try {
                int idx = (int) mhGetIndex.invoke(lx, ly, lz);
                if (idx < 0 || idx >= this.cachedData.length) {
                    return null;
                }
                long voxel = this.cachedData[idx];
                if (voxel == 0L) {
                    return AIR;
                }
                int blockId = (int) mhGetBlockId.invoke(voxel);
                if (blockId == 0) {
                    return AIR;
                }
                BlockState state = (BlockState) mhGetBlockStateFromBlockId.invoke(this.mapper, blockId);
                return state != null ? state : AIR;
            } catch (Throwable t) {
                return null;
            }
        }

        private void releaseCurrent() {
            if (this.cachedSection != null) {
                try {
                    mhReleaseSection.invoke(this.cachedSection);
                } catch (Throwable ignored) {}
                this.cachedSection = null;
                this.cachedData = null;
            }
            this.cachedMiss = false;
        }

        @Override
        public void close() {
            releaseCurrent();
        }
    }
}
