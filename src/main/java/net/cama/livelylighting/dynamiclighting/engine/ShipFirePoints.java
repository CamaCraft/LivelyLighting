package net.cama.livelylighting.dynamiclighting.engine;

import net.camacraft.camafy.compat.vs.ShipRef;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/** Where the light of a burning ship comes from: the same places for the server's light blocks and for a client that draws the light. */
public final class ShipFirePoints {
    /** Lights a burning ship gives at most. */
    public static final int MOST = 4;
    /** A ship longer than this along a horizontal axis of its own has two lights along it when it burns all over. */
    private static final int SPREAD_SPAN = 8;

    private ShipFirePoints() {}

    /**
     * In the ship's own coordinates. {@code parts} holds {@code stride} numbers for each burning part, its block and its radius
     * first; none when the ship burns all over. {@code blocks} answers null for a block that isn't loaded.
     */
    public static List<Vec3> of(ShipRef ship, double[] parts, int stride, Function<BlockPos, BlockState> blocks) {
        int count = parts.length / stride;
        return count > 0 ? largest(parts, stride, count) : allOver(ship.shipyardBlocks(), blocks);
    }

    private static List<Vec3> largest(double[] parts, int stride, int count) {
        Integer[] order = new Integer[count];
        for (int i = 0; i < count; i++) order[i] = i;
        // equals are ordered by their block, or the choice would flicker between them
        Arrays.sort(order, Comparator.<Integer>comparingDouble(i -> -parts[stride * i + 3])
                .thenComparingDouble(i -> parts[stride * i]).thenComparingDouble(i -> parts[stride * i + 1])
                .thenComparingDouble(i -> parts[stride * i + 2]));
        List<Vec3> points = new ArrayList<>();
        for (int k = 0; k < Math.min(MOST, count); k++) {
            int i = stride * order[k];
            points.add(new Vec3(parts[i] + 0.5, parts[i + 1] + 0.8, parts[i + 2] + 0.5));
        }
        return points;
    }

    /** On its top blocks, at one or two places along each horizontal axis of its box. */
    private static List<Vec3> allOver(@Nullable BoundingBox box, Function<BlockPos, BlockState> blocks) {
        List<Vec3> points = new ArrayList<>();
        if (box == null) return points;
        int nx = box.getXSpan() > SPREAD_SPAN ? 2 : 1, nz = box.getZSpan() > SPREAD_SPAN ? 2 : 1;
        for (int i = 0; i < nx; i++) {
            for (int j = 0; j < nz; j++) {
                int x = box.minX() + (int) ((i + 0.5) * box.getXSpan() / nx), z = box.minZ() + (int) ((j + 0.5) * box.getZSpan() / nz);
                for (int y = box.maxY(); y >= box.minY(); y--) {
                    BlockState state = blocks.apply(new BlockPos(x, y, z));
                    if (state == null) break;
                    if (state.isAir() || state.is(Blocks.LIGHT)) continue;
                    points.add(new Vec3(x + 0.5, y + 0.8, z + 0.5));
                    break;
                }
            }
        }
        if (points.isEmpty()) points.add(new Vec3(box.minX() + box.getXSpan() / 2.0, box.maxY() + 0.8, box.minZ() + box.getZSpan() / 2.0));
        return points;
    }
}
