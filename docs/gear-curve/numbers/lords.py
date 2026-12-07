"""The boss gate (PLAN §6, stage 2): every Gate Lord and every Proving, before the curve and with it, with the Longsword of the
rank under, the boss's own and the one over. Own rank within 5% of before; a rank over 15 to 30% quicker.
    python3 docs/gear-curve/numbers/lords.py [seeds]"""
import copy
import os
import sys
from concurrent.futures import ProcessPoolExecutor

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../../tools/sim"))
import combat_sim as C

PROFILES = ("parrier", "hunter")


def main():
    W = C.load_world()
    on = C.default_config(W)
    off = copy.deepcopy(on)
    off["curve"]["on"] = 0
    seeds = int(sys.argv[1]) if len(sys.argv) > 1 else 200
    bosses = [d for d in W["mobs"].values() if d["tier"] in ("LORD", "PROVING")]
    bosses.sort(key=lambda d: (d["tier"], C.RANK_ORDER.index(C.home(W, d)), d["id"]))
    jobs = []
    for d in bosses:
        at = C.RANK_ORDER.index(C.home(W, d))
        for prof in PROFILES:
            for name, cfg in (("before", off), ("curve", on)):
                for by in (-1, 0, 1):
                    if 0 <= at + by < 6:
                        r = C.RANK_ORDER[at + by]
                        w = C.forged_for(W, r)
                        # the same seeds for every weapon, so only the weapon moves the result
                        jobs.append(dict(lord=d["id"], profile=prof, weapon="longsword", weapon_damage=C.blow_of(cfg, w), weapon_rank=r, seeds=seeds, seed=1,
                                         cfg=cfg, row=(name, by)))
    out = {}
    with ProcessPoolExecutor(4) as ex:
        for j, s in ex.map(C.run_job, jobs):
            out.setdefault((j["lord"], j["profile"]), {})[j["row"]] = s
    print(f"{seeds} fights a cell; seconds to win (median of wins) and share won\n")
    print("| Boss | Rank | Plays | Before, own rank | Curve, own rank | Moved | A rank under | A rank over | Quicker |")
    print("|---|---|---|---|---|---|---|---|---|")
    miss = []
    for d in bosses:
        for prof in PROFILES:
            v = out[(d["id"], prof)]
            f = lambda k: "-" if k not in v else f"{v[k]['ttk'] or 0:.0f} s, {100 * v[k]['win']:.0f}%"
            b, c, o = (v.get(k, {}).get("ttk") for k in (("before", 0), ("curve", 0), ("curve", 1)))
            moved, quick = (c / b - 1 if b and c else None), (1 - o / c if o and c else None)
            if moved is None or abs(moved) > 0.05:
                miss.append(f"{d['id']} {prof}: own rank moved {moved}")
            if quick is not None and not 0.15 <= quick <= 0.30:
                miss.append(f"{d['id']} {prof}: a rank over is {100 * quick:.0f}% quicker")
            print(f"| {d['name']} | {C.home(W, d)} | {prof} | {f(('before', 0))} | {f(('curve', 0))} | {'-' if moved is None else f'{100 * moved:+.0f}%'} | {f(('curve', -1))} | {f(('curve', 1))} | "
                  f"{'-' if quick is None else f'{100 * quick:.0f}%'} |")
    print("\nOutside the gate:" if miss else "\nEvery one inside the gate.")
    for m in miss:
        print("- " + m)


if __name__ == "__main__":
    main()
