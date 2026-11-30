package net.cama.livelylighting.compat.pointblank;

import net.cama.livelylighting.LivelyLighting;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * The gun lights' channel (0.12.1), {@code livelylighting:gun_lights}, optional on both sides and only where Point Blank is loaded:
 * one serverbound message, {@code Switch}, a press of the swap-hands key with a gun in hand that carries a switchable light
 * ({@link PointBlankGuns}, sent by {@link GunLightKeys}). It carries nothing; the server reads the gun from the player's own hand.
 */
@Mod.EventBusSubscriber(modid = LivelyLighting.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class GunLightNet {
    @Nullable
    private static CamafyChannel net;

    private GunLightNet() {}

    @SubscribeEvent
    public static void onSetup(FMLCommonSetupEvent event) {
        if (!PointBlankGuns.LOADED || !ModList.get().isLoaded("camafy")) return;
        event.enqueueWork(GunLightNet::register);
    }

    private static void register() {
        if (net != null) return;
        net = CamafyChannel.createOptional(ResourceLocation.fromNamespaceAndPath(LivelyLighting.MODID, "gun_lights"), "1");
        net.serverbound(Switch.class, Switch::encode, Switch::decode, Switch::handle);
    }

    /** The channel, null where it isn't registered (no Point Blank). */
    @Nullable
    static CamafyChannel channel() {
        return net;
    }

    record Switch() {
        static void encode(Switch msg, FriendlyByteBuf buf) {
        }

        static Switch decode(FriendlyByteBuf buf) {
            return new Switch();
        }

        static void handle(Switch msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, PointBlankGuns::serverSwitch);
        }
    }
}
