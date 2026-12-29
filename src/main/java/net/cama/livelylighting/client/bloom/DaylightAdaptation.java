package net.cama.livelylighting.client.bloom;

import net.cama.livelylighting.LivelyConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;

/**
 * An eye used to daylight sees less of a lamp's glow: how much of it is left, by the sky light at the camera times the height
 * of the sun (rain and thunder lower it), followed over about a second.
 */
final class DaylightAdaptation {
    private static final float ADAPT_SECONDS = Float.parseFloat(System.getProperty("livelylighting.bloomAdaptSeconds", "1.0"));
    private static final float LONGEST_FRAME = 5f;
    private static final float NOT_YET = -1f;

    /** 0 in the dark, 1 under the open sky at noon. */
    private float daylight = NOT_YET;
    private long lastNanos;
    private float left = 1f;

    /** The share of the glow left in the last frame. */
    float left() {
        return left;
    }

    float next(Camera camera, long nanos) {
        float fade = Mth.clamp((float) LivelyConfig.get().client.bloom_daylight_fade, 0f, 1f);
        ClientLevel level = Minecraft.getInstance().level;
        if (fade <= 0f || level == null) {
            daylight = NOT_YET;
            return left = 1f;
        }
        float target = daylightAt(level, camera);
        float seconds = (nanos - lastNanos) / 1.0e9f;
        boolean follows = daylight != NOT_YET && seconds > 0f && seconds <= LONGEST_FRAME && ADAPT_SECONDS > 0f;
        daylight = follows ? daylight + (target - daylight) * (1f - (float) Math.exp(-seconds / ADAPT_SECONDS)) : target;
        lastNanos = nanos;
        return left = 1f - fade * daylight;
    }

    private static float daylightAt(ClientLevel level, Camera camera) {
        if (!level.dimensionType().hasSkyLight()) return 0f;
        float sky = level.getBrightness(LightLayer.SKY, BlockPos.containing(camera.getPosition())) / 15f;
        // the game's darkest sky is 0.2
        float sun = (level.getSkyDarken(Minecraft.getInstance().getFrameTime()) - 0.2f) / 0.8f;
        return Mth.clamp(sky, 0f, 1f) * Mth.clamp(sun, 0f, 1f);
    }
}
