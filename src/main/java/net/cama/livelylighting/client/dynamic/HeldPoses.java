package net.cama.livelylighting.client.dynamic;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.cama.livelylighting.LivelyLighting;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Where a held laser's beam starts (0.12.2): at the lens of the item as the game drew it, in the hand of whoever holds it. The
 * beam started at a fixed place ahead of, beside and below the eyes, which isn't where the item is drawn: in first person the hand
 * is drawn at a field of view of its own (70 degrees, the world at the player's, 90 in the pack), and it swings, sways and nods;
 * in third person the arm swings with the walk and points where an armor stand's pose has it.
 *
 * <p>Each held item of a body carrying a laser is caught as {@code ItemInHandRenderer.renderItem} draws it (one map lookup for
 * any other item): the model's transform for that hand, and the middle of the model's front (its least z, where the pack's laser
 * pointer and flashlight have their lens; -z is the way they point). In third person that is a place in the world, taken in the
 * frame it is drawn, so it carries every turn applied to the body (the arm's swing and pose, Better Combat, Physgun Unbound's turn,
 * a gravity frame, a ship's transform). In first person the hand is drawn after the world, in its own projection, so its place on
 * the screen is kept (the last frame's: it hardly moves from one frame to the next) and the beam starts at the point of the world
 * the camera sees there, at the hand's depth. A model without quads (Point Blank's guns, drawn by their own renderer) is not caught
 * and keeps the old place. {@code -Dlivelylighting.laserFromItem=false} puts every beam back at the old place.
 *
 * <p>An armor stand's beam also points the way its item does ({@link #axis}); a stand not drawn lately keeps the last drawn turn,
 * carried with its body's yaw or its ship, and one never drawn is worked out from its pose ({@link net.cama.livelylighting.source.ArmorStandAim}).
 */
@Mod.EventBusSubscriber(modid = LivelyLighting.MODID, value = Dist.CLIENT)
public final class HeldPoses {
    /** The switch, read once a frame (so a test can flip it while the game runs). */
    static volatile boolean ON = !"false".equalsIgnoreCase(System.getProperty("livelylighting.laserFromItem"));
    /**
     * A Point Blank gun's laser and light go along its barrel as drawn (0.12.4, {@link #gunAxis}); off
     * ({@code -Dlivelylighting.gunBeamAlongBarrel=false}, read once a frame) they point where the holder looks, as before.
     */
    static volatile boolean ALONG_BARREL = !"false".equalsIgnoreCase(System.getProperty("livelylighting.gunBeamAlongBarrel"));
    /** First-person catches older than this many frames are not used (the hand isn't drawn: F1, a gun's own renderer). */
    private static final int FIRST_PERSON_FRAMES = 4;
    /** Ticks a body stays wanted after its laser was last seen. */
    private static final int WANT_TICKS = 3;

    private HeldPoses() {}

    // ---- the frame: camera and matrices, taken at the first stage of the level's drawing ----
    private static long frame;
    private static long matricesFrame = -1;
    /** Counts every change a beam's start depends on: a new frame's matrices, a new catch. */
    private static long version;
    private static final Matrix4f INV_PROJECTION = new Matrix4f();
    private static final Matrix3f INV_VIEW = new Matrix3f();
    private static double camX, camY, camZ;
    private static boolean matricesReady;

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) frame++;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onStage(RenderLevelStageEvent event) {
        if (matricesFrame == frame) return;
        matricesFrame = frame;
        ON = !"false".equalsIgnoreCase(System.getProperty("livelylighting.laserFromItem"));
        ALONG_BARREL = !"false".equalsIgnoreCase(System.getProperty("livelylighting.gunBeamAlongBarrel"));
        new Matrix4f(event.getProjectionMatrix()).invert(INV_PROJECTION);
        // the level's pose stack at its first stage is the view's turn alone (the camera's pitch, yaw and any roll)
        new Matrix3f().set(event.getPoseStack().last().pose()).invert(INV_VIEW);
        Vec3 cam = event.getCamera().getPosition();
        camX = cam.x;
        camY = cam.y;
        camZ = cam.z;
        matricesReady = true;
        version++;
    }

    /** Changes whenever a beam's start may have moved (new matrices, a new catch). */
    static long version() {
        return version;
    }

    // ---- who carries a laser ----
    private static final Int2LongOpenHashMap WANTED = new Int2LongOpenHashMap();
    private static long lastPrune;

    /** Called each tick for a body that carries a laser (or a light on a Point Blank gun): its held items are caught while it is drawn. */
    public static void want(Entity holder) {
        long tick = holder.level().getGameTime();
        WANTED.put(holder.getId(), tick);
        if (tick - lastPrune > 200) {
            lastPrune = tick;
            WANTED.int2LongEntrySet().removeIf(e -> tick - e.getLongValue() > 200);
            CAUGHT.long2ObjectEntrySet().removeIf(e -> tick - e.getValue().tick > 200);
        }
    }

    private static boolean wanted(Entity entity) {
        long t = WANTED.getOrDefault(entity.getId(), Long.MIN_VALUE);
        return t != Long.MIN_VALUE && entity.level().getGameTime() - t <= WANT_TICKS;
    }

    // ---- the catches ----
    private static final class Caught {
        long frame;
        long tick;
        /** The lens and the way the item points, in the world (as drawn). */
        double tx, ty, tz, ax, ay, az;
        /** Where the body was drawn and its yaw then, to carry the catch along when it isn't drawn. */
        double bx, by, bz;
        float bodyYaw;
        /** For a body on a ship: the lens and the axis in the ship's own frame. */
        long shipId = Long.MIN_VALUE;
        double sx, sy, sz, sax, say, saz;
        /** Caught from a Point Blank gun's attachment (0.12.4): its axis is the barrel's, which the beam then follows. */
        boolean gun;
    }

    private static final class Screen {
        /** The frame it was caught in; never caught: far enough back that {@code frame - this} can't overflow. */
        long frame = -1_000_000L;
        float x, y, depth;
        /**
         * A Point Blank gun's (0.12.4): the lens and a point a model unit further along the barrel, on the screen with their depth
         * (normalised device coordinates of the hand's projection), from which the barrel's way is worked out in the world's view.
         */
        boolean gun, axis;
        float z, ax, ay, az;
    }

    private static final Long2ObjectOpenHashMap<Caught> CAUGHT = new Long2ObjectOpenHashMap<>();
    /** The local player's first-person hands: [0] right, [1] left. */
    private static final Screen[] FIRST = {new Screen(), new Screen()};

    private static long key(Entity holder, int side) {
        return ((long) holder.getId() << 2) | (side + 1);
    }

    /** From {@code ItemInHandRenderer.renderItem}'s head (render thread): an item about to be drawn in a hand. */
    public static void capture(LivingEntity entity, ItemStack stack, ItemDisplayContext ctx, boolean leftHand, PoseStack poseStack) {
        if (!ON || entity == null || stack.isEmpty() || !wanted(entity)) return;
        // Point Blank draws its guns with its own animated renderer: the vanilla hand pose isn't where the gun is; its attachment
        // is caught where that renderer draws it (0.12.3, compat.pointblank.GunPoses)
        if (net.cama.livelylighting.compat.pointblank.PointBlankGuns.isGun(stack)) return;
        boolean first = ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        if (!first && ctx != ItemDisplayContext.THIRD_PERSON_RIGHT_HAND && ctx != ItemDisplayContext.THIRD_PERSON_LEFT_HAND) return;
        Minecraft mc = Minecraft.getInstance();
        BakedModel model = mc.getItemRenderer().getModel(stack, entity.level(), entity, entity.getId() + ctx.ordinal());
        if (model == null || model.isCustomRenderer() || box(model) == null) return;
        poseStack.pushPose();
        try {
            // as ItemRenderer.render places the model: the context's display transform, then the model's corner to the middle
            BakedModel shown = model.applyTransform(ctx, poseStack, leftHand);
            float[] box = box(shown == null ? model : shown);
            if (box == null) return;
            poseStack.translate(-0.5f, -0.5f, -0.5f);
            store(entity, ctx, poseStack.last().pose(), (box[0] + box[3]) * 0.5f, (box[1] + box[4]) * 0.5f, box[2]);
        } finally {
            poseStack.popPose();
        }
    }

    /**
     * Keeps a lens as drawn (0.12.3: also from a Point Blank gun's attachment, compat.pointblank.GunPoses): the point
     * {@code (lx, ly, lz)} of a model drawn with {@code pose} in the hand of {@code ctx}, which points along the model's -z. The
     * render thread only, while the item is drawn. Nothing for a body that carries no laser or light ({@link #want}).
     */
    public static void store(LivingEntity entity, ItemDisplayContext ctx, Matrix4f m, float lx, float ly, float lz) {
        store(entity, ctx, m, lx, ly, lz, false);
    }

    /**
     * As {@link #store(LivingEntity, ItemDisplayContext, Matrix4f, float, float, float)}; {@code gun}: caught from a Point Blank
     * gun's attachment (0.12.4), whose -z is the barrel's way: the beam then goes along it ({@link #gunAxis}).
     */
    public static void store(LivingEntity entity, ItemDisplayContext ctx, Matrix4f m, float lx, float ly, float lz, boolean gun) {
        if (!ON || entity == null || !wanted(entity)) return;
        boolean first = ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        if (!first && ctx != ItemDisplayContext.THIRD_PERSON_RIGHT_HAND && ctx != ItemDisplayContext.THIRD_PERSON_LEFT_HAND) return;
        int side = (ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND) ? 1 : -1;
        // the place in the eye's space as the shader takes it: the model-view matrix times the pose (0.12.3); the model-view is the
        // identity where the game draws held items itself, and a renderer of its own (Point Blank's) may draw with one
        Matrix4f eye = MV.set(RenderSystem.getModelViewMatrix()).mul(m);
        Vector4f tip = eye.transform(TIP.set(lx, ly, lz, 1f));
        if (first) {
            Vector4f clip = RenderSystem.getProjectionMatrix().transform(CLIP.set(tip));
            if (clip.w <= 1.0e-6f || tip.z >= -1.0e-3f) return;
            Screen s = FIRST[side > 0 ? 0 : 1];
            s.x = clip.x / clip.w;
            s.y = clip.y / clip.w;
            // only the place on the screen is seen: Point Blank draws a gun far out and large at the hand's field of view (its
            // attachment 3.3 blocks deep), so the beam starts on the ray to that place at most a block from the eyes (0.12.3);
            // the game's own held items are drawn nearer and keep their depth
            s.depth = Math.min(-tip.z, FIRST_PERSON_DEPTH);
            s.z = clip.z / clip.w;
            s.gun = gun;
            s.axis = false;
            if (gun) {
                // a model unit further along the barrel, through the same hand projection: the barrel's way is worked out from the
                // two places in this frame's view of the world, so the beam lines up with the barrel on the screen (0.12.4)
                Vector4f along = eye.transform(TIP2.set(lx, ly, lz - 1f, 1f));
                Vector4f clip2 = RenderSystem.getProjectionMatrix().transform(CLIP2.set(along));
                if (clip2.w > 1.0e-6f && along.z < -1.0e-3f) {
                    s.ax = clip2.x / clip2.w;
                    s.ay = clip2.y / clip2.w;
                    s.az = clip2.z / clip2.w;
                    s.axis = true;
                }
            }
            s.frame = frame;
            version++;
            return;
        }
        if (!matricesReady || matricesFrame != frame) return;
        Vector3f t = INV_VIEW.transform(T.set(tip.x, tip.y, tip.z));
        float pt0 = Minecraft.getInstance().getFrameTime();
        double ex = Mth.lerp(pt0, entity.xOld, entity.getX()) - camX - t.x;
        double ey = Mth.lerp(pt0, entity.yOld, entity.getY()) + entity.getEyeHeight() - camY - t.y;
        double ez = Mth.lerp(pt0, entity.zOld, entity.getZ()) - camZ - t.z;
        if (ex * ex + ey * ey + ez * ez > MAX_REACH * MAX_REACH) return;
        Vector3f a = INV_VIEW.transform(eye.transformDirection(A.set(0f, 0f, -1f)));
        float al = a.length();
        if (al < 1.0e-6f) return;
        a.div(al);
        long k = key(entity, side);
        Caught c = CAUGHT.get(k);
        if (c == null) CAUGHT.put(k, c = new Caught());
        c.frame = frame;
        c.tick = entity.level().getGameTime();
        c.tx = camX + t.x;
        c.ty = camY + t.y;
        c.tz = camZ + t.z;
        c.ax = a.x;
        c.ay = a.y;
        c.az = a.z;
        float pt = Minecraft.getInstance().getFrameTime();
        c.bx = Mth.lerp(pt, entity.xOld, entity.getX());
        c.by = Mth.lerp(pt, entity.yOld, entity.getY());
        c.bz = Mth.lerp(pt, entity.zOld, entity.getZ());
        c.bodyYaw = Mth.rotLerp(pt, entity.yBodyRotO, entity.yBodyRot);
        c.shipId = Long.MIN_VALUE;
        c.gun = gun;
        ShipRef ship = Ships.available() ? Ships.managing(entity) : null;
        if (ship != null) {
            Matrix4d toShip = ship.worldToShip(ShipRef.Pose.RENDER);
            if (toShip != null) {
                Vector3d sp = toShip.transformPosition(new Vector3d(c.tx, c.ty, c.tz));
                Vector3d sa = toShip.transformDirection(new Vector3d(c.ax, c.ay, c.az)).normalize();
                c.shipId = ship.id();
                c.sx = sp.x;
                c.sy = sp.y;
                c.sz = sp.z;
                c.sax = sa.x;
                c.say = sa.y;
                c.saz = sa.z;
            }
        }
        version++;
    }

    /** Scratch vectors for {@link #store} (the render thread only): nothing allocated per catch. */
    private static final Vector4f TIP = new Vector4f(), CLIP = new Vector4f(), TIP2 = new Vector4f(), CLIP2 = new Vector4f();
    private static final Matrix4f MV = new Matrix4f();
    /** How far from the eyes a held item's lens can be drawn in third person (blocks); a catch further off is refused. */
    private static final float MAX_REACH = 3f;
    /** The furthest a first-person lens is put from the eyes along its ray on the screen (blocks). */
    private static final float FIRST_PERSON_DEPTH = 1f;
    private static final Vector3f T = new Vector3f(), A = new Vector3f();

    /** Whether the body's held item on this side was caught lately (this frame in third person, the last few in first). */
    static boolean caught(Entity holder, int side) {
        if (!ON || holder == null || side == 0) return false;
        Minecraft mc = Minecraft.getInstance();
        if (holder == mc.player && mc.getCameraEntity() == holder && !mc.gameRenderer.getMainCamera().isDetached()) {
            Screen s = FIRST[side > 0 ? 0 : 1];
            return matricesReady && s.frame >= 0 && frame - s.frame <= FIRST_PERSON_FRAMES;
        }
        return CAUGHT.containsKey(key(holder, side));
    }

    /** Whether a body is wanted: carries a laser, or a light on a Point Blank gun (compat.pointblank.GunPoses asks). */
    public static boolean isWanted(Entity entity) {
        return entity != null && wanted(entity);
    }

    /** Whether any body is wanted at all: the gun hook's first, cheapest question. */
    public static boolean anyWanted() {
        return !WANTED.isEmpty();
    }

    /**
     * Where a beam held by {@code holder} on this side starts at this moment of the frame, null where nothing is caught (the old
     * place applies). The local player in first person: the point of the world behind the hand's lens on the screen.
     */
    @Nullable
    static Vec3 origin(Entity holder, int side, float pt) {
        if (!ON || holder == null || side == 0) return null;
        Minecraft mc = Minecraft.getInstance();
        if (holder == mc.player && mc.getCameraEntity() == holder && !mc.gameRenderer.getMainCamera().isDetached()) {
            Screen s = FIRST[side > 0 ? 0 : 1];
            if (!matricesReady || s.frame < 0 || frame - s.frame > FIRST_PERSON_FRAMES) return null;
            return unproject(s.x, s.y, s.depth);
        }
        Caught c = CAUGHT.get(key(holder, side));
        if (c == null) return null;
        if (c.frame == frame) return new Vec3(c.tx, c.ty, c.tz);
        if (c.shipId != Long.MIN_VALUE) {
            ShipRef ship = Ships.available() ? Ships.managing(holder) : null;
            if (ship == null || ship.id() != c.shipId) return null;
            return ship.toWorld(new Vec3(c.sx, c.sy, c.sz), pt >= 1.0f ? ShipRef.Pose.TICK : ShipRef.Pose.RENDER);
        }
        // not drawn this frame: carried with the body's place and yaw since it was
        return carried(holder, c, pt, c.tx - c.bx, c.ty - c.by, c.tz - c.bz, true);
    }

    /**
     * The way a held item points as drawn ({@code holder}'s side), carried with the body since; null when it was never drawn (or
     * not in the last ten seconds of the body carrying it).
     */
    @Nullable
    static Vec3 axis(Entity holder, int side, float pt) {
        if (!ON || holder == null || side == 0) return null;
        Caught c = CAUGHT.get(key(holder, side));
        if (c == null) return null;
        if (c.frame == frame) return new Vec3(c.ax, c.ay, c.az);
        if (c.shipId != Long.MIN_VALUE) {
            ShipRef ship = Ships.available() ? Ships.managing(holder) : null;
            if (ship == null || ship.id() != c.shipId) return null;
            return ship.dirToWorld(new Vec3(c.sax, c.say, c.saz));
        }
        return carried(holder, c, pt, c.ax, c.ay, c.az, false);
    }

    /**
     * The way a Point Blank gun's barrel points as it is drawn (0.12.4): the beam of its laser and the light of its flashlight go
     * along it, swaying, bobbing, recoiling and sprinting with the gun as the viewer sees it, from wherever the attachment is drawn
     * ({@link #origin}). The local player's own gun in first person: the lens and a point further along the barrel, caught on the
     * screen through the hand's own projection (Point Blank draws it large, deep and at a field of view of its own), put into this
     * frame's view of the world with the world's projection (as Point Blank places its own muzzle flashes), so the beam lines up
     * with the barrel on the screen. Any body in third person: the attachment's axis as drawn in the world. Null where no gun
     * attachment was caught lately (the beam then points where its holder looks) or with {@code -Dlivelylighting.gunBeamAlongBarrel=false}.
     */
    @Nullable
    public static Vec3 gunAxis(Entity holder, int side, float pt) {
        if (!ON || !ALONG_BARREL || holder == null || side == 0) return null;
        Minecraft mc = Minecraft.getInstance();
        if (holder == mc.player && mc.getCameraEntity() == holder && !mc.gameRenderer.getMainCamera().isDetached()) {
            Screen s = FIRST[side > 0 ? 0 : 1];
            if (!matricesReady || !s.gun || !s.axis || s.frame < 0 || frame - s.frame > FIRST_PERSON_FRAMES) return null;
            Vector3f a = eyePoint(s.x, s.y, s.z, P1), b = eyePoint(s.ax, s.ay, s.az, P2);
            if (a == null || b == null) return null;
            Vector3f d = INV_VIEW.transform(b.sub(a));
            float l = d.length();
            return l < 1.0e-6f ? null : new Vec3(d.x / l, d.y / l, d.z / l);
        }
        Caught c = CAUGHT.get(key(holder, side));
        if (c == null || !c.gun) return null;
        Vec3 barrel = axis(holder, side, pt);
        if (barrel == null || !(holder instanceof LivingEntity body)) return barrel;
        // Point Blank turns a gun to its holder's aim through its own state for that player (Player Animator's third-person
        // poses); a body it never poses holds the gun hanging from the arm (a Camafy NPC, shown to clients as a player: its
        // barrel pointed at its feet, 80 degrees off its look in pb_gun_sway). In third person the barrel's way is taken within
        // 40 degrees of the holder's look (Point Blank's sprint pose is 29 off), the look past 60, blended between
        Vec3 look = body.getViewVector(pt);
        double cos = barrel.dot(look);
        if (cos >= COS_BARREL_FULL) return barrel;
        if (cos <= COS_BARREL_NONE) return null;
        double t = (cos - COS_BARREL_NONE) / (COS_BARREL_FULL - COS_BARREL_NONE);
        t = t * t * (3.0 - 2.0 * t);
        Vec3 mixed = look.scale(1.0 - t).add(barrel.scale(t));
        double l = mixed.length();
        return l < 1.0e-6 ? null : mixed.scale(1.0 / l);
    }

    /** Within this angle of its holder's look a third-person barrel is followed whole (cos 40 degrees), past the next not at all (60). */
    private static final double COS_BARREL_FULL = Math.cos(Math.toRadians(40.0)), COS_BARREL_NONE = Math.cos(Math.toRadians(60.0));

    /** Scratch for {@link #gunAxis} (the render thread). */
    private static final Vector3f P1 = new Vector3f(), P2 = new Vector3f();
    private static final Vector4f NDC = new Vector4f();

    /** A place of the screen with its depth (normalised device coordinates) in the view's space of this frame, or null. */
    @Nullable
    private static Vector3f eyePoint(float nx, float ny, float nz, Vector3f out) {
        Vector4f v = INV_PROJECTION.transform(NDC.set(nx, ny, nz, 1f));
        if (Math.abs(v.w) < 1.0e-9f) return null;
        return out.set(v.x / v.w, v.y / v.w, v.z / v.w);
    }

    /**
     * An armor stand's beam direction: as its item was last drawn, else worked out from its pose (a helmet's along its head), turned
     * by its ship.
     */
    static Vec3 standAxis(net.minecraft.world.entity.decoration.ArmorStand stand, int side, float pt, @Nullable ShipRef ship) {
        Vec3 drawn = axis(stand, side, pt);
        if (drawn != null) return drawn;
        Vec3 d = side == 0 ? net.cama.livelylighting.source.ArmorStandAim.headDirection(stand, pt)
                : net.cama.livelylighting.source.ArmorStandAim.direction(stand, side > 0, pt);
        if (ship == null) return d;
        Vec3 w = ship.dirToWorld(d);
        return w == null ? d : w;
    }

    /** Where an armor stand's beam starts: its item's lens as last drawn, else worked out from its pose; a helmet's at the eyes. */
    static Vec3 standLens(net.minecraft.world.entity.decoration.ArmorStand stand, int side, float pt, @Nullable ShipRef ship, DynamicLight.Mover body) {
        if (side == 0) return body.at(pt);
        Vec3 drawn = origin(stand, side, pt);
        if (drawn != null) return drawn;
        Vec3 p = net.cama.livelylighting.source.ArmorStandAim.hand(stand, side > 0, pt);
        if (ship == null) return p;
        Vec3 w = ship.toWorld(p, pt >= 1.0f ? ShipRef.Pose.TICK : ShipRef.Pose.RENDER);
        return w == null ? p : w;
    }

    /** A caught offset or direction turned by the body's yaw since the catch, and (an offset) put at the body's place now. */
    private static Vec3 carried(Entity holder, Caught c, float pt, double x, double y, double z, boolean offset) {
        float yaw = holder instanceof LivingEntity living
                ? (pt >= 1.0f ? living.yBodyRot : Mth.rotLerp(pt, living.yBodyRotO, living.yBodyRot)) : c.bodyYaw;
        double turn = Math.toRadians(-(yaw - c.bodyYaw));
        if (Math.abs(turn) > 1.0e-6) {
            double cos = Math.cos(turn), sin = Math.sin(turn);
            double nx = x * cos + z * sin, nz = -x * sin + z * cos;
            x = nx;
            z = nz;
        }
        if (!offset) return new Vec3(x, y, z);
        double bx = pt >= 1.0f ? holder.getX() : Mth.lerp(pt, holder.xOld, holder.getX());
        double by = pt >= 1.0f ? holder.getY() : Mth.lerp(pt, holder.yOld, holder.getY());
        double bz = pt >= 1.0f ? holder.getZ() : Mth.lerp(pt, holder.zOld, holder.getZ());
        return new Vec3(bx + x, by + y, bz + z);
    }

    /** The world point the camera sees at a place of the screen, {@code depth} blocks ahead of it (this frame's matrices). */
    @Nullable
    private static Vec3 unproject(float nx, float ny, float depth) {
        Vector4f a = INV_PROJECTION.transform(new Vector4f(nx, ny, -1f, 1f));
        Vector4f b = INV_PROJECTION.transform(new Vector4f(nx, ny, 0f, 1f));
        if (Math.abs(a.w) < 1.0e-9f || Math.abs(b.w) < 1.0e-9f) return null;
        a.div(a.w);
        b.div(b.w);
        float dz = b.z - a.z;
        if (Math.abs(dz) < 1.0e-9f) return null;
        float t = (-depth - a.z) / dz;
        Vector3f v = INV_VIEW.transform(new Vector3f(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, -depth));
        return new Vec3(camX + v.x, camY + v.y, camZ + v.z);
    }

    // ---- the models' fronts ----
    private static final Map<BakedModel, float[]> BOXES = new WeakHashMap<>();
    private static final float[] NONE = new float[0];
    private static final Direction[] FACES = {null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    /** The box round a model's quads (min x y z, max x y z, model units of a block), null for a model without quads. */
    @Nullable
    private static float[] box(BakedModel model) {
        float[] b = BOXES.get(model);
        if (b == null) {
            float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
            boolean any = false;
            try {
                RandomSource random = RandomSource.create(42L);
                for (Direction face : FACES) {
                    for (BakedQuad quad : model.getQuads(null, face, random)) {
                        int[] v = quad.getVertices();
                        int stride = v.length / 4;
                        if (stride < 3) continue;
                        for (int i = 0; i < 4; i++) {
                            float x = Float.intBitsToFloat(v[i * stride]), y = Float.intBitsToFloat(v[i * stride + 1]), z = Float.intBitsToFloat(v[i * stride + 2]);
                            minX = Math.min(minX, x);
                            minY = Math.min(minY, y);
                            minZ = Math.min(minZ, z);
                            maxX = Math.max(maxX, x);
                            maxY = Math.max(maxY, y);
                            maxZ = Math.max(maxZ, z);
                            any = true;
                        }
                    }
                }
            } catch (RuntimeException e) {
                any = false;
            }
            b = any ? new float[]{minX, minY, minZ, maxX, maxY, maxZ} : NONE;
            BOXES.put(model, b);
        }
        return b.length == 0 ? null : b;
    }
}
