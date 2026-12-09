package net.cama.livelylighting.client.headlight;

import net.cama.livelylighting.headlight.HeadlightBlock;
import net.cama.livelylighting.headlight.HeadlightBlockEntity;
import net.cama.livelylighting.headlight.HeadlightNet;
import net.cama.livelylighting.headlight.HeadlightSettings;
import net.camacraft.camafy.client.gui.theme.DashboardTheme;
import net.camacraft.camafy.client.gui.theme.ThemedButton;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A headlight's settings (0.13.0), in the CamaCraft dashboard look: its beam from a wide flood to a narrow spot, a tilt and a
 * turn of up to 45 degrees in steps of 5, how it takes its redstone signal, and its colour washed out. Each change is sent to
 * the server at once, which sets it and tells every client, so the beam moves while the screen is open; the world is left
 * undimmed behind the panel to watch it. Opened by the server when a headlight is clicked with an empty hand.
 */
public final class HeadlightScreen extends Screen {
    private static final int W = 260, H = 214, ROW = 24, LABEL = 70;
    private final BlockPos pos;
    private final HeadlightSettings s;
    private int left, top;

    public HeadlightScreen(BlockPos pos, HeadlightSettings settings) {
        super(Component.translatable("block.livelylighting.headlight"));
        this.pos = pos;
        this.s = settings;
    }

    /** The headlight this screen sets (for tests). */
    public BlockPos pos() {
        return pos;
    }

    /** The settings shown (for tests). */
    public HeadlightSettings shown() {
        return s;
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = Math.max(2, (height - H) / 2);
        int controls = left + LABEL + 8, span = W - LABEL - 16;
        int y = top + 30;
        // the beam: wider to the left, narrower to the right
        stepper(controls, y, span, "beam", -1, 1, d -> s.focus = HeadlightSettings.clampFocus(s.focus + d),
                s.focus > 0, s.focus < HeadlightSettings.FOCUS_STEPS);
        y += ROW;
        stepper(controls, y, span, "tilt", -HeadlightSettings.AIM_STEP, HeadlightSettings.AIM_STEP, d -> s.tilt = HeadlightSettings.clampAim(s.tilt + d),
                s.tilt > -HeadlightSettings.MAX_AIM, s.tilt < HeadlightSettings.MAX_AIM);
        y += ROW;
        stepper(controls, y, span, "turn", -HeadlightSettings.AIM_STEP, HeadlightSettings.AIM_STEP, d -> s.turn = HeadlightSettings.clampAim(s.turn + d),
                s.turn > -HeadlightSettings.MAX_AIM, s.turn < HeadlightSettings.MAX_AIM);
        y += ROW;
        // the redstone mode: three segments
        HeadlightSettings.Mode[] modes = HeadlightSettings.Mode.values();
        int seg = (span - 2 * (modes.length - 1)) / modes.length;
        for (int i = 0; i < modes.length; i++) {
            HeadlightSettings.Mode m = modes[i];
            String name = m.name().toLowerCase(java.util.Locale.ROOT);
            addRenderableWidget(ThemedButton.of(Component.translatable("screen.livelylighting.headlight.mode." + name), controls + i * (seg + 2), y + 4, seg, 16, b -> {
                        s.mode = m;
                        send(false);
                    }).selected(s.mode == m)
                    .tooltip(Component.translatable("block.livelylighting.headlight.mode." + name)));
        }
        y += ROW;
        // the colour: washed out here, given with a dye in the world
        addRenderableWidget(ThemedButton.of(Component.translatable("screen.livelylighting.headlight.clear"), left + W - 8 - 64, y + 4, 64, 16, b -> {
                    s.colour = HeadlightSettings.NO_COLOUR;
                    send(true);
                }).active(s.coloured())
                .tooltip(Component.translatable("screen.livelylighting.headlight.clear.tip")));
        addRenderableWidget(ThemedButton.of(Component.translatable("gui.done"), left + (W - 90) / 2, top + H - 24, 90, 18, b -> onClose()));
    }

    private void stepper(int x, int y, int span, String what, int less, int more, java.util.function.IntConsumer step, boolean canLess, boolean canMore) {
        addRenderableWidget(ThemedButton.of(Component.literal("<"), x, y + 4, 20, 16, b -> {
            step.accept(less);
            send(false);
        }).active(canLess).tooltip(Component.translatable("screen.livelylighting.headlight." + what + ".less")));
        addRenderableWidget(ThemedButton.of(Component.literal(">"), x + span - 20, y + 4, 20, 16, b -> {
            step.accept(more);
            send(false);
        }).active(canMore).tooltip(Component.translatable("screen.livelylighting.headlight." + what + ".more")));
    }

    private void send(boolean clearColour) {
        HeadlightNet.send(pos, s, clearColour);
        // the buttons that reach an end are greyed, the chosen mode marked
        rebuildWidgets();
    }

    @Override
    public void tick() {
        // closed when the headlight is gone (broken, its chunk left behind)
        if (minecraft == null || minecraft.level == null || !(minecraft.level.getBlockEntity(pos) instanceof HeadlightBlockEntity be)) {
            onClose();
            return;
        }
        // a colour given while the screen is open (another player's dye)
        if (be.settings().colour != s.colour) {
            s.colour = be.settings().colour;
            rebuildWidgets();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // no dimming of the world behind: the beam is what is being set
        DashboardTheme.panel(g, left, top, W, H);
        int lens = s.lensColour() | 0xFF000000;
        DashboardTheme.header(g, left, top, W, 22, lens);
        g.drawString(font, title.copy().withStyle(ChatFormatting.BOLD), left + 10, top + 7, DashboardTheme.TEXT, false);
        int level = 0;
        if (minecraft != null && minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof HeadlightBlockEntity be) {
            level = s.level(be.power());
        }
        Component chip = level > 0 ? Component.translatable("screen.livelylighting.headlight.on", level) : Component.translatable("screen.livelylighting.headlight.off");
        DashboardTheme.chip(g, font, chip, left + W - 6, top + 3, level > 0 ? DashboardTheme.GOOD : DashboardTheme.MUTED);
        int y = top + 30;
        String[] rows = {"beam", "tilt", "turn", "redstone", "colour"};
        for (String row : rows) {
            DashboardTheme.card(g, left + 4, y, W - 8, ROW - 2);
            g.drawString(font, Component.translatable("screen.livelylighting.headlight." + row), left + 10, y + 8, DashboardTheme.MUTED, false);
            y += ROW;
        }
        int controls = left + LABEL + 8, span = W - LABEL - 16;
        centred(g, Component.literal(s.describeBeam()), controls + span / 2, top + 30 + 8);
        centred(g, aim(s.tilt, "up", "down", "level"), controls + span / 2, top + 30 + ROW + 8);
        centred(g, aim(s.turn, "right", "left", "straight"), controls + span / 2, top + 30 + 2 * ROW + 8);
        // the colour: a swatch of the lens and its name
        int cy = top + 30 + 4 * ROW;
        g.fill(controls, cy + 5, controls + 12, cy + 17, DashboardTheme.LINE);
        g.fill(controls + 1, cy + 6, controls + 11, cy + 16, lens);
        g.drawString(font, Component.literal(s.describeColour()), controls + 18, cy + 8, DashboardTheme.TEXT, false);
        DashboardTheme.wrapped(g, font, Component.translatable("screen.livelylighting.headlight.hint"), left + 10, top + 30 + 5 * ROW + 4, W - 20, 3, DashboardTheme.MUTED);
        super.render(g, mouseX, mouseY, partialTick);
    }

    private void centred(GuiGraphics g, Component text, int x, int y) {
        g.drawString(font, text, x - font.width(text) / 2, y, DashboardTheme.TEXT, false);
    }

    private static Component aim(int degrees, String more, String less, String none) {
        if (degrees == 0) return Component.translatable("screen.livelylighting.headlight.aim." + none);
        return Component.translatable("screen.livelylighting.headlight.aim." + (degrees > 0 ? more : less), Math.abs(degrees));
    }

    /** Whether the headlight shown here still stands (for tests). */
    public boolean standing() {
        if (minecraft == null || minecraft.level == null) return false;
        BlockState state = minecraft.level.getBlockState(pos);
        return state.getBlock() instanceof HeadlightBlock;
    }
}
