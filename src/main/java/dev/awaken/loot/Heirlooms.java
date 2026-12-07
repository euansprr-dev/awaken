package dev.awaken.loot;

import dev.awaken.core.AwakenConfig;
import dev.awaken.core.AwakenNet;
import dev.awaken.core.api.ArmsApi;
import dev.awaken.core.api.LootApi;
import dev.awaken.core.api.Unlocks;
import dev.awaken.signal.Signal;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Heirlooms on the server (SPEC §73.9): who owns which, how each is found, wound and used. A chest's prize can be an
 * Heirloom its opener lacks; it rises as a thing to look at ({@link HeirloomItem}) and is theirs from that moment,
 * never a stack in a bag.
 */
final class Heirlooms {
    private Heirlooms() {}

    static boolean on() {
        try {
            return AwakenConfig.LOOT_HEIRLOOMS.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    static HeirloomRecord of(ServerPlayer p) {
        return p.getData(LootContent.HEIRLOOMS);
    }

    private static void set(ServerPlayer p, HeirloomRecord r) {
        p.setData(LootContent.HEIRLOOMS, r);
        sync(p);
    }

    /** Whether it works for this player now: owned, and the switch on. */
    static boolean has(ServerPlayer p, Heirloom h) {
        return on() && of(p).has(h);
    }

    static void registerUnlocks() {
        for (Heirloom h : Heirloom.values()) {
            Unlocks.register(Unlocks.Unlock.of(h.unlock(), h.name, h.how));
        }
    }

    /** An Heirloom this player does not own and that is not among {@code not}, as the thing that rises; empty when there is none to give. */
    static ItemStack lacking(ServerPlayer p, RandomSource r, Collection<Heirloom> not) {
        if (!on()) return ItemStack.EMPTY;
        HeirloomRecord rec = of(p);
        List<Heirloom> pool = new ArrayList<>();
        for (Heirloom h : Heirloom.values()) if (!rec.has(h) && !not.contains(h)) pool.add(h);
        return pool.isEmpty() ? ItemStack.EMPTY : HeirloomItem.of(pool.get(r.nextInt(pool.size())));
    }

    /** It is theirs: kept, wound if it winds, named by the big title. False when they had it already. */
    static boolean grant(ServerPlayer p, Heirloom h) {
        HeirloomRecord rec = of(p);
        if (rec.has(h)) return false;
        set(p, rec.found(h));
        Unlocks.show(p, h.unlock());
        return true;
    }

    /**
     * Takes every Heirloom out of a share and makes it this player's; one they own already (two chests rolled before
     * either was opened) becomes nothing. Returns the first one found, for the screen to show, or empty.
     */
    static ItemStack absorb(ServerPlayer p, List<ItemStack> items) {
        ItemStack shown = ItemStack.EMPTY;
        for (int i = 0; i < items.size(); i++) {
            Heirloom h = HeirloomItem.in(items.get(i));
            if (h == null) continue;
            if (shown.isEmpty()) shown = items.get(i).copy();
            grant(p, h);
            items.set(i, ItemStack.EMPTY);
        }
        return shown;
    }

    static void sync(ServerPlayer p) {
        HeirloomRecord r = of(p);
        List<Long> at = new ArrayList<>(r.chalk().size());
        List<Integer> grades = new ArrayList<>(r.chalk().size());
        for (HeirloomRecord.Chalked c : r.chalk()) {
            at.add(c.pos());
            grades.add(c.grade());
        }
        // with the switch off the client hears of none, so nothing of theirs shows or works
        AwakenNet.send(p, new LootNet.HeirloomSync(on() ? r.owned() : List.of(), r.keyWound(), r.coinWound(), r.strapSpent(), at, grades));
    }

    /** For commands and tests: every Heirloom, or none. */
    static void resetTo(ServerPlayer p, boolean all) {
        HeirloomRecord r = HeirloomRecord.EMPTY;
        if (all) for (Heirloom h : Heirloom.values()) r = r.found(h);
        set(p, r);
    }

    // ---- winding --------------------------------------------------------------------------------------------------------

    /** A Gate Lord fell to them: the Key and the Coin are wound again. */
    static void lordFell(ServerPlayer p) {
        HeirloomRecord r = of(p);
        boolean key = r.has(Heirloom.KEY) && !r.keyWound(), coin = r.has(Heirloom.COIN) && !r.coinWound();
        if (!key && !coin) return;
        set(p, r.wound(r.keyWound() || key, r.coinWound() || coin));
        if (!on()) return;
        Signal.toast(p, Component.literal(key && coin ? "The Old King's Key and the Twice-Asked Coin are wound again."
                : key ? "The Old King's Key is wound again." : "The Twice-Asked Coin is wound again."));
    }

    /** A gate begins: the Strap is ready, and no prize of an earlier gate counts. */
    static void runStarts(ServerPlayer p) {
        HeirloomRecord r = of(p);
        if (r.strapSpent() || !r.runPrizes().isEmpty()) set(p, r.strap(false, List.of()));
    }

    // ---- the Old King's Key -----------------------------------------------------------------------------------------------

    /** Turns the Key if they have it wound: it is spent until a Lord falls. */
    static boolean turnKey(ServerPlayer p) {
        HeirloomRecord r = of(p);
        if (!has(p, Heirloom.KEY) || !r.keyWound()) return false;
        set(p, r.wound(false, r.coinWound()));
        return true;
    }

    // ---- the Second Strap -------------------------------------------------------------------------------------------------

    /** A prize left its chest for the Satchel: the Strap may hold on to it. */
    static void prizeTaken(ServerPlayer p, ItemStack prize, int grade) {
        if (prize.isEmpty() || grade < 3 || HeirloomItem.in(prize) != null) return;
        HeirloomRecord r = of(p);
        List<HeirloomRecord.RunPrize> list = new ArrayList<>(r.runPrizes());
        if (list.size() >= HeirloomRecord.RUN_PRIZES) list.remove(0);
        list.add(new HeirloomRecord.RunPrize(prize.copy(), grade));
        p.setData(LootContent.HEIRLOOMS, r.strap(r.strapSpent(), list));
    }

    /**
     * They fell in a gate. With the Strap ready, the best prize still in the Satchel (the highest grade's, the latest of
     * two alike) is taken out of {@code satchel} and returned; the Strap is spent for this gate. Empty, and the Strap
     * unspent, when the Satchel holds no prize.
     */
    static ItemStack strapped(ServerPlayer p, List<ItemStack> satchel) {
        HeirloomRecord r = of(p);
        if (!has(p, Heirloom.STRAP) || r.strapSpent()) return ItemStack.EMPTY;
        int best = -1, bestAt = -1;
        List<HeirloomRecord.RunPrize> prizes = r.runPrizes();
        for (int i = 0; i < prizes.size(); i++) {
            HeirloomRecord.RunPrize rp = prizes.get(i);
            if (rp.grade() < best) continue;
            int at = find(satchel, rp.stack());
            if (at < 0) continue;
            best = rp.grade();
            bestAt = i;
        }
        if (bestAt < 0) return ItemStack.EMPTY;
        ItemStack want = prizes.get(bestAt).stack();
        int at = find(satchel, want);
        ItemStack held = satchel.get(at);
        ItemStack out = held.split(Math.min(held.getCount(), want.getCount()));
        if (held.isEmpty()) satchel.remove(at);
        set(p, r.strap(true, List.of()));
        return out;
    }

    private static int find(List<ItemStack> stacks, ItemStack want) {
        for (int i = 0; i < stacks.size(); i++) if (!stacks.get(i).isEmpty() && ItemStack.isSameItemSameComponents(stacks.get(i), want)) return i;
        return -1;
    }

    // ---- the Twice-Asked Coin -----------------------------------------------------------------------------------------------

    /** Whether the Coin can be asked of this chest now: wound, a great chest that is not a Lord's hoard, its prize there and nothing taken yet. */
    static boolean coinReady(ServerPlayer p, GradedChestBlockEntity c, GradedChestBlockEntity.Stash s) {
        if (s == null || !s.opened() || !c.grade().great() || Chests.HOARD.equals(c.source)) return false;
        if (!has(p, Heirloom.COIN) || !of(p).coinWound()) return false;
        if (s.prize() < 0 || s.prize() >= s.items().size() || s.items().get(s.prize()).isEmpty()) return false;
        return s.left() == s.items().size();
    }

    static void spendCoin(ServerPlayer p) {
        HeirloomRecord r = of(p);
        set(p, r.wound(r.keyWound(), false));
    }

    // ---- the Surveyor's Chalk -----------------------------------------------------------------------------------------------

    /** They read a great chest's label out in the overworld and have not opened it: it is remembered, whether or not they own the Chalk yet. */
    static void looked(ServerPlayer p, GradedChestBlockEntity c) {
        ServerLevel level = p.level();
        if (!c.grade().great() || level.dimension() != Level.OVERWORLD || LootApi.sideOf(level) != null) return;
        GradedChestBlockEntity.Stash s = c.stash(p.getUUID());
        if (s != null && s.opened()) return;
        HeirloomRecord r = of(p);
        long at = c.getBlockPos().asLong();
        for (HeirloomRecord.Chalked k : r.chalk()) if (k.pos() == at) return;
        List<HeirloomRecord.Chalked> list = new ArrayList<>(r.chalk());
        while (list.size() >= HeirloomRecord.CHALKED) list.remove(0);
        list.add(new HeirloomRecord.Chalked(at, c.grade().level));
        set(p, r.chalked(list));
    }

    /** They opened it: its mark goes. */
    static void openedChest(ServerPlayer p, ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD) return;
        HeirloomRecord r = of(p);
        long at = pos.asLong();
        List<HeirloomRecord.Chalked> list = new ArrayList<>(r.chalk());
        if (list.removeIf(k -> k.pos() == at)) set(p, r.chalked(list));
    }

    // ---- the Fitter's Awl ---------------------------------------------------------------------------------------------------

    /** The War Anvil, by name: the anvil is the forge's, and this listener only needs to know it when it sees it. */
    private static boolean warAnvil(Level level, BlockPos pos) {
        var key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        return key.getNamespace().equals(dev.awaken.Awaken.MODID) && key.getPath().equals("war_anvil");
    }

    /**
     * A crouched use, which with something in hand never reaches a block's own use, so this hears the click itself. On a
     * graded chest with the Key wound: the chest is used all the same (and turns the Key if it is sealed). On a War
     * Anvil with a fitted weapon in one hand and nothing in the other: with the Awl its Fitting comes off whole.
     */
    static void onRightClick(PlayerInteractEvent.RightClickBlock e) {
        var player = e.getEntity();
        if (!player.isShiftKeyDown()) return;
        if (e.getLevel().getBlockState(e.getPos()).getBlock() instanceof GradedChestBlock) {
            // only where there is a seal to turn it in: a crouched use of any other chest stays what it was (a block set against it)
            boolean key = player instanceof ServerPlayer sp ? has(sp, Heirloom.KEY) && of(sp).keyWound() && Chests.sealedTo(sp, e.getPos())
                    : HeirloomState.ready(Heirloom.KEY) && HeirloomState.SEALED.contains(e.getPos());
            if (key) e.setUseBlock(net.minecraft.util.TriState.TRUE);
            return;
        }
        if (e.getHand() != InteractionHand.MAIN_HAND || !warAnvil(e.getLevel(), e.getPos())) return;
        ItemStack main = player.getMainHandItem(), off = player.getOffhandItem();
        boolean mainFitted = !ArmsApi.fitted(main).isEmpty() && off.isEmpty(), offFitted = !ArmsApi.fitted(off).isEmpty() && main.isEmpty();
        if (!mainFitted && !offFitted) return;
        if (!(player instanceof ServerPlayer p)) {
            // the client's guess, so its hand does not start something else: the server decides
            if (HeirloomState.has(Heirloom.AWL)) {
                e.setCanceled(true);
                e.setCancellationResult(InteractionResult.SUCCESS);
            }
            return;
        }
        if (!lift(p, e.getPos())) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.SUCCESS);
    }

    /**
     * The Fitter's Awl at the War Anvil: a fitted weapon in one hand and nothing in the other, and its Fitting comes off
     * whole into the empty hand. False when they have no Awl or hold nothing it can lift.
     */
    static boolean lift(ServerPlayer p, BlockPos anvil) {
        if (!has(p, Heirloom.AWL) || !Prizes.fittings()) return false;
        ItemStack main = p.getMainHandItem(), off = p.getOffhandItem();
        boolean mainFitted = !ArmsApi.fitted(main).isEmpty() && off.isEmpty(), offFitted = !ArmsApi.fitted(off).isEmpty() && main.isEmpty();
        if (!mainFitted && !offFitted) return false;
        ItemStack weapon = mainFitted ? main : off;
        String mark = ArmsApi.fitted(weapon), name = ArmsApi.markName(mark);
        if (!ArmsApi.unfit(weapon)) return false;
        p.setItemInHand(mainFitted ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND, FittingItem.of(mark));
        p.level().playSound(null, anvil, LootContent.SND_FIT.get(), SoundSource.BLOCKS, 0.8F, 1.25F);
        Signal.toast(p, Component.literal("The Awl lifts " + name + " off the " + weapon.getHoverName().getString() + "."));
        return true;
    }
}
