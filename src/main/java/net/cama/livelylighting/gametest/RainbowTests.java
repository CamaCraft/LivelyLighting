package net.cama.livelylighting.gametest;

import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.LivelyLighting;
import net.cama.livelylighting.dynamiclighting.engine.LightCalculator;
import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.camacraft.camafy.light.Rainbow;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Rainbow lights (0.13.3): the colour a definition names, and the colour worked out at a moment. */
@GameTestHolder(LivelyLighting.MODID)
@PrefixGameTestTemplate(false)
public class RainbowTests {
    private static final String PLATFORM = "platform";

    @GameTest(template = PLATFORM, batch = "rainbow")
    public static void aDefinitionNamesARainbowWithItsPeriodAndPhase(GameTestHelper helper) {
        int plain = LightCalculator.parseColor("rainbow");
        if (!LightData.isRainbow(plain)) helper.fail("\"rainbow\" is no rainbow: " + Integer.toHexString(plain));
        if (Rainbow.seconds(plain) != Rainbow.DEFAULT_SECONDS || Rainbow.phase(plain) != 0f) helper.fail("\"rainbow\" takes " + Rainbow.seconds(plain) + " s at " + Rainbow.phase(plain));
        int slow = LightCalculator.parseColor("Rainbow:8:0.5");
        if (Rainbow.seconds(slow) != 8f || Math.abs(Rainbow.phase(slow) - 0.5f) > 1.0e-3f) helper.fail("\"rainbow:8:0.5\" takes " + Rainbow.seconds(slow) + " s at " + Rainbow.phase(slow));
        int fast = LightCalculator.parseColor("rainbow:0.2");
        if (Rainbow.seconds(fast) != Rainbow.MIN_SECONDS) helper.fail("a rainbow faster than " + Rainbow.MIN_SECONDS + " s is let through: " + Rainbow.seconds(fast));
        int absorbs = LightCalculator.parseColor("absorb:rainbow");
        if (LightData.isRainbow(absorbs) || absorbs != (LightData.ABSORB | 0xFFFFFF)) helper.fail("\"absorb:rainbow\" gives " + Integer.toHexString(absorbs));
        // no rainbow is a blacklight, an absorber or the default colour
        if (plain == LightData.BLACKLIGHT || LightData.isAbsorber(plain) || plain < 0) helper.fail("a rainbow reads as another kind of light");
        if (LightData.isRainbow(LightCalculator.parseColor("#FF8800")) || LightData.isRainbow(-1)) helper.fail("a plain colour reads as a rainbow");
        helper.succeed();
    }

    @GameTest(template = PLATFORM, batch = "rainbow")
    public static void aRainbowRunsRoundSmoothly(GameTestHelper helper) {
        int code = Rainbow.code(8f, 0f);
        int start = Rainbow.rgbAt(code, 0.0), yellow = Rainbow.rgbAt(code, 160.0 / 6.0), blue = Rainbow.rgbAt(code, 160.0 * 2.0 / 3.0);
        if (start != 0xFF2626) helper.fail("the start is " + Integer.toHexString(start) + ", not red (ff2626)");
        if (yellow != 0xFFFF26) helper.fail("a sixth of the way round is " + Integer.toHexString(yellow) + ", not yellow (ffff26)");
        if (blue != 0x2626FF) helper.fail("two thirds of the way round is " + Integer.toHexString(blue) + ", not blue (2626ff)");
        if (Rainbow.rgbAt(code, 160.0) != start) helper.fail("a period on, the colour isn't the start's");
        // from tick to tick a channel moves by no more than its share of the round (217 of 255 a sixth of eight seconds)
        int worst = 0;
        int last = Rainbow.rgbAt(code, 0.0);
        for (int t = 1; t <= 160; t++) {
            int c = Rainbow.rgbAt(code, t);
            for (int shift = 0; shift <= 16; shift += 8) worst = Math.max(worst, Math.abs(((c >> shift) & 0xFF) - ((last >> shift) & 0xFF)));
            last = c;
        }
        if (worst > 9) helper.fail("a channel moved " + worst + " of 255 in one tick");
        // half a round on with phase 0.5 is the start again
        if (Rainbow.rgbAt(Rainbow.code(8f, 0.5f), 80.0) != start) helper.fail("the phase doesn't move the round");
        helper.succeed();
    }

    @GameTest(template = PLATFORM, batch = "rainbow")
    public static void eachCarrierHasARainbowOfItsOwn(GameTestHelper helper) {
        int code = Rainbow.code(8f, 0f);
        java.util.Random random = new java.util.Random(7L);
        int carriers = 400;
        int[] sixths = new int[6];
        java.util.Set<Integer> codes = new java.util.HashSet<>();
        float slowest = 8f, fastest = 8f;
        for (int i = 0; i < carriers; i++) {
            java.util.UUID id = new java.util.UUID(random.nextLong(), random.nextLong());
            int own = LightData.rainbowOf(code, id);
            if (!LightData.isRainbow(own)) helper.fail("a carrier's rainbow is no rainbow: " + Integer.toHexString(own));
            if (own != LightData.rainbowOf(code, id)) helper.fail("a carrier's rainbow changes from one asking to the next");
            float seconds = Rainbow.seconds(own);
            slowest = Math.max(slowest, seconds);
            fastest = Math.min(fastest, seconds);
            sixths[Math.min(5, (int) (Rainbow.phase(own) * 6f))]++;
            codes.add(own);
        }
        float spread = 8f * LightData.RAINBOW_SPEED_SPREAD;
        if (slowest > 8f + spread + 0.06f || fastest < 8f - spread - 0.06f) helper.fail("a round takes " + fastest + " to " + slowest + " s, over " + spread + " s from 8");
        if (slowest < 8f + spread * 0.8f || fastest > 8f - spread * 0.8f) helper.fail("the rounds take only " + fastest + " to " + slowest + " s");
        for (int n : sixths) if (n < carriers / 12) helper.fail("the starts are bunched: " + java.util.Arrays.toString(sixths) + " of " + carriers + " by sixth of the round");
        if (codes.size() < carriers * 9 / 10) helper.fail("only " + codes.size() + " rainbows for " + carriers + " carriers");
        // a definition's own phase still moves the round, and the fastest rainbow is held at its limit
        java.util.UUID one = new java.util.UUID(11L, 13L);
        float moved = Rainbow.phase(LightData.rainbowOf(Rainbow.code(8f, 0.25f), one)) - Rainbow.phase(LightData.rainbowOf(code, one));
        if (Math.abs(moved - Math.floor(moved) - 0.25f) > 2.0e-3f) helper.fail("a definition's phase is lost: moved by " + moved);
        for (int i = 0; i < 50; i++) {
            float seconds = Rainbow.seconds(LightData.rainbowOf(Rainbow.code(Rainbow.MIN_SECONDS), new java.util.UUID(random.nextLong(), random.nextLong())));
            if (seconds < Rainbow.MIN_SECONDS) helper.fail("a carrier's rainbow takes " + seconds + " s, under the limit");
        }
        // nothing else is touched
        if (LightData.rainbowOf(0x123456, one) != 0x123456 || LightData.rainbowOf(-1, one) != -1 || LightData.rainbowOf(LightData.BLACKLIGHT, one) != LightData.BLACKLIGHT
                || LightData.rainbowOf(code, null) != code) helper.fail("a plain colour or a rainbow without a carrier is changed");
        helper.succeed();
    }

    @GameTest(template = PLATFORM, batch = "rainbow")
    public static void aRainbowIsShownAsAPlainColourOrAsPlainLightWhenSwitchedOff(GameTestHelper helper) {
        LivelyConfig config = LivelyConfig.get();
        boolean was = config.client.rainbow_lights;
        try {
            int code = Rainbow.code();
            config.client.rainbow_lights = true;
            int shown = LightData.shown(code);
            if (shown < 0 || (shown & ~0xFFFFFF) != 0) helper.fail("a rainbow is shown as " + Integer.toHexString(shown));
            config.client.rainbow_lights = false;
            if (LightData.shown(code) != -1) helper.fail("a rainbow switched off is shown as " + Integer.toHexString(LightData.shown(code)) + ", not plain light");
            if (LightData.shown(0x123456) != 0x123456) helper.fail("a plain colour changed with the switch");
        } finally {
            config.client.rainbow_lights = was;
        }
        helper.succeed();
    }
}
