package net.cama.livelylighting.mixin.client;

import net.cama.livelylighting.client.dynamic.ClientLights;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every chunk packet as it comes (0.11.5), before Valkyrien Skies holds a ship chunk whose ship the client doesn't know yet
 * (it does so after the packet's thread check; this is at the head, so it runs first on the render thread's pass). A lamp of
 * the world that went where no ship was known waits longer for its ship when one is on its way. Changes nothing.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerShipChunksMixin {
    @Shadow
    private ClientLevel level;

    @Inject(method = "handleLevelChunkWithLight", at = @At("HEAD"))
    private void livelylighting$chunkPacket(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        // the network thread's pass only hands the packet on to the render thread
        if (!Minecraft.getInstance().isSameThread()) return;
        ClientLights.chunkPacket(level, packet.getX(), packet.getZ());
    }
}
