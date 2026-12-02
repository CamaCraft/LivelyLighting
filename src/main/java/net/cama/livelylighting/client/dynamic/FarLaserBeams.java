package net.cama.livelylighting.client.dynamic;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.LivelyLighting;
import net.cama.livelylighting.source.FarLasers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The lasers the server tells of whose holders this client can't see (0.12.2, {@link FarLasers}): each kept by its holder's id
 * until the server says it is gone (or nothing is heard of it for 30 seconds), drawn by {@link Laser#render} unless this
 * client draws that holder's laser itself. Between two messages the beam's start and direction move evenly over the server's
 * interval, a step behind, so a sweep far off is smooth. Each tick a {@link Laser} is made for each, traced when drawn; the
 * game's ray over what this client holds of the beam, Distant Horizons' over the rest. {@code client.far_laser_beams}.
 */
@Mod.EventBusSubscriber(modid = LivelyLighting.MODID, value = Dist.CLIENT)
public final class FarLaserBeams {
    private static final int FORGET_TICKS = 600;

    private static final class Far {
        Vec3 eye0, eye1, dir0, dir1;
        int rgb;
        float range;
        int level;
        int interval = 5;
        /** This client's tick when the last message came, and the last tick it was heard of at all. */
        long at, heard;
    }

    private static final Int2ObjectOpenHashMap<Far> FAR = new Int2ObjectOpenHashMap<>();
    private static volatile List<Laser> lasers = Collections.emptyList();
    private static final Map<Laser, Float> STRENGTH = new IdentityHashMap<>();
    private static long ticks;
    /** For tests: messages and lasers heard. */
    public static long heardMessages, heardLasers;

    private FarLaserBeams() {
    }

    /** A message from the server (the client thread). */
    public static void receive(FarLasers.Batch msg) {
        heardMessages++;
        for (int id : msg.gone()) FAR.remove(id);
        for (FarLasers.Entry e : msg.entries()) {
            if (!Double.isFinite(e.x() + e.y() + e.z()) || !Float.isFinite(e.dx() + e.dy() + e.dz())) continue;
            Vec3 eye = new Vec3(e.x(), e.y(), e.z());
            Vec3 dir = new Vec3(e.dx(), e.dy(), e.dz());
            if (dir.lengthSqr() < 1.0e-8) continue;
            dir = dir.normalize();
            heardLasers++;
            Far far = FAR.get(e.holder());
            if (far == null) {
                FAR.put(e.holder(), far = new Far());
                far.eye0 = eye;
                far.dir0 = dir;
            } else {
                // from where it is drawn now, so a message that comes early or late never makes it jump
                float k = progress(far, 0f);
                far.eye0 = far.eye0.lerp(far.eye1, k);
                far.dir0 = slerp(far.dir0, far.dir1, k);
            }
            far.eye1 = eye;
            far.dir1 = dir;
            far.rgb = e.rgb();
            far.range = Math.max(1f, Math.min(4096f, e.range()));
            far.level = Math.max(1, Math.min(15, e.level()));
            far.interval = Math.max(1, Math.min(40, msg.interval()));
            far.at = ticks;
            far.heard = ticks;
        }
    }

    /** The lasers to draw this frame (made at the last tick). */
    static List<Laser> lasers() {
        return lasers;
    }

    /** How bright a far laser is drawn, 0 to 1. */
    static float strength(Laser laser) {
        Float s = STRENGTH.get(laser);
        return s == null ? 0.8f : s;
    }

    /** For tests: the holder ids this client keeps far lasers of. */
    public static int[] holders() {
        return FAR.keySet().toIntArray();
    }

    /** For tests: the far laser of a holder this tick, or null. */
    public static Laser laserOf(int holder) {
        for (Laser l : lasers) if (l.holderId() == holder) return l;
        return null;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ticks++;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || FAR.isEmpty() || !LivelyConfig.get().client.far_laser_beams) {
            if (!lasers.isEmpty()) {
                lasers = Collections.emptyList();
                STRENGTH.clear();
            }
            if (level == null) FAR.clear();
            return;
        }
        FAR.values().removeIf(f -> ticks - f.heard > FORGET_TICKS);
        List<Laser> now = new ArrayList<>(FAR.size());
        STRENGTH.clear();
        for (it.unimi.dsi.fastutil.ints.Int2ObjectMap.Entry<Far> e : FAR.int2ObjectEntrySet()) {
            final Far far = e.getValue();
            DynamicLight.Mover eye = pt -> far.eye0.lerp(far.eye1, progress(far, pt));
            DynamicLight.Mover dir = pt -> slerp(far.dir0, far.dir1, progress(far, pt));
            Laser laser = new Laser(level, e.getIntKey(), eye, dir, far.range, true, far.rgb);
            now.add(laser);
            STRENGTH.put(laser, Math.min(1f, far.level / 10f));
        }
        lasers = Collections.unmodifiableList(now);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        FAR.clear();
        lasers = Collections.emptyList();
        STRENGTH.clear();
    }

    @SubscribeEvent
    public static void onRespawn(ClientPlayerNetworkEvent.Clone event) {
        // another level: its holders' ids mean other bodies
        FAR.clear();
        lasers = Collections.emptyList();
        STRENGTH.clear();
    }

    /** How far from the last start to the newest the beam is drawn at this moment, 0 to 1. */
    private static float progress(Far far, float pt) {
        float k = (ticks - far.at + Math.max(0f, Math.min(1f, pt))) / far.interval;
        return Math.max(0f, Math.min(1f, k));
    }

    private static Vec3 slerp(Vec3 a, Vec3 b, float t) {
        double dot = Math.max(-1.0, Math.min(1.0, a.dot(b)));
        if (dot > 0.9995) return a.lerp(b, t).normalize();
        double angle = Math.acos(dot);
        double s = Math.sin(angle);
        if (s < 1.0e-4) return t < 0.5f ? a : b;
        double wa = Math.sin((1 - t) * angle) / s, wb = Math.sin(t * angle) / s;
        return new Vec3(a.x * wa + b.x * wb, a.y * wa + b.y * wb, a.z * wa + b.z * wb);
    }
}
