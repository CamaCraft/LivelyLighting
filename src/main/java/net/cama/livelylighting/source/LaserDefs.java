package net.cama.livelylighting.source;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.dynamiclighting.engine.LightCalculator;
import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.camacraft.camafy.config.IdMatcher;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The blocks that bend a laser (0.14.0): {@code config/livelylighting/laser_definitions/*.json}. A file names blocks and what
 * they do to a beam:
 * <pre>
 * {
 *   "block_ids": ["minecraft:amethyst_cluster", "quark:*_corundum_cluster", "#mypack:crystals"],
 *   "effect": "crystal",
 *   "strength": 0.9,
 *   "color": "#FF3030"
 * }
 * </pre>
 * {@code block_ids} (or one {@code block_id}) are Camafy's {@link IdMatcher} entries: ids, {@code *} and {@code ?} wildcards,
 * {@code #} block tags; {@code regex:} patterns as in the other definitions. {@code effect} is {@code mirror} (throws the beam
 * back), {@code crystal} (splits it into its colours) or {@code none} (only stops it, to take a block out of another file's
 * pattern). The other two are optional: {@code strength} is the share of the light that goes on, 0 to 1; {@code color} (a hex
 * colour or a dye's name) colours it, as stained glass does: a crystal without one lets every colour through, one with a colour
 * its own. Where several files name a block, the first by file name counts.
 *
 * <p>Each client's own. Read at startup, by {@code /ll reload} and at every resource reload (F3 + T).
 */
public final class LaserDefs {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** What a block does to a beam; {@code r}, {@code g}, {@code b} are 0 to 1, the brightest 1, and count only when it tints. */
    public record Optic(boolean crystal, float strength, boolean tints, float r, float g, float b) {
    }

    private record Rule(IdMatcher<Block> blocks, Optic optic) {
    }

    private static final Optic NONE = new Optic(false, 0f, false, 1f, 1f, 1f);
    private static volatile List<Rule> rules = List.of();
    private static volatile int version;

    // the answers per block state, for the thread that draws
    private static final Reference2ObjectOpenHashMap<BlockState, Optic> BY_STATE = new Reference2ObjectOpenHashMap<>();
    private static int answered = -1;

    private LaserDefs() {
    }

    /** What this block does to a beam, null for one that doesn't bend it. Render thread only. */
    @Nullable
    public static Optic of(BlockState state) {
        if (answered != version) {
            answered = version;
            BY_STATE.clear();
        }
        Optic optic = BY_STATE.get(state);
        if (optic == null) {
            optic = find(state.getBlock());
            BY_STATE.put(state, optic);
        }
        return optic == NONE ? null : optic;
    }

    public static boolean isCrystal(BlockState state) {
        Optic optic = of(state);
        return optic != null && optic.crystal;
    }

    private static Optic find(Block block) {
        for (Rule rule : rules) if (rule.blocks.matches(block)) return rule.optic;
        return NONE;
    }

    /** The tags were bound again (joining a world, /reload): who is in a tag is asked again. */
    public static void tagsChanged() {
        version++;
    }

    public static void reload() {
        List<Rule> found = new ArrayList<>();
        File[] files = LivelyConfig.LASER_DEFINITIONS_DIR.toFile().listFiles((d, name) -> name.endsWith(".json"));
        if (files != null) {
            Arrays.sort(files);
            for (File file : files) {
                try (FileReader reader = new FileReader(file)) {
                    JsonObject json = GSON.fromJson(reader, JsonObject.class);
                    if (json == null) continue;
                    Optic optic = optic(json);
                    if (optic == null) {
                        LOGGER.warn("[LivelyLighting] laser definition {} has no effect of mirror, crystal or none and is left out", file.getName());
                        continue;
                    }
                    List<String> ids = new ArrayList<>();
                    for (String id : UvDefs.strings(json, "block_ids", "block_id")) ids.add(id.startsWith("regex:") ? "/" + id.substring(6) + "/" : id);
                    found.add(new Rule(IdMatcher.blocks("laser_definitions/" + file.getName(), ids), optic));
                } catch (Exception e) {
                    LOGGER.warn("[LivelyLighting] failed to load laser definition {}", file.getName(), e);
                }
            }
        }
        rules = List.copyOf(found);
        version++;
    }

    /** What a file says its blocks do; null for no effect this mod knows. */
    @Nullable
    public static Optic optic(JsonObject json) {
        String effect = json.has("effect") ? json.get("effect").getAsString().trim().toLowerCase(Locale.ROOT) : "";
        if (effect.equals("none")) return NONE;
        boolean crystal = effect.equals("crystal");
        if (!crystal && !effect.equals("mirror")) return null;
        float strength = json.has("strength") ? json.get("strength").getAsFloat() : crystal ? 0.9f : 0.95f;
        strength = strength >= 0f ? Math.min(1f, strength) : 0f;
        int rgb = json.has("color") ? LightCalculator.parseColor(json.get("color").getAsString()) : -1;
        if (rgb < 0 || rgb == LightData.BLACKLIGHT || LightData.isAbsorber(rgb) || LightData.isRainbow(rgb)) return new Optic(crystal, strength, false, 1f, 1f, 1f);
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        float peak = Math.max(1, Math.max(r, Math.max(g, b)));
        return new Optic(crystal, strength, true, r / peak, g / peak, b / peak);
    }

    // ---- the files written when there are none -----------------------------------------------------------------------

    /** Writes the default files when the folder is missing or empty. */
    public static void generateDefaults() {
        Path dir = LivelyConfig.LASER_DEFINITIONS_DIR;
        try {
            Files.createDirectories(dir);
            try (var files = Files.list(dir)) {
                if (files.findAny().isPresent()) return;
            }
            write(dir, "mirrors", "mirror", 0.95f, "minecraft:iron_block");
            write(dir, "crystals", "crystal", 0.9f, "minecraft:amethyst_cluster", "minecraft:large_amethyst_bud",
                    "biomesoplenty:rose_quartz_cluster", "biomesoplenty:large_rose_quartz_bud", "galosphere:*_cluster",
                    "genesis:verdite_cluster", "genesis:large_verdite_bud", "quark:*_corundum_cluster");
        } catch (IOException e) {
            LOGGER.warn("[LivelyLighting] couldn't write the default laser definitions", e);
        }
    }

    private static void write(Path dir, String name, String effect, float strength, String... blocks) throws IOException {
        JsonObject json = new JsonObject();
        JsonArray ids = new JsonArray();
        for (String id : blocks) ids.add(id);
        json.add("block_ids", ids);
        json.addProperty("effect", effect);
        json.addProperty("strength", strength);
        try (FileWriter w = new FileWriter(dir.resolve(name + ".json").toFile())) {
            GSON.toJson(json, w);
        }
    }
}
