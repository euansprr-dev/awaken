"""Pacing of the chest ladder in gates: gates and hours between great finds, with and without the pity rules."""
import random, statistics as st, sys, json
RANKS = "EDCBAS"
ODDS = {
 'E': (70, 24.7, 5, 0.3, 0.0), 'D': (65, 27.5, 7, 0.5, 0.0), 'C': (60, 29.65, 9.5, 0.8, 0.05),
 'B': (55, 31.8, 12, 1.1, 0.1), 'A': (50, 33.3, 15, 1.5, 0.2), 'S': (45, 34.65, 18, 2.0, 0.35)}
HOARD = {'E': (12, 0), 'D': (14, 0.5), 'C': (16, 1), 'B': (18, 1.5), 'A': (20, 2.5), 'S': (24, 4)}  # Horned %, Crowned %
PITY_EPIC, PITY_LEG = 5, 40
MIN_PER_GATE = {'E': 18, 'D': 22, 'C': 26, 'B': 30, 'A': 34, 'S': 40}
def gate(rank, rnd, dry_epic, dry_leg, pity):
    r = RANKS.index(rank); floors = min(6, 3 + r // 2 + (rnd.random() < .5))
    caches = sum(2 + (rnd.random() < .5) for _ in range(floors))
    got = [0] * 5
    for _ in range(caches):
        x = rnd.random() * 100; acc = 0
        for g, p in enumerate(ODDS[rank]):
            acc += p
            if x < acc: got[g] += 1; break
    h, l = HOARD[rank]; x = rnd.random() * 100
    hg = 4 if x < l else 3 if x < l + h else 2
    if pity:
        if dry_leg >= PITY_LEG and r >= 2: hg = 4
        elif dry_epic >= PITY_EPIC: hg = max(hg, 3)
    got[hg] += 1
    return got
def run(rank, pity, n=200000, seed=7):
    rnd = random.Random(seed); de = dl = 0; ge = []; gl = []; tot = [0] * 5
    for _ in range(n):
        g = gate(rank, rnd, de, dl, pity)
        for i in range(5): tot[i] += g[i]
        if g[3] or g[4]: ge.append(de + 1); de = 0
        else: de += 1
        if g[4]: gl.append(dl + 1); dl = 0
        else: dl += 1
    q = lambda a, p: sorted(a)[int(len(a) * p)] if a else None
    m = MIN_PER_GATE[rank] / 60
    return dict(rank=rank, pity=pity, per_gate=[round(t / n, 2) for t in tot],
                epic_med=q(ge, .5), epic_p90=q(ge, .9), epic_max=max(ge), epic_h_med=round(q(ge, .5) * m, 1), epic_h_p90=round(q(ge, .9) * m, 1),
                leg_med=q(gl, .5), leg_p90=q(gl, .9), leg_max=max(gl) if gl else None,
                leg_h_med=round(q(gl, .5) * m, 1) if gl else None, leg_h_p90=round(q(gl, .9) * m, 1) if gl else None)
out = [run(r, p) for r in RANKS for p in (False, True)]
for o in out: print(o['rank'], 'pity' if o['pity'] else 'dice', 'per gate', o['per_gate'], '| Horned+: gates med/p90/max', o['epic_med'], o['epic_p90'], o['epic_max'], 'hours', o['epic_h_med'], o['epic_h_p90'], '| Crowned gates', o['leg_med'], o['leg_p90'], o['leg_max'], 'hours', o['leg_h_med'], o['leg_h_p90'])
json.dump(out, open(sys.argv[1], 'w'))
