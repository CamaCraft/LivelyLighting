package net.cama.livelylighting.client.bloom;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.cama.livelylighting.client.gl.ShaderProgram;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What shines without being a block or an item that gives light: glowing eyes, fire, particles, beams, bolts of lightning and
 * lasers. The game draws such things with full light, or with shaders that know no light.
 *
 * <p>While the level is drawn the corners of these draws are copied. After it they are drawn once more into a mask of the
 * picture's size, in the color they shine with, where nothing hides them. The first pass of the {@link Bloom} then glows where
 * the mask says so. A thing in strong light that doesn't shine by itself is told apart by {@link OwnLight}.
 */
public final class Shine {
    /** How a draw shines. The shader knows the first five by their order. */
    private enum Way {
        /** All of it, by its texture and color. */
        ALL,
        /** The same without a texture. */
        COLOR,
        /** What is bright of it as it is colored. */
        BRIGHT,
        /** What is bright of its texture. */
        BRIGHT_TEXTURE,
        /** What a resource pack says. */
        TOLD,
        /** Only where it is drawn with full light; then one of the three above. */
        BY_LIGHT,
        NOTHING
    }

    /** What a shader makes of a draw. {@code added}: its colors are added to the picture whatever the alpha. */
    private record Shader(Way way, boolean added, float strength) {
        static final Shader NOTHING = new Shader(Way.NOTHING, false, 1f), BY_LIGHT = new Shader(Way.BY_LIGHT, false, 1f);
    }

    /** Where a vertex holds what is needed of it, -1 for nowhere. */
    private record Layout(int stride, int place, int uv, int color, int light) {
        static Layout of(VertexFormat format) {
            int place = -1, uv = -1, color = -1, light = -1;
            List<VertexFormatElement> elements = format.getElements();
            for (int i = 0; i < elements.size(); i++) {
                VertexFormatElement element = elements.get(i);
                boolean floats = element.getType() == VertexFormatElement.Type.FLOAT;
                switch (element.getUsage()) {
                    case POSITION -> place = floats ? format.getOffset(i) : -1;
                    case COLOR -> color = element.getType() == VertexFormatElement.Type.UBYTE ? format.getOffset(i) : -1;
                    case UV -> {
                        if (element.getIndex() == 0 && floats) uv = format.getOffset(i);
                        else if (element.getIndex() == 2 && element.getType() == VertexFormatElement.Type.SHORT) light = format.getOffset(i);
                    }
                    default -> {
                    }
                }
            }
            return new Layout(format.getVertexSize(), place, uv, color, light);
        }
    }

    /** Corners drawn alike. */
    private record Batch(int first, int texture, Way way, Shader shader, ShiningTextures.Surface surface, boolean solidWorld, float fogStart, float fogEnd) {
        boolean goesOn(int texture, Way way, Shader shader, ShiningTextures.Surface surface, boolean solidWorld, float fogStart, float fogEnd) {
            return this.texture == texture && this.way == way && this.shader == shader && this.surface == surface && this.solidWorld == solidWorld
                    && this.fogStart == fogStart && this.fogEnd == fogEnd;
        }
    }

    /** Particles that lie on the graphics card, four corners each as the game's own format has them. */
    private record Stored(int vertexArray, int count, int firstCorner, int texture, boolean ofTheGame, Matrix4f toView, boolean solidWorld, float fogStart, float fogEnd) {}

    private static final String SHADERS = "/assets/livelylighting/shaders/bloom/";
    /** Three numbers for the place, two for the texture's, four bytes of color. */
    private static final int STRIDE = 24, MOST_CORNERS = 65_536;
    private static final int TEXTURE_UNIT = 0, DEPTH_UNIT = 1, TOLD_UNIT = 2, KNOWN_UNIT = 3;

    private static final Map<ShaderInstance, Shader> shaders = new IdentityHashMap<>();
    private static final Map<VertexFormat, Layout> layouts = new IdentityHashMap<>();

    /** The texture last set for the game's shaders by its name. */
    private static @Nullable ResourceLocation named;
    private static int namedTexture;

    private static boolean collecting, solidWorld;
    private static final Matrix4f projection = new Matrix4f();
    private static @Nullable ByteBuffer corners;
    private static int count;
    private static final List<Batch> batches = new ArrayList<>();
    private static final List<Stored> stored = new ArrayList<>();
    private static final Vector3f place = new Vector3f(), texturePlace = new Vector3f();
    private static float lasers;
    private static final Map<Float, Shader> laserShaders = new HashMap<>();

    private static @Nullable ShaderProgram program, storedProgram;
    private static int vertexArray, vertexBuffer, framebuffer, mask, width, height;

    private Shine() {}

    /** The level begins to be drawn with this projection. */
    static void start(Matrix4f levelProjection) {
        clear();
        projection.set(levelProjection);
        solidWorld = true;
        collecting = true;
    }

    /** Nothing shines. */
    static void clear() {
        collecting = false;
        count = 0;
        batches.clear();
        stored.clear();
    }

    /** From here on things are drawn over what is seen through as well. */
    static void solidWorldDrawn() {
        solidWorld = false;
    }

    static void stop() {
        collecting = false;
    }

    static boolean isEmpty() {
        return count == 0 && stored.isEmpty();
    }

    /** The shaders and textures were loaded anew. */
    static void forget() {
        shaders.clear();
        ShiningTextures.forget();
    }

    /** The game set a texture for its shaders by its name. */
    public static void textureSet(int unit, ResourceLocation name) {
        if (unit != 0) return;
        named = name;
        namedTexture = RenderSystem.getShaderTexture(0);
    }

    /** What is drawn while {@code drawing} runs is a laser, seen with this share of its strength. */
    public static void laser(float share, Runnable drawing) {
        lasers = share;
        try {
            drawing.run();
        } finally {
            lasers = 0;
        }
    }

    // ---- while the level is drawn ----

    /** The game is about to draw this. */
    public static void drawn(BufferBuilder.RenderedBuffer buffer) {
        if (!collecting || !RenderSystem.isOnRenderThread()) return;
        VertexFormat.Mode mode = buffer.drawState().mode();
        ShaderInstance game = RenderSystem.getShader();
        if (game == null || mode != VertexFormat.Mode.QUADS && mode != VertexFormat.Mode.TRIANGLES) return;
        Shader shader = lasers > 0 ? laserShaders.computeIfAbsent(lasers, share -> new Shader(Way.COLOR, false, 1f / share))
                : shaders.computeIfAbsent(game, instance -> shaderOf(instance.getName()));
        if (shader.way == Way.NOTHING || !RenderSystem.getProjectionMatrix().equals(projection)) return;
        Layout layout = layouts.computeIfAbsent(buffer.drawState().format(), Layout::of);
        if (layout.place < 0) return;
        collect(buffer, mode == VertexFormat.Mode.QUADS ? 4 : 3, shader, layout);
    }

    /** A mod that keeps particles on the graphics card draws this many corners' indices of the vertex array in use. */
    public static void storedDrawn(int count, int firstCorner) {
        if (!collecting || count <= 0 || !RenderSystem.isOnRenderThread() || !RenderSystem.getProjectionMatrix().equals(projection)) return;
        int texture = RenderSystem.getShaderTexture(0);
        if (texture <= 0) return;
        stored.add(new Stored(GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING), count, firstCorner, texture,
                texture == namedTexture && TextureAtlas.LOCATION_PARTICLES.equals(named), new Matrix4f(RenderSystem.getModelViewMatrix()),
                solidWorld, RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd()));
    }

    private static Shader shaderOf(String name) {
        String path = name.substring(name.indexOf(':') + 1);
        if (path.contains("eyes") || path.contains("energy_swirl")) return new Shader(Way.ALL, true, 1f);
        if (path.contains("emissive") || path.contains("beacon_beam")) return new Shader(Way.ALL, false, 1f);
        if (path.equals("rendertype_lightning")) return new Shader(Way.COLOR, false, 3f);
        // blocks shine by what they are, and these have no light of their own
        for (String start : new String[]{"rendertype_solid", "rendertype_cutout", "rendertype_translucent", "rendertype_tripwire", "rendertype_text"}) {
            if (path.startsWith(start)) return Shader.NOTHING;
        }
        for (String part : new String[]{"glint", "outline", "shadow", "portal", "gateway", "gui", "crumbling", "lines", "leash", "cloud"}) {
            if (path.contains(part)) return Shader.NOTHING;
        }
        return Shader.BY_LIGHT;
    }

    private static void collect(BufferBuilder.RenderedBuffer buffer, int size, Shader shader, Layout layout) {
        int texture = 0;
        Way way = shader.way;
        ShiningTextures.Surface surface = ShiningTextures.ANY;
        boolean everywhere = way != Way.BY_LIGHT, particles = false;
        if (way != Way.COLOR) {
            texture = RenderSystem.getShaderTexture(0);
            if (texture <= 0 || layout.uv < 0) return;
            ResourceLocation name = texture == namedTexture ? named : null;
            String path = name == null ? "" : name.getPath();
            if (path.endsWith("_e.png")) {
                way = Way.ALL;
                everywhere = true;
            } else if (way == Way.BY_LIGHT) {
                surface = ShiningTextures.of(name);
                boolean orbs = path.equals("textures/entity/experience_orb.png");
                // where a resource pack says it shines, it does without full light too
                everywhere = surface.told() != 0 || orbs;
                if (!everywhere && layout.light < 0) return;
                way = orbs ? Way.ALL : surface.told() != 0 ? Way.TOLD : surface == ShiningTextures.ANY ? Way.BRIGHT : Way.BRIGHT_TEXTURE;
                particles = TextureAtlas.LOCATION_PARTICLES.equals(name);
            }
        }
        if (corners == null) corners = MemoryUtil.memAlloc(MOST_CORNERS * STRIDE);
        Matrix4f toView = RenderSystem.getModelViewMatrix();
        Matrix4f onTexture = shader.added ? RenderSystem.getTextureMatrix() : null;
        float[] tint = RenderSystem.getShaderColor();
        boolean plain = tint[0] == 1f && tint[1] == 1f && tint[2] == 1f && tint[3] == 1f;
        int before = count;
        long from = MemoryUtil.memAddress(buffer.vertexBuffer());
        for (int i = 0; i + size <= buffer.drawState().vertexCount() && count + 4 <= MOST_CORNERS; i += size) {
            long at = from + (long) i * layout.stride;
            boolean full = everywhere || OwnLight.isFull(MemoryUtil.memGetInt(at + layout.light));
            if (!full && !(particles && OwnLight.isStrong(MemoryUtil.memGetInt(at + layout.light)))) continue;
            if (particles) {
                long across = at + 2L * layout.stride;
                byte known = ShiningTextures.ofParticle((MemoryUtil.memGetFloat(at + layout.uv) + MemoryUtil.memGetFloat(across + layout.uv)) / 2,
                        (MemoryUtil.memGetFloat(at + layout.uv + 4) + MemoryUtil.memGetFloat(across + layout.uv + 4)) / 2);
                if (known == ShiningTextures.NEVER || !full && known != ShiningTextures.ALWAYS) continue;
            }
            // a triangle is a quad with two corners in one place
            for (int corner = 0; corner < 4; corner++) copy(at + (long) Math.min(corner, size - 1) * layout.stride, layout, toView, onTexture, plain ? null : tint);
        }
        if (count == before) return;
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        if (batches.isEmpty() || !batches.get(batches.size() - 1).goesOn(texture, way, shader, surface, solidWorld, fogStart, fogEnd)) {
            batches.add(new Batch(before, texture, way, shader, surface, solidWorld, fogStart, fogEnd));
        }
    }

    private static void copy(long vertex, Layout layout, Matrix4f toView, @Nullable Matrix4f onTexture, float @Nullable [] tint) {
        long to = MemoryUtil.memAddress(corners) + (long) count++ * STRIDE;
        toView.transformPosition(MemoryUtil.memGetFloat(vertex + layout.place), MemoryUtil.memGetFloat(vertex + layout.place + 4),
                MemoryUtil.memGetFloat(vertex + layout.place + 8), place);
        MemoryUtil.memPutFloat(to, place.x);
        MemoryUtil.memPutFloat(to + 4, place.y);
        MemoryUtil.memPutFloat(to + 8, place.z);
        float u = layout.uv < 0 ? 0 : MemoryUtil.memGetFloat(vertex + layout.uv), v = layout.uv < 0 ? 0 : MemoryUtil.memGetFloat(vertex + layout.uv + 4);
        if (onTexture != null) {
            onTexture.transformPosition(u, v, 0f, texturePlace);
            u = texturePlace.x;
            v = texturePlace.y;
        }
        MemoryUtil.memPutFloat(to + 12, u);
        MemoryUtil.memPutFloat(to + 16, v);
        int color = layout.color < 0 ? -1 : MemoryUtil.memGetInt(vertex + layout.color);
        if (tint != null) {
            int tinted = 0;
            for (int i = 0; i < 4; i++) tinted |= Math.min(255, Math.round((color >>> 8 * i & 0xFF) * Math.max(0f, tint[i]))) << 8 * i;
            color = tinted;
        }
        MemoryUtil.memPutInt(to + 20, color);
    }

    // ---- after it, inside the bloom's saved GL state ----

    /**
     * Draws the mask, as large as the picture, and says whether there is anything in it.
     *
     * @param solidDepth the depth before anything was drawn that is seen through
     * @param depth the depth that hid what was drawn after that
     */
    static boolean draw(int pictureWidth, int pictureHeight, int solidDepth, int depth) throws IOException {
        if (isEmpty()) return false;
        prepare(pictureWidth, pictureHeight);
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);
        GL11C.glViewport(0, 0, width, height);
        GL30C.glClearBufferfv(GL11C.GL_COLOR, 0, new float[4]);
        // of all that lie over each other the brightest stays
        GL11C.glEnable(GL11C.GL_BLEND);
        GL14C.glBlendEquation(GL14C.GL_MAX);
        GL14C.glBlendFuncSeparate(GL11C.GL_ONE, GL11C.GL_ONE, GL11C.GL_ONE, GL11C.GL_ONE);
        RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        if (count > 0) drawCopied(solidDepth, depth, indices);
        if (!stored.isEmpty()) drawStored(solidDepth, depth, indices);
        GL14C.glBlendEquation(GL14C.GL_FUNC_ADD);
        GL11C.glDisable(GL11C.GL_BLEND);
        return true;
    }

    private static void drawCopied(int solidDepth, int depth, RenderSystem.AutoStorageIndexBuffer indices) {
        GL30C.glBindVertexArray(vertexArray);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, vertexBuffer);
        GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, corners.clear().limit(count * STRIDE), GL15C.GL_STREAM_DRAW);
        indices.bind(count / 4 * 6);
        program.use();
        program.set("u_Projection", projection);
        program.set("u_Texture", TEXTURE_UNIT);
        program.set("u_Depth", DEPTH_UNIT);
        program.set("u_Told", TOLD_UNIT);
        program.set("u_Known", KNOWN_UNIT);
        program.set("u_Particles", 0);
        for (int i = 0; i < batches.size(); i++) {
            Batch batch = batches.get(i);
            int end = i + 1 < batches.size() ? batches.get(i + 1).first : count;
            program.set("u_Way", batch.way.ordinal());
            program.set("u_Added", batch.shader.added ? 1 : 0);
            program.set("u_Strength", batch.shader.strength);
            program.set("u_Between", batch.surface.from(), batch.surface.full());
            program.set("u_Fog", batch.fogStart, batch.fogEnd);
            bind(DEPTH_UNIT, batch.solidWorld ? solidDepth : depth);
            bind(TOLD_UNIT, batch.surface.told());
            bind(TEXTURE_UNIT, batch.texture);
            GL11C.glDrawElements(GL11C.GL_TRIANGLES, (end - batch.first) / 4 * 6, indices.type().asGLType, (long) batch.first / 4 * 6 * indices.type().bytes);
        }
    }

    private static void drawStored(int solidDepth, int depth, RenderSystem.AutoStorageIndexBuffer indices) {
        storedProgram.use();
        storedProgram.set("u_Projection", projection);
        storedProgram.set("u_Texture", TEXTURE_UNIT);
        storedProgram.set("u_Depth", DEPTH_UNIT);
        storedProgram.set("u_Told", TOLD_UNIT);
        storedProgram.set("u_Known", KNOWN_UNIT);
        storedProgram.set("u_Way", Way.BRIGHT.ordinal());
        storedProgram.set("u_Strength", 1f);
        storedProgram.set("u_Between", ShiningTextures.ANY.from(), ShiningTextures.ANY.full());
        bind(KNOWN_UNIT, ShiningTextures.ofParticles());
        for (Stored particles : stored) {
            GL30C.glBindVertexArray(particles.vertexArray);
            indices.bind(particles.count);
            storedProgram.set("u_View", particles.toView);
            storedProgram.set("u_Particles", particles.ofTheGame ? 1 : 0);
            storedProgram.set("u_Fog", particles.fogStart, particles.fogEnd);
            bind(DEPTH_UNIT, particles.solidWorld ? solidDepth : depth);
            bind(TEXTURE_UNIT, particles.texture);
            GL32C.glDrawElementsBaseVertex(GL11C.GL_TRIANGLES, particles.count, indices.type().asGLType, 0L, particles.firstCorner);
        }
    }

    static int mask() {
        return mask;
    }

    /** Gives back what takes much room, once the bloom is off. Render thread. */
    static void free() {
        clear();
        MemoryUtil.memFree(corners);
        corners = null;
        if (framebuffer == 0) return;
        GL30C.glDeleteFramebuffers(framebuffer);
        GL11C.glDeleteTextures(mask);
        framebuffer = mask = width = height = 0;
    }

    private static void bind(int unit, int texture) {
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
    }

    private static void prepare(int pictureWidth, int pictureHeight) throws IOException {
        if (program == null) {
            program = new ShaderProgram(SHADERS + "shine.vsh", SHADERS + "shine.fsh");
            storedProgram = new ShaderProgram(SHADERS + "shine_stored.vsh", SHADERS + "shine.fsh");
            vertexArray = GL30C.glGenVertexArrays();
            vertexBuffer = GL15C.glGenBuffers();
            GL30C.glBindVertexArray(vertexArray);
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, vertexBuffer);
            GL20C.glVertexAttribPointer(0, 3, GL11C.GL_FLOAT, false, STRIDE, 0L);
            GL20C.glVertexAttribPointer(1, 2, GL11C.GL_FLOAT, false, STRIDE, 12L);
            GL20C.glVertexAttribPointer(2, 4, GL11C.GL_UNSIGNED_BYTE, true, STRIDE, 20L);
            for (int i = 0; i < 3; i++) GL20C.glEnableVertexAttribArray(i);
        }
        if (width == pictureWidth && height == pictureHeight) return;
        width = pictureWidth;
        height = pictureHeight;
        if (framebuffer == 0) {
            framebuffer = GL30C.glGenFramebuffers();
            mask = GL11C.glGenTextures();
        }
        bind(TEXTURE_UNIT, mask);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MAX_LEVEL, 0);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, width, height, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, mask, 0);
        int status = GL30C.glCheckFramebufferStatus(GL30C.GL_FRAMEBUFFER);
        if (status != GL30C.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("the mask of what shines is incomplete: 0x" + Integer.toHexString(status));
    }

    /** For tests. */
    static String stats() {
        int particles = 0;
        for (Stored draw : stored) particles += draw.count / 6;
        return count / 4 + " shining quads in " + batches.size() + " draws" + (particles == 0 ? "" : ", " + particles + " particles looked at on the graphics card");
    }
}
