package net.cama.livelylighting.compat.pointblank;

import com.mojang.logging.LogUtils;
import net.cama.livelylighting.LivelyLighting;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Set;

/**
 * One line in the server's log at its start (0.12.2): which Point Blank attachments the swap-hands key switches here (from the item
 * definitions that ask an attachment for {@code on}), or a warning that none does. A server without those definitions answered every
 * press with nothing, and nobody could tell why.
 */
@Mod.EventBusSubscriber(modid = LivelyLighting.MODID)
public final class GunLightServer {
    private GunLightServer() {}

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        if (!PointBlankGuns.LOADED) return;
        Set<String> ids = PointBlankGuns.switchable();
        if (ids.isEmpty()) {
            LogUtils.getLogger().warn("Lively Lighting: no Point Blank attachment is switchable on this server: the swap-hands key switches "
                    + "nothing (an item definition in config/livelylighting/item_definitions asking an attachment for \"on\", such as the "
                    + "pack's pointblank_tactical_laser.json, makes one switchable)");
        } else {
            LogUtils.getLogger().info("Lively Lighting: the swap-hands key switches these Point Blank attachments on a gun in hand: {}", ids);
        }
    }
}
