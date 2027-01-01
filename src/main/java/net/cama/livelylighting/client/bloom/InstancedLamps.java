package net.cama.livelylighting.client.bloom;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * Lamps in minecarts and block displays that Flywheel draws in the place of the game's renderers, as Vanillin has it do. None
 * of that comes past {@link ItemGlows}, so the game's renderer is run once more, into nothing, and notes where the block is.
 */
final class InstancedLamps {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final double REACH = 64;

    private static final Nothing nothing = new Nothing();
    private static List<Entity> carriers = List.of();
    private static boolean failed;

    private InstancedLamps() {}

    /** Takes what a renderer draws and throws it away. A buffer of the game's, because some mods fill those in ways of their own. */
    private static final class Nothing implements MultiBufferSource {
        private final BufferBuilder buffer = new BufferBuilder(4096);
        private @Nullable RenderType type;

        @Override
        public VertexConsumer getBuffer(RenderType wanted) {
            if (type != wanted) {
                empty();
                buffer.begin(wanted.mode(), wanted.format());
                type = wanted;
            }
            return buffer;
        }

        void empty() {
            type = null;
            if (!buffer.building()) return;
            BufferBuilder.RenderedBuffer drawn = buffer.endOrDiscardIfEmpty();
            if (drawn != null) drawn.release();
        }
    }

    /** Once a client tick: which entities near the camera carry a lamp. */
    static void tick(@Nullable ClientLevel level, boolean active) {
        carriers = List.of();
        if (level == null || !active || failed || !ModPresence.isLoaded("flywheel")) return;
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        for (Entity entity : level.entitiesForRendering()) {
            BlockState state = carriedBy(entity);
            if (state == null || !LampCells.isEmitter(LampCells.cellOf(state)) || entity.distanceToSqr(camera) > REACH * REACH) continue;
            if (carriers.isEmpty()) carriers = new ArrayList<>();
            carriers.add(entity);
        }
    }

    private static @Nullable BlockState carriedBy(Entity entity) {
        if (entity instanceof AbstractMinecart cart) return cart.getDisplayBlockState();
        if (!(entity instanceof Display.BlockDisplay display)) return null;
        Display.BlockDisplay.BlockRenderState shown = display.blockRenderState();
        return shown == null ? null : shown.blockState();
    }

    /** The game has drawn its entities. One it drew with a renderer of its own is known already and is not noted twice. */
    static void entitiesDrawn(RenderLevelStageEvent event) {
        if (carriers.isEmpty() || !Bloom.isDrawing() || Bloom.isDrawingBehindPortal()) return;
        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        Vec3 camera = event.getCamera().getPosition();
        float partialTick = event.getPartialTick();
        // of its own: the game checks that nobody left anything on the level's, as a renderer that fails would
        PoseStack pose = new PoseStack();
        pose.last().pose().set(event.getPoseStack().last().pose());
        pose.last().normal().set(event.getPoseStack().last().normal());
        try {
            for (Entity entity : carriers) {
                if (entity.isRemoved() || !dispatcher.shouldRender(entity, event.getFrustum(), camera.x, camera.y, camera.z)) continue;
                // where the game would draw it
                double x = Mth.lerp(partialTick, entity.xOld, entity.getX()) - camera.x, y = Mth.lerp(partialTick, entity.yOld, entity.getY()) - camera.y;
                double z = Mth.lerp(partialTick, entity.zOld, entity.getZ()) - camera.z;
                dispatcher.render(entity, x, y, z, Mth.lerp(partialTick, entity.yRotO, entity.getYRot()), partialTick, pose, nothing,
                        LightTexture.FULL_BRIGHT);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Bloom: the lamps in minecarts and block displays could not be read", e);
            failed = true;
        } finally {
            nothing.empty();
        }
    }
}
