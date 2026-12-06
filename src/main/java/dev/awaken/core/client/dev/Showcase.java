package dev.awaken.core.client.dev;

import dev.awaken.Awaken;
import dev.awaken.hearth.room.Furniture;
import dev.awaken.hearth.room.Materials;
import dev.awaken.shaping.Looks;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * TRIAL ONLY (branch claude/chill-mods-trial, never merged): the autopilot line "showcase x y z" expands into a tour of
 * every other mod's blocks (a grid on a stone floor, one shot a page) and items (in frames on a wall), and logs, per mod,
 * how many blocks and states it adds and how the Hearth's room reading and the Mallet's looks see its blocks.
 */
final class Showcase {
    private static final int COLS = 10, ROWS = 4, CELL = 3, PER_PAGE = COLS * ROWS, MAX_PAGES = 3;
    private static final int ITEM_COLS = 10, ITEM_ROWS = 3, ITEMS_PER_PAGE = ITEM_COLS * ITEM_ROWS, MAX_ITEM_PAGES = 2;
    private static final Set<String> SKIP = Set.of("minecraft", "awaken", "neoforge", "c");
    /** Words that only name a wood, colour or stone: blocks that differ only by these are one design, shown once. */
    private static final String[] PAIRS = {"dark_oak", "pale_oak", "light_blue", "light_gray", "red_sandstone", "end_stone",
            "nether_brick", "red_nether", "cut_copper", "mud_brick"};
    private static final Set<String> WORDS = Set.of("oak", "spruce", "birch", "jungle", "acacia", "mangrove", "cherry",
            "bamboo", "crimson", "warped", "white", "orange", "magenta", "yellow", "lime", "pink", "gray", "grey", "cyan",
            "purple", "blue", "brown", "green", "red", "black", "stone", "cobblestone", "granite", "diorite", "andesite",
            "deepslate", "sandstone", "blackstone", "quartz", "prismarine", "purpur", "mud", "tuff", "brick", "bricks",
            "stripped", "mossy", "polished", "smooth", "copper", "iron", "gold", "log", "wood", "planks", "plank");

    private Showcase() {}

    static List<String> lines(String arg) {
        String[] a = arg.trim().split("\\s+");
        int x0 = Integer.parseInt(a[0]), y0 = Integer.parseInt(a[1]), z0 = Integer.parseInt(a[2]);
        Map<String, List<Block>> blocks = new TreeMap<>();
        for (Block b : BuiltInRegistries.BLOCK) {
            String ns = BuiltInRegistries.BLOCK.getKey(b).getNamespace();
            if (!SKIP.contains(ns)) blocks.computeIfAbsent(ns, k -> new ArrayList<>()).add(b);
        }
        Map<String, List<Item>> items = new TreeMap<>();
        for (Item i : BuiltInRegistries.ITEM) {
            String ns = BuiltInRegistries.ITEM.getKey(i).getNamespace();
            if (!SKIP.contains(ns) && !(i instanceof BlockItem)) items.computeIfAbsent(ns, k -> new ArrayList<>()).add(i);
        }
        Awaken.LOG.info("[showcase] mods with blocks: {}; with other items: {}", blocks.keySet(), items.keySet());

        List<String> out = new ArrayList<>();
        int cx = x0 + (COLS - 1) * CELL / 2, cz = z0 + 9, cy = y0 + 8;
        out.add("hud off");
        out.add("cmd fill " + (x0 - 3) + " " + (y0 - 1) + " " + (z0 + 3) + " " + (x0 + COLS * CELL + 1) + " " + (y0 - 1) + " "
                + (z0 - ROWS * CELL - 1) + " minecraft:smooth_stone");
        out.add("cmd setblock " + cx + " " + (cy - 1) + " " + cz + " minecraft:barrier");
        String clear = "cmd fill " + (x0 - 2) + " " + y0 + " " + (z0 + 2) + " " + (x0 + COLS * CELL) + " " + (y0 + 7) + " "
                + (z0 - ROWS * CELL) + " minecraft:air";
        for (var e : blocks.entrySet()) {
            String ns = e.getKey();
            report(ns, e.getValue());
            List<Block> shown = distinct(e.getValue());
            int pages = Math.min(MAX_PAGES, (shown.size() + PER_PAGE - 1) / PER_PAGE);
            if (shown.size() > pages * PER_PAGE)
                Awaken.LOG.info("[showcase] {}: {} distinct designs, {} shown", ns, shown.size(), pages * PER_PAGE);
            for (int p = 0; p < pages; p++) {
                out.add(clear);
                List<Block> page = shown.subList(p * PER_PAGE, Math.min(shown.size(), (p + 1) * PER_PAGE));
                for (int i = 0; i < page.size(); i++)
                    for (String c : place(page.get(i), new BlockPos(x0 + (i % COLS) * CELL, y0, z0 - (i / COLS) * CELL)))
                        out.add("cmdq " + c);
                out.add("cmd setblock " + cx + " " + (cy - 1) + " " + cz + " minecraft:barrier");
                out.add("cmd tp @s " + cx + ".5 " + cy + " " + cz + ".5 180 32");
                out.add("cmd time set 6000");
                out.add("wait 40");
                out.add("shot showcase_" + ns + "_" + (p + 1));
            }
            // whole blocks as small walls, so joined textures (Fusion, Athena) and patterns read at scale
            List<Block> cubes = new ArrayList<>();
            for (Block b : shown) {
                BlockState s = b.defaultBlockState();
                if (!s.hasBlockEntity() && s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) cubes.add(b);
            }
            if (cubes.size() >= 2) {
                out.add(clear);
                for (int k = 0; k < Math.min(10, cubes.size()); k++) {
                    int x = x0 + k * 3;
                    out.add("cmdq fill " + x + " " + y0 + " " + (z0 - 3) + " " + (x + 1) + " " + (y0 + 2) + " " + (z0 - 3) + " "
                            + BlockStateParser.serialize(south(cubes.get(k).defaultBlockState())));
                }
                out.add("cmd tp @s " + cx + ".5 " + cy + " " + cz + ".5 180 22");
                out.add("cmd time set 6000");
                out.add("wait 40");
                out.add("shot showcase_" + ns + "_walls");
            }
        }
        // items that aren't blocks, in frames on a wall
        for (var e : items.entrySet()) {
            String ns = e.getKey();
            List<Item> list = e.getValue();
            Awaken.LOG.info("[showcase] {}: {} items that aren't blocks", ns, list.size());
            int pages = Math.min(MAX_ITEM_PAGES, (list.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
            for (int p = 0; p < pages; p++) {
                out.add(clear);
                out.add("cmd kill @e[type=minecraft:item_frame,distance=..80]");
                out.add("cmd fill " + (x0 - 1) + " " + y0 + " " + (z0 - 1) + " " + (x0 + ITEM_COLS * 2) + " " + (y0 + ITEM_ROWS * 2)
                        + " " + (z0 - 1) + " minecraft:spruce_planks");
                List<Item> page = list.subList(p * ITEMS_PER_PAGE, Math.min(list.size(), (p + 1) * ITEMS_PER_PAGE));
                for (int i = 0; i < page.size(); i++) {
                    Identifier id = BuiltInRegistries.ITEM.getKey(page.get(i));
                    int x = x0 + (i % ITEM_COLS) * 2, y = y0 + ITEM_ROWS * 2 - 1 - (i / ITEM_COLS) * 2;
                    out.add("cmdq summon minecraft:item_frame " + x + " " + y + " " + z0 + " {Facing:3b,Fixed:1b,Item:{id:\"" + id + "\"}}");
                }
                int ix = x0 + ITEM_COLS - 1;
                out.add("cmd setblock " + ix + " " + (y0 + 2) + " " + (z0 + 8) + " minecraft:barrier");
                out.add("cmd tp @s " + ix + ".5 " + (y0 + 3) + " " + (z0 + 8) + ".5 180 8");
                out.add("cmd time set 6000");
                out.add("wait 40");
                out.add("shot showcase_items_" + ns + "_" + (p + 1));
            }
        }
        out.add("cmd kill @e[type=minecraft:item_frame,distance=..80]");
        out.add("hud on");
        Awaken.LOG.info("[showcase] {} lines", out.size());
        return out;
    }

    /** The setblock commands for one block standing at pos, facing the camera (south); doors and beds whole. */
    private static List<String> place(Block b, BlockPos pos) {
        BlockState s = south(b.defaultBlockState());
        List<String> c = new ArrayList<>();
        if (s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            c.add(set(pos, s.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER)));
            c.add(set(pos.above(), s.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER)));
        } else if (s.hasProperty(BlockStateProperties.BED_PART)) {
            Direction f = s.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? s.getValue(BlockStateProperties.HORIZONTAL_FACING) : Direction.SOUTH;
            c.add(set(pos, s.setValue(BlockStateProperties.BED_PART, BedPart.FOOT)));
            c.add(set(pos.relative(f), s.setValue(BlockStateProperties.BED_PART, BedPart.HEAD)));
        } else {
            c.add(set(pos, s));
        }
        return c;
    }

    private static String set(BlockPos p, BlockState s) {
        return "setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + BlockStateParser.serialize(s);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState south(BlockState s) {
        for (Property<?> p : s.getProperties())
            if (p.getName().equals("facing") && p.getPossibleValues().contains(Direction.SOUTH))
                return s.setValue((Property) p, (Comparable) Direction.SOUTH);
        return s;
    }

    /** One block of each design (ignoring wood, colour and stone words), blocks without an item left out. */
    private static List<Block> distinct(List<Block> all) {
        Map<String, Block> seen = new TreeMap<>();
        for (Block b : all) {
            if (b.asItem() == Items.AIR) continue;
            String path = BuiltInRegistries.BLOCK.getKey(b).getPath();
            for (String pair : PAIRS) path = path.replace(pair, "");
            Set<String> kept = new LinkedHashSet<>();
            for (String w : path.split("_")) if (!w.isEmpty() && !WORDS.contains(w)) kept.add(w);
            seen.putIfAbsent(String.join("_", kept), b);
        }
        return new ArrayList<>(seen.values());
    }

    /** Per mod: what it adds, and how the Hearth (SPEC 10, the reading) and the Mallet's looks (SPEC 52.4) see it. */
    private static void report(String ns, List<Block> all) {
        int withItem = 0, states = 0, lit = 0, lanterns = 0, stairs = 0, slabs = 0, posts = 0, carpets = 0, pots = 0,
                entities = 0, looks = 0, worked = 0;
        Map<String, Integer> furniture = new TreeMap<>(), families = new TreeMap<>();
        for (Block b : all) {
            if (b.asItem() != Items.AIR) withItem++;
            int light = 0;
            for (BlockState x : b.getStateDefinition().getPossibleStates()) {
                states++;
                light = Math.max(light, x.getLightEmission());
            }
            if (light >= 8) lit++;
            BlockState s = b.defaultBlockState();
            if (b instanceof LanternBlock) lanterns++;
            if (s.is(BlockTags.STAIRS)) stairs++;
            if (s.is(BlockTags.SLABS)) slabs++;
            if (s.is(BlockTags.FENCES) || s.is(BlockTags.WALLS)) posts++;
            if (s.is(BlockTags.WOOL_CARPETS)) carpets++;
            if (b instanceof FlowerPotBlock) pots++;
            if (s.hasBlockEntity()) entities++;
            if (Looks.offerable(s)) looks++;
            BlockState head = s.hasProperty(BlockStateProperties.BED_PART) ? s.setValue(BlockStateProperties.BED_PART, BedPart.HEAD) : s;
            Furniture f = Furniture.of(head);
            if (f != null) furniture.merge(f.name(), 1, Integer::sum);
            int m = Materials.of(s);
            if (Materials.worked(m)) worked++;
            families.merge(Materials.family(m).name(), 1, Integer::sum);
        }
        Awaken.LOG.info("[showcase] {}: {} blocks ({} with items, {} states); light 8+ {}; LanternBlock {}; stairs {}; slabs {}; "
                        + "fence/wall posts {}; wool carpets {}; flower pots {}; block entities {}; Mallet looks {}; worked faces {}; "
                        + "Hearth furniture {}; families {}",
                ns, all.size(), withItem, states, lit, lanterns, stairs, slabs, posts, carpets, pots, entities, looks, worked,
                furniture, families);
    }
}
