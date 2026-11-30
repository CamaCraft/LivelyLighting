package net.cama.livelylighting.client.dynamic;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Where a light held in the hand points (0.12.1): a flashlight's or a laser's beam trails a little behind a quick turn, as the
 * first-person hand does, and nods with the walk, as the view does. Both are the viewer's own settings for every light they
 * see, theirs and other players': {@code client.hand_sway} and {@code client.hand_bob}, and no bob at all while their own
 * View Bobbing is off. Nothing is sent anywhere; the server's gameplay light keeps the plain look.
 *
 * <p>The sway is vanilla's own lag of the hand: the local player's {@code xBob}/{@code yBob} follow the view half way a tick,
 * and the beam's angles are the view's less {@code hand_sway} times the view's lead over them (1: along the lagged look, 0:
 * on the crosshair). Another body has no such lag on this client: it gets the same half-a-tick filter on its look, kept with
 * the look the engine already follows for it. The bob is {@code hand_bob} of the pitch {@code GameRenderer.bobView} gives the
 * view from the walk ({@code walkDist}, {@code bob}); another player's walk is read from its own walk distance, or from its
 * limbs' swing where this client doesn't move it. A few float operations a light a frame.
 */
final class HandAim {
    private HandAim() {}

    /** The swing of the walk this client reads for a body whose walk distance it doesn't keep (its limbs' to its walk). */
    private static final float LIMBS_TO_WALK = 0.15f;

    /**
     * The local player's hand light at a moment of the frame: the view's angles, lagged by {@code sway} and nodding by
     * {@code bob}, in the frame the game draws the player's view in ({@code plain}, its own view vector: a gravity mod may turn it).
     */
    static Vec3 local(LocalPlayer player, float pt, float sway, float bob) {
        Vec3 plain = player.getViewVector(pt);
        if (sway <= 0f && bob <= 0f) return plain;
        float viewX = player.getViewXRot(pt), viewY = player.getViewYRot(pt);
        float pitch = viewX, yaw = viewY;
        if (sway > 0f) {
            float xb = Mth.lerp(pt, player.xBobO, player.xBob), yb = Mth.lerp(pt, player.yBobO, player.yBob);
            pitch = viewX - (viewX - xb) * sway;
            yaw = viewY - (viewY - yb) * sway;
        }
        pitch += bob * bobPitch(player, pt, true);
        if (pitch == viewX && yaw == viewY) return plain;
        return turnedLike(plain, view(viewX, viewY), view(pitch, yaw));
    }

    /**
     * Another body's hand light: its look between the engine's last two ticks ({@code plain}), drawn {@code sway} of the way to
     * its lagged look ({@code lagged}), nodding by {@code bob} with its own walk.
     */
    static Vec3 remote(Entity holder, Vec3 plain, Vec3 lagged, float pt, float sway, float bob) {
        double x = plain.x, y = plain.y, z = plain.z;
        if (sway > 0f) {
            x += (lagged.x - x) * sway;
            y += (lagged.y - y) * sway;
            z += (lagged.z - z) * sway;
        }
        float nod = bob > 0f && holder instanceof Player p ? bob * bobPitch(p, pt, false) : 0f;
        if (nod != 0f) {
            // tilted down by the nod: along the part of the world's down square to the look
            double len = Math.sqrt(x * x + y * y + z * z);
            if (len > 1.0e-6) {
                x /= len;
                y /= len;
                z /= len;
                double dx = y * x, dy = y * y - 1.0, dz = y * z; // (0,-1,0) less its part along the look
                double dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dl > 1.0e-6) {
                    double t = Math.tan(Math.toRadians(nod)) / dl;
                    x += dx * t;
                    y += dy * t;
                    z += dz * t;
                }
            }
        }
        if (x == plain.x && y == plain.y && z == plain.z) return plain;
        double len = Math.sqrt(x * x + y * y + z * z);
        return len < 1.0e-9 ? plain : new Vec3(x / len, y / len, z / len);
    }

    /**
     * The pitch the walk gives the view at this moment (degrees, down), as {@code GameRenderer.bobView}; 0 while the viewer's
     * View Bobbing is off.
     */
    private static float bobPitch(Player player, float pt, boolean own) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.options.bobView().get()) return 0f;
        float amount = Mth.lerp(pt, player.oBob, player.bob);
        if (amount <= 0f) return 0f;
        float walked;
        if (own || player.walkDist != player.walkDistO) {
            float step = player.walkDist - player.walkDistO;
            walked = -(player.walkDist + step * pt);
        } else {
            // this client doesn't move another player itself, so its walk distance stands still: its limbs swing instead
            walked = -(player.walkAnimation.position(pt) * LIMBS_TO_WALK);
        }
        return Math.abs(Mth.cos(walked * (float) Math.PI - 0.2f) * amount) * 5.0f;
    }

    /** The view vector of a pitch and a yaw, as the game makes it. */
    private static Vec3 view(float pitch, float yaw) {
        float p = pitch * ((float) Math.PI / 180f), w = -yaw * ((float) Math.PI / 180f);
        float cw = Mth.cos(w), sw = Mth.sin(w), cp = Mth.cos(p), sp = Mth.sin(p);
        return new Vec3(sw * cp, -sp, cw * cp);
    }

    /**
     * {@code moved} turned as {@code from} is to {@code to} (the shortest turn): the lagged look in the frame a gravity mod
     * turns the player's view in. {@code moved} itself when the view isn't turned.
     */
    private static Vec3 turnedLike(Vec3 to, Vec3 from, Vec3 moved) {
        double cx = from.y * to.z - from.z * to.y, cy = from.z * to.x - from.x * to.z, cz = from.x * to.y - from.y * to.x;
        double s = Math.sqrt(cx * cx + cy * cy + cz * cz), c = from.x * to.x + from.y * to.y + from.z * to.z;
        if (s < 1.0e-6) return c > 0 ? moved : new Vec3(-moved.x, -moved.y, -moved.z);
        double kx = cx / s, ky = cy / s, kz = cz / s;
        double kv = kx * moved.x + ky * moved.y + kz * moved.z;
        double ux = ky * moved.z - kz * moved.y, uy = kz * moved.x - kx * moved.z, uz = kx * moved.y - ky * moved.x;
        return new Vec3(moved.x * c + ux * s + kx * kv * (1 - c), moved.y * c + uy * s + ky * kv * (1 - c), moved.z * c + uz * s + kz * kv * (1 - c));
    }

    /** Whether a light of this slot is held in a hand (0.12.1): the hands' own slots, or the one light of a body without them. */
    static boolean inHand(Entity entity, int slot) {
        return entity instanceof LivingEntity && (slot == 1 || slot == 2 || slot == 0);
    }
}
