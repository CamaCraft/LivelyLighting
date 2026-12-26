package net.cama.livelylighting.client;

import me.jellysquid.mods.sodium.client.gui.options.Option;
import me.jellysquid.mods.sodium.client.gui.options.control.Control;
import me.jellysquid.mods.sodium.client.gui.options.control.ControlElement;
import me.jellysquid.mods.sodium.client.util.Dim2i;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.CommonInputs;
import net.minecraft.network.chat.Component;

/** A button in a row of Embeddium's video settings, which has none of its own (0.14.0). Its option holds nothing. */
record ButtonControl(Option<Boolean> option, Component label, Runnable action) implements Control<Boolean> {
    @Override
    public Option<Boolean> getOption() {
        return option;
    }

    @Override
    public ControlElement<Boolean> createElement(Dim2i dim) {
        return new Element(this, dim);
    }

    @Override
    public int getMaxWidth() {
        return 60;
    }

    private static final class Element extends ControlElement<Boolean> {
        private static final int COLOUR = 0xFFFFFFFF, PADDING = 5;
        private final ButtonControl button;

        private Element(ButtonControl button, Dim2i dim) {
            super(button.option, dim);
            this.button = button;
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            super.render(graphics, mouseX, mouseY, delta);
            int right = dim.getLimitX() - 6, left = right - getStringWidth(button.label) - 2 * PADDING;
            drawBorder(graphics, left, dim.y() + 2, right, dim.getLimitY() - 2, COLOUR);
            drawString(graphics, button.label, left + PADDING, dim.getCenterY() - 4, COLOUR);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int mouseButton) {
            return mouseButton == 0 && dim.containsCursor(mouseX, mouseY) && press();
        }

        @Override
        public boolean keyPressed(int key, int scanCode, int modifiers) {
            return isFocused() && CommonInputs.selected(key) && press();
        }

        private boolean press() {
            button.action.run();
            playClickSound();
            return true;
        }
    }
}
