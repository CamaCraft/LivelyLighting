package net.cama.livelylighting.client.bloom;

import net.cama.livelylighting.LivelyConfig;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The bloom's screens: blocks whose block entity draws a picture over more than their own block, such as WaterFrames' frames, TVs
 * and projectors. A big TV's picture covers six blocks and only one of them holds the block.
 *
 * <p>A screen's own cell is no light source; its picture is. The box its block entity draws in (Forge's render bounding box) is
 * handed to the first pass, and a pixel in it glows faintly by its own brightness: by {@code bloom_screen_strength} times the
 * block's light level over 15, so a dimmed screen glows less and a dark one not at all.
 *
 * <p>Which blocks are screens is said by {@code bloom_screen_blocks}: block ids, or the name of a mod for all of its blocks. The
 * {@link EmitterVolume} notes those that give light, and the boxes of the nearest {@link #MAX} are read once a tick.
 */
public final class ScreenGlows {
    public static final int MAX = 8;
    /** The most screens one look at the window notes. */
    static final int MAX_NOTED = 64;

    /** Which blocks are screens, by block; cleared when the list in the config changes. */
    private static final Map<Block, Boolean> SCREEN_BLOCKS = new ConcurrentHashMap<>();
    private static volatile Object screenList;

    // the render thread
    private static final long[] noted = new long[MAX_NOTED];
    private static int notedCount;
    private static boolean dirty;
    private static long refreshedTick = Long.MIN_VALUE;
    private static ClientLevel refreshedFor;
    /** World boxes: min x, y, z, max x, y, z and the strength, a screen. */
    private static final double[] boxes = new double[MAX_NOTED * 7];
    private static int boxCount;
    private static final double[] distance = new double[MAX_NOTED];
    private static final int[] order = new int[MAX_NOTED];
    private static final BlockPos.MutableBlockPos AT = new BlockPos.MutableBlockPos();
    private static int lastCount;

    private ScreenGlows() {}

    /** Whether a block is a screen to the bloom. Any thread; one lookup by the block, kept. */
    static boolean isScreen(Block block) {
        List<String> list = LivelyConfig.get().client.bloom_screen_blocks;
        if (list == null) return false;
        if (list != screenList) {
            SCREEN_BLOCKS.clear();
            screenList = list;
        }
        Boolean known = SCREEN_BLOCKS.get(block);
        if (known != null) return known;
        boolean screen = false;
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(block);
        if (id != null && !list.isEmpty()) {
            String full = id.toString();
            for (String entry : list) {
                // a comma too many in the file leaves an empty place in the list
                if (entry == null) continue;
                String e = entry.trim();
                if (e.indexOf(':') >= 0 ? e.equals(full) : e.equals(id.getNamespace())) {
                    screen = true;
                    break;
                }
            }
        }
        SCREEN_BLOCKS.put(block, screen);
        return screen;
    }

    /** What the screens' list is, for the volume to see a change (a new list is a new object). */
    static Object configKey() {
        return LivelyConfig.get().client.bloom_screen_blocks;
    }

    /** The screens of the window the volume now holds (block positions as longs). Render thread. */
    static void noted(long[] positions) {
        int n = Math.min(positions.length, MAX_NOTED);
        boolean same = n == notedCount;
        for (int i = 0; i < n && same; i++) same = noted[i] == positions[i];
        if (same) return;
        System.arraycopy(positions, 0, noted, 0, n);
        notedCount = n;
        dirty = true;
    }

    /** Nothing is known of any screen now: another world, or the bloom is off. Render thread. */
    static void clear() {
        notedCount = 0;
        boxCount = 0;
        lastCount = 0;
        refreshedFor = null;
    }

    /**
     * The nearest screens' boxes for the first pass, relative to the camera: {@code min} gets x, y, z and the strength,
     * {@code max} x, y, z and 0, four floats a screen. Returns how many. Render thread.
     */
    static int collect(ClientLevel level, Vec3 cam, float[] min, float[] max) {
        if (notedCount == 0 || level == null) return lastCount = 0;
        long tick = level.getGameTime();
        if (dirty || tick != refreshedTick || level != refreshedFor) refresh(level, tick);
        if (boxCount == 0) return lastCount = 0;
        for (int i = 0; i < boxCount; i++) {
            int o = i * 7;
            double dx = (boxes[o] + boxes[o + 3]) * 0.5 - cam.x, dy = (boxes[o + 1] + boxes[o + 4]) * 0.5 - cam.y, dz = (boxes[o + 2] + boxes[o + 5]) * 0.5 - cam.z;
            distance[i] = dx * dx + dy * dy + dz * dz;
            order[i] = i;
        }
        // nearest first (a handful at most)
        for (int i = 1; i < boxCount; i++) {
            int v = order[i];
            int j = i - 1;
            while (j >= 0 && distance[order[j]] > distance[v]) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = v;
        }
        int n = Math.min(MAX, boxCount);
        for (int k = 0; k < n; k++) {
            int o = order[k] * 7, p = k * 4;
            min[p] = (float) (boxes[o] - cam.x);
            min[p + 1] = (float) (boxes[o + 1] - cam.y);
            min[p + 2] = (float) (boxes[o + 2] - cam.z);
            min[p + 3] = (float) boxes[o + 6];
            max[p] = (float) (boxes[o + 3] - cam.x);
            max[p + 1] = (float) (boxes[o + 4] - cam.y);
            max[p + 2] = (float) (boxes[o + 5] - cam.z);
            max[p + 3] = 0f;
        }
        return lastCount = n;
    }

    /** The boxes of the noted screens that give light now, read from their block entities. */
    private static void refresh(ClientLevel level, long tick) {
        dirty = false;
        refreshedTick = tick;
        refreshedFor = level;
        boxCount = 0;
        float strength = (float) LivelyConfig.get().client.bloom_screen_strength;
        if (strength <= 0f) return;
        for (int i = 0; i < notedCount; i++) {
            AT.set(noted[i]);
            BlockState state = level.getBlockState(AT);
            if (!isScreen(state.getBlock())) continue;
            int light = state.getLightEmission(level, AT);
            if (light <= 0) continue;
            BlockEntity be = level.getBlockEntity(AT);
            if (be == null) continue;
            AABB box;
            try {
                box = be.getRenderBoundingBox();
            } catch (RuntimeException e) {
                continue;
            }
            if (box == null || !Double.isFinite(box.minX) || !Double.isFinite(box.maxX) || !Double.isFinite(box.minY)
                    || !Double.isFinite(box.maxY) || !Double.isFinite(box.minZ) || !Double.isFinite(box.maxZ)
                    || box.getXsize() > 256 || box.getYsize() > 256 || box.getZsize() > 256) continue;
            int o = boxCount * 7;
            boxes[o] = box.minX;
            boxes[o + 1] = box.minY;
            boxes[o + 2] = box.minZ;
            boxes[o + 3] = box.maxX;
            boxes[o + 4] = box.maxY;
            boxes[o + 5] = box.maxZ;
            boxes[o + 6] = strength * Math.min(15, light) / 15.0;
            boxCount++;
        }
    }

    /** For tests: the screens handed to the last pass. */
    public static int count() {
        return lastCount;
    }

    /** For tests: the screens the volume noted in its window. */
    public static int noted() {
        return notedCount;
    }
}
