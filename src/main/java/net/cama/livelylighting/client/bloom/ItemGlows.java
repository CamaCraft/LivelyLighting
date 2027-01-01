package net.cama.livelylighting.client.bloom;

import com.mojang.blaze3d.systems.RenderSystem;
import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.client.dynamic.LightColors;
import net.cama.livelylighting.dynamiclighting.engine.LightCalculator;
import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.cama.livelylighting.source.PlacedLight;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The bloom's light sources that are no blocks of the world: an item that gives light, in a hand, in a frame or on the ground,
 * and a block drawn singly, in a minecart or in an enderman's arms. When the game draws one, the pose it is drawn with is noted.
 * The first pass looks a pixel near it up on its model and glows where that shines ({@link LampMasks}): a torch's flame, and not
 * its stick or the hand that holds it.
 *
 * <p>The hand is drawn after the level, over a cleared depth, so what it holds is noted apart and gets a pass of its own.
 */
public final class ItemGlows {
    static final int MAX = 16;

    static final ItemGlows LEVEL = new ItemGlows(), HAND = new ItemGlows();

    /** The light of an item without a tag, as a cell has it; 0 for none. */
    private static final Map<Item, Short> lights = new IdentityHashMap<>();
    private static final Vector3f middle = new Vector3f(), toCorner = new Vector3f();

    /** Balls round them in the space they were drawn in: x, y, z from the camera, and the radius. */
    private final float[] balls = new float[MAX * 4];
    private final short[] cells = new short[MAX];
    /** From the model, a unit cube, to that space. */
    private final Matrix4f[] poses = new Matrix4f[MAX];
    /** How the space they were drawn in was put onto the screen. */
    private final Matrix4f projection = new Matrix4f();
    private int count;

    private ItemGlows() {
        for (int i = 0; i < MAX; i++) poses[i] = new Matrix4f();
    }

    static void forget() {
        lights.clear();
    }

    void clear() {
        count = 0;
    }

    int count() {
        return count;
    }

    Matrix4f projection() {
        return projection;
    }

    /** An item's model is about to be drawn with this pose. */
    public static void itemDrawn(ItemStack stack, BakedModel model, Matrix4f pose) {
        ItemGlows drawn = drawing();
        if (drawn == null || stack == null || stack.isEmpty()) return;
        short light = lightOf(stack), cell;
        if (light == 0) cell = LampMasks.unlitCell(stack, model);
        // a block that is light all through is that in the hand as well
        else cell = (light & LampCells.THROUGH) != 0 ? light : LampMasks.itemCell(stack, model, light);
        if (cell != 0) drawn.note(cell, pose);
    }

    /** A block's model is about to be drawn with this pose, away from the blocks of the world. */
    public static void blockDrawn(BlockState state, Matrix4f pose) {
        ItemGlows drawn = drawing();
        if (drawn == null) return;
        short cell = LampCells.cellOf(state);
        if (LampCells.isEmitter(cell)) drawn.note(cell, pose);
    }

    private static ItemGlows drawing() {
        if (!Bloom.isDrawing() || Bloom.isDrawingBehindPortal() || !RenderSystem.isOnRenderThread()) return null;
        return Bloom.isDrawingHand() ? HAND : LEVEL;
    }

    private void note(short cell, Matrix4f pose) {
        if (Math.abs(pose.determinant3x3()) < 1.0e-9f) return;
        pose.transformPosition(0.5f, 0.5f, 0.5f, middle);
        for (int i = 0; i < count; i++) {
            if (cells[i] == cell && middle.distanceSquared(balls[i * 4], balls[i * 4 + 1], balls[i * 4 + 2]) < 1.0e-6f) return;
        }
        if (count == 0) projection.set(RenderSystem.getProjectionMatrix());
        int at = count < MAX ? count++ : farthest(middle.lengthSquared());
        if (at < 0) return;
        poses[at].set(pose);
        cells[at] = cell;
        balls[at * 4] = middle.x;
        balls[at * 4 + 1] = middle.y;
        balls[at * 4 + 2] = middle.z;
        // to the cube's farthest corner; the four on the other side lie as far away
        float reach = 0;
        for (int corner = 0; corner < 4; corner++) {
            reach = Math.max(reach, pose.transformDirection(0.5f, (corner & 1) - 0.5f, (corner >> 1) - 0.5f, toCorner).length());
        }
        balls[at * 4 + 3] = Math.max(0.05f, reach * 1.01f);
    }

    /** The one farthest from the camera, which gives way to a nearer one; -1 when all are nearer. */
    private int farthest(float than) {
        int farthest = -1;
        for (int i = 0; i < MAX; i++) {
            float x = balls[i * 4], y = balls[i * 4 + 1], z = balls[i * 4 + 2], distance = x * x + y * y + z * z;
            if (distance <= than) continue;
            than = distance;
            farthest = i;
        }
        return farthest;
    }

    private static short lightOf(ItemStack stack) {
        boolean plain = !stack.hasTag();
        if (plain) {
            Short known = lights.get(stack.getItem());
            if (known != null) return known;
        }
        short light;
        try {
            light = askLight(stack);
        } catch (RuntimeException e) {
            light = 0;
        }
        if (plain) lights.put(stack.getItem(), light);
        return light;
    }

    private static short askLight(ItemStack stack) {
        LightData data = LightCalculator.definitionOf(stack, LivelyConfig.get());
        if (data.level <= 0 || LightData.isAbsorber(data.color)) return 0;
        if (data.color < 0 && stack.getItem() instanceof BlockItem item) {
            BlockState state = PlacedLight.stateOf(item.getBlock(), Minecraft.getInstance().level);
            short light = LampCells.lightOf(state);
            if (LampCells.isEmitter(light)) return (light & LampCells.THROUGH) != 0 ? LampCells.cellOf(state) : light;
        }
        int color = data.color >= 0 ? data.color : LightColors.ofItem(stack);
        return LightData.isAbsorber(color) ? 0 : LampCells.light(color, Math.min(data.level, 15));
    }

    /**
     * Writes them out for the first pass: the balls along the world's axes, the cells in their four parts, and what takes a
     * place relative to the camera onto each model.
     *
     * @param view how the space they were drawn in is turned against the world's axes
     */
    int collect(Matrix4f view, float[] ballsOut, float[] cellsOut, float[] modelsOut) {
        if (count == 0) return 0;
        Matrix4f back = new Matrix4f(view).invert(), model = new Matrix4f();
        for (int i = 0; i < count; i++) {
            back.transformPosition(balls[i * 4], balls[i * 4 + 1], balls[i * 4 + 2], middle);
            ballsOut[i * 4] = middle.x;
            ballsOut[i * 4 + 1] = middle.y;
            ballsOut[i * 4 + 2] = middle.z;
            ballsOut[i * 4 + 3] = balls[i * 4 + 3];
            for (int part = 0; part < 4; part++) cellsOut[i * 4 + part] = (cells[i] >> 12 - 4 * part & 15) / 15f;
            poses[i].invert(model).mul(view).get(modelsOut, i * 16);
        }
        return count;
    }
}
