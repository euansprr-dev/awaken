package dev.awaken.loot;

import java.util.List;

/**
 * The chest screen's measures and its fixed lines (SPEC §73.2), kept apart from the screen so a test can check on a
 * server that everything fits the smallest window anyone plays in: 427 by 240, GUI scale 9 at 4K.
 */
public final class ChestLayout {
    private ChestLayout() {}

    public static final int W = 176, CELL = 18, COLS = 9, PAD = 7;
    /** Heights of the screen's parts, top to bottom. */
    public static final int HEAD = 18, PRIZE = 26, BAG_HEAD = 14, STAKE = 11, BUTTON_GAP = 4, BUTTON = 14, HINT = 13, FOOT = 6;
    /** An Heirloom's own row over the prize (SPEC §73.9), and the Twice-Asked Coin's button under Take all with its gap. */
    public static final int KEPT = 22, COIN = 17;
    public static final String TAKE_ALL = "Take all   Space", HINT_LINE = "Space takes everything.", PRIZE_TAKEN = "The prize is taken",
            SATCHEL = "SATCHEL", POCKETS = "YOUR INVENTORY", STAKE_ALL = "Dying loses all of it", STAKE_HALF = "Dying loses half of it",
            KEPT_TAG = "Heirloom. Yours for good.", ASK_AGAIN = "Ask the Coin again";

    /** Two rows of nine; a third only for a share that needs it. */
    public static int rows(int stacks) {
        return stacks > COLS * 2 ? 3 : 2;
    }

    public static int height(boolean great, int rows, boolean stake, boolean hint) {
        return height(great, rows, stake, hint, false, false);
    }

    /** {@code kept}: an Heirloom's row stands over the prize. {@code coin}: the Coin's button stands under Take all. */
    public static int height(boolean great, int rows, boolean stake, boolean hint, boolean kept, boolean coin) {
        return HEAD + (kept ? KEPT : 0) + (great ? PRIZE : 0) + rows * CELL + BAG_HEAD + CELL + (stake ? STAKE : 0) + BUTTON_GAP + BUTTON + (coin ? COIN : 0)
                + (hint ? HINT : 0) + FOOT;
    }

    public static String count(int stacks) {
        return stacks + (stacks == 1 ? " stack" : " stacks");
    }

    /** The line under the bag: what dying costs (1 all of it, 2 half), or "" when nothing is at stake. */
    public static String stake(int stake) {
        return stake == 1 ? STAKE_ALL : stake == 2 ? STAKE_HALF : "";
    }

    /** Under the prize's name: the grade's familiar word, "Legendary prize". */
    public static String prizeTag(String word) {
        return word + " prize";
    }

    /** Every fixed line the screen writes across its inner width. */
    public static List<String> lines() {
        return List.of(TAKE_ALL, HINT_LINE, PRIZE_TAKEN, STAKE_ALL, STAKE_HALF, SATCHEL + "  " + count(999), POCKETS, ASK_AGAIN);
    }
}
