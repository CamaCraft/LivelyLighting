package net.cama.livelylighting.client.bloom;

import net.cama.livelylighting.client.dynamic.LightColors;
import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.cama.livelylighting.headlight.HeadlightBlock;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a block is to the {@link Bloom}, in sixteen bits: the color of its light in four bits a channel (all 0 when nobody knows
 * it), then the light's strength in three (1 to 7), with a bit more for a lamp that is light all through. Such a lamp is as strong
 * as can be: 15, or 14 where the game doesn't shade its faces. 0 is no light source. A light source of which only parts shine has
 * the number of its entry in {@link LampMasks} in the place of the color, and so has a block that gives no light and shines
 * all the same.
 */
final class LampCells {
    /** A screen that gives light: no light source itself, for the picture it draws is one ({@link ScreenGlows}). */
    static final short SCREEN = 0x0010;
    /** The bit of a lamp that is light all through, and the low four bits of one whose faces aren't shaded. */
    static final int THROUGH = 8, UNSHADED = 14;

    /** The light of each state in the lower half, what its cell holds in the upper. Another map once all of that is void. */
    private static volatile Map<BlockState, Integer> known = new ConcurrentHashMap<>();

    private LampCells() {}

    static void forget() {
        known = new ConcurrentHashMap<>();
    }

    /** Whether a cell is a light source. */
    static boolean isEmitter(short cell) {
        return (cell & 0xF) != 0;
    }

    /** A light as the lower half has it, of a color ({@code 0xRRGGBB}, {@link LightData#BLACKLIGHT}, -1 for unknown) and a level. */
    static short light(int rgb, int level) {
        return (short) (bits(rgb) | Mth.clamp((level + 1) >> 1, 1, 7));
    }

    private static int bits(int rgb) {
        // a light that goes through all colors has none of its own
        int shown = rgb < 0 || LightData.isRainbow(rgb) ? 0 : LightData.shown(rgb);
        return (shown >> 20 & 15) << 12 | (shown >> 12 & 15) << 8 | (shown >> 4 & 15) << 4;
    }

    /** The light a state gives, without what of it shines. */
    static short lightOf(BlockState state) {
        return (short) lookUp(state);
    }

    static short cellOf(BlockState state) {
        return (short) (lookUp(state) >> 16);
    }

    /** Whether nothing of a state shines, as far as anyone has asked: costs nothing for one nobody has. */
    static boolean isKnownDark(BlockState state) {
        Integer both = known.get(state);
        return both != null && both >> 16 == 0;
    }

    /**
     * What the cell at a place holds. A mod may give a block a color of its own there, and a block may be drawn beside its place
     * (plants, everything with Perfect Fit), where its mask doesn't fit.
     */
    static short cellAt(BlockState state, ClientLevel level, int x, int y, int z) {
        int both = lookUp(state);
        if (both == 0) return 0;
        short cell = (short) (both >> 16), light = (short) both;
        boolean masked = LampMasks.isMasked(cell), varies = isEmitter(light) && LightColors.varies(state);
        if (!masked && !varies) return cell;
        BlockPos at = new BlockPos(x, y, z);
        if (varies) light = (short) (bits(LightColors.ofBlock(level, at, state)) | (masked ? light : cell) & 0xF);
        else if (state.getOffset(level, at).lengthSqr() == 0) return cell;
        return masked && isEmitter(light) ? LampMasks.brightCell(light) : light;
    }

    private static int lookUp(BlockState state) {
        Map<BlockState, Integer> known = LampCells.known;
        Integer both = known.get(state);
        if (both != null) return both;
        short light = 0, cell = 0;
        try {
            int level = isUnseen(state) ? 0 : levelOf(state);
            if (level > 0 && ScreenGlows.isScreen(state.getBlock())) {
                light = cell = SCREEN;
            } else if (level > 0) {
                boolean through = level >= 14 && state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                light = (short) (light(LightColors.ofBlock(null, BlockPos.ZERO, state), level) | (through ? THROUGH : 0));
                cell = through ? LampMasks.throughCell(state, light) : LampMasks.partsCell(state, light);
            } else if (state.getRenderShape() == RenderShape.MODEL) {
                cell = LampMasks.unlitCell(state);
            }
        } catch (RuntimeException e) {
            light = cell = 0;
        }
        both = cell << 16 | light & 0xFFFF;
        known.put(state, both);
        return both;
    }

    /** Whether nothing is to be seen of a block, such as a light block. What else is in its place doesn't shine for its light. */
    private static boolean isUnseen(BlockState state) {
        return state.getRenderShape() == RenderShape.INVISIBLE && !state.hasBlockEntity()
                && !state.getFluidState().createLegacyBlock().is(state.getBlock());
    }

    private static int levelOf(BlockState state) {
        // its light is a beam of this mod's, so to the game it gives none
        if (state.getBlock() instanceof HeadlightBlock) return state.getValue(HeadlightBlock.LIT) ? 15 : 0;
        return Mth.clamp(LightColors.levelOf(state), 0, 15);
    }
}
