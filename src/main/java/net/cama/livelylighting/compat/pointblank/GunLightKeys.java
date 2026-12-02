package net.cama.livelylighting.compat.pointblank;

import net.cama.livelylighting.LivelyLighting;
import net.cama.livelylighting.dynamiclighting.engine.LightCalculator;
import net.camacraft.camafy.network.CamafyChannel;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The client's half of the gun lights' switch (0.12.1): with a Point Blank gun in the main hand that carries a switchable light, a
 * press of the swap-hands key (F unless rebound) is taken before the game handles it and sent to the server, which switches the
 * light ({@link PointBlankGuns#serverSwitch}). Point Blank itself swallows that key for every gun that can't go in the off hand,
 * so on those it did nothing before; sneaking keeps the plain swap for the few guns that can (the TMP, the M950). No key of its
 * own. The gun's tooltip names the light, whether it is on, and the key.
 *
 * <p>Cost: one {@code isInstance} a tick while a gun is held; the attachment list is searched again only when the held stack's
 * tag is a new one (the server's sync makes a new tag for every change).
 */
@Mod.EventBusSubscriber(modid = LivelyLighting.MODID, value = Dist.CLIENT)
public final class GunLightKeys {
    private static CompoundTag seenTag;
    private static int seenVersion = -1;
    private static boolean seenSwitchable;
    private static boolean wasDown;
    private static long lastHint = Long.MIN_VALUE / 2;

    private GunLightKeys() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !PointBlankGuns.LOADED) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.screen != null || player.isShiftKeyDown()) return;
        ItemStack held = player.getMainHandItem();
        if (!PointBlankGuns.isGun(held)) return;
        CompoundTag tag = held.getTag();
        int version = LightCalculator.definitionsVersion();
        if (tag != seenTag || version != seenVersion) {
            seenTag = tag;
            seenVersion = version;
            seenSwitchable = PointBlankGuns.switchableIn(tag) != null;
        }
        if (!seenSwitchable) return;
        CamafyChannel net = GunLightNet.channel();
        // a server without the channel has nothing to switch: the key is left to the game, and a press says why (0.12.2: the
        // key did nothing at all on a server without Lively Lighting 0.12.1, and Point Blank swallows it for most guns)
        if (net == null || mc.getConnection() == null || !net.raw().isRemotePresent(mc.getConnection().getConnection())) {
            boolean down = mc.options.keySwapOffhand.isDown();
            long now = player.level().getGameTime();
            if (down && !wasDown && now - lastHint > 100) {
                lastHint = now;
                player.displayClientMessage(Component.literal("This server can't switch gun lights (it needs Lively Lighting 0.12.1 or newer)")
                        .withStyle(ChatFormatting.GRAY), true);
            }
            wasDown = down;
            return;
        }
        int presses = 0;
        while (mc.options.keySwapOffhand.consumeClick()) presses++;
        for (int i = 0; i < Math.min(2, presses); i++) net.toServer(new GunLightNet.Switch());
    }

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (!PointBlankGuns.isGun(stack)) return;
        CompoundTag light = PointBlankGuns.switchableIn(stack.getTag());
        if (light == null) return;
        boolean on = light.getBoolean("on");
        Component key = Minecraft.getInstance().options.keySwapOffhand.getTranslatedKeyMessage();
        event.getToolTip().add(Component.literal("Light: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(on ? "on" : "off").withStyle(on ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY))
                .append(Component.literal(" (").withStyle(ChatFormatting.DARK_GRAY))
                .append(key.copy().withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(" switches it)").withStyle(ChatFormatting.DARK_GRAY)));
    }
}
