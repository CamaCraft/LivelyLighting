package net.cama.livelylighting.dynamiclighting.engine;

import net.cama.livelylighting.dynamiclighting.sound.SoundData;
import net.cama.livelylighting.source.LightShape;
import net.minecraft.core.particles.ParticleType;

import java.util.List;
import java.util.Objects;

/**
 * What a definition gives a source: its light level, whether water puts it out, its effects, and since 0.5.0 its shape
 * (point or spot), the spot's cone angle, its reach and its colour ({@code -1}: Colorful Lighting's colour for the item
 * or block, else white). The server module reads the level and the effects; the client module draws the shape and the
 * colour too.
 */
public class LightData {
    public final int level;
    public final boolean waterSensitive;
    public final List<ParticleType<?>> particles;
    public final List<SoundData> sounds;
    public final List<SoundData> extinguishSounds;
    public final LightShape shape;
    /** The spot's outer angle, degrees; unused for a point. */
    public final float coneDegrees;
    /** Reach in blocks; 0 means the default for the shape (a point's level, a spot's {@link LightShape#DEFAULT_SPOT_RANGE}). */
    public final float range;
    /**
     * {@code 0xRRGGBB}, {@link #BLACKLIGHT} for ultraviolet, a rainbow ({@link #isRainbow}, 0.13.3), or -1 for the colour
     * Colorful Lighting gives the item or block (white without it).
     */
    public final int color;
    /**
     * The key in a stack's tag that names this light's colour (0.7.0, {@code "color_nbt"} in an item definition), or null:
     * one item, a colour a stack. A stack without the key keeps {@link #color}.
     */
    public final String colorNbt;
    /**
     * A spot's zoom (0.11.0, {@code "zoom"} in an item definition): its stacks set their cone and reach by a step in their
     * tag, between the zoom's wide and tight ends; null for a fixed cone. A definition {@link #zoomed} to a step keeps it.
     */
    @org.jetbrains.annotations.Nullable
    public final net.cama.livelylighting.source.BeamZoom zoom;
    /**
     * A spot's focus (0.12.4, {@code "focus"} in an item definition): its fully lit inner angle as a share of {@link #coneDegrees},
     * 0.05 (a soft beam that dims from its middle out) to 1 (a hard-edged disc); {@link LightShape#INNER_SHARE} by default.
     */
    public float focus = LightShape.INNER_SHARE;
    /**
     * How bright the entity a definition lights is drawn at least, in its light's colour (0.13.3, {@code "glow"} in an entity
     * definition, 0 to 15): a creature that glows more than it lights the place round it. Its own light then leaves it out
     * (the glow stands for it). 0: none, the entity is lit by its own light as by any other.
     */
    public float glow;
    /**
     * The sounds of switching this light on and off by its tag (0.12.4, {@code "toggle_sound"} and {@code "toggle_sound_off"} in
     * an item definition, {@code source.LightSwitches}); null: the config's ({@code toggle_sound_on}, {@code toggle_sound_off}),
     * an empty list: none.
     */
    @org.jetbrains.annotations.Nullable
    public List<SoundData> toggleOn, toggleOff;

    /** Copies what is set on a definition after it is made (focus, switch sounds) to a copy of it; the copy. */
    private LightData carry(LightData to) {
        to.focus = focus;
        to.glow = glow;
        to.toggleOn = toggleOn;
        to.toggleOff = toggleOff;
        return to;
    }

    /** This definition in each colour its stacks have named, made once a colour. */
    private final java.util.concurrent.ConcurrentHashMap<Integer, LightData> tinted = new java.util.concurrent.ConcurrentHashMap<>();
    /** This definition at each step of its zoom, made once a step. */
    private volatile java.util.concurrent.atomic.AtomicReferenceArray<LightData> zoomedSteps;

    /**
     * Ultraviolet (0.7.0): the colour of a blacklight, the value Colorful Lighting 2.11.0 takes for one
     * ({@code DynamicLightSink.BLACKLIGHT}). It shows as a dim violet and makes saturated colours glow.
     */
    public static final int BLACKLIGHT = 0x1000000;
    /** What a blacklight is drawn as where nothing can make colours glow: its own violet. */
    public static final int BLACKLIGHT_SHOWN = 0x6020FF;

    /**
     * Or'd into a colour: a light that absorbs light (0.8.0, Colorful Lighting 2.12.0's {@code DynamicLightSink.ABSORB}).
     * Its red, green and blue say how much of each channel it takes; {@code "absorb"} in a definition takes all of it. Only
     * the client module draws it, and only with a Colorful Lighting that knows it: it is never a light block, never light
     * for the game's rules, and nothing at all for the server module.
     */
    public static final int ABSORB = 0x2000000;

    public static boolean isAbsorber(int rgb) {
        return rgb >= 0 && (rgb & ABSORB) != 0;
    }

    /**
     * Whether a colour runs round the rainbow (0.13.3): Camafy's {@code light.Rainbow} code ({@code "rainbow"} in a definition,
     * {@code LightSource.rainbow} from another mod), its period and phase in it. The client module works the colour out every
     * frame where it draws the light; light blocks and the server's rules take no colour from it.
     */
    public static boolean isRainbow(int rgb) {
        return net.camacraft.camafy.light.Rainbow.is(rgb);
    }

    /**
     * The game's time rainbows are shown at when no moment is given, in ticks: the client module sets it to the frame being
     * drawn; elsewhere the wall clock in ticks.
     */
    public static volatile java.util.function.DoubleSupplier rainbowTime = () -> System.currentTimeMillis() / 50.0;

    /**
     * A rainbow's colour at a moment in the game's ticks, any other colour as it is; -1 (plain light) for a rainbow while
     * {@code client.rainbow_lights} is off.
     */
    public static int rainbowAt(int rgb, double ticks) {
        if (!isRainbow(rgb)) return rgb;
        return net.cama.livelylighting.LivelyConfig.get().client.rainbow_lights ? net.camacraft.camafy.light.Rainbow.rgbAt(rgb, ticks) : -1;
    }

    /** How far a carrier's rainbow runs faster or slower than its definition's: up to this share of the period either way. */
    public static final float RAINBOW_SPEED_SPREAD = 0.12f;

    /**
     * A rainbow as one carrier shows it (0.15.2, {@code client.rainbow_variety}): the definition's rainbow moved to a place of
     * its own on the round and a little faster or slower, both from the carrier's id, so two of a kind side by side are out
     * of step and drift apart, and every client sees the same. Any other colour, and a rainbow without a carrier, as it is.
     */
    public static int rainbowOf(int rgb, @javax.annotation.Nullable java.util.UUID carrier) {
        if (carrier == null || !isRainbow(rgb)) return rgb;
        long h = carrier.getMostSignificantBits() ^ Long.rotateLeft(carrier.getLeastSignificantBits(), 31);
        h = (h ^ (h >>> 33)) * 0xff51afd7ed558ccdL;
        h = (h ^ (h >>> 33)) * 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        float phase = (h & 0xFFFF) / 65536f;
        float speed = 1f + (((h >>> 16) & 0xFFFF) / 65535f * 2f - 1f) * RAINBOW_SPEED_SPREAD;
        return net.camacraft.camafy.light.Rainbow.code(net.camacraft.camafy.light.Rainbow.seconds(rgb) * speed,
                net.camacraft.camafy.light.Rainbow.phase(rgb) + phase);
    }

    /**
     * A light's colour as plain {@code 0xRRGGBB}: a blacklight's violet, a rainbow's colour now ({@link #rainbowTime}; -1 while
     * rainbows are switched off), any other colour itself, -1 kept.
     */
    public static int shown(int rgb) {
        if (isRainbow(rgb)) return rainbowAt(rgb, rainbowTime.getAsDouble());
        return rgb == BLACKLIGHT ? BLACKLIGHT_SHOWN : isAbsorber(rgb) ? 0 : rgb;
    }

    public LightData(int level, boolean waterSensitive, List<ParticleType<?>> particles, List<SoundData> sounds, List<SoundData> extinguishSounds,
                     LightShape shape, float coneDegrees, float range, int color) {
        this(level, waterSensitive, particles, sounds, extinguishSounds, shape, coneDegrees, range, color, null);
    }

    public LightData(int level, boolean waterSensitive, List<ParticleType<?>> particles, List<SoundData> sounds, List<SoundData> extinguishSounds,
                     LightShape shape, float coneDegrees, float range, int color, String colorNbt) {
        this(level, waterSensitive, particles, sounds, extinguishSounds, shape, coneDegrees, range, color, colorNbt, null);
    }

    public LightData(int level, boolean waterSensitive, List<ParticleType<?>> particles, List<SoundData> sounds, List<SoundData> extinguishSounds,
                     LightShape shape, float coneDegrees, float range, int color, String colorNbt,
                     @org.jetbrains.annotations.Nullable net.cama.livelylighting.source.BeamZoom zoom) {
        this.colorNbt = colorNbt == null || colorNbt.isBlank() ? null : colorNbt.trim();
        this.zoom = zoom;
        this.level = level;
        this.waterSensitive = waterSensitive;
        this.particles = particles;
        this.sounds = sounds;
        this.extinguishSounds = extinguishSounds;
        this.shape = shape == null ? LightShape.POINT : shape;
        this.coneDegrees = coneDegrees > 0 ? coneDegrees : LightShape.DEFAULT_CONE_DEGREES;
        this.range = Math.max(0f, range);
        this.color = color;
    }

    public LightData(int level, boolean waterSensitive, List<ParticleType<?>> particles, List<SoundData> sounds, List<SoundData> extinguishSounds) {
        this(level, waterSensitive, particles, sounds, extinguishSounds, LightShape.POINT, 0f, 0f, -1);
    }

    public LightData(int level, boolean waterSensitive, List<ParticleType<?>> particles, List<SoundData> sounds) {
        this(level, waterSensitive, particles, sounds, null);
    }

    /** The same definition at another level (a fade, a forced level). */
    public LightData withLevel(int newLevel) {
        return carry(new LightData(newLevel, waterSensitive, particles, sounds, extinguishSounds, shape, coneDegrees, range, color, colorNbt, zoom));
    }

    /** The same definition in another colour (the one a stack's tag names); itself for its own colour. */
    public LightData withColor(int newColor) {
        if (newColor == color) return this;
        if (tinted.size() > 512) tinted.clear(); // colours without end (a script cycling hues): start over
        return tinted.computeIfAbsent(newColor, c -> carry(new LightData(level, waterSensitive, particles, sounds, extinguishSounds, shape, coneDegrees, range, c, colorNbt, zoom)));
    }

    /**
     * The same definition at a step of its zoom (0.11.0): the cone and the reach of that step, everything else kept, the zoom
     * with it. Itself without a zoom. Made once a step.
     */
    public LightData zoomed(int step) {
        if (zoom == null || shape != LightShape.SPOT) return this;
        step = zoom.clamp(step);
        java.util.concurrent.atomic.AtomicReferenceArray<LightData> steps = zoomedSteps;
        if (steps == null) {
            synchronized (this) {
                steps = zoomedSteps;
                if (steps == null) zoomedSteps = steps = new java.util.concurrent.atomic.AtomicReferenceArray<>(zoom.steps() + 1);
            }
        }
        LightData at = steps.get(step);
        if (at == null) {
            float cone = zoom.coneAt(step), reach = zoom.rangeAt(step);
            at = Float.compare(cone, coneDegrees) == 0 && Float.compare(reach, range) == 0 ? this
                    : carry(new LightData(level, waterSensitive, particles, sounds, extinguishSounds, shape, cone, reach, color, colorNbt, zoom));
            steps.compareAndSet(step, null, at);
            at = steps.get(step);
        }
        return at;
    }

    /** The reach in blocks this light is drawn to. */
    public float reach() {
        if (range > 0) return range;
        return shape == LightShape.SPOT ? LightShape.DEFAULT_SPOT_RANGE : shape == LightShape.LASER ? LightShape.DEFAULT_LASER_RANGE : level;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof LightData that)) return false;
        return level == that.level &&
               waterSensitive == that.waterSensitive &&
               shape == that.shape &&
               Float.compare(coneDegrees, that.coneDegrees) == 0 &&
               Float.compare(range, that.range) == 0 &&
               Float.compare(focus, that.focus) == 0 &&
               Float.compare(glow, that.glow) == 0 &&
               color == that.color &&
               Objects.equals(colorNbt, that.colorNbt) &&
               Objects.equals(zoom, that.zoom) &&
               Objects.equals(particles, that.particles) &&
               Objects.equals(sounds, that.sounds) &&
               Objects.equals(extinguishSounds, that.extinguishSounds);
    }

    @Override
    public int hashCode() {
        return Objects.hash(level, waterSensitive, particles, sounds, extinguishSounds, shape, coneDegrees, range, color, colorNbt, zoom);
    }
}
