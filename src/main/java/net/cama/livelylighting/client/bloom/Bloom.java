package net.cama.livelylighting.client.bloom;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.client.gl.DepthCopy;
import net.cama.livelylighting.client.gl.GpuTimer;
import net.cama.livelylighting.client.gl.SavedState;
import net.cama.livelylighting.client.gl.ShaderProgram;
import net.cama.livelylighting.mixin.client.bloom.LightTextureAccessor;
import net.camacraft.camafy.client.weather.ShaderPacks;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL30C;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.Locale;

/**
 * Bloom (off by default, {@code /livelylighting bloom on}): what gives light spreads a soft glow over the picture round it.
 *
 * <p>A pass over the finished picture of the level, before the hand is drawn. The depth of a pixel gives the place it shows, and
 * the {@link EmitterVolume} knows which blocks give light ({@link MovingLamps} on ships and contraptions, {@link ItemGlows} for
 * items, {@link ScreenGlows} for screens). Of a light source only what shines glows, a torch's flame and not its stick
 * ({@link LampMasks}), by how bright its pixels are. A lamp that is light all through (glowstone) glows all over. What is no
 * such light source and shines all the same comes from the {@link Shine}.
 *
 * <p>The glow is blurred down and up a pyramid of targets and laid over the picture as a screen, less of it in daylight
 * ({@link DaylightAdaptation}).
 *
 * <p>A lamp behind stained glass, water or ice glows in the color it is seen in. Those write their own depth over the lamp's, so
 * the depth is copied before they are drawn. Under Fabulous graphics they are drawn into targets of their own and the picture is
 * put together last, which takes its depth away: there it is copied before that.
 *
 * <p>It stands down under a shader pack, which has a bloom of its own.
 */
public final class Bloom {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SHADERS = "/assets/livelylighting/shaders/bloom/";
    private static final int COLOR_UNIT = 0, DEPTH_UNIT = 1, LAST_FRAME_UNIT = 2, SOLID_DEPTH_UNIT = 3, MASKS_UNIT = 4, LAMPS_UNIT = 5, SHINE_UNIT = 6;
    private static final int EMITTERS_UNIT = 7, MOVING_UNIT = 8;
    /**
     * Bound only in a frame that shows a portal's land. The two volumes stay at 7 and 8 and a frame without a portal touches
     * no other unit than it ever did: with the volumes at 8 and 9, particles one sees through were gone under Fabulous graphics.
     */
    private static final int PORTAL_DEPTH_UNIT = 9;
    private static final int SMALLEST_PICTURE = 64;
    private static final int MOST_UV_LIGHTS = 4;

    /** A lamp shines more than the picture can show: its glow is this many times its pixels' color. */
    private static final float LAMP_GAIN = 2f;
    private static final float SHINE_GAIN = 1.6f, BLACKLIGHT_GAIN = 1.5f;
    /** What a strength of 1 is: the share of the pyramid's sum that goes onto the picture. */
    private static final float STRENGTH_UNIT = 0.2f;

    /**
     * The glow is evened out over this many seconds: a lamp's outline moves a whole pixel at a time, and without this the glow
     * steps with it as the camera moves.
     */
    private static final float SMOOTH_SECONDS = 0.035f;
    private static final float MOST_KEPT = 0.85f, LONGEST_FRAME = 0.25f;
    /** A lamp drawn dimmer than this is taken for this bright: more would only be noise. */
    private static final float LEAST_SHOWN = 0.15f;
    /** While nothing else shines, ultraviolet light is looked for only every so many frames. */
    private static final int BLACKLIGHT_FRAMES = 10;
    /** Moved further than this in a frame (squared), the camera was teleported and the last frame says nothing about this one. */
    private static final double TELEPORT_SQR = 64;

    /** {@code -Dlivelylighting.bloomGpuTime=true}: {@link #stats} says what the pass takes on the graphics card. */
    private static final boolean GPU_TIME = Boolean.getBoolean("livelylighting.bloomGpuTime");

    private static boolean failed;
    /** Whether anything of it lies on the graphics card. */
    private static boolean inUse;
    private static ShaderProgram prefilter, down, up;
    /** Without any attributes: the shaders make their one triangle from the vertex numbers. */
    private static int noVertices;
    private static final GlowTargets targets = new GlowTargets();
    private static final DaylightAdaptation daylight = new DaylightAdaptation();
    private static final DepthCopy solidDepth = new DepthCopy();
    /** Whether {@link #solidDepth} is of the frame being drawn. */
    private static boolean solidDepthTaken, solidDepthFailed;

    /** {@code -Dlivelylighting.bloomDebug=1}: the first pass shows why a pixel glows, in the place of its glow. */
    private static final int DEBUG = Integer.getInteger("livelylighting.bloomDebug", 0);
    /** Whether the game tells when it is about to draw the blocks one sees through (the hook in its level renderer took). */
    private static boolean hooked;
    /** Whether it runs in this frame, how many levels are being drawn inside each other, and whether the hand is. */
    private static boolean running, inHand;
    private static int levels;

    // the camera's turn as the level was drawn with it: a mod may have added to it, and after the level it is gone
    private static final Matrix4f levelView = new Matrix4f(), levelProjection = new Matrix4f();
    private static boolean levelViewKnown;

    // the last frame, for the smoothing
    private static final Matrix4f lastViewProjection = new Matrix4f();
    /** From where to where the game's fog hides the world. */
    private static float fogStart, fogEnd = Float.MAX_VALUE;
    private static Vec3 lastCamera = Vec3.ZERO;
    private static long lastNanos;

    private static final float[] itemBalls = new float[ItemGlows.MAX * 4], itemCells = new float[ItemGlows.MAX * 4];
    private static final float[] itemMatrices = new float[ItemGlows.MAX * 16];
    private static final float[] screenMins = new float[ScreenGlows.MAX * 4], screenMaxs = new float[ScreenGlows.MAX * 4];
    private static final float[] movingMatrices = new float[MovingLamps.SLOTS * 16], movingBalls = new float[MovingLamps.SLOTS * 4];
    private static final float[] movingSizes = new float[MovingLamps.SLOTS * 4], movingPortals = new float[MovingLamps.SLOTS * 4];
    private static final float[] shades = new float[4], shown = new float[8];
    private static final float[] uvPositions = new float[MOST_UV_LIGHTS * 4], uvDirections = new float[MOST_UV_LIGHTS * 4];

    private static boolean blacklightFound;
    private static int framesLeftOut;

    private static boolean shaderPack;
    private static long shaderPackCheckedAt = -1;

    // for tests
    private static long frames, handFrames;
    private static double averageMs;
    private static final GpuTimer levelTimer = new GpuTimer(), handTimer = new GpuTimer(), copyTimer = new GpuTimer();

    private Bloom() {}

    /** Whether it is switched on and can run now. */
    public static boolean active() {
        return LivelyConfig.get().client.bloom && !failed && !shaderPackNow();
    }

    /** Whether it can't run on this graphics card, or had an error. */
    static boolean hasFailed() {
        return failed;
    }

    /** Looked up twice a second. */
    private static boolean shaderPackNow() {
        long now = System.nanoTime() / 500_000_000L;
        if (now != shaderPackCheckedAt) {
            shaderPackCheckedAt = now;
            shaderPack = ShaderPacks.inUse();
        }
        return shaderPack;
    }

    // ---- where in a frame the game is ----

    static void frameStarts() {
        running = active();
        levels = 0;
        inHand = false;
        PortalDepth.frameStarts();
    }

    /** What is drawn from here on to the next frame is no part of the picture: a mod's camera looks at the level. */
    static void frameEnds() {
        running = false;
    }

    /** Once a client tick while it is off. */
    static void free() {
        if (!inUse) return;
        inUse = false;
        targets.free();
        solidDepth.free();
        PortalDepth.free();
        Shine.free();
        EmitterVolume.free();
        MovingLamps.free();
        LampMasks.free();
        LampCells.forget();
        ItemGlows.forget();
    }

    public static void levelStarts(Matrix4f projection) {
        if (levels++ > 0 || !running) return;
        solidDepthTaken = false;
        ItemGlows.LEVEL.clear();
        if (LivelyConfig.get().client.bloom_entities) Shine.start(projection);
        else Shine.clear();
    }

    public static void levelEnds() {
        if (levels > 0 && --levels == 0) Shine.stop();
    }

    public static void handStarts() {
        inHand = true;
        ItemGlows.HAND.clear();
    }

    /** Once more when the hand holds something that gives light. The depth holds the hand alone then, in its own space. */
    public static void handEnds() {
        inHand = false;
        if (running && ItemGlows.HAND.count() > 0) {
            draw(true, new Matrix4f(), ItemGlows.HAND.projection(), Minecraft.getInstance().gameRenderer.getMainCamera(), 1f);
        }
    }

    /** Whether the level or the hand is being drawn, in a frame with bloom. */
    static boolean isDrawing() {
        return running && (levels > 0 || inHand);
    }

    static boolean isDrawingHand() {
        return inHand;
    }

    /**
     * Whether what is being drawn belongs to a level inside the one the picture is of, behind a portal. It is seen in another
     * place than it lies in, and nothing is known of where: an item or a cart that gives light there is not noted.
     */
    static boolean isDrawingBehindPortal() {
        return levels > 1;
    }

    /** At a stage of the level's drawing: the pose and the projection the level is drawn with in this frame. */
    static void view(Matrix4f pose, Matrix4f projection) {
        if (!running || levels > 1) return;
        levelView.set(pose);
        levelProjection.set(projection);
        levelViewKnown = true;
    }

    /**
     * The solid world, its entities and its block entities are drawn, and nothing yet of what is seen through. Only of the
     * level the picture is of: one drawn inside it, behind a portal, is a part of its solid world.
     */
    static void solidWorldDrawn() {
        if (levels > 1) {
            if (levels == 2 && running && !failed && MovingLamps.portalOf(Portals.beingDrawn()) > 0) {
                PortalDepth.solidDrawn(Minecraft.getInstance().getMainRenderTarget());
            }
            return;
        }
        fogStart = RenderSystem.getShaderFogStart();
        fogEnd = RenderSystem.getShaderFogEnd();
        Shine.solidWorldDrawn();
        if (!Minecraft.useShaderTransparency()) copyDepth();
    }

    /**
     * The game is about to draw the blocks one sees through. Only now is all of the solid world drawn: the game keeps a banner's
     * cloth back until after the block entities' stage, and Oculus keeps every mob and block entity back until then, shader
     * pack or not. Taken at that stage, the solid world's depth had none of them, and a lamp behind a banner, a shulker box or
     * a mob glowed through it as through glass.
     */
    public static void seenThroughNext() {
        hooked = true;
        solidWorldDrawn();
    }

    /** The block entities' stage is over: the moment for it in a game where {@link #seenThroughNext} is never told. */
    static void blockEntitiesDrawn() {
        if (!hooked) solidWorldDrawn();
    }

    /** All is drawn, and under Fabulous graphics the picture is about to be put together. */
    static void allDrawn() {
        if (levels <= 1 && Minecraft.useShaderTransparency()) copyDepth();
    }

    private static void copyDepth() {
        if (!running || solidDepthFailed || !anyLightSource() && !EmitterVolume.hasNews() && Ultraviolet.strength() <= 0f) return;
        inUse = true;
        if (GPU_TIME) copyTimer.begin();
        try {
            solidDepth.take(Minecraft.getInstance().getMainRenderTarget());
            solidDepthTaken = true;
        } catch (RuntimeException e) {
            solidDepthFailed = true;
            LOGGER.warn("The bloom can't copy the depth: a lamp behind stained glass or water has no glow, and under Fabulous graphics none has", e);
        } finally {
            copyTimer.end();
        }
    }

    private static boolean anyLightSource() {
        return EmitterVolume.emitters() > 0 || MovingLamps.lamps() > 0 || ItemGlows.LEVEL.count() > 0 || ScreenGlows.noted() > 0 || !Shine.isEmpty();
    }

    /** Whether a pass over the level would change nothing. */
    private static boolean nothingGlows() {
        if (anyLightSource() || EmitterVolume.hasNews()) return false;
        if (Ultraviolet.strength() <= 0f) return true;
        return !blacklightFound && ++framesLeftOut % BLACKLIGHT_FRAMES != 0;
    }

    /**
     * The depths a pass reads.
     *
     * @param front of all that the picture shows, with the blocks one sees through
     * @param solid of the solid world. The same as the one before where that isn't known: nothing is behind anything then.
     * @param hiding what hid the things drawn after the solid world
     */
    private record Depths(int front, int solid, int hiding) {}

    /** Null when there are none. */
    private static @Nullable Depths depths(boolean hand, RenderTarget picture) {
        int own = picture.getDepthTextureId();
        if (hand) return new Depths(own, own, own);
        boolean copied = solidDepthTaken && solidDepth.isOf(picture);
        solidDepthTaken = false;
        if (!Minecraft.useShaderTransparency()) return new Depths(own, copied ? solidDepth.texture() : own, own);
        if (!copied) return null;
        int solid = solidDepth.texture();
        RenderTarget seenThrough = Minecraft.getInstance().levelRenderer.getTranslucentTarget();
        boolean fits = seenThrough != null && seenThrough.width == picture.width && seenThrough.height == picture.height;
        return new Depths(fits ? seenThrough.getDepthTextureId() : solid, solid, solid);
    }

    /** After a level is drawn: the one the picture is of, or one inside it, behind a portal. */
    static void render(Matrix4f projection, Camera camera, float partialTick) {
        if (levels > 0) {
            if (levels == 1 && running && !failed && RenderSystem.isOnRenderThread()) {
                int portal = MovingLamps.portalOf(Portals.beingDrawn());
                if (portal > 0) PortalDepth.take(Minecraft.getInstance().getMainRenderTarget(), portal);
            }
            return;
        }
        if (!levelViewKnown) {
            levelView.rotationX((float) Math.toRadians(camera.getXRot())).rotateY((float) Math.toRadians(camera.getYRot() + 180f));
            levelProjection.set(projection);
        }
        levelViewKnown = false;
        if (running) draw(false, levelView, levelProjection, camera, partialTick);
    }

    private static void draw(boolean hand, Matrix4f view, Matrix4f projection, Camera camera, float partialTick) {
        if (failed || !RenderSystem.isOnRenderThread()) return;
        RenderTarget picture = Minecraft.getInstance().getMainRenderTarget();
        if (picture.width < SMALLEST_PICTURE || picture.height < SMALLEST_PICTURE || picture.getDepthTextureId() <= 0) return;
        if (!hand && nothingGlows()) {
            targets.dropLastFrame();
            return;
        }
        if (!GL.getCapabilities().OpenGL33) {
            failed = true;
            LOGGER.warn("The bloom needs OpenGL 3.3, and here is less: it stays off");
            return;
        }
        Depths depths = depths(hand, picture);
        if (depths == null) return;

        inUse = true;
        long started = System.nanoTime();
        GpuTimer timer = hand ? handTimer : levelTimer;
        if (GPU_TIME) timer.begin();
        boolean portals = !hand && PortalDepth.any();
        try (SavedState ignored = new SavedState((portals ? PORTAL_DEPTH_UNIT : SHINE_UNIT) + 1, EMITTERS_UNIT, MOVING_UNIT)) {
            if (prefilter == null) compile();
            targets.fit(picture.width, picture.height);
            GL11C.glDisable(GL11C.GL_BLEND);
            GL11C.glDisable(GL11C.GL_DEPTH_TEST);
            GL11C.glDisable(GL11C.GL_CULL_FACE);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL11C.glDisable(GL11C.GL_STENCIL_TEST);
            GL11C.glDepthMask(false);
            GL11C.glColorMask(true, true, true, true);

            boolean shines = !hand && Shine.draw(picture.width, picture.height, depths.solid, depths.hiding);
            GL30C.glBindVertexArray(noVertices);
            prefilter.use();
            setLightSources(hand, view, camera.getPosition(), partialTick);
            setBlacklight(hand, camera.getPosition());
            findGlow(hand, picture, depths, shines, view, projection, camera.getPosition(), started);
            blurDown();
            blurUp();
            putOnto(picture, hand ? daylight.left() : daylight.next(camera, started));
            if (hand) handFrames++;
            else frames++;
        } catch (IOException | ReflectiveOperationException | RuntimeException e) {
            failed = true;
            LOGGER.error("The bloom failed and is off until the game restarts", e);
        } finally {
            timer.end();
        }
        double ms = (System.nanoTime() - started) / 1.0e6;
        averageMs = averageMs == 0 ? ms : averageMs * 0.98 + ms * 0.02;
    }

    private static void compile() throws IOException {
        String vertex = SHADERS + "fullscreen.vsh";
        down = new ShaderProgram(vertex, SHADERS + "down.fsh");
        up = new ShaderProgram(vertex, SHADERS + "up.fsh");
        noVertices = GL30C.glGenVertexArrays();
        prefilter = new ShaderProgram(vertex, SHADERS + "prefilter.fsh");
    }

    // ---- what glows, into the first level ----

    private static void setLightSources(boolean hand, Matrix4f view, Vec3 camera, float partialTick) {
        boolean blocks = !hand && EmitterVolume.bind(EMITTERS_UNIT);
        prefilter.set("u_Volume", blocks ? 1 : 0);
        prefilter.set("u_Emitters", EMITTERS_UNIT);
        if (blocks) {
            Vec3 corner = EmitterVolume.corner(camera);
            prefilter.set("u_VolumeSize", EmitterVolume.SX, EmitterVolume.SY, EmitterVolume.SZ);
            prefilter.set("u_CamInVolume", Mth.positiveModulo(camera.x, EmitterVolume.SX), Mth.positiveModulo(camera.y, EmitterVolume.SY),
                    Mth.positiveModulo(camera.z, EmitterVolume.SZ));
            prefilter.set("u_WindowMin", corner.x, corner.y, corner.z);
        }

        int moving = hand ? 0 : MovingLamps.bind(MOVING_UNIT, camera, partialTick, movingMatrices, movingBalls, movingSizes, movingPortals);
        prefilter.set("u_Moving", moving);
        prefilter.set("u_MovingEmitters", MOVING_UNIT);
        if (moving > 0) {
            prefilter.setMatrices("u_MovingFromRel", movingMatrices, moving);
            prefilter.setVectors("u_MovingBall", movingBalls, moving);
            prefilter.setVectors("u_MovingSize", movingSizes, moving);
            prefilter.setVectors("u_MovingPortal", movingPortals, moving);
        }

        prefilter.set("u_Masks", MASKS_UNIT);
        prefilter.set("u_Lamps", LAMPS_UNIT);
        prefilter.set("u_Flames", LivelyConfig.get().client.bloom_entities ? 0 : 1);
        LampMasks.bind(MASKS_UNIT, LAMPS_UNIT);
        prefilter.set("u_AnyDark", LampMasks.anyDark() ? 1 : 0);
        prefilter.set("u_Fog", fogStart, fogEnd);
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            shades[0] = level.getShade(Direction.DOWN, true);
            shades[1] = level.getShade(Direction.UP, true);
            shades[2] = level.getShade(Direction.NORTH, true);
            shades[3] = level.getShade(Direction.WEST, true);
            prefilter.setVectors("u_Shade", shades, 1);
        }
        lookAtLightmap();
        prefilter.setVectors("u_Shown", shown, 2);

        int items = (hand ? ItemGlows.HAND : ItemGlows.LEVEL).collect(view, itemBalls, itemCells, itemMatrices);
        prefilter.set("u_Items", items);
        if (items > 0) {
            prefilter.setVectors("u_ItemBall", itemBalls, items);
            prefilter.setVectors("u_ItemCell", itemCells, items);
            prefilter.setMatrices("u_ItemFromRel", itemMatrices, items);
        }

        int screens = hand ? 0 : ScreenGlows.collect(Minecraft.getInstance().level, camera, screenMins, screenMaxs);
        prefilter.set("u_Screens", screens);
        if (screens > 0) {
            prefilter.setVectors("u_ScreenMin", screenMins, screens);
            prefilter.setVectors("u_ScreenMax", screenMaxs, screens);
        }
    }

    /**
     * How bright a lamp of each strength is drawn by its own light alone: a redstone torch or a lit furnace is a dim thing, and a mod
     * may make the dark darker. A full block is lit by the light in front of it, a level less than it gives.
     */
    private static void lookAtLightmap() {
        shown[0] = 1f;
        NativeImage pixels = ((LightTextureAccessor) Minecraft.getInstance().gameRenderer.lightTexture()).livelylighting$pixels();
        for (int strength = 1; strength < shown.length; strength++) {
            int abgr = pixels.getPixelRGBA(2 * strength - 2, 0);
            shown[strength] = Math.max(Math.max(abgr & 0xFF, Math.max(abgr >> 8 & 0xFF, abgr >> 16 & 0xFF)) / 255f, LEAST_SHOWN);
        }
    }

    private static void setBlacklight(boolean hand, Vec3 camera) throws ReflectiveOperationException {
        float strength = hand ? 0f : Ultraviolet.strength();
        boolean blocks = strength > 0f && Ultraviolet.bind();
        int lights = strength > 0f ? Ultraviolet.lights(uvPositions, uvDirections, MOST_UV_LIGHTS) : 0;
        if (!hand) blacklightFound = blocks || lights > 0;
        prefilter.set("u_UvStrength", blocks || lights > 0 ? strength : 0f);
        prefilter.set("u_UvGain", BLACKLIGHT_GAIN);
        prefilter.set("u_UvField", blocks ? 1 : 0);
        // a sampler without a texture must not share its unit with one of another kind
        prefilter.set("u_UvFieldTex", blocks ? Ultraviolet.unit() : EMITTERS_UNIT);
        if (blocks) {
            BlockPos corner = Ultraviolet.corner();
            prefilter.set("u_UvFieldOrigin", corner.getX() - camera.x, corner.getY() - camera.y, corner.getZ() - camera.z);
            prefilter.set("u_UvFieldSize", (float) Ultraviolet.size());
        }
        prefilter.set("u_UvLights", lights);
        if (lights > 0) {
            prefilter.setVectors("u_UvPos", uvPositions, lights);
            prefilter.setVectors("u_UvDir", uvDirections, lights);
        }
    }

    private static void findGlow(boolean hand, RenderTarget picture, Depths depths, boolean shines, Matrix4f view, Matrix4f projection, Vec3 camera, long now) {
        prefilter.set("u_Size", picture.width, picture.height);
        prefilter.set("u_InvViewProj", new Matrix4f(projection).mul(view).invert());
        prefilter.set("u_Threshold", Mth.clamp((float) LivelyConfig.get().client.bloom_threshold, 0f, 1f));
        prefilter.set("u_Gain", LAMP_GAIN);
        prefilter.set("u_Debug", DEBUG);
        prefilter.set("u_ShineGain", shines ? SHINE_GAIN : 0f);
        setLastFrame(hand, view, projection, camera, now);

        prefilter.set("u_Color", COLOR_UNIT);
        prefilter.set("u_Depth", DEPTH_UNIT);
        prefilter.set("u_SolidDepth", SOLID_DEPTH_UNIT);
        prefilter.set("u_Shine", SHINE_UNIT);
        boolean portals = !hand && PortalDepth.any();
        prefilter.set("u_Portals", portals ? 1 : 0);
        // a sampler without a texture keeps to a unit that holds one of its kind
        prefilter.set("u_PortalDepth", portals ? PORTAL_DEPTH_UNIT : DEPTH_UNIT);
        if (portals) bind(PORTAL_DEPTH_UNIT, PortalDepth.texture());
        bind(SHINE_UNIT, shines ? Shine.mask() : 0);
        bind(SOLID_DEPTH_UNIT, depths.solid);
        bind(DEPTH_UNIT, depths.front);
        bind(COLOR_UNIT, picture.getColorTextureId());
        targets.first().draw();
        // before the levels below are added onto it
        if (!hand) targets.keepFirst();
    }

    private static void setLastFrame(boolean hand, Matrix4f view, Matrix4f projection, Vec3 camera, long now) {
        float seconds = (now - lastNanos) / 1.0e9f;
        Vec3 moved = camera.subtract(lastCamera);
        boolean smooth = !hand && LivelyConfig.get().client.bloom_smoothing && targets.hasLastFrame()
                && seconds > 0f && seconds < LONGEST_FRAME && moved.lengthSqr() <= TELEPORT_SQR;
        prefilter.set("u_Keep", smooth ? Math.min(MOST_KEPT, (float) Math.exp(-seconds / SMOOTH_SECONDS)) : 0f);
        prefilter.set("u_History", LAST_FRAME_UNIT);
        if (smooth) {
            bind(LAST_FRAME_UNIT, targets.lastFrameTexture());
            prefilter.set("u_PrevViewProj", lastViewProjection);
            prefilter.set("u_CamDelta", moved.x, moved.y, moved.z);
        }
        if (hand) return;
        lastViewProjection.set(projection).mul(view);
        lastCamera = camera;
        lastNanos = now;
    }

    // ---- the blur, and onto the picture ----

    private static void blurDown() {
        down.use();
        down.set("u_Tex", COLOR_UNIT);
        for (int i = 1; i < targets.count(); i++) {
            read(down, targets.level(i - 1));
            targets.level(i).draw();
        }
    }

    /** Each level is added to the one above. */
    private static void blurUp() {
        up.use();
        up.set("u_Tex", COLOR_UNIT);
        up.set("u_Soft", 0f);
        GL11C.glEnable(GL11C.GL_BLEND);
        GL14C.glBlendFuncSeparate(GL11C.GL_ONE, GL11C.GL_ONE, GL11C.GL_ZERO, GL11C.GL_ONE);
        for (int i = targets.count() - 2; i >= 0; i--) {
            read(up, targets.level(i + 1));
            // the widest levels count for more: the glow reaches past a lamp's edges instead of whitening the lamp
            up.set("u_Scale", 1f + 0.5f * Math.max(0, i - (targets.count() - 4)));
            targets.level(i).draw();
        }
    }

    /**
     * As a screen: what is bright already takes less, so a lamp keeps its texture.
     * The alpha is left alone, for Fabulous graphics compose by it.
     */
    private static void putOnto(RenderTarget picture, float daylightLeft) {
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, picture.frameBufferId);
        GL11C.glViewport(0, 0, picture.width, picture.height);
        GL11C.glColorMask(true, true, true, false);
        GL14C.glBlendFuncSeparate(GL11C.GL_ONE_MINUS_DST_COLOR, GL11C.GL_ONE, GL11C.GL_ZERO, GL11C.GL_ONE);
        read(up, targets.first());
        up.set("u_Soft", 1f);
        up.set("u_Scale", Mth.clamp((float) LivelyConfig.get().client.bloom_strength, 0f, 3f) * STRENGTH_UNIT * daylightLeft);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
    }

    private static void read(ShaderProgram program, GlowTargets.Target from) {
        bind(COLOR_UNIT, from.texture());
        program.set("u_Texel", 1f / from.width(), 1f / from.height());
    }

    private static void bind(int unit, int texture) {
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
    }

    // ---- for tests ----

    public static String stats() {
        String gpu = !GPU_TIME ? "" : String.format(Locale.ROOT, ", gpu %.3f ms a pass, the hand's %.3f, the depth's copy %.3f",
                levelTimer.averageMs(), handTimer.averageMs(), copyTimer.averageMs());
        String state = failed ? ", failed (see the log)" : shaderPack ? ", standing down for the shader pack" : "";
        return String.format(Locale.ROOT, "%d frames drawn, %.3f ms a frame submitting, daylight leaves %.2f, %s, %s, %d items, %d screens, %s, %s%s%s", frames, averageMs,
                daylightLeft(), EmitterVolume.stats(), MovingLamps.stats(), ItemGlows.LEVEL.count(), ScreenGlows.count(), Shine.stats(), LampMasks.stats(), gpu, state);
    }

    public static long frames() {
        return frames;
    }

    public static long handFrames() {
        return handFrames;
    }

    public static int blockLamps() {
        return EmitterVolume.emitters();
    }

    public static int movingLamps() {
        return MovingLamps.lamps();
    }

    public static int items() {
        return ItemGlows.LEVEL.count();
    }

    /** What daylight left of the glow in the last frame. */
    public static float daylightLeft() {
        return daylight.left();
    }
}
