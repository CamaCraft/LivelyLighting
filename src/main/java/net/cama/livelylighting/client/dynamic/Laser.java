package net.cama.livelylighting.client.dynamic;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * A laser (0.12.0, a definition with {@code "shape": "laser"}): a thin beam from its holder's hand along where it points, to
 * the first block or body in the way, and a small light where it lands ({@code client.laser_spot_reach}). The beam lights
 * nothing along its way, so a laser costs one small point light however long it is. Where it lands is traced once a frame
 * with the game's own ray (the crosshair's, so Valkyrien Skies' ships stop it too), blocks to the definition's range and
 * bodies within 32 blocks; the client never loads a chunk for it.
 *
 * <p>The beam ({@code client.laser_beams}) is drawn after the translucent blocks: a hot core and a soft glow, added to what
 * is behind them without touching the framebuffer's alpha (Fabulous graphics composites by it), a few pixels wide however
 * near or far it is. A bright spot marks where it lands.
 */
public final class Laser {
    /** How far along the beam a body stops it, blocks (a block stops it at any length). */
    private static final double BODY_REACH = 32.0;
    /** Beams that pass no closer than this to the camera are not drawn (their light still is). */
    private static final double MAX_DRAW_DISTANCE = 192.0;
    /** The colour of a laser whose definition and item give none. */
    private static final int DEFAULT_RGB = 0xFF2A1E;
    private static final Vec3 UP = new Vec3(0, 1, 0);

    private final Entity holder;
    private final DynamicLight.Mover eye;
    private final DynamicLight.Mover direction;
    private final double range;
    /** 1 held in the right hand, -1 the left, 0 from the eyes (a helmet) or a frame. */
    private final int side;
    /** Whether the beam shows: off while the light fades out after the laser was switched off. */
    final boolean on;
    final int rgb;

    private long tracedTick = Long.MIN_VALUE;
    private float tracedPt = Float.NaN;
    private Vec3 from = Vec3.ZERO;
    private Vec3 to = Vec3.ZERO;
    private boolean landed;

    Laser(Entity holder, DynamicLight.Mover eye, DynamicLight.Mover direction, double range, int side, boolean on, int rgb) {
        this.holder = holder;
        this.eye = eye;
        this.direction = direction;
        this.range = Math.max(1.0, range);
        this.side = side;
        this.on = on;
        this.rgb = rgb;
    }

    /** Where the light of the landing spot sits: a little short of what the beam landed on, or the beam's end in the open. */
    Vec3 spot(float pt) {
        trace(pt);
        if (!landed) return to;
        Vec3 d = to.subtract(from);
        double len = d.length();
        return len < 1.0e-6 ? to : to.subtract(d.scale(Math.min(0.3, len * 0.5) / len));
    }

    /** Traces the beam at this moment of the frame, once: the light and the drawing ask for the same moment. */
    private void trace(float pt) {
        Level level = holder.level();
        long tick = level.getGameTime();
        if (tick == tracedTick && pt == tracedPt) return;
        tracedTick = tick;
        tracedPt = pt;
        Vec3 e = eye.at(pt);
        Vec3 d = direction.at(pt);
        if (d == null || d.lengthSqr() < 1.0e-8) d = holder.getLookAngle();
        d = d.normalize();
        Vec3 end = e.add(d.scale(range));
        // aimed from the eye, as the crosshair is; blocks without a shape (grass, flowers) and liquids let it through
        BlockHitResult block = level.clip(new ClipContext(e, end, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, holder));
        boolean hit = block.getType() != HitResult.Type.MISS;
        Vec3 stop = hit ? block.getLocation() : end;
        double bodyReach = Math.min(e.distanceTo(stop), BODY_REACH);
        if (bodyReach > 0.25) {
            Vec3 bodyEnd = e.add(d.scale(bodyReach));
            EntityHitResult body = ProjectileUtil.getEntityHitResult(holder, e, bodyEnd, new AABB(e, bodyEnd).inflate(1.0),
                    Laser::stops, bodyReach * bodyReach);
            if (body != null) {
                stop = body.getLocation();
                hit = true;
            }
        }
        from = origin(e, d);
        to = stop;
        landed = hit;
    }

    private static boolean stops(Entity entity) {
        return !entity.isSpectator() && entity.isPickable();
    }

    /** Where the beam is drawn from: the holding hand, a little ahead and below the eyes; a frame's own place. */
    private Vec3 origin(Vec3 e, Vec3 d) {
        if (!(holder instanceof LivingEntity)) return e;
        if (side == 0) return e.add(d.scale(0.3));
        Vec3 right = d.cross(UP);
        right = right.lengthSqr() < 1.0e-4 ? new Vec3(1, 0, 0) : right.normalize();
        Vec3 up = right.cross(d);
        return e.add(d.scale(0.45)).add(right.scale(0.3 * side)).add(up.scale(-0.25));
    }

    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (!ClientLights.drawing()) return;
        List<DynamicLight> lights = ClientLights.lights();
        if (lights.isEmpty()) return;
        LivelyConfig config = LivelyConfig.get();
        boolean beams = config.client.laser_beams;
        float opacity = (float) Math.max(0.0, Math.min(1.0, config.client.laser_beam_opacity));
        Vec3 cam = event.getCamera().getPosition();
        Vector3f leftF = event.getCamera().getLeftVector(), upF = event.getCamera().getUpVector();
        Vec3 left = new Vec3(leftF.x(), leftF.y(), leftF.z()), up = new Vec3(upF.x(), upF.y(), upF.z());
        float pt = event.getPartialTick();
        Matrix4f pose = event.getPoseStack().last().pose();
        BufferBuilder buf = null;
        for (DynamicLight light : lights) {
            Laser laser = light.laser;
            if (laser == null || !laser.on || light.level <= 0f) continue;
            // a beam that absorbs shows no light in the air, and nothing adds a dark spot
            if (LightData.isAbsorber(laser.rgb)) continue;
            laser.trace(pt);
            Vec3 a = laser.from.subtract(cam), b = laser.to.subtract(cam);
            Vec3 axis = b.subtract(a);
            double len = axis.length();
            if (len < 1.0e-3) continue;
            Vec3 dir = axis.scale(1.0 / len);
            double t = Math.max(0.0, Math.min(len, -a.dot(dir)));
            if (a.add(dir.scale(t)).lengthSqr() > MAX_DRAW_DISTANCE * MAX_DRAW_DISTANCE) continue;
            if (buf == null) {
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
                RenderSystem.enableBlend();
                // added to the colour, the framebuffer's alpha left as it is
                RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE,
                        GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
                RenderSystem.disableCull();
                RenderSystem.depthMask(false);
                RenderSystem.enableDepthTest();
                buf = Tesselator.getInstance().getBuilder();
                buf.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            }
            boolean blacklight = laser.rgb == LightData.BLACKLIGHT;
            int shown = laser.rgb < 0 ? DEFAULT_RGB : LightData.shown(laser.rgb);
            float r = ((shown >> 16) & 0xFF) / 255f, g = ((shown >> 8) & 0xFF) / 255f, bl = (shown & 0xFF) / 255f;
            // ultraviolet is hardly seen in the air
            float strength = Math.min(1f, light.level / 10f) * (blacklight ? 0.4f : 1f);
            if (beams) beam(buf, pose, a, b, dir, r, g, bl, opacity * strength);
            if (laser.landed) spotMark(buf, pose, b, left, up, r, g, bl, strength);
        }
        if (buf != null) {
            BufferUploader.drawWithShader(buf.end());
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    /** The beam from {@code a} to {@code b} (camera-relative): a soft glow, then a hot core a little whiter than the light. */
    private static void beam(BufferBuilder buf, Matrix4f pose, Vec3 a, Vec3 b, Vec3 dir, float r, float g, float bl, float alpha) {
        Vec3 sa = across(dir, a), sb = across(dir, b);
        if (sa == null || sb == null) return;
        double wa = width(a), wb = width(b);
        band(buf, pose, a, b, sa.scale(wa * 3.0), sb.scale(wb * 3.0), r, g, bl, alpha * 0.3f);
        band(buf, pose, a, b, sa.scale(wa), sb.scale(wb), r + (1f - r) * 0.5f, g + (1f - g) * 0.5f, bl + (1f - bl) * 0.5f, alpha);
    }

    /** A band from the line out to the offsets on either side: {@code alpha} along the line, nothing at its edges. */
    private static void band(BufferBuilder buf, Matrix4f pose, Vec3 a, Vec3 b, Vec3 oa, Vec3 ob, float r, float g, float bl, float alpha) {
        for (int s = -1; s <= 1; s += 2) {
            Vec3 ea = a.add(oa.scale(s)), eb = b.add(ob.scale(s));
            vertex(buf, pose, a, r, g, bl, alpha);
            vertex(buf, pose, ea, r, g, bl, 0f);
            vertex(buf, pose, eb, r, g, bl, 0f);
            vertex(buf, pose, a, r, g, bl, alpha);
            vertex(buf, pose, eb, r, g, bl, 0f);
            vertex(buf, pose, b, r, g, bl, alpha);
        }
    }

    /** The bright spot where the beam lands: a glow and a white-hot centre facing the camera, a touch in front of the surface. */
    private static void spotMark(BufferBuilder buf, Matrix4f pose, Vec3 p, Vec3 left, Vec3 up, float r, float g, float bl, float alpha) {
        double dist = p.length();
        if (dist < 0.1) return;
        Vec3 c = p.scale(Math.max(0.0, dist - 0.08) / dist);
        double radius = Math.max(0.04, dist * 0.0035);
        disc(buf, pose, c, left, up, radius * 3.0, r, g, bl, alpha * 0.45f);
        disc(buf, pose, c, left, up, radius, r + (1f - r) * 0.6f, g + (1f - g) * 0.6f, bl + (1f - bl) * 0.6f, alpha);
    }

    private static void disc(BufferBuilder buf, Matrix4f pose, Vec3 c, Vec3 left, Vec3 up, double radius, float r, float g, float bl, float alpha) {
        final int n = 10;
        for (int i = 0; i < n; i++) {
            double a0 = 2 * Math.PI * i / n, a1 = 2 * Math.PI * (i + 1) / n;
            Vec3 p0 = c.add(left.scale(Math.cos(a0) * radius)).add(up.scale(Math.sin(a0) * radius));
            Vec3 p1 = c.add(left.scale(Math.cos(a1) * radius)).add(up.scale(Math.sin(a1) * radius));
            vertex(buf, pose, c, r, g, bl, alpha);
            vertex(buf, pose, p0, r, g, bl, 0f);
            vertex(buf, pose, p1, r, g, bl, 0f);
        }
    }

    /** The unit vector across the beam at a camera-relative point, as seen from the camera; null looking straight along it. */
    private static Vec3 across(Vec3 dir, Vec3 p) {
        Vec3 s = dir.cross(p);
        double l = s.length();
        return l < 1.0e-6 ? null : s.scale(1.0 / l);
    }

    /**
     * The beam's half width at a camera-relative point: about the same few pixels wherever it is (an angle, not a size), a
     * touch more up close so the hand's end has some body; a fixed size flared into a cone at the hand.
     */
    private static double width(Vec3 p) {
        return 0.0015 + p.length() * 0.0011;
    }

    private static void vertex(BufferBuilder buf, Matrix4f pose, Vec3 p, float r, float g, float b, float a) {
        buf.vertex(pose, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).endVertex();
    }
}
