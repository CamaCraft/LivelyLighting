package net.cama.livelylighting.client.headlight;

import net.cama.livelylighting.headlight.HeadlightBlockEntity;
import net.cama.livelylighting.headlight.HeadlightNet;
import net.cama.livelylighting.headlight.HeadlightSettings;
import net.cama.livelylighting.headlight.Headlights;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * The headlight on the client (0.13.0): its lens tinted with its light's colour in the world and on the item, its settings
 * screen when the server opens it, and the camera's place for leaving out headlights too far off to draw.
 */
public final class HeadlightClient {
    private HeadlightClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(HeadlightClient::blockColours);
        modBus.addListener(HeadlightClient::itemColours);
        Headlights.clientCamera = () -> Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        HeadlightNet.clientOpen = HeadlightClient::open;
    }

    private static void blockColours(RegisterColorHandlersEvent.Block event) {
        event.register((state, level, pos, tint) -> {
            if (tint != 0) return -1;
            if (level != null && pos != null && level.getBlockEntity(pos) instanceof HeadlightBlockEntity be) return be.settings().lensColour();
            return HeadlightSettings.WARM_WHITE;
        }, Headlights.HEADLIGHT.get());
    }

    private static void itemColours(RegisterColorHandlersEvent.Item event) {
        event.register((stack, tint) -> tint == 0 ? HeadlightSettings.ofItem(stack).lensColour() : -1, Headlights.HEADLIGHT_ITEM.get());
    }

    private static void open(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (mc.level.getBlockEntity(pos) instanceof HeadlightBlockEntity be) mc.setScreen(new HeadlightScreen(pos, be.settings().copy()));
    }
}
