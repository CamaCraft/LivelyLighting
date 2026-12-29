package net.cama.livelylighting.client.bloom;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.cama.livelylighting.client.gl.PixelUnpacking;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * What of the textures of mobs and other things shines, for the {@link Shine}. A resource pack may say it, as it may of a
 * block's ({@link ShiningTexels}). Of any other texture its brightest parts do, on things that are drawn with full light.
 *
 * <p>A texture is looked at once, off the client's thread. Until that is done it counts like one nobody can read.
 */
final class ShiningTextures {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** The shares of a texture's strongest place from which another shines and at which it does in full, and the least of both. */
    private static final float FROM = 0.3f, FULL = 0.55f, LEAST_FROM = 0.1f, LEAST_FULL = 0.2f;

    /** Between which brightnesses a texture's pixels begin to shine; {@code told} is the texture that says it instead, or 0. */
    record Surface(float from, float full, int told) {}

    /** Of a texture that can't be read or holds many things: judged by the brightness of each pixel as it is colored. */
    static final Surface ANY = new Surface(0.15f, 0.45f, 0);

    /** What was found out about a texture. */
    private record Answer(@Nullable ShiningTexels told, float strongest) {}

    private static final Map<ResourceLocation, Surface> known = new HashMap<>();
    private static final Map<ResourceLocation, CompletableFuture<Answer>> asked = new HashMap<>();

    /** What is known of a particle by its place in the atlas: it shines when it is drawn with full light, never, or always. */
    static final byte BY_LIGHT = 0, NEVER = (byte) 128, ALWAYS = (byte) 255;
    /** The atlas in cells of so many texels, or larger ones where it would take more of them than this a side. */
    private static final int PARTICLE_CELL = 4, MOST_PARTICLE_CELLS = 1024;
    private static @Nullable Particles particles;
    private static int particlesTexture;

    private record Particles(int across, int down, byte[] cells) {}

    private ShiningTextures() {}

    /** The models and textures were loaded anew. Render thread. */
    static void forget() {
        for (Surface surface : known.values()) if (surface.told != 0) GL11C.glDeleteTextures(surface.told);
        known.clear();
        asked.clear();
        particles = null;
        if (particlesTexture != 0) GL11C.glDeleteTextures(particlesTexture);
        particlesTexture = 0;
    }

    /** Render thread. */
    static Surface of(@Nullable ResourceLocation name) {
        if (name == null) return ANY;
        Surface surface = known.get(name);
        if (surface != null) return surface;
        CompletableFuture<Answer> answer = asked.computeIfAbsent(name, texture ->
                isAtlas(texture) ? CompletableFuture.completedFuture(null) : CompletableFuture.supplyAsync(() -> ask(texture), Util.backgroundExecutor()));
        if (!answer.isDone()) return ANY;
        asked.remove(name);
        surface = answer.isCompletedExceptionally() ? ANY : surface(answer.join());
        known.put(name, surface);
        return surface;
    }

    private static boolean isAtlas(ResourceLocation name) {
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(name, null);
        return texture instanceof TextureAtlas;
    }

    private static @Nullable Answer ask(ResourceLocation name) {
        ShiningTexels told = ShiningTexels.told(name, false);
        if (told != null) return new Answer(told, 1f);
        Resource resource = Minecraft.getInstance().getResourceManager().getResource(name).orElse(null);
        if (resource == null) return null;
        try (InputStream in = resource.open(); NativeImage image = NativeImage.read(in)) {
            return new Answer(null, strongest(image));
        } catch (IOException e) {
            LOGGER.debug("Bloom: {} can't be read", name, e);
            return null;
        }
    }

    /** Of the squares of two by two pixels the one that shines most: a single bright pixel says little. */
    private static float strongest(NativeImage image) {
        float strongest = 0;
        for (int y = 0; y + 1 < image.getHeight(); y += 2) {
            for (int x = 0; x + 1 < image.getWidth(); x += 2) {
                float sum = 0;
                for (int i = 0; i < 4; i++) {
                    int abgr = image.getPixelRGBA(x + i % 2, y + i / 2);
                    if (abgr >>> 24 >= 128) sum += ShiningTexels.shining((abgr & 0xFF) / 255f, (abgr >> 8 & 0xFF) / 255f, (abgr >> 16 & 0xFF) / 255f);
                }
                strongest = Math.max(strongest, sum / 4);
            }
        }
        return strongest;
    }

    private static Surface surface(@Nullable Answer answer) {
        if (answer == null) return ANY;
        if (answer.told != null) return new Surface(0, 0, upload(answer.told));
        return new Surface(Math.max(LEAST_FROM, answer.strongest * FROM), Math.max(LEAST_FULL, answer.strongest * FULL), 0);
    }

    private static int upload(ShiningTexels texels) {
        ByteBuffer values = MemoryUtil.memAlloc(texels.width() * texels.height());
        for (float value : texels.values()) values.put((byte) Math.round(Math.max(0f, value) * 255));
        return upload(texels.width(), texels.height(), values);
    }

    /** One byte for each place; the memory is freed. */
    private static int upload(int width, int height, ByteBuffer values) {
        int bound = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D), texture = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MAX_LEVEL, 0);
        try {
            PixelUnpacking.plain();
            GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_R8, width, height, 0, GL11C.GL_RED, GL11C.GL_UNSIGNED_BYTE, values.flip());
        } finally {
            MemoryUtil.memFree(values);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, bound);
        }
        return texture;
    }

    /** What is known of the particle whose sprite is at a place in their atlas. */
    static byte ofParticle(float u, float v) {
        if (particles == null) particles = lookAtParticles();
        int x = (int) (u * particles.across), y = (int) (v * particles.down);
        return (x | y) >= 0 && x < particles.across && y < particles.down ? particles.cells[y * particles.across + x] : BY_LIGHT;
    }

    /** The same as a texture, for particles whose corners only the graphics card knows. */
    static int ofParticles() {
        if (particlesTexture == 0) {
            if (particles == null) particles = lookAtParticles();
            particlesTexture = upload(particles.across, particles.down, MemoryUtil.memAlloc(particles.cells.length).put(particles.cells));
        }
        return particlesTexture;
    }

    private static Particles lookAtParticles() {
        if (!(Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES, null) instanceof TextureAtlas atlas)
                || atlas.getTextureLocations().isEmpty()) return new Particles(1, 1, new byte[1]);
        TextureAtlasSprite any = atlas.getSprite(atlas.getTextureLocations().iterator().next());
        int across = cells(any.contents().width() / (any.getU1() - any.getU0())), down = cells(any.contents().height() / (any.getV1() - any.getV0()));
        byte[] cells = new byte[across * down];
        for (ResourceLocation name : atlas.getTextureLocations()) {
            byte kind = ofSprite(name.getPath());
            if (kind == BY_LIGHT) continue;
            TextureAtlasSprite sprite = atlas.getSprite(name);
            int x0 = Math.round(sprite.getU0() * across), x1 = Math.min(across, Math.max(x0 + 1, Math.round(sprite.getU1() * across)));
            int y0 = Math.round(sprite.getV0() * down), y1 = Math.min(down, Math.max(y0 + 1, Math.round(sprite.getV1() * down)));
            for (int y = y0; y < y1; y++) Arrays.fill(cells, y * across + x0, y * across + x1, kind);
        }
        return new Particles(across, down, cells);
    }

    private static int cells(float texels) {
        return Mth.clamp(Math.round(texels / PARTICLE_CELL), 1, MOST_PARTICLE_CELLS);
    }

    private static byte ofSprite(String path) {
        // the sweep of a sword and the clouds of an explosion are drawn with full light and would flash
        if (path.startsWith("sweep_") || path.startsWith("explosion_") || path.startsWith("sonic_boom")) return NEVER;
        // the game draws these brighter the older they are, and in full only at their end
        return path.contains("flame") || path.equals("glow") ? ALWAYS : BY_LIGHT;
    }
}
