package dev.awaken.loot;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.awaken.core.AwakenCommands;
import dev.awaken.core.api.ArmsApi;
import dev.awaken.core.api.LootApi;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * {@code /awaken loot ...} for tests, tours and the audit (game masters): {@code chest <grade> [table]} stands a chest
 * in front of you, {@code hoard <grade>} a Lord's hoard with a share owed to you, {@code give fitting [mark]} and
 * {@code give prize <grade>} hand things over, {@code roll <table> [times]} says what a table really pays,
 * {@code census [chunks]} counts the chests of the land round you, {@code record [reset]} shows or clears your luck,
 * and {@code heirloom give <id|all>}, {@code heirloom wind} (as if a Gate Lord fell) and {@code heirloom reset} set your
 * Heirlooms.
 */
final class LootCommands {
    private LootCommands() {}

    static void register() {
        AwakenCommands.add((root, ctx) -> root.then(Commands.literal("loot").requires(AwakenCommands.admin())
                .then(Commands.literal("chest").then(Commands.argument("grade", IntegerArgumentType.integer(1, 5))
                        .executes(c -> chest(c.getSource(), IntegerArgumentType.getInteger(c, "grade"), ""))
                        .then(Commands.argument("table", IdentifierArgument.id())
                                .executes(c -> chest(c.getSource(), IntegerArgumentType.getInteger(c, "grade"), IdentifierArgument.getId(c, "table").toString())))))
                .then(Commands.literal("hoard").then(Commands.argument("grade", IntegerArgumentType.integer(3, 5))
                        .executes(c -> hoard(c.getSource(), IntegerArgumentType.getInteger(c, "grade")))))
                .then(Commands.literal("give")
                        .then(Commands.literal("fitting").executes(c -> fitting(c.getSource(), ""))
                                .then(Commands.argument("mark", StringArgumentType.word()).suggests((c, b) -> SharedSuggestionProvider.suggest(ArmsApi.markIds(), b))
                                        .executes(c -> fitting(c.getSource(), StringArgumentType.getString(c, "mark")))))
                        .then(Commands.literal("prize").then(Commands.argument("grade", IntegerArgumentType.integer(2, 5))
                                .executes(c -> prize(c.getSource(), IntegerArgumentType.getInteger(c, "grade"))))))
                .then(Commands.literal("roll").then(Commands.argument("table", IdentifierArgument.id())
                        .executes(c -> roll(c.getSource(), IdentifierArgument.getId(c, "table"), 100))
                        .then(Commands.argument("times", IntegerArgumentType.integer(1, 10000))
                                .executes(c -> roll(c.getSource(), IdentifierArgument.getId(c, "table"), IntegerArgumentType.getInteger(c, "times"))))))
                .then(Commands.literal("census").executes(c -> census(c.getSource(), 8))
                        .then(Commands.argument("chunks", IntegerArgumentType.integer(1, 32)).executes(c -> census(c.getSource(), IntegerArgumentType.getInteger(c, "chunks")))))
                .then(Commands.literal("heirloom")
                        .then(Commands.literal("give").then(Commands.argument("id", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(heirloomIds(), b))
                                .executes(c -> heirloom(c.getSource(), StringArgumentType.getString(c, "id")))))
                        .then(Commands.literal("wind").executes(c -> {
                            Heirlooms.lordFell(c.getSource().getPlayerOrException());
                            return 1;
                        }))
                        .then(Commands.literal("reset").executes(c -> {
                            Heirlooms.resetTo(c.getSource().getPlayerOrException(), false);
                            return 1;
                        })))
                .then(Commands.literal("record").executes(c -> record(c.getSource(), false))
                        .then(Commands.literal("reset").executes(c -> record(c.getSource(), true))))));
    }

    private static BlockPos ahead(ServerPlayer p) {
        Direction d = p.getDirection();
        return p.blockPosition().relative(d, 2);
    }

    private static int chest(CommandSourceStack src, int grade, String table) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        ServerLevel level = p.level();
        BlockPos at = ahead(p);
        level.setBlock(at, LootApi.chest(grade, p.getDirection().getOpposite()), Block.UPDATE_ALL);
        GradedChestBlockEntity c = Chests.at(level, at);
        if (c == null) return 0;
        // with a table it is a chest of the world, and a great one of those is guarded, as one the land made would be (SPEC §73.6)
        c.setUp(table.isEmpty() ? Chests.GATE : Chests.WORLD, table, level.getRandom().nextLong() | 1, Prizes.rank(dev.awaken.progression.Progression.rank(p).label).ordinal(), "",
                !table.isEmpty() && grade >= 4 ? Deeds.GUARDED : "");
        src.sendSuccess(() -> Component.literal(Grade.of(grade).id + " chest at " + at.toShortString()), false);
        return 1;
    }

    private static int hoard(CommandSourceStack src, int grade) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        ServerLevel level = p.level();
        BlockPos at = LootApi.placeHoard(level, ahead(p), grade, dev.awaken.progression.Progression.rank(p).ordinal(), "");
        if (at == null) {
            src.sendFailure(Component.literal("No room for a hoard here"));
            return 0;
        }
        LootApi.owe(p, at, List.of(new ItemStack(dev.awaken.core.api.CoreApi.ESSENCE_SHARD.get(), 12), new ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE, 2)));
        src.sendSuccess(() -> Component.literal(Grade.of(grade).id + " hoard at " + at.toShortString()), false);
        return 1;
    }

    private static int fitting(CommandSourceStack src, String mark) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        ItemStack s = mark.isEmpty() ? Prizes.fitting(p.getRandom()) : FittingItem.of(mark);
        if (s.isEmpty() || ArmsApi.markName(FittingItem.mark(s)).isEmpty()) {
            src.sendFailure(Component.literal("No such Mark"));
            return 0;
        }
        p.getInventory().placeItemBackInInventory(s, net.minecraft.util.Prediction.SERVER_ONLY);
        return 1;
    }

    private static List<String> heirloomIds() {
        List<String> ids = new ArrayList<>();
        for (Heirloom h : Heirloom.values()) ids.add(h.id);
        ids.add("all");
        return ids;
    }

    private static int heirloom(CommandSourceStack src, String id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        if (id.equals("all")) {
            Heirlooms.resetTo(p, true);
            return Heirloom.values().length;
        }
        Heirloom h = Heirloom.of(id);
        if (h == null) {
            src.sendFailure(Component.literal("No such Heirloom"));
            return 0;
        }
        if (!Heirlooms.grant(p, h)) src.sendFailure(Component.literal("Already theirs"));
        return 1;
    }

    private static int prize(CommandSourceStack src, int grade) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        List<ItemStack> prizes = Prizes.roll(p, Grade.of(grade), dev.awaken.progression.Progression.rank(p).label, "", p.getRandom(), false);
        for (ItemStack s : prizes) p.getInventory().placeItemBackInInventory(s, net.minecraft.util.Prediction.SERVER_ONLY);
        int n = prizes.size();
        src.sendSuccess(() -> Component.literal(n + " prize" + (n == 1 ? "" : "s") + " of a " + Grade.of(grade).id + " chest"), false);
        return n;
    }

    /** What a table really pays: rolled {@code times} as a chest's, the average of each thing per roll. */
    private static int roll(CommandSourceStack src, Identifier id, int times) {
        ServerLevel level = src.getLevel();
        LootTable table = level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id));
        if (table == LootTable.EMPTY) {
            src.sendFailure(Component.literal("No table " + id));
            return 0;
        }
        LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, src.getPosition()).create(LootContextParamSets.CHEST);
        Map<String, Integer> total = new TreeMap<>();
        RandomSource r = RandomSource.create(id.hashCode());
        for (int i = 0; i < times; i++) {
            for (ItemStack s : table.getRandomItems(params, r)) total.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), Integer::sum);
        }
        List<String> lines = new ArrayList<>();
        total.forEach((k, v) -> lines.add(String.format(java.util.Locale.ROOT, "%s %.2f", k, v / (double) times)));
        PackTables.Entry e = PackTables.of(id);
        String listed = e == null ? "" : " (" + Grade.of(e.grade()).id + (e.ours() ? ", " + e.treat() + ": pays " + PackTables.ours(e) : "") + ")";
        src.sendSuccess(() -> Component.literal(id + listed + " over " + times + " rolls, per roll: " + (lines.isEmpty() ? "nothing" : String.join(", ", lines))), false);
        return lines.size();
    }

    /** Makes the land {@code chunks} out in every direction and counts its chests; the answer comes when the last chunk is made. */
    private static int census(CommandSourceStack src, int chunks) {
        boolean started = Census.start(src.getLevel(), BlockPos.containing(src.getPosition()), chunks, line -> src.sendSuccess(() -> Component.literal(line), false));
        if (!started) {
            src.sendFailure(Component.literal("A count is already running"));
            return 0;
        }
        int side = chunks * 2 + 1;
        src.sendSuccess(() -> Component.literal("Counting the chests of " + side * side + " chunks. The answer comes when the land is made."), false);
        return 1;
    }

    private static int record(CommandSourceStack src, boolean reset) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        if (reset) p.setData(LootContent.RECORD, LootRecord.EMPTY);
        LootRecord r = Chests.record(p);
        src.sendSuccess(() -> Component.literal("Gates since a horned chest " + r.dryHorned() + ", since a crowned one " + r.dryCrowned() + "; opened by grade "
                + r.seen() + "; hoards " + r.hoards() + "; fitted " + r.fitted() + "; chests still holding something " + r.open().size()), false);
        return 1;
    }
}
