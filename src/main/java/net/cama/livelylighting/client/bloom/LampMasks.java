package net.cama.livelylighting.client.bloom;

import com.mojang.logging.LogUtils;
import net.cama.livelylighting.client.gl.PixelUnpacking;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.MultiPartBakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.client.resources.model.WeightedBakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarvedPumpkinBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * What of a light source shines, for the {@link Bloom}: a torch's flame and not its stick.
 *
 * <p>The cell of such a light source holds the number of an entry here in the place of its color. An entry has the light's
 * color and strength, its {@link Kind} and most often a mask: how much each place of the model shines, drawn once from the
 * model and what {@link ShiningTexels} says of its textures. The first pass looks up the place a pixel shows. There are two
 * shapes of mask:
 * <ul>
 *   <li>Faces: a full block that is light all through (glowstone, a sea lantern) glows all over, and has a mask only where a
 *       resource pack's textures say otherwise or parts of it look the same when it is out (a jack o'lantern's skin). Its six faces
 *       are in the order of {@link Direction}.</li>
 *   <li>Parts: any other light source, block or item, in cells of a sixteenth of a block. Where the model has nothing the
 *       pixel shows something else. Close to what shines that may be a torch's flame, which is a particle, and goes by its own
 *       brightness unless the {@link Shine} has it.</li>
 * </ul>
 */
final class LampMasks {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** The low four bits of a cell with an entry's number above them. No color's cell has them: a lamp all through has the highest level. */
    static final int ENTRY = 0x9;

    /** What the first pass does with an entry; it knows them by their order. */
    private enum Kind {
        FACES,
        /** Parts a resource pack told apart. */
        TOLD_PARTS,
        PARTS,
        /** Without a mask: it can't be known what a pixel shows, and only a bright one glows. */
        BRIGHT
    }

    /** Texels along a face's side, and cells along a block's. */
    private static final int FACE = 32, PARTS = 16;
    /** The masks lie in squares of so many texels, so many to a line. Parts fill one with their sixteen layers, faces two. */
    private static final int SQUARE = 64, ACROSS = 16, MOST_SQUARES = 1024, SQUARE_TEXELS = SQUARE * SQUARE;
    /** An entry is two texels. */
    private static final int ENTRIES_ACROSS = 64, MOST_ENTRIES = 4096;
    /** Where parts have nothing, no further than so many cells from what shines. */
    private static final byte OPEN = (byte) 255;
    private static final int FLAME = 5;
    private static final float MOST = 254f;

    /** Finer textures are averaged over this many samples a side at most. */
    private static final int MOST_SAMPLES = 4;
    private static final int MOST_QUADS = 4096, MOST_ITEMS = 1024, MOST_UNLIT_ITEMS = 8192;
    /** From how much on a block's strongest place is told apart from the rest, and which share of it shines not at all and in full. */
    private static final float LEAST = 0.3f, FROM = 0.3f, FULL = 0.55f;
    /** The light of what shines without giving any: of no color but its own, and about half as strong as can be. */
    private static final short UNLIT = LampCells.light(-1, 8);
    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("livelylighting.bloomMasks"));

    /** Squares and entries that wait for the render thread. */
    private record Square(int number, byte[] texels, int from) {}

    /**
     * @param shaded whether the game shades what shines of it by where it points
     * @param full whether the game always draws it with full light
     * @param dark whether it glows, in its light's color, where the game draws it dark
     */
    private record Entry(int number, int light, int mask, Kind kind, boolean shaded, boolean full, boolean dark) {}

    /** What was drawn from a model. */
    private record Drawing(byte[] mask, boolean shaded) {}

    private record ItemLight(BakedModel model, int light) {}

    private static final List<Square> newSquares = new ArrayList<>();
    private static final List<Entry> newEntries = new ArrayList<>();
    /** By what is in them: a torch in water is a torch as well. */
    private static final Map<Long, Integer> masks = new HashMap<>();
    private static final Map<Integer, Integer> entries = new HashMap<>();
    private static int squares;
    private static boolean anyDark;
    /** Render thread. */
    private static final Map<ItemLight, Short> items = new HashMap<>();
    private static final Map<BakedModel, Short> unlitItems = new IdentityHashMap<>();
    /** How often all of this was forgotten: an answer that was asked for before is void. */
    private static int forgotten;
    private static int masksTexture, entriesTexture;

    private LampMasks() {}

    /** Another object whenever the models were baked anew: what was drawn from the old ones is void. */
    static Object version() {
        return Minecraft.getInstance().getModelManager().getMissingModel();
    }

    static synchronized void forget() {
        newSquares.clear();
        newEntries.clear();
        masks.clear();
        entries.clear();
        items.clear();
        unlitItems.clear();
        forgotten++;
        squares = 0;
        anyDark = false;
        ShiningTexels.forget();
    }

    /** Gives back what lies on the graphics card, and what was drawn is void with it. Render thread. */
    static synchronized void free() {
        forget();
        if (entriesTexture == 0) return;
        GL11C.glDeleteTextures(masksTexture);
        GL11C.glDeleteTextures(entriesTexture);
        masksTexture = entriesTexture = 0;
    }

    // ---- the cells; a light is a cell as LampCells makes them, its color and its level ----

    /** The cell of a full block that is light all through: as it is unless a resource pack says which of its pixels shine. */
    static short throughCell(BlockState state, short light) {
        BakedModel model = modelOf(state);
        boolean shaded = isShaded(model, state);
        short whole = shaded ? light : (short) (light & ~0xF | LampCells.UNSHADED);
        return cell(state, light, whole, Kind.FACES, true, false, () -> {
            byte[] mask = faces(model, state, false);
            return mask == null ? null : new Drawing(mask, shaded);
        });
    }

    /** Whether the game shades most of a full block's sides by where they point. */
    private static boolean isShaded(BakedModel model, BlockState state) {
        int unshaded = 0, all = 0;
        for (Direction face : Direction.values()) {
            for (BakedQuad quad : quads(model, state, face)) {
                all++;
                if (!quad.isShade()) unshaded++;
            }
        }
        return unshaded * 2 <= all;
    }

    /** The cell of any other block that emits light. */
    static short partsCell(BlockState state, short light) {
        BakedModel model = modelOf(state);
        if (dependsOnData(state, model)) return brightCell(light);
        return partsCell(state, light, light, model, state);
    }

    /** Whether a model is made from its block entity's data (a framed block): without that it shows something else. */
    private static boolean dependsOnData(BlockState state, BakedModel model) {
        return state.hasBlockEntity() && !isPlain(model);
    }

    /** Whether it is one of the game's own kinds. A mod's may be made for each item anew, and in every frame. */
    private static boolean isPlain(BakedModel model) {
        return model instanceof SimpleBakedModel || model instanceof MultiPartBakedModel || model instanceof WeightedBakedModel;
    }

    /**
     * The cell of a block that gives no light: 0, unless its model has parts drawn at full brightness or a resource pack says that some
     * shine.
     */
    static short unlitCell(BlockState state) {
        BakedModel model = modelOf(state);
        return dependsOnData(state, model) ? 0 : unlitCell(state, model, state);
    }

    /** The same for an item. 0 until a worker has looked at it: a resource pack's texture is a file to be read. Render thread. */
    static short unlitCell(ItemStack stack, BakedModel model) {
        if (!ENABLED || !isPlain(model)) return 0;
        Short cell = unlitItems.get(model);
        if (cell != null) return cell;
        if (unlitItems.size() >= MOST_UNLIT_ITEMS) unlitItems.clear();
        unlitItems.put(model, (short) 0);
        Item item = stack.getItem();
        int asked = forgotten;
        CompletableFuture.supplyAsync(() -> unlitCell(item, model, null), Util.backgroundExecutor()).thenAcceptAsync(found -> {
            if (found != 0 && forgotten == asked) unlitItems.put(model, found);
        }, Minecraft.getInstance());
        return 0;
    }

    private static short unlitCell(Object source, BakedModel model, @Nullable BlockState state) {
        if (!ENABLED) return 0;
        List<BakedQuad> quads = allQuads(model, state);
        Set<TextureAtlasSprite> asked = new HashSet<>();
        boolean bright = false;
        ShiningTexels told = null;
        for (BakedQuad quad : quads) {
            bright |= isBright(quad);
            if (!asked.add(quad.getSprite()) || !ShiningTexels.isToldByAPack(quad.getSprite())) continue;
            ShiningTexels texels = ShiningTexels.of(quad.getSprite());
            if (told == null || texels.sum() > told.sum()) told = texels;
        }
        if (!bright && told == null) return 0;
        // the game draws such a texture no brighter than the rest of the block; what shines most gives the color
        short light = told == null ? UNLIT : LampCells.light(told.color(), 8);
        // each side of a full block for itself: among the parts an edge is one place, whichever side is looked at
        if (!bright && state != null && state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) && quads(model, state, null).isEmpty()) {
            return cell(source, light, (short) 0, Kind.FACES, true, true, () -> new Drawing(faces(model, state, true), isShaded(model, state)));
        }
        return cell(source, light, (short) 0, Kind.TOLD_PARTS, true, told != null, () -> parts(quads, true, null));
    }

    /** The cell of an item that gives light. */
    static short itemCell(ItemStack stack, BakedModel model, short light) {
        ItemLight key = new ItemLight(model, light);
        Short cell = items.get(key);
        if (cell == null) {
            if (items.size() >= MOST_ITEMS) items.clear();
            cell = brightCell(light);
            try {
                if (isPlain(model)) cell = partsCell(stack.getItem(), light, cell, model, null);
            } catch (RuntimeException e) {
                LOGGER.warn("Bloom: what of {} shines could not be told from its model", stack.getItem(), e);
            }
            items.put(key, cell);
        }
        return cell;
    }

    /** The cell of a light source of which it can't be known what a pixel shows, or that isn't drawn where its model lies. */
    static synchronized short brightCell(short light) {
        return ENABLED ? entry(Kind.BRIGHT, light, 0, false, true, false, light) : light;
    }

    /** Whether a cell depends on where in its block a pixel lies. */
    static boolean isMasked(short cell) {
        return (cell & 0xF) == ENTRY;
    }

    private static BakedModel modelOf(BlockState state) {
        return Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
    }

    private static short partsCell(Object source, short light, short otherwise, BakedModel model, @Nullable BlockState state) {
        List<BakedQuad> quads = allQuads(model, state);
        // a resource pack's textures say what shines, or the model does with quads that are drawn at full brightness
        boolean told = false;
        for (BakedQuad quad : quads) told |= isBright(quad) || ShiningTexels.of(quad.getSprite()).told();
        boolean byThem = told;
        boolean full = state != null && state.emissiveRendering(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        return cell(source, light, otherwise, told ? Kind.TOLD_PARTS : Kind.PARTS, full, false, () -> {
            Map<Integer, TextureAtlasSprite> out = byThem || state == null ? null : spritesWhenOut(state, quads);
            Drawing drawn = out == null ? null : parts(quads, false, out);
            return drawn != null ? drawn : parts(quads, byThem, null);
        });
    }

    /**
     * What each quad of a light source shows when it is out, by where the quad lies: a candle that isn't lit, a pumpkin without a light
     * in it. Null for one that is never out, or looks no different then.
     */
    private static @Nullable Map<Integer, TextureAtlasSprite> spritesWhenOut(BlockState state, List<BakedQuad> quads) {
        BlockState out;
        if (state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT)) out = state.setValue(BlockStateProperties.LIT, false);
        else if (state.hasProperty(BlockStateProperties.BERRIES) && state.getValue(BlockStateProperties.BERRIES)) out = state.setValue(BlockStateProperties.BERRIES, false);
        else if (state.hasProperty(BlockStateProperties.RESPAWN_ANCHOR_CHARGES)) out = state.setValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES, 0);
        else if (state.getBlock() instanceof CarvedPumpkinBlock) {
            out = Blocks.CARVED_PUMPKIN.defaultBlockState().setValue(CarvedPumpkinBlock.FACING, state.getValue(CarvedPumpkinBlock.FACING));
        } else return null;
        Map<Integer, TextureAtlasSprite> sprites = new HashMap<>();
        for (BakedQuad quad : allQuads(modelOf(out), out)) sprites.put(placeOf(quad), quad.getSprite());
        for (BakedQuad quad : quads) {
            TextureAtlasSprite dark = sprites.get(placeOf(quad));
            if (dark != null && dark != quad.getSprite()) return sprites;
        }
        return null;
    }

    /** The same number for quads with the same corners. */
    private static int placeOf(BakedQuad quad) {
        int[] vertices = quad.getVertices();
        int place = quad.getDirection().ordinal();
        for (int corner = 0; corner < vertices.length; corner += vertices.length / 4) {
            place += 31 * ((vertices[corner] * 31 + vertices[corner + 1]) * 31 + vertices[corner + 2]);
        }
        return place;
    }

    /** {@code otherwise} where the mask turns out null: what shines can't be told. */
    private static short cell(Object source, short light, short otherwise, Kind kind, boolean full, boolean dark, Supplier<@Nullable Drawing> drawing) {
        if (!ENABLED) return light;
        try {
            Drawing drawn = drawing.get();
            if (drawn == null) return otherwise;
            synchronized (LampMasks.class) {
                int number = maskNumber(drawn.mask);
                if (number < 0) return otherwise == 0 ? 0 : brightCell(light);
                return entry(kind, light, number, drawn.shaded, full, dark, otherwise);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Bloom: what of {} shines could not be told from its textures", source, e);
            return otherwise;
        }
    }

    /** The first square of a mask, -1 when there is no room left. */
    private static int maskNumber(byte[] mask) {
        long content = 0;
        for (byte texel : mask) content = (content ^ texel) * 1099511628211L + 1;
        Integer known = masks.get(content);
        if (known != null) return known;
        int first = squares, count = mask.length / SQUARE_TEXELS;
        if (first + count > MOST_SQUARES) return -1;
        for (int i = 0; i < count; i++) newSquares.add(new Square(first + i, mask, i * SQUARE_TEXELS));
        squares += count;
        masks.put(content, first);
        return first;
    }

    private static short entry(Kind kind, short light, int mask, boolean shaded, boolean full, boolean dark, short otherwise) {
        int content = (full ? 1 << 31 : 0) | (shaded ? 1 << 30 : 0) | kind.ordinal() << 28 | (dark ? 1 << 27 : 0) | mask << 16 | light & 0xFFFF;
        Integer number = entries.get(content);
        if (number == null) {
            number = entries.size();
            if (number >= MOST_ENTRIES) return otherwise;
            entries.put(content, number);
            newEntries.add(new Entry(number, light, mask, kind, shaded, full, dark));
            anyDark |= dark;
        }
        return (short) (number << 4 | ENTRY);
    }

    private static List<BakedQuad> quads(BakedModel model, @Nullable BlockState state, @Nullable Direction side) {
        return model.getQuads(state, side, RandomSource.create(42), ModelData.EMPTY, null);
    }

    private static List<BakedQuad> allQuads(BakedModel model, @Nullable BlockState state) {
        List<BakedQuad> quads = new ArrayList<>(quads(model, state, null));
        for (Direction side : Direction.values()) quads.addAll(quads(model, state, side));
        return quads;
    }

    // ---- faces ----

    /** Null where all of it shines, unless it is wanted then as well. */
    private static byte @Nullable [] faces(BakedModel model, BlockState state, boolean always) {
        Map<Integer, TextureAtlasSprite> out = spritesWhenOut(state, allQuads(model, state));
        float[] shining = new float[2 * SQUARE_TEXELS];
        boolean somewhereNot = false;
        for (Direction face : Direction.values()) {
            for (BakedQuad quad : quads(model, state, face)) {
                ShiningTexels texels = ShiningTexels.of(quad.getSprite());
                if (!texels.told()) {
                    TextureAtlasSprite dark = out == null ? null : out.get(placeOf(quad));
                    texels = dark == null ? null : ShiningTexels.unlike(quad.getSprite(), dark);
                    if (texels == null) continue;
                }
                somewhereNot |= !texels.isAll();
                drawFace(new Shape(quad), face, texels, shining);
            }
        }
        if (!somewhereNot && !always) return null;
        byte[] mask = new byte[shining.length];
        for (int i = 0; i < mask.length; i++) mask[i] = (byte) Math.round(shining[i] * MOST);
        return mask;
    }

    /** The share of a quad's pixels that shine, on its face. The first pass finds a face's texel the same way. */
    private static void drawFace(Shape quad, Direction face, ShiningTexels texels, float[] shining) {
        int across = face.getAxis() == Direction.Axis.X ? 2 : 0, along = face.getAxis() == Direction.Axis.Y ? 2 : 1;
        float a0 = quad.corner[across], b0 = quad.corner[along];
        float a1 = quad.first[across], b1 = quad.first[along], a3 = quad.second[across], b3 = quad.second[along];
        float area = a1 * b3 - a3 * b1;
        if (Math.abs(area) < 1.0e-6f) return;
        int samples = Mth.clamp(Mth.positiveCeilDiv(texels.width(), FACE), 1, MOST_SAMPLES);
        // four faces to a square, two by two
        int number = face.get3DDataValue(), start = number / 4 * SQUARE_TEXELS + (number % 4 / 2 * SQUARE + number % 2) * FACE;
        for (int y = 0; y < FACE; y++) {
            for (int x = 0; x < FACE; x++) {
                float sum = 0;
                int inside = 0;
                for (int i = 0; i < samples * samples; i++) {
                    float a = (x + (i % samples + 0.5f) / samples) / FACE - a0, b = (y + (i / samples + 0.5f) / samples) / FACE - b0;
                    float s = (a * b3 - b * a3) / area, t = (b * a1 - a * b1) / area;
                    if (s < 0 || s > 1 || t < 0 || t > 1) continue;
                    sum += Math.max(0f, quad.shining(texels, s, t));
                    inside++;
                }
                if (inside == 0) continue;
                int at = start + y * SQUARE + x;
                shining[at] = Math.max(shining[at], sum / inside);
            }
        }
    }

    // ---- parts ----

    /** {@code out}: what the quads show when the light source is out, and what of them is the same then doesn't shine. */
    private static @Nullable Drawing parts(List<BakedQuad> quads, boolean told, @Nullable Map<Integer, TextureAtlasSprite> out) {
        if (quads.isEmpty() || quads.size() > MOST_QUADS) return null;
        float[] shining = new float[PARTS * PARTS * PARTS];
        int[] samples = new int[shining.length];
        float shaded = 0, unshaded = 0;
        for (BakedQuad quad : quads) {
            ShiningTexels texels = ShiningTexels.of(quad.getSprite());
            TextureAtlasSprite dark = out == null ? null : out.get(placeOf(quad));
            ShiningTexels unlike = dark == null ? null : ShiningTexels.unlike(quad.getSprite(), dark);
            if (unlike != null) texels = texels.where(unlike);
            float shines = drawParts(new Shape(quad), texels, told && !texels.told() ? isBright(quad) ? 1f : 0f : Float.NaN, shining, samples);
            if (quad.isShade()) shaded += shines;
            else unshaded += shines;
        }
        float strongest = 0;
        for (int i = 0; i < shining.length; i++) {
            if (samples[i] == 0) continue;
            shining[i] /= samples[i];
            strongest = Math.max(strongest, shining[i]);
        }
        if (strongest < (told ? 1f / MOST : LEAST)) return null;

        byte[] mask = new byte[SQUARE_TEXELS];
        List<BlockPos> strong = new ArrayList<>(), open = new ArrayList<>();
        for (int i = 0; i < shining.length; i++) {
            int x = i % PARTS, z = i / PARTS % PARTS, y = i / (PARTS * PARTS);
            float value = samples[i] > 0 ? shining[i] : beside(shining, samples, x, y, z);
            if (value < 0) {
                open.add(new BlockPos(x, y, z));
                continue;
            }
            if (!told) {
                value = Mth.clamp((value / strongest - FROM) / (FULL - FROM), 0f, 1f);
                value *= value * (3 - 2 * value);
            }
            mask[texelOf(x, y, z)] = (byte) Math.round(value * MOST);
            if (value > 0.5f) strong.add(new BlockPos(x, y, z));
        }
        for (BlockPos place : open) {
            for (BlockPos from : strong) {
                BlockPos off = place.subtract(from);
                if (Math.max(Math.abs(off.getX()), Math.max(Math.abs(off.getY()), Math.abs(off.getZ()))) > FLAME) continue;
                mask[texelOf(place.getX(), place.getY(), place.getZ())] = OPEN;
                break;
            }
        }
        return new Drawing(mask, shaded > unshaded);
    }

    /** Four layers to a line, the lowest first. */
    private static int texelOf(int x, int y, int z) {
        return (y / 4 * PARTS + z) * SQUARE + y % 4 * PARTS + x;
    }

    /** What the cells round an empty one say, -1 when they are empty as well: a pixel's place is not known to the last bit. */
    private static float beside(float[] shining, int[] samples, int x, int y, int z) {
        float sum = 0;
        int count = 0;
        for (Direction side : Direction.values()) {
            int nx = x + side.getStepX(), ny = y + side.getStepY(), nz = z + side.getStepZ();
            if ((nx | ny | nz) < 0 || nx >= PARTS || ny >= PARTS || nz >= PARTS) continue;
            int at = (ny * PARTS + nz) * PARTS + nx;
            if (samples[at] == 0) continue;
            sum += shining[at];
            count++;
        }
        return count == 0 ? -1f : sum / count;
    }

    /** Whether a model gives this quad a light of its own (Forge's emissive quads): the seventh number of a corner is its light. */
    private static boolean isBright(BakedQuad quad) {
        return (quad.getVertices()[6] & 0xF0) != 0;
    }

    /**
     * Adds a quad's pixels to the cells they lie in: {@code all} for every one, or as the texture says where that is NaN. Answers how
     * much of it shines.
     */
    private static float drawParts(Shape quad, ShiningTexels texels, float all, float[] shining, int[] samples) {
        float nx = quad.first[1] * quad.second[2] - quad.first[2] * quad.second[1];
        float ny = quad.first[2] * quad.second[0] - quad.first[0] * quad.second[2];
        float nz = quad.first[0] * quad.second[1] - quad.first[1] * quad.second[0];
        float area = Mth.sqrt(nx * nx + ny * ny + nz * nz), shines = 0;
        if (area < 1.0e-6f) return 0;
        // a face mostly lies between two cells: the one under it is meant
        float under = 1f / (4 * PARTS) / area;
        int across = steps(quad.first), along = steps(quad.second);
        for (int j = 0; j < along; j++) {
            for (int i = 0; i < across; i++) {
                float s = (i + 0.5f) / across, t = (j + 0.5f) / along, value = quad.shining(texels, s, t);
                if (value < 0) continue;
                int x = Mth.floor((quad.corner[0] + s * quad.first[0] + t * quad.second[0] - nx * under) * PARTS);
                int y = Mth.floor((quad.corner[1] + s * quad.first[1] + t * quad.second[1] - ny * under) * PARTS);
                int z = Mth.floor((quad.corner[2] + s * quad.first[2] + t * quad.second[2] - nz * under) * PARTS);
                if ((x | y | z) < 0 || x >= PARTS || y >= PARTS || z >= PARTS) continue;
                int at = (y * PARTS + z) * PARTS + x;
                if (!Float.isNaN(all)) value = all;
                shining[at] += value;
                shines += value;
                samples[at]++;
            }
        }
        return shines;
    }

    /** Two samples a cell. */
    private static int steps(float[] edge) {
        return Mth.clamp(Mth.ceil(Mth.sqrt(edge[0] * edge[0] + edge[1] * edge[1] + edge[2] * edge[2]) * PARTS * 2), 1, PARTS * 4);
    }

    /** A quad is a parallelogram: its first corner and the edges to the two beside it, on the block and on its texture. */
    private static final class Shape {
        final float[] corner = new float[3], first = new float[3], second = new float[3];
        private final float u0, v0, u1, v1, u3, v3;

        Shape(BakedQuad quad) {
            int[] vertices = quad.getVertices();
            int stride = vertices.length / 4;
            for (int axis = 0; axis < 3; axis++) {
                corner[axis] = Float.intBitsToFloat(vertices[axis]);
                first[axis] = Float.intBitsToFloat(vertices[stride + axis]) - corner[axis];
                second[axis] = Float.intBitsToFloat(vertices[3 * stride + axis]) - corner[axis];
            }
            // a vertex holds its place, its color and then its place in the atlas
            TextureAtlasSprite sprite = quad.getSprite();
            u0 = u(sprite, vertices, 0);
            v0 = v(sprite, vertices, 0);
            u1 = u(sprite, vertices, stride) - u0;
            v1 = v(sprite, vertices, stride) - v0;
            u3 = u(sprite, vertices, 3 * stride) - u0;
            v3 = v(sprite, vertices, 3 * stride) - v0;
        }

        private static float u(TextureAtlasSprite sprite, int[] vertices, int from) {
            return (Float.intBitsToFloat(vertices[from + 4]) - sprite.getU0()) / (sprite.getU1() - sprite.getU0());
        }

        private static float v(TextureAtlasSprite sprite, int[] vertices, int from) {
            return (Float.intBitsToFloat(vertices[from + 5]) - sprite.getV0()) / (sprite.getV1() - sprite.getV0());
        }

        float shining(ShiningTexels texels, float s, float t) {
            return texels.at(u0 + s * u1 + t * u3, v0 + s * v1 + t * v3);
        }
    }

    // ---- the textures ----

    /** Puts what is new since the last frame into the two textures and binds them to their units. Render thread. */
    static synchronized void bind(int masksUnit, int entriesUnit) {
        if (entriesTexture == 0) {
            if (newEntries.isEmpty()) return;
            masksTexture = create(masksUnit, GL30C.GL_R8, ACROSS * SQUARE, MOST_SQUARES / ACROSS * SQUARE, GL11C.GL_RED);
            entriesTexture = create(entriesUnit, GL11C.GL_RGBA8, ENTRIES_ACROSS * 2, MOST_ENTRIES / ENTRIES_ACROSS, GL11C.GL_RGBA);
        }
        bindTexture(masksUnit, masksTexture);
        bindTexture(entriesUnit, entriesTexture);
        if (newSquares.isEmpty() && newEntries.isEmpty()) return;
        PixelUnpacking.plain();
        ByteBuffer upload = MemoryUtil.memAlloc(SQUARE_TEXELS);
        try {
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + masksUnit);
            for (Square square : newSquares) {
                upload.clear().put(square.texels, square.from, SQUARE_TEXELS).flip();
                GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, square.number % ACROSS * SQUARE, square.number / ACROSS * SQUARE, SQUARE, SQUARE,
                        GL11C.GL_RED, GL11C.GL_UNSIGNED_BYTE, upload);
            }
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + entriesUnit);
            for (Entry entry : newEntries) {
                upload.clear();
                for (int shift = 12; shift >= 4; shift -= 4) upload.put((byte) ((entry.light >> shift & 15) * 17));
                upload.put((byte) ((entry.light & 7) * 255 / 7));
                upload.put((byte) entry.mask).put((byte) (entry.mask >> 8)).put((byte) entry.kind.ordinal())
                        .put((byte) ((entry.shaded ? 1 : 0) | (entry.full ? 2 : 0) | (entry.dark ? 4 : 0))).flip();
                GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, entry.number % ENTRIES_ACROSS * 2, entry.number / ENTRIES_ACROSS, 2, 1,
                        GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, upload);
            }
        } finally {
            MemoryUtil.memFree(upload);
        }
        newSquares.clear();
        newEntries.clear();
    }

    private static void bindTexture(int unit, int texture) {
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
    }

    private static int create(int unit, int internal, int width, int height, int format) {
        int texture = GL11C.glGenTextures();
        bindTexture(unit, texture);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MAX_LEVEL, 0);
        PixelUnpacking.plain();
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, internal, width, height, 0, format, GL11C.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        return texture;
    }

    /** Whether there is a block or an item that glows where the game draws it dark. */
    static synchronized boolean anyDark() {
        return anyDark;
    }

    /** For tests. */
    static synchronized String stats() {
        return entries.size() + " lamps, " + masks.size() + " masks in " + squares + " of " + MOST_SQUARES + " squares";
    }
}
