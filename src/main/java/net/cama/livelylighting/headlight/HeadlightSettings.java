package net.cama.livelylighting.headlight;

import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * What a headlight is set to (0.13.0): its colour, its focus (from a wide flood to a narrow spot, the flashlight's range), its
 * tilt and turn away from the face it points out of, and how it takes its redstone signal. Kept in the block entity under
 * {@code Headlight} and carried on the item when the block is broken ({@code BlockEntityTag.Headlight}); the defaults are
 * never written, so a headlight broken as it was placed stacks with new ones.
 */
public final class HeadlightSettings {
    /** How the light takes its redstone signal. */
    public enum Mode {
        /** Off without a signal; as bright as the strongest signal round it, 1 to 15. */
        SIGNAL,
        /** Off without a signal; full brightness at any signal. */
        FULL,
        /** On at full brightness whatever the signal. */
        ALWAYS;

        public static Mode of(int i) {
            Mode[] all = values();
            return i >= 0 && i < all.length ? all[i] : SIGNAL;
        }
    }

    /** Steps of the focus, as the pack's flashlight: step 0 the widest flood, {@link #FOCUS_STEPS} the narrowest spot. */
    public static final int FOCUS_STEPS = 12;
    public static final float WIDE_DEGREES = 80f, WIDE_RANGE = 24f;
    public static final float TIGHT_DEGREES = 12f, TIGHT_RANGE = 90f;
    /** A new headlight's focus: 40 degrees, 63 blocks, a car's low beam. */
    public static final int DEFAULT_FOCUS = 7;
    /** The tilt and turn go in steps of this many degrees, at most {@link #MAX_AIM} either way. */
    public static final int AIM_STEP = 5, MAX_AIM = 45;
    /** An uncoloured headlight's light: the flashlight's warm white. */
    public static final int WARM_WHITE = 0xFFF2CC;
    /** The colour stored for none (the warm white). */
    public static final int NO_COLOUR = -1;
    /** A blacklight's lens, as the pack's flashlight shows one. */
    public static final int UV_LENS = 0x8A3CFF;

    public static final String TAG = "Headlight";

    public int colour = NO_COLOUR;
    public int focus = DEFAULT_FOCUS;
    public int tilt;
    public int turn;
    public Mode mode = Mode.SIGNAL;

    public HeadlightSettings copy() {
        HeadlightSettings s = new HeadlightSettings();
        s.colour = colour;
        s.focus = focus;
        s.tilt = tilt;
        s.turn = turn;
        s.mode = mode;
        return s;
    }

    public boolean isDefault() {
        return colour == NO_COLOUR && focus == DEFAULT_FOCUS && tilt == 0 && turn == 0 && mode == Mode.SIGNAL;
    }

    public boolean coloured() {
        return colour != NO_COLOUR;
    }

    // ---- the light ------------------------------------------------------------------------------------------------

    /** The light's colour for Lively Lighting: {@code 0xRRGGBB}, or {@link LightData#BLACKLIGHT}. */
    public int lightColour() {
        return colour == NO_COLOUR ? WARM_WHITE : colour;
    }

    /** The lens's colour, {@code 0xRRGGBB}: the light's, a blacklight's violet. */
    public int lensColour() {
        int c = lightColour();
        return c == LightData.BLACKLIGHT ? UV_LENS : c & 0xFFFFFF;
    }

    private float share() {
        return clampFocus(focus) / (float) FOCUS_STEPS;
    }

    /** The cone's full outer angle, degrees. */
    public float coneDegrees() {
        return WIDE_DEGREES + (TIGHT_DEGREES - WIDE_DEGREES) * share();
    }

    /** How far the beam reaches, blocks (at its own size; a scaled ship's lamps reach with their ship). */
    public float range() {
        return WIDE_RANGE + (TIGHT_RANGE - WIDE_RANGE) * share();
    }

    /** The light's level at a redstone signal of {@code power}: 0 for off. */
    public int level(int power) {
        power = Mth.clamp(power, 0, 15);
        return switch (mode) {
            case SIGNAL -> power;
            case FULL -> power > 0 ? 15 : 0;
            case ALWAYS -> 15;
        };
    }

    // ---- clamping (what a client sends is held to these) -----------------------------------------------------------

    public static int clampFocus(int focus) {
        return Mth.clamp(focus, 0, FOCUS_STEPS);
    }

    /** A tilt or turn: within {@link #MAX_AIM} either way, on a step of {@link #AIM_STEP}. */
    public static int clampAim(int degrees) {
        int d = Mth.clamp(degrees, -MAX_AIM, MAX_AIM);
        return Math.round(d / (float) AIM_STEP) * AIM_STEP;
    }

    // ---- colours ---------------------------------------------------------------------------------------------------

    /**
     * Dyes the light (0.13.0): a dye mixes into the colour it has as dyes mix on leather armour (the average of the colours,
     * kept as bright as the brightest of them), so any colour can be reached by mixing; an uncoloured light takes the dye's
     * colour. A light is no paint: the result is raised until its brightest channel is full, so a dark dye gives a deep
     * colour at full strength and the redstone signal alone sets how bright it is. A black dye makes a blacklight, as it does
     * the pack's flashlight; any other dye on a blacklight starts from that dye. Returns whether the colour changed.
     */
    public boolean dye(DyeColor dye) {
        int before = colour;
        if (dye == DyeColor.BLACK) {
            colour = LightData.BLACKLIGHT;
            return colour != before;
        }
        float[] d = dye.getTextureDiffuseColors();
        int dr = (int) (d[0] * 255f), dg = (int) (d[1] * 255f), db = (int) (d[2] * 255f);
        if (colour == NO_COLOUR || colour == LightData.BLACKLIGHT) {
            colour = full(dr, dg, db);
            return colour != before;
        }
        int r = colour >> 16 & 0xFF, g = colour >> 8 & 0xFF, b = colour & 0xFF;
        int sumR = r + dr, sumG = g + dg, sumB = b + db;
        int brightest = Math.max(r, Math.max(g, b)) + Math.max(dr, Math.max(dg, db));
        int ar = sumR / 2, ag = sumG / 2, ab = sumB / 2;
        float keep = (brightest / 2f) / Math.max(1f, Math.max(ar, Math.max(ag, ab)));
        colour = full((int) (ar * keep), (int) (ag * keep), (int) (ab * keep));
        return colour != before;
    }

    /** The colour raised until its brightest channel is full; a grey a white. */
    static int full(int r, int g, int b) {
        int max = Math.max(r, Math.max(g, b));
        if (max <= 0) return 0xFFFFFF;
        float k = 255f / max;
        return Mth.clamp(Math.round(r * k), 0, 255) << 16 | Mth.clamp(Math.round(g * k), 0, 255) << 8 | Mth.clamp(Math.round(b * k), 0, 255);
    }

    /** The colour in words: warm white, blacklight or {@code #RRGGBB}. */
    public String describeColour() {
        if (colour == NO_COLOUR) return "warm white";
        if (colour == LightData.BLACKLIGHT) return "blacklight";
        return String.format(Locale.ROOT, "#%06X", colour & 0xFFFFFF);
    }

    /** The beam in words: {@code 40° · 63 blocks}. */
    public String describeBeam() {
        return String.format(Locale.ROOT, "%d° · %d blocks", Math.round(coneDegrees()), Math.round(range()));
    }

    // ---- NBT -------------------------------------------------------------------------------------------------------

    /** The settings as a tag; null when every one is the default (nothing is written then). */
    @Nullable
    public CompoundTag save() {
        if (isDefault()) return null;
        CompoundTag tag = new CompoundTag();
        if (colour != NO_COLOUR) tag.putInt("Color", colour);
        if (focus != DEFAULT_FOCUS) tag.putByte("Focus", (byte) focus);
        if (tilt != 0) tag.putByte("Tilt", (byte) tilt);
        if (turn != 0) tag.putByte("Turn", (byte) turn);
        if (mode != Mode.SIGNAL) tag.putByte("Mode", (byte) mode.ordinal());
        return tag;
    }

    /** Settings read from a tag (each value held to its range; a missing one is the default). */
    public static HeadlightSettings load(@Nullable CompoundTag tag) {
        HeadlightSettings s = new HeadlightSettings();
        if (tag == null) return s;
        if (tag.contains("Color", Tag.TAG_ANY_NUMERIC)) {
            int c = tag.getInt("Color");
            s.colour = c == LightData.BLACKLIGHT ? c : c < 0 ? NO_COLOUR : c & 0xFFFFFF;
        }
        if (tag.contains("Focus", Tag.TAG_ANY_NUMERIC)) s.focus = clampFocus(tag.getInt("Focus"));
        if (tag.contains("Tilt", Tag.TAG_ANY_NUMERIC)) s.tilt = clampAim(tag.getInt("Tilt"));
        if (tag.contains("Turn", Tag.TAG_ANY_NUMERIC)) s.turn = clampAim(tag.getInt("Turn"));
        if (tag.contains("Mode", Tag.TAG_ANY_NUMERIC)) s.mode = Mode.of(tag.getInt("Mode"));
        return s;
    }

    /** The settings an item carries ({@code BlockEntityTag.Headlight}), the defaults for one without. */
    public static HeadlightSettings ofItem(net.minecraft.world.item.ItemStack stack) {
        CompoundTag be = stack.getTagElement("BlockEntityTag");
        return load(be != null && be.contains(TAG, Tag.TAG_COMPOUND) ? be.getCompound(TAG) : null);
    }
}
