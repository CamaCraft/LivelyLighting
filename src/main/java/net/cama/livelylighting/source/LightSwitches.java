package net.cama.livelylighting.source;

import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.LivelyLighting;
import net.cama.livelylighting.dynamiclighting.engine.LightCalculator;
import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.cama.livelylighting.dynamiclighting.sound.SoundData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The click of a light switched in the hand (0.12.4): a light whose item definition asks its stack's tag for a value (the pack's
 * flashlight and laser pointer, which a script switches by their tag {@code on}; a laser or light on a Point Blank gun, which the
 * swap-hands key switches in the attachment's compound, {@code compat.pointblank}) clicks when it is switched, for its holder and
 * everyone near. The server watches each player's two hands once a tick: when the stack in the same slot, of the same item, starts
 * or stops matching one of its tag-keyed definitions, it plays {@code toggle_sound_on} or {@code toggle_sound_off} at the hand,
 * to every player in hearing (the holder included: a sound a script plays with {@code player.playSound} on the server leaves the
 * holder out, as the game expects the holder's own client to play it, so the scripted flashlight was silent for whoever switched
 * it). A definition's own {@code "toggle_sound"} / {@code "toggle_sound_off"} wins ({@code "none"} for silence). Taking a lit light
 * out or putting it away is no switch and plays nothing ({@code activate_sounds}, {@code deactivate_sounds} are for that).
 *
 * <p>Cost: per player and tick, for each hand one item lookup; only for an item with a tag-keyed definition, the tag compared
 * with its definitions (a few compares). Nothing at all with {@code toggle_sounds} off.
 */
@Mod.EventBusSubscriber(modid = LivelyLighting.MODID)
public final class LightSwitches {
    private LightSwitches() {}

    private static final class Hand {
        int slot = Integer.MIN_VALUE;
        @Nullable
        Item item;
        /** The tag-keyed definition that applied last tick, null for none. */
        @Nullable
        LightData lit;
    }

    private static final class Hands {
        final Hand main = new Hand(), off = new Hand();
    }

    /** Each player's hands as seen last tick (the server thread only). */
    private static final Map<Player, Hands> SEEN = new WeakHashMap<>();
    /** Whether an item has tag-keyed definitions, per definitions' load. */
    private static final Map<Item, Boolean> SWITCHED = new IdentityHashMap<>();
    private static int definitionsVersion = -1;

    private static String parsedOn, parsedOff;
    private static List<SoundData> defaultOn = List.of(), defaultOff = List.of();

    /** Counts the clicks played (for tests). */
    public static volatile int played;

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        LivelyConfig config = LivelyConfig.get();
        if (!config.toggle_sounds) {
            if (!SEEN.isEmpty()) SEEN.clear();
            return;
        }
        if (definitionsVersion != LightCalculator.definitionsVersion()) {
            definitionsVersion = LightCalculator.definitionsVersion();
            SWITCHED.clear();
        }
        Hands hands = SEEN.get(player);
        ItemStack main = player.getMainHandItem(), off = player.getOffhandItem();
        if (hands == null) {
            if (!switched(main.getItem()) && !switched(off.getItem())) return;
            SEEN.put(player, hands = new Hands());
        }
        look(player, hands.main, main, player.getInventory().selected, InteractionHand.MAIN_HAND, config);
        look(player, hands.off, off, -1, InteractionHand.OFF_HAND, config);
    }

    private static boolean switched(Item item) {
        Boolean known = SWITCHED.get(item);
        if (known == null) SWITCHED.put(item, known = LightCalculator.hasSwitchedDefinitions(item));
        return known;
    }

    private static void look(ServerPlayer player, Hand hand, ItemStack stack, int slot, InteractionHand which, LivelyConfig config) {
        Item item = stack.isEmpty() ? null : stack.getItem();
        LightData now = item != null && switched(item) ? LightCalculator.switchedDefinition(stack) : null;
        boolean same = hand.slot == slot && hand.item == item && item != null;
        if (same && (now == null) != (hand.lit == null)) {
            if (now != null) play(player, which, now.toggleOn != null ? now.toggleOn : defaults(config, true));
            else play(player, which, hand.lit.toggleOff != null ? hand.lit.toggleOff : defaults(config, false));
        }
        hand.slot = slot;
        hand.item = item;
        hand.lit = now;
    }

    private static List<SoundData> defaults(LivelyConfig config, boolean on) {
        String text = on ? config.toggle_sound_on : config.toggle_sound_off;
        if (text == null || text.isBlank()) return List.of();
        if (on) {
            if (!text.equals(parsedOn)) {
                parsedOn = text;
                defaultOn = LightCalculator.parseToggleSounds(text);
            }
            return defaultOn;
        }
        if (!text.equals(parsedOff)) {
            parsedOff = text;
            defaultOff = LightCalculator.parseToggleSounds(text);
        }
        return defaultOff;
    }

    /** The click at the hand, to every player in hearing, its holder too. */
    private static void play(ServerPlayer player, InteractionHand hand, List<SoundData> sounds) {
        if (sounds == null || sounds.isEmpty()) return;
        // a little ahead of the chest, on the hand's side
        float yaw = player.getYRot() * ((float) Math.PI / 180f);
        double side = (hand == InteractionHand.MAIN_HAND) == (player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT) ? -0.3 : 0.3;
        double x = player.getX() - Math.sin(yaw) * 0.4 + Math.cos(yaw) * side;
        double z = player.getZ() + Math.cos(yaw) * 0.4 + Math.sin(yaw) * side;
        double y = player.getEyeY() - 0.45;
        for (SoundData s : sounds) {
            player.level().playSound(null, x, y, z, s.sound, SoundSource.PLAYERS, s.volume, s.pitch);
        }
        played++;
    }
}
