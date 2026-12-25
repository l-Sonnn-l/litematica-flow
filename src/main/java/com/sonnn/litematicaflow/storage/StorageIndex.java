package com.sonnn.litematicaflow.storage;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.DecoratedPotBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Remembers the contents of every opened container per server + dimension (purely client-side,
 * saved asynchronously to config/litematicaflow_storage.json).
 * Recursively unpacks shulker boxes and bundles.
 */
public final class StorageIndex {
    private static final Logger LOGGER = LoggerFactory.getLogger("LitematicaFlow-Storage");
    private static final Gson GSON = new GsonBuilder().create();
    private static final Type DATA_TYPE = new TypeToken<Map<String, Record>>() {}.getType();
    private static final int MAX_NESTED_DEPTH = 4;

    private static final StorageIndex INSTANCE = new StorageIndex();

    private final Map<String, Record> records = new LinkedHashMap<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "litematicaflow-storage-save");
        t.setDaemon(true);
        return t;
    });
    private final AtomicReference<Map<String, Record>> pendingSave = new AtomicReference<>();
    private long revision = 0L;

    public static final class Record {
        public String scope;
        public int x;
        public int y;
        public int z;
        public Map<String, Integer> counts;
        public long updatedAt;

        public BlockPos pos() {
            return new BlockPos(this.x, this.y, this.z);
        }
    }

    private StorageIndex() {}

    public static StorageIndex getInstance() {
        return INSTANCE;
    }

    public long revision() {
        return this.revision;
    }

    private static Path filePath() {
        return FabricLoader.getInstance().getConfigDir().resolve("litematicaflow_storage.json");
    }

    public static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    public static String itemId(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    public static String currentScope(Minecraft mc) {
        if (mc.level == null) {
            return "none";
        }
        String server;
        if (mc.isLocalServer() && mc.getSingleplayerServer() != null) {
            server = "sp:" + mc.getSingleplayerServer().getWorldData().getLevelName();
        } else {
            ServerData data = mc.getCurrentServer();
            server = data != null ? "mp:" + data.ip.toLowerCase() : "mp:unknown";
        }
        return server + "|" + mc.level.dimension().identifier();
    }

    public static boolean isRecordable(Minecraft mc, BlockPos pos) {
        if (mc.level == null) {
            return false;
        }
        Block block = mc.level.getBlockState(pos).getBlock();
        return block instanceof ChestBlock
                || block instanceof BarrelBlock
                || block instanceof ShulkerBoxBlock
                || block instanceof EnderChestBlock
                || block instanceof CrafterBlock
                || block instanceof DecoratedPotBlock;
    }

    public static boolean isEnderChest(Minecraft mc, BlockPos pos) {
        return mc.level != null && mc.level.getBlockState(pos).getBlock() instanceof EnderChestBlock;
    }

    public static BlockPos canonicalPos(Minecraft mc, BlockPos pos) {
        if (mc.level == null) {
            return pos.immutable();
        }
        BlockState state = mc.level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)) {
            ChestType type = state.getValue(ChestBlock.TYPE);
            if (type != ChestType.SINGLE) {
                Direction connected = ChestBlock.getConnectedDirection(state);
                BlockPos other = pos.relative(connected);
                if (other.compareTo(pos) < 0) {
                    return other.immutable();
                }
            }
        }
        return pos.immutable();
    }

    public static List<BlockPos> physicalBlocks(Minecraft mc, BlockPos pos) {
        List<BlockPos> out = new ArrayList<>(2);
        out.add(pos);
        if (mc.level == null) {
            return out;
        }
        BlockState state = mc.level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)) {
            ChestType type = state.getValue(ChestBlock.TYPE);
            if (type != ChestType.SINGLE) {
                out.add(pos.relative(ChestBlock.getConnectedDirection(state)));
            }
        }
        return out;
    }

    public static void forEachInside(ItemStack stack, Consumer<ItemStack> consumer) {
        forEachInside(stack, consumer, 0);
    }

    private static void forEachInside(ItemStack stack, Consumer<ItemStack> consumer, int depth) {
        if (stack.isEmpty() || depth >= MAX_NESTED_DEPTH) {
            return;
        }
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null) {
            for (ItemStack inner : container.nonEmptyItemCopyStream().toList()) {
                consumer.accept(inner);
                forEachInside(inner, consumer, depth + 1);
            }
        }
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            for (ItemStackTemplate tmpl : bundle.items()) {
                ItemStack inner = tmpl.create();
                if (!inner.isEmpty()) {
                    consumer.accept(inner);
                    forEachInside(inner, consumer, depth + 1);
                }
            }
        }
    }

    public static void addStackCounts(Map<String, Integer> counts, ItemStack stack) {
        if (stack.isEmpty() || stack.getItem() == Items.AIR) {
            return;
        }
        String id = itemId(stack);
        counts.merge(id, stack.getCount(), Integer::sum);
        forEachInside(stack, inner -> {
            if (!inner.isEmpty() && inner.getItem() != Items.AIR) {
                counts.merge(itemId(inner), inner.getCount(), Integer::sum);
            }
        });
    }

    public void update(String scope, BlockPos pos, Map<String, Integer> counts) {
        String key = scope + "@" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
        synchronized (this.records) {
            if (counts.isEmpty()) {
                this.records.remove(key);
            } else {
                Record rec = new Record();
                rec.scope = scope;
                rec.x = pos.getX();
                rec.y = pos.getY();
                rec.z = pos.getZ();
                rec.counts = new HashMap<>(counts);
                rec.updatedAt = System.currentTimeMillis();
                this.records.put(key, rec);
            }
            this.revision++;
            scheduleSaveLocked();
        }
    }

    public void remove(String scope, BlockPos pos) {
        String key = scope + "@" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
        synchronized (this.records) {
            if (this.records.remove(key) != null) {
                this.revision++;
                scheduleSaveLocked();
            }
        }
    }

    public List<Record> recordsInRange(String scope, BlockPos center, int range) {
        List<Record> out = new ArrayList<>();
        double maxSq = (double) range * (double) range;
        synchronized (this.records) {
            for (Record rec : this.records.values()) {
                if (!scope.equals(rec.scope)) {
                    continue;
                }
                double dx = rec.x - center.getX();
                double dy = rec.y - center.getY();
                double dz = rec.z - center.getZ();
                if (dx * dx + dy * dy + dz * dz <= maxSq) {
                    out.add(rec);
                }
            }
        }
        return out;
    }

    /**
     * Client-side scan of ItemFrames attached to recordable containers (zero network packets!).
     */
    public Map<BlockPos, String> scanContainerItemFrames(Minecraft mc, BlockPos center, int range) {
        Map<BlockPos, String> out = new HashMap<>();
        if (mc.level == null) {
            return out;
        }
        AABB area = new AABB(
                center.getX() - range, center.getY() - range, center.getZ() - range,
                center.getX() + range, center.getY() + range, center.getZ() + range);
        for (ItemFrame frame : mc.level.getEntitiesOfClass(ItemFrame.class, area)) {
            ItemStack item = frame.getItem();
            if (item.isEmpty()) {
                continue;
            }
            Direction facing = frame.getDirection();
            BlockPos behind = frame.blockPosition().relative(facing.getOpposite());
            if (isRecordable(mc, behind)) {
                BlockPos canon = canonicalPos(mc, behind);
                out.put(canon, itemId(item));
            }
        }
        return out;
    }

    public void load() {
        Path path = filePath();
        if (!Files.exists(path)) {
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            Map<String, Record> loaded = GSON.fromJson(reader, DATA_TYPE);
            if (loaded != null) {
                synchronized (this.records) {
                    this.records.clear();
                    this.records.putAll(loaded);
                    this.revision++;
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to load storage index: {}", e.getMessage());
        }
    }

    public void flush() {
        Map<String, Record> snapshot;
        synchronized (this.records) {
            snapshot = new LinkedHashMap<>(this.records);
        }
        writeSnapshot(snapshot);
    }

    private void scheduleSaveLocked() {
        Map<String, Record> snapshot = new LinkedHashMap<>(this.records);
        this.pendingSave.set(snapshot);
        this.writer.execute(() -> {
            Map<String, Record> latest = this.pendingSave.getAndSet(null);
            if (latest != null) {
                writeSnapshot(latest);
            }
        });
    }

    private static void writeSnapshot(Map<String, Record> snapshot) {
        try {
            Path path = filePath();
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            try (BufferedWriter writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(snapshot, writer);
            }
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            LOGGER.warn("Failed to save storage index: {}", e.getMessage());
        }
    }
}
