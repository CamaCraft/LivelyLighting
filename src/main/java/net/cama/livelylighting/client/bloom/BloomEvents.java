package net.cama.livelylighting.client.bloom;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.cama.livelylighting.LivelyConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/** When the {@link Bloom} is drawn and looks for light sources, and its command. */
public final class BloomEvents {
    private BloomEvents() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(BloomEvents::onClientTick);
        // before a mod that draws the level once more at the end of a frame, for a screen that shows what a camera sees
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, BloomEvents::onRenderTick);
        MinecraftForge.EVENT_BUS.addListener(BloomEvents::onRenderLevelStage);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, BloomEvents::afterAllOfAStage);
        MinecraftForge.EVENT_BUS.addListener(BloomEvents::onLevelUnload);
        MinecraftForge.EVENT_BUS.addListener(BloomEvents::onRegisterCommands);
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ClientLevel level = Minecraft.getInstance().level;
        boolean active = Bloom.active();
        EmitterVolume.tick(level, active);
        MovingLamps.tick(level, active);
        InstancedLamps.tick(level, active);
        if (!active || level == null) Bloom.free();
    }

    private static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) Bloom.frameStarts();
        else Bloom.frameEnds();
    }

    private static void onRenderLevelStage(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        // the last stage is handed the projection in the place of the pose, and those of the chunk layers may come with a ship's
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY || stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES
                || stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            Bloom.view(event.getPoseStack().last().pose(), event.getProjectionMatrix());
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            InstancedLamps.entitiesDrawn(event);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            Bloom.render(event.getProjectionMatrix(), event.getCamera(), event.getPartialTick());
        }
    }

    /** When every mod has drawn what it draws at a stage: a laser is part of what lies behind glass. */
    private static void afterAllOfAStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) Bloom.blockEntitiesDrawn();
        else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) Bloom.allDrawn();
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        EmitterVolume.levelUnloaded();
        MovingLamps.forget();
    }

    /** A block of the client's world became another. */
    public static void blockChanged(BlockPos pos, BlockState before, BlockState now) {
        // nearly every change ends here: neither of the two shines
        if (LampCells.isKnownDark(before) && LampCells.isKnownDark(now)) return;
        EmitterVolume.blockChanged(pos.getX(), pos.getY(), pos.getZ());
        MovingLamps.blockChanged(pos);
    }

    /** For this client alone; every other word after these goes on to the server's command. */
    private static void onRegisterCommands(RegisterClientCommandsEvent event) {
        for (String name : new String[]{"livelylighting", "ll"}) event.getDispatcher().register(Commands.literal(name).then(command()));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("bloom")
                .executes(context -> say(context.getSource(), LivelyConfig.get().client.bloom))
                .then(Commands.literal("on").executes(context -> set(context.getSource(), true)))
                .then(Commands.literal("off").executes(context -> set(context.getSource(), false)));
    }

    private static int set(CommandSourceStack source, boolean on) {
        LivelyConfig.get().client.bloom = on;
        LivelyConfig.save();
        return say(source, on);
    }

    private static int say(CommandSourceStack source, boolean on) {
        String key = !on ? "off" : Bloom.hasFailed() ? "failed" : Bloom.active() ? "on" : "on_shader_pack";
        source.sendSuccess(() -> Component.translatable("commands.livelylighting.bloom." + key), false);
        return on ? 1 : 0;
    }
}
