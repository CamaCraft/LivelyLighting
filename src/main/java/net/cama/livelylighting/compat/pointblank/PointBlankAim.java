package net.cama.livelylighting.compat.pointblank;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * A laser on a Point Blank gun aimed down its sights (0.12.1): the beam is drawn from just under the middle of the view instead of
 * the hand, as the gun is then held up to the eye, easing between the two over {@link #EASE_TICKS} ticks as Point Blank's own aim
 * does. Whether a body aims is the gun's tag {@code aim} (set by the server, seen by every client); the local player's own comes
 * straight from Point Blank's client state ({@code GunClientState.getMainHeldState().isAiming()}, by reflection, once a tick), so
 * the beam moves when the player clicks, not a round trip later. Client only; nothing without Point Blank.
 */
public final class PointBlankAim {
    public static final boolean LOADED = PointBlankGuns.LOADED;
    /** Ticks the beam takes from the hand to the sights and back. */
    private static final float EASE_TICKS = 4f;
    /** Where the beam starts while aimed: ahead of the eye, and a little under the middle of the view. */
    private static final double AHEAD = 0.5, BELOW = 0.07;

    private static Method mainHeldState;
    private static Method isAiming;
    private static boolean broken;
    private static long localTick = Long.MIN_VALUE;
    private static boolean localAiming;

    private static final class Ease {
        long tick;
        float before, now;
    }

    private static final Map<Integer, Ease> EASES = new HashMap<>();
    private static long lastPrune;

    private PointBlankAim() {}

    /**
     * Where a laser's beam is drawn from: {@code hand} (the engine's own place for it) while the holder doesn't aim a gun, a point
     * just under the middle of its view while it does, and between the two while it raises or lowers the gun.
     */
    public static Vec3 origin(Entity holder, Vec3 hand, Vec3 eye, Vec3 dir, float pt) {
        if (!LOADED || !(holder instanceof LivingEntity living)) return hand;
        float t = aimed(living, pt);
        if (t <= 0f) return hand;
        // up on the holder's view, square to the beam (the world's up less its part along the beam)
        double ux = -dir.y * dir.x, uy = 1.0 - dir.y * dir.y, uz = -dir.y * dir.z;
        double ul = Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (ul < 1.0e-6) {
            ux = 0;
            uy = 0;
            uz = 1;
        } else {
            ux /= ul;
            uy /= ul;
            uz /= ul;
        }
        Vec3 sight = new Vec3(eye.x + dir.x * AHEAD - ux * BELOW, eye.y + dir.y * AHEAD - uy * BELOW, eye.z + dir.z * AHEAD - uz * BELOW);
        return t >= 1f ? sight : hand.lerp(sight, t);
    }

    /** How far a body has its gun up, 0 (at the hip) to 1 (at the eye), at a moment of the frame. */
    static float aimed(LivingEntity living, float pt) {
        long tick = living.level().getGameTime();
        Ease e = EASES.get(living.getId());
        if (e == null) {
            boolean aim = aiming(living);
            if (!aim) return 0f;
            EASES.put(living.getId(), e = new Ease());
            e.tick = tick;
            e.before = 0f;
            e.now = 1f / EASE_TICKS;
        } else if (e.tick != tick) {
            boolean aim = aiming(living);
            e.before = tick == e.tick + 1 ? e.now : (aim ? 1f : 0f);
            e.now = Math.max(0f, Math.min(1f, e.before + (aim ? 1f : -1f) / EASE_TICKS));
            e.tick = tick;
            if (!aim && e.now <= 0f && e.before <= 0f) EASES.remove(living.getId());
        }
        if (tick - lastPrune > 200) {
            lastPrune = tick;
            for (Iterator<Ease> it = EASES.values().iterator(); it.hasNext(); ) {
                if (tick - it.next().tick > 200) it.remove();
            }
        }
        return e.before + (e.now - e.before) * Math.max(0f, Math.min(1f, pt));
    }

    /** Whether a body aims the Point Blank gun in its main hand down its sights. */
    static boolean aiming(LivingEntity living) {
        ItemStack held = living.getMainHandItem();
        if (!PointBlankGuns.isGun(held)) return false;
        if (living instanceof LocalPlayer && living == Minecraft.getInstance().player && !broken) {
            long tick = living.level().getGameTime();
            if (tick != localTick) {
                localTick = tick;
                localAiming = localAiming();
            }
            return localAiming;
        }
        CompoundTag tag = held.getTag();
        return tag != null && tag.getBoolean("aim");
    }

    private static boolean localAiming() {
        try {
            if (mainHeldState == null) {
                Class<?> state = Class.forName("com.vicmatskiv.pointblank.client.GunClientState", false, PointBlankAim.class.getClassLoader());
                mainHeldState = state.getMethod("getMainHeldState");
                isAiming = state.getMethod("isAiming");
            }
            Object state = mainHeldState.invoke(null);
            return state != null && (Boolean) isAiming.invoke(state);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            broken = true;
            LogUtils.getLogger().warn("Lively Lighting: Point Blank's aim not readable ({}); the gun's tag is used", e.toString());
            return false;
        }
    }
}
