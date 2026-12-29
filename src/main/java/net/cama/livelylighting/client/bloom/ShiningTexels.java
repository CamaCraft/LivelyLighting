package net.cama.livelylighting.client.bloom;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.cama.livelylighting.mixin.client.bloom.SpriteContentsAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * How much each pixel of a light source's texture shines, for {@link LampMasks}.
 *
 * <p>A resource pack may bring a second texture beside the block's own that says it: {@code <texture>_e.png} (OptiFine's emissive
 * textures) or the alpha of {@code <texture>_s.png} (labPBR; 255 stands for none). Without one the texture itself is asked: what
 * shines on it is bright, and either of a strong color or nearly white. A flame, a lantern's glass and the fire in a furnace
 * are; wood, stone and iron are not, however light they are.
 *
 * @param told whether a texture of a resource pack says it. Without one the values only compare with those of the same block.
 * @param values 0 to 1, or {@link #NOTHING} where the texture is see-through
 * @param color what a value of 1 shines in ({@code 0xRRGGBB}), -1 where no resource pack says it
 */
record ShiningTexels(boolean told, int width, int height, float[] values, int color) {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final float NOTHING = -1f;
    /** An animated texture is averaged over this many of its frames at most. */
    private static final int MOST_FRAMES = 16;
    private static final int LEAST_ALPHA = 128;
    /** Two colors are the same when no channel is further apart. */
    private static final int SAME = 6;
    /** A block's finer texture is kept as so many a side: a mask has 32 texels along a face, of four samples each. */
    private static final int FINEST = 128;

    private static final String EMISSIVE = "_e.png", SPECULAR = "_s.png";

    /** Other maps once the textures were loaded anew. */
    private static volatile Map<ResourceLocation, ShiningTexels> known = new ConcurrentHashMap<>();
    /** Whether a resource pack with a texture by such a name says something there. Most of a labPBR pack's say nothing. */
    private static volatile Map<ResourceLocation, Boolean> said = new ConcurrentHashMap<>();
    private static @Nullable Names inPacks;

    /** The textures by such names in the resource packs that were loaded together with these models. */
    private record Names(Object version, Set<ResourceLocation> files) {}

    static void forget() {
        known = new ConcurrentHashMap<>();
        said = new ConcurrentHashMap<>();
    }

    static ShiningTexels of(TextureAtlasSprite sprite) {
        Map<ResourceLocation, ShiningTexels> known = ShiningTexels.known;
        SpriteContents contents = sprite.contents();
        ShiningTexels texels = known.get(contents.name());
        if (texels == null) {
            texels = toldOf(contents);
            if (texels == null) texels = byItself(contents);
            known.put(contents.name(), texels);
        }
        return texels;
    }

    /** What a resource pack says of a block's or an item's texture, in that texture's colors where it names none. Null when it says nothing. */
    private static @Nullable ShiningTexels toldOf(SpriteContents contents) {
        ShiningTexels texels = told(contents.name().withPath(path -> "textures/" + path + ".png"), true);
        if (texels == null) return null;
        return (texels.color < 0 ? texels.inColorsOf(contents) : texels).small();
    }

    /** This one with no more than {@link #FINEST} a side, each the mean of those in its place. */
    private ShiningTexels small() {
        if (width <= FINEST && height <= FINEST) return this;
        int across = Math.min(width, FINEST), down = Math.min(height, FINEST);
        float[] means = new float[across * down];
        for (int y = 0; y < down; y++) {
            for (int x = 0; x < across; x++) {
                float sum = 0;
                int seen = 0;
                for (int py = y * height / down; py < (y + 1) * height / down; py++) {
                    for (int px = x * width / across; px < (x + 1) * width / across; px++) {
                        float value = values[py * width + px];
                        if (value == NOTHING) continue;
                        sum += value;
                        seen++;
                    }
                }
                means[y * across + x] = seen == 0 ? NOTHING : sum / seen;
            }
        }
        return new ShiningTexels(told, across, down, means, color);
    }

    /**
     * How much of each pixel of a light source's texture is another than on the one it has when it is out, 0 to 1: a candle's wax and a
     * furnace's stone are the same on both. Null where the two can't be compared.
     */
    static @Nullable ShiningTexels unlike(TextureAtlasSprite lit, TextureAtlasSprite out) {
        SpriteContents contents = lit.contents(), dark = out.contents();
        int width = contents.width(), height = contents.height();
        if (dark.width() != width || dark.height() != height) return null;
        NativeImage image = ((SpriteContentsAccessor) dark).livelylighting$originalImage();
        return new ShiningTexels(false, width, height, average(contents, (abgr, pixel) -> isAnother(abgr, image.getPixelRGBA(pixel % width, pixel / width)) ? 1f : 0f), -1).small();
    }

    private static boolean isAnother(int abgr, int than) {
        if (than >>> 24 < LEAST_ALPHA) return true;
        for (int shift = 0; shift < 24; shift += 8) {
            if (Math.abs((abgr >> shift & 0xFF) - (than >> shift & 0xFF)) > SAME) return true;
        }
        return false;
    }

    /** This one, but only where another says so as well. */
    ShiningTexels where(ShiningTexels other) {
        float[] both = new float[values.length];
        for (int i = 0; i < both.length; i++) both[i] = values[i] < 0 ? NOTHING : values[i] * Math.max(0f, other.values[i]);
        return new ShiningTexels(told, width, height, both, color);
    }

    /** This one in the colors of the texture it tells of: labPBR's says only how much shines. */
    private ShiningTexels inColorsOf(SpriteContents contents) {
        NativeImage image = ((SpriteContentsAccessor) contents).livelylighting$originalImage();
        Mean mean = new Mean();
        for (int i = 0; i < contents.width() * contents.height(); i++) {
            int x = i % contents.width(), y = i / contents.width();
            mean.add(image.getPixelRGBA(x, y), at((x + 0.5f) / contents.width(), (y + 0.5f) / contents.height()));
        }
        return new ShiningTexels(told, width, height, values, mean.color(false));
    }

    /** The mean of many colors, each by how much it shines. */
    private static final class Mean {
        private double red, green, blue, all;

        void add(int abgr, float shines) {
            if (shines <= 0) return;
            red += (abgr & 0xFF) * shines;
            green += (abgr >> 8 & 0xFF) * shines;
            blue += (abgr >> 16 & 0xFF) * shines;
            all += shines;
        }

        /** {@code full}: as bright as this color can be. */
        int color(boolean full) {
            double by = full ? Math.max(red, Math.max(green, blue)) / 255 : all;
            return by <= 0 ? -1 : (int) (red / by) << 16 | (int) (green / by) << 8 | (int) (blue / by);
        }
    }

    /** Whether there is no place on it that doesn't shine. */
    boolean isAll() {
        for (float value : values) if (value != NOTHING && value < 0.99f) return false;
        return true;
    }

    /** How much of it shines, all in all. */
    float sum() {
        float sum = 0;
        for (float value : values) sum += Math.max(0f, value);
        return sum / values.length;
    }

    /** At a place in the texture, 0 to 1 each way. */
    float at(float u, float v) {
        return values[Mth.clamp((int) (v * height), 0, height - 1) * width + Mth.clamp((int) (u * width), 0, width - 1)];
    }

    // ---- a resource pack's textures ----

    /**
     * Whether a resource pack says of a texture what shines on it. A mod may have a texture by such a name for another reason: a
     * pipe's south side.
     */
    static boolean isToldByAPack(TextureAtlasSprite sprite) {
        Set<ResourceLocation> files = inPacks();
        if (files.isEmpty()) return false;
        SpriteContents contents = sprite.contents();
        ResourceLocation name = contents.name();
        List<ResourceLocation> itsOwn = Stream.of(EMISSIVE, SPECULAR).map(ending -> name.withPath(path -> "textures/" + path + ending)).filter(files::contains).toList();
        if (itsOwn.isEmpty()) return false;
        Map<ResourceLocation, Boolean> said = ShiningTexels.said;
        Boolean says = said.get(name);
        if (says == null) {
            ShiningTexels texels = toldOf(contents);
            if (texels != null) known.put(name, texels);
            says = texels != null && itsOwn.stream().anyMatch(file ->
                    Minecraft.getInstance().getResourceManager().getResourceStack(file).stream().noneMatch(Resource::isBuiltin));
            said.put(name, says);
        }
        return says;
    }

    /** The textures by such names in the resource packs that are neither the game's nor a mod's. */
    private static synchronized Set<ResourceLocation> inPacks() {
        Object version = LampMasks.version();
        if (inPacks != null && inPacks.version == version) return inPacks.files;
        ResourceManager resources = Minecraft.getInstance().getResourceManager();
        Set<ResourceLocation> found = new HashSet<>();
        // Forge puts all mods into one pack that holds theirs
        resources.listPacks().filter(pack -> !pack.isBuiltin() && pack.getChildren() == null).forEach(pack -> {
            for (String namespace : pack.getNamespaces(PackType.CLIENT_RESOURCES)) {
                pack.listResources(PackType.CLIENT_RESOURCES, namespace, "textures", (name, data) -> {
                    if (name.getPath().endsWith(EMISSIVE) || name.getPath().endsWith(SPECULAR)) found.add(name);
                });
            }
        });
        inPacks = new Names(version, found);
        return found;
    }

    private interface Reading {
        float of(int abgr);
    }

    /** OptiFine's: drawn over the block at full brightness, so what is seen of it shines. */
    private static float emissive(int abgr) {
        int strongest = Math.max(abgr & 0xFF, Math.max(abgr >> 8 & 0xFF, abgr >> 16 & 0xFF));
        return (abgr >>> 24) / 255f * strongest / 255f;
    }

    /** labPBR's specular texture: the alpha up to 254, and 255 where nothing was said. */
    private static float labPbr(int abgr) {
        int alpha = abgr >>> 24;
        return alpha == 255 ? 0f : alpha / 254f;
    }

    /**
     * What a resource pack says of a texture given by its file, null when it says nothing.
     *
     * @param mayMove whether it may hold several frames below one another
     */
    static @Nullable ShiningTexels told(ResourceLocation file, boolean mayMove) {
        String path = file.getPath();
        if (!path.endsWith(".png")) return null;
        ResourceLocation name = file.withPath(path.substring(0, path.length() - ".png".length()));
        ShiningTexels texels = read(name, EMISSIVE, ShiningTexels::emissive, mayMove);
        return texels != null ? texels : read(name, SPECULAR, ShiningTexels::labPbr, mayMove);
    }

    /** Null without such a texture, or with one that says of no pixel that it shines. */
    private static @Nullable ShiningTexels read(ResourceLocation name, String ending, Reading reading, boolean mayMove) {
        Resource resource = Minecraft.getInstance().getResourceManager().getResource(name.withSuffix(ending)).orElse(null);
        if (resource == null) return null;
        try (InputStream in = resource.open(); NativeImage image = NativeImage.read(in)) {
            int width = image.getWidth(), height = image.getHeight();
            if (mayMove && height > width && height % width == 0) height = width;
            float[] values = new float[width * height];
            boolean any = false;
            // OptiFine's is drawn itself, and how bright it is is in the values already
            Mean mean = new Mean();
            for (int i = 0; i < values.length; i++) {
                int abgr = image.getPixelRGBA(i % width, i / width);
                values[i] = reading.of(abgr);
                any |= values[i] > 0;
                mean.add(abgr, values[i]);
            }
            return any ? new ShiningTexels(true, width, height, values, ending.equals(EMISSIVE) ? mean.color(true) : -1) : null;
        } catch (IOException e) {
            LOGGER.warn("Bloom: {}{} can't be read", name, ending, e);
            return null;
        }
    }

    // ---- the texture itself ----

    private interface Judging {
        float of(int abgr, int pixel);
    }

    private static ShiningTexels byItself(SpriteContents contents) {
        return new ShiningTexels(false, contents.width(), contents.height(), average(contents,
                (abgr, pixel) -> shining((abgr & 0xFF) / 255f, (abgr >> 8 & 0xFF) / 255f, (abgr >> 16 & 0xFF) / 255f)), -1).small();
    }

    /** What is thought of each pixel, on the average of an animated texture's frames. */
    private static float[] average(SpriteContents contents, Judging judging) {
        NativeImage image = ((SpriteContentsAccessor) contents).livelylighting$originalImage();
        int width = contents.width(), height = contents.height();
        int across = image.getWidth() / width, frames = across * (image.getHeight() / height);
        int step = Mth.positiveCeilDiv(frames, MOST_FRAMES);
        float[] values = new float[width * height];
        for (int i = 0; i < values.length; i++) {
            float sum = 0;
            int seen = 0;
            for (int frame = 0; frame < frames; frame += step) {
                int abgr = image.getPixelRGBA(frame % across * width + i % width, frame / across * height + i / width);
                if (abgr >>> 24 < LEAST_ALPHA) continue;
                sum += judging.of(abgr, i);
                seen++;
            }
            values[i] = seen == 0 ? NOTHING : sum / seen;
        }
        return values;
    }

    /** A pixel's brightness by how strong its color is, or how near it is to white. The shaders have the same. */
    static float shining(float red, float green, float blue) {
        float most = Math.max(red, Math.max(green, blue)), least = Math.min(red, Math.min(green, blue));
        float luminance = 0.299f * red + 0.587f * green + 0.114f * blue, white = luminance * luminance;
        return (luminance + most) / 2 * Math.max(most - least, white * white);
    }
}
