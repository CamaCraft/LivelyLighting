package net.cama.livelylighting.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.cama.livelylighting.dynamiclighting.engine.LightManager;
import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.LivelyLighting;
import net.cama.livelylighting.data.LivelyLightingData;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.SharedSuggestionProvider;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

public class LivelyLightingCommand {
    /**
     * The staff subcommands (reload, purge, toggle for another entity, add, remove, config): operator level 2, or the
     * permission {@code livelylighting.command.livelylighting} from the server's permissions mod (Camafy's
     * {@code Permissions}). {@code toggle} for oneself and {@code sound} are everyone's.
     */
    private static final Predicate<CommandSourceStack> STAFF = Permissions.require(LivelyLighting.MODID, "command.livelylighting", 2);

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> command = Commands.literal("livelylighting");
        registerSubCommands(command);
        dispatcher.register(command);

        LiteralArgumentBuilder<CommandSourceStack> alias = Commands.literal("ll");
        registerSubCommands(alias);
        dispatcher.register(alias);
    }

    private static void registerSubCommands(LiteralArgumentBuilder<CommandSourceStack> builder) {
        builder
            .then(Commands.literal("reload")
                .requires(STAFF)
                .executes(LivelyLightingCommand::reloadConfig))
            .then(Commands.literal("purge")
                .requires(STAFF)
                .executes(LivelyLightingCommand::purgeLights)
                .then(Commands.literal("all")
                    .executes(LivelyLightingCommand::purgeEveryLightBlock)))
            .then(Commands.literal("toggle")
                .executes(LivelyLightingCommand::toggleSelf)
                .then(Commands.argument("target", EntityArgument.entity())
                    .requires(STAFF)
                    .executes(LivelyLightingCommand::toggleTarget)))
            .then(Commands.literal("sound")
                .then(Commands.literal("on")
                    .executes(context -> toggleSound(context, true)))
                .then(Commands.literal("off")
                    .executes(context -> toggleSound(context, false))))
            .then(Commands.literal("add")
                .requires(STAFF)
                .then(Commands.argument("target", EntityArgument.entity())
                    .then(Commands.argument("level", IntegerArgumentType.integer(1, 15))
                        .executes(LivelyLightingCommand::addEntity))))
            .then(Commands.literal("remove")
                .requires(STAFF)
                .then(Commands.argument("target", EntityArgument.entity())
                    .executes(LivelyLightingCommand::removeEntity)))
            .then(Commands.literal("config")
                .requires(STAFF)
                .then(Commands.argument("option", StringArgumentType.word())
                    .suggests(LivelyLightingCommand::suggestOptions)
                    .then(Commands.argument("value", StringArgumentType.greedyString())
                        .suggests(LivelyLightingCommand::suggestValues)
                        .executes(LivelyLightingCommand::setConfig))));
    }

    // ---- what the config subcommand offers while it is typed (0.11.5) --------------------------------------------------

    /** The values a text option takes, beside whatever it holds now. */
    private static final Map<String, List<String>> CHOICES = Map.of(
            "lighting_mode", List.of("client", "server_blocks", "hybrid"),
            "client.renderer", List.of("auto", "shader", "lightmap", "off"),
            "client.falloff", List.of("diamond", "round"),
            "client.transmission", List.of("voxel", "off"));

    /** Every option the command can set: the settings' own names, {@code client.} and {@code experimental.} ones prefixed. */
    private static List<String> optionNames() {
        List<String> out = new ArrayList<>();
        addOptions(out, LivelyConfig.class, "");
        addOptions(out, LivelyConfig.Client.class, "client.");
        addOptions(out, LivelyConfig.Experimental.class, "experimental.");
        return out;
    }

    private static void addOptions(List<String> out, Class<?> type, String prefix) {
        for (Field f : type.getFields()) {
            if (Modifier.isStatic(f.getModifiers()) || !settable(f.getType())) continue;
            out.add(prefix + f.getName());
        }
    }

    private static boolean settable(Class<?> type) {
        return type == boolean.class || type == int.class || type == long.class || type == float.class || type == double.class || type == String.class;
    }

    /** The field an option names and the object holding it; null for none. */
    @Nullable
    private static Object[] fieldOf(LivelyConfig config, String option) {
        try {
            if (option.startsWith("experimental.")) return new Object[]{LivelyConfig.Experimental.class.getField(option.substring(13)), config.experimental};
            if (option.startsWith("client.")) return new Object[]{LivelyConfig.Client.class.getField(option.substring(7)), config.client};
            Field f = LivelyConfig.class.getField(option);
            return Modifier.isStatic(f.getModifiers()) ? null : new Object[]{f, config};
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    private static CompletableFuture<Suggestions> suggestOptions(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(optionNames(), builder);
    }

    /** A boolean's two values, a text option's choices, and the value the option holds now (marked "now"). */
    private static CompletableFuture<Suggestions> suggestValues(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        String option = StringArgumentType.getString(context, "option");
        Object[] at = fieldOf(LivelyConfig.get(), option);
        if (at == null) return builder.buildFuture();
        Field field = (Field) at[0];
        String current;
        try {
            Object v = field.get(at[1]);
            current = v == null ? null : String.valueOf(v);
        } catch (IllegalAccessException e) {
            current = null;
        }
        java.util.LinkedHashSet<String> values = new java.util.LinkedHashSet<>();
        if (field.getType() == boolean.class) {
            values.add("true");
            values.add("false");
        }
        values.addAll(CHOICES.getOrDefault(option, List.of()));
        if (current != null) values.add(current);
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        for (String v : values) {
            if (!v.toLowerCase(Locale.ROOT).startsWith(typed)) continue;
            if (v.equals(current)) builder.suggest(v, Component.literal("now"));
            else builder.suggest(v);
        }
        return builder.buildFuture();
    }

    private static int reloadConfig(CommandContext<CommandSourceStack> context) {
        LightManager.purgeAllLights(context.getSource().getServer()); // purge lights after reload
        LightManager.reloadConfig();
        context.getSource().sendSuccess(() -> Component.literal("LivelyLighting config reloaded!"), true);
        return 1;
    }

    private static int purgeLights(CommandContext<CommandSourceStack> context) {
        LightManager.PurgeResult result = LightManager.purgeAllLights(context.getSource().getServer(), false);
        context.getSource().sendSuccess(() -> Component.literal(result.describe()), true);
        return 1;
    }

    /**
     * {@code /ll purge all}: besides the mod's own records, every minecraft:light block in the
     * loaded chunks around the players and in the loaded ships' shipyards goes, recorded or not.
     * For light blocks the mod lost track of (a crash before the records were saved); a light
     * block placed on purpose in that area goes too, so the positions are logged.
     */
    private static int purgeEveryLightBlock(CommandContext<CommandSourceStack> context) {
        LightManager.PurgeResult result = LightManager.purgeAllLights(context.getSource().getServer(), true);
        context.getSource().sendSuccess(() -> Component.literal(result.describe()), true);
        return 1;
    }

    private static int toggleSelf(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Entity entity = context.getSource().getEntityOrException();
        return toggleEntity(context, entity);
    }

    private static int toggleTarget(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Entity entity = EntityArgument.getEntity(context, "target");
        return toggleEntity(context, entity);
    }

    private static int toggleEntity(CommandContext<CommandSourceStack> context, Entity entity) {
        ServerLevel level = (ServerLevel) entity.level();
        LivelyLightingData data = LivelyLightingData.get(level);
        data.toggleEntity(entity.getUUID());
        net.cama.livelylighting.source.LightModes.broadcastMode(level.getServer());
        
        boolean disabled = data.isEntityDisabled(entity.getUUID());
        String status = disabled ? "disabled" : "enabled";
        context.getSource().sendSuccess(() -> Component.literal("Dynamic lighting " + status + " for " + entity.getName().getString()), true);
        return 1;
    }
    
    private static int toggleSound(CommandContext<CommandSourceStack> context, boolean enable) throws CommandSyntaxException {
        Entity entity = context.getSource().getEntityOrException();
        if (entity instanceof Player) {
            LivelyLightingData data = LivelyLightingData.get((ServerLevel) entity.level());
            boolean currentlyDisabled = data.arePlayerSoundsDisabled(entity.getUUID());
            if (enable) {
                if (currentlyDisabled) {
                    data.togglePlayerSounds(entity.getUUID());
                    context.getSource().sendSuccess(() -> Component.literal("Dynamic lighting sounds enabled."), true);
                } else {
                    context.getSource().sendSuccess(() -> Component.literal("Dynamic lighting sounds are already enabled."), false);
                }
            } else {
                if (!currentlyDisabled) {
                    data.togglePlayerSounds(entity.getUUID());
                    context.getSource().sendSuccess(() -> Component.literal("Dynamic lighting sounds disabled."), true);
                } else {
                    context.getSource().sendSuccess(() -> Component.literal("Dynamic lighting sounds are already disabled."), false);
                }
            }
            // the clients that play the effects of the lights they draw learn it too (0.10.1)
            net.cama.livelylighting.source.LightModes.broadcastMode(context.getSource().getServer());
        }
        return 1;
    }

    private static int addEntity(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Entity entity = EntityArgument.getEntity(context, "target");
        int level = IntegerArgumentType.getInteger(context, "level");
        
        ServerLevel world = (ServerLevel) entity.level();
        LivelyLightingData data = LivelyLightingData.get(world);
        data.addForcedEntity(entity.getUUID(), level);
        net.cama.livelylighting.source.LightModes.broadcastMode(world.getServer());
        
        context.getSource().sendSuccess(() -> Component.literal("Added dynamic lighting (Level " + level + ") for " + entity.getName().getString()), true);
        return 1;
    }

    private static int removeEntity(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Entity entity = EntityArgument.getEntity(context, "target");
        
        ServerLevel world = (ServerLevel) entity.level();
        LivelyLightingData data = LivelyLightingData.get(world);
        data.removeForcedEntity(entity.getUUID());
        net.cama.livelylighting.source.LightModes.broadcastMode(world.getServer());
        
        context.getSource().sendSuccess(() -> Component.literal("Removed forced dynamic lighting for " + entity.getName().getString()), true);
        return 1;
    }

    private static int setConfig(CommandContext<CommandSourceStack> context) {
        String option = StringArgumentType.getString(context, "option");
        String value = StringArgumentType.getString(context, "value");
        
        LivelyConfig config = LivelyConfig.get();
        try {
            Field field = null;
            Object target = config;
            
            if (option.startsWith("experimental.")) {
                field = LivelyConfig.Experimental.class.getField(option.substring(13));
                target = config.experimental;
            } else if (option.startsWith("client.")) {
                field = LivelyConfig.Client.class.getField(option.substring(7));
                target = config.client;
            } else {
                field = LivelyConfig.class.getField(option);
            }
            
            if (field.getType() == boolean.class) {
                // "true" or "false" only: anything else used to be read as false
                if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) throw new NumberFormatException(value);
                field.setBoolean(target, Boolean.parseBoolean(value));
            } else if (field.getType() == int.class) {
                field.setInt(target, Integer.parseInt(value.trim()));
            } else if (field.getType() == long.class) {
                field.setLong(target, Long.parseLong(value.trim()));
            } else if (field.getType() == float.class) {
                float f = Float.parseFloat(value.trim());
                if (!Float.isFinite(f)) throw new NumberFormatException(value);
                field.setFloat(target, f);
            } else if (field.getType() == double.class) {
                double d = Double.parseDouble(value.trim());
                if (!Double.isFinite(d)) throw new NumberFormatException(value);
                field.setDouble(target, d);
            } else if (field.getType() == String.class) {
                field.set(target, value);
            } else {
                context.getSource().sendFailure(Component.literal("Cannot modify this config option via command."));
                return 0;
            }
            
            LivelyConfig.save();
            LightManager.reloadConfig();
            net.cama.livelylighting.source.LightModes.broadcastMode(context.getSource().getServer());
            
            // Purge lights if the mod was disabled
            if (option.equals("enable") && !config.enable) {
                LightManager.purgeAllLights(context.getSource().getServer());
            }

            context.getSource().sendSuccess(() -> Component.literal("Config option '" + option + "' set to " + value), true);
            return 1;
        } catch (NoSuchFieldException e) {
            context.getSource().sendFailure(Component.literal("Unknown config option: " + option));
        } catch (IllegalAccessException | NumberFormatException e) {
            context.getSource().sendFailure(Component.literal("Invalid value for option: " + option));
        }
        return 0;
    }
}
