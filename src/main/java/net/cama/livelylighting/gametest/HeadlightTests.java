package net.cama.livelylighting.gametest;

import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.LivelyLighting;
import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.cama.livelylighting.headlight.HeadlightBlock;
import net.cama.livelylighting.headlight.HeadlightBlockEntity;
import net.cama.livelylighting.headlight.HeadlightSettings;
import net.cama.livelylighting.headlight.Headlights;
import net.camacraft.camafy.light.LightSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * The headlight block (0.13.0): its light follows the strength of the redstone signal into it (a comparator's analog signal),
 * by its mode; its beam points out of its lens; dyes mix into its colour.
 */
@GameTestHolder(LivelyLighting.MODID)
@PrefixGameTestTemplate(false)
public final class HeadlightTests {
    private static final String PLATFORM = "platform";

    private HeadlightTests() {}

    @GameTest(template = PLATFORM, timeoutTicks = 80)
    public static void aHeadlightShinesAsBrightAsItsSignal(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos floor = helper.absolutePos(new BlockPos(4, 1, 6));
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -3; dz <= 1; dz++) level.setBlock(floor.offset(dx, 0, dz), Blocks.STONE.defaultBlockState(), 3);
        }
        // the headlight on the floor, a comparator behind it reading a composter (its level is the comparator's signal)
        BlockPos lamp = floor.above();
        level.setBlock(lamp, Headlights.HEADLIGHT.get().defaultBlockState().setValue(HeadlightBlock.FACE, AttachFace.FLOOR)
                .setValue(HeadlightBlock.FACING, Direction.NORTH), 3);
        BlockPos comparator = lamp.north();
        level.setBlock(comparator, Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.NORTH), 3);
        BlockPos composter = comparator.north();
        level.setBlock(composter, Blocks.COMPOSTER.defaultBlockState(), 3);
        helper.runAfterDelay(4, () -> {
            HeadlightBlockEntity be = (HeadlightBlockEntity) level.getBlockEntity(lamp);
            if (be == null) {
                helper.fail("the headlight has no block entity");
                return;
            }
            if (be.lightLevel() != 0 || level.getBlockState(lamp).getValue(HeadlightBlock.LIT)) {
                helper.fail("without a signal the headlight should be off (level " + be.lightLevel() + ")");
                return;
            }
            level.setBlock(composter, Blocks.COMPOSTER.defaultBlockState().setValue(ComposterBlock.LEVEL, 5), 3);
            helper.runAfterDelay(6, () -> {
                int five = be.lightLevel();
                boolean lit = level.getBlockState(lamp).getValue(HeadlightBlock.LIT);
                LightSource light = be.light(1.0f, LivelyConfig.get());
                if (five != 5 || !lit || light == null) {
                    helper.fail("a signal of 5 should light it at 5 (level " + five + ", lit " + lit + ", light " + light + ")");
                    return;
                }
                if (light.direction() == null || light.direction().y < 0.99 || light.level() != 5f) {
                    helper.fail("a floor headlight's beam should point up at level 5 (" + light + ")");
                    return;
                }
                if (Math.abs(light.outerDegrees() - 40.3f) > 0.5f || Math.abs(light.range() - 62.5f) > 0.5f) {
                    helper.fail("a new headlight's beam should be about 40 degrees and 63 blocks (" + light.outerDegrees() + ", " + light.range() + ")");
                    return;
                }
                HeadlightSettings full = be.settings().copy();
                full.mode = HeadlightSettings.Mode.FULL;
                full.tilt = 20;
                be.apply(full);
                LightSource tilted = be.light(1.0f, LivelyConfig.get());
                if (be.lightLevel() != 15 || tilted == null || tilted.direction().z > -0.3) {
                    helper.fail("'any signal' should light it fully, tilted toward its north (" + be.lightLevel() + ", " + tilted + ")");
                    return;
                }
                level.setBlock(composter, Blocks.COMPOSTER.defaultBlockState(), 3);
                helper.runAfterDelay(6, () -> {
                    if (be.lightLevel() != 0 || level.getBlockState(lamp).getValue(HeadlightBlock.LIT)) {
                        helper.fail("with the signal gone it should be off again (" + be.lightLevel() + ")");
                        return;
                    }
                    HeadlightSettings always = be.settings().copy();
                    always.mode = HeadlightSettings.Mode.ALWAYS;
                    be.apply(always);
                    if (be.lightLevel() != 15 || !level.getBlockState(lamp).getValue(HeadlightBlock.LIT)) {
                        helper.fail("'always' should be on without a signal (" + be.lightLevel() + ")");
                        return;
                    }
                    System.out.println("[LivelyLighting gametest] headlight: signal 5 -> level " + five + ", any signal -> 15, always -> 15");
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = PLATFORM, timeoutTicks = 20)
    public static void dyesMixAsOnLeather(GameTestHelper helper) {
        HeadlightSettings s = new HeadlightSettings();
        s.dye(DyeColor.RED);
        int red = s.colour;
        s.dye(DyeColor.YELLOW);
        int orange = s.colour;
        HeadlightSettings uv = new HeadlightSettings();
        uv.dye(DyeColor.BLACK);
        HeadlightSettings pink = new HeadlightSettings();
        pink.dye(DyeColor.RED);
        pink.dye(DyeColor.WHITE);
        int r = orange >> 16 & 0xFF, g = orange >> 8 & 0xFF, b = orange & 0xFF;
        int pg = pink.colour >> 8 & 0xFF;
        String seen = String.format("red %06X, red+yellow %06X, red+white %06X, black %X", red, orange, pink.colour, uv.colour);
        if ((red >> 16 & 0xFF) != 255 || (red >> 8 & 0xFF) > 80) helper.fail("red should be a full red: " + seen);
        else if (r != 255 || g < 90 || g > 220 || b > 90) helper.fail("red and yellow should mix to an orange: " + seen);
        else if (pg < 120) helper.fail("red and white should mix to a pink: " + seen);
        else if (uv.colour != LightData.BLACKLIGHT) helper.fail("a black dye should make a blacklight: " + seen);
        else {
            System.out.println("[LivelyLighting gametest] headlight dyes: " + seen);
            helper.succeed();
        }
    }

    @GameTest(template = PLATFORM, timeoutTicks = 20)
    public static void settingsSurviveTheirTag(GameTestHelper helper) {
        HeadlightSettings s = new HeadlightSettings();
        if (s.save() != null) {
            helper.fail("default settings should write nothing (so a headlight broken as placed stacks)");
            return;
        }
        s.dye(DyeColor.LIME);
        s.focus = 12;
        s.tilt = -10;
        s.turn = 15;
        s.mode = HeadlightSettings.Mode.ALWAYS;
        HeadlightSettings back = HeadlightSettings.load(s.save());
        if (back.colour != s.colour || back.focus != 12 || back.tilt != -10 || back.turn != 15 || back.mode != HeadlightSettings.Mode.ALWAYS) {
            helper.fail("settings read back differ: " + back.save() + " from " + s.save());
            return;
        }
        // what a tag holds is held to its range, as a client's word is
        net.minecraft.nbt.CompoundTag odd = new net.minecraft.nbt.CompoundTag();
        odd.putInt("Focus", 99);
        odd.putInt("Tilt", 87);
        odd.putInt("Turn", -1000);
        odd.putInt("Mode", 7);
        HeadlightSettings held = HeadlightSettings.load(odd);
        if (held.focus != HeadlightSettings.FOCUS_STEPS || held.tilt != 45 || held.turn != -45 || held.mode != HeadlightSettings.Mode.SIGNAL) {
            helper.fail("out-of-range values should be clamped: " + held.save());
            return;
        }
        helper.succeed();
    }
}
