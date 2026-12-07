#!/usr/bin/env python3
"""Offline loot table roller for the loot audit (plan only; reads JSON, runs nothing from the jars).

Loads loot tables from folders and jars, rolls each chest-like table N times and writes what an open really pays.
Usage: python3 -I roll.py <out.json>
"""
import os
import json, os, random, sys, zipfile, collections, re

N = 4000
REF = '/Volumes/MEDIA/Awaken/.ref/assets/data'
OURS = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'src', 'main', 'resources', 'data')
SCAN = '/Volumes/MEDIA/variety-scan'
JARS = {
    'lootr': 'lootr-neoforge-26.3-1.25.42.124.jar',
    'alexscaves': 'alexscaves-1.1.3-neoforge+26.3.jar',
    'betterarcheology': 'betterarcheology-neoforge-26.3-1.3.9.jar',
    'littlejoys': 'littlejoys-neoforge-26.3-26.3.0.3.jar',
    'notenoughtrials': 'NotEnoughTrials-26.3-v7.0.jar',
    'dnt_ancient_city': 'dungeons-and-taverns-ancient-city-overhaul-4.jar',
    'dnt_stronghold': 'dungeons-and-taverns-stronghold-overhaul-3.0.1.jar',
    'moogs_voyager': 'MoogsVoyagerStructures-universal-1.21-5.2.0.jar',
    'moogs_bountiful': 'MoogsBountifulStructures-universal-1.21-1.1.0.jar',
    'moogs_ocean': 'MoogsOceanStructures-universal-1.21-1.2.0.jar',
    'moogs_nether': 'MoogsNetherStructures-universal-1.21-3.1.1.jar',
    'hopo_ruins': 'HopoBetterUnderwaterRuins-[26.3]-1.2.9.jar',
    'hopo_portals': 'HopoBetterRuinedPortals-[26.3]-1.5.2.jar',
    'explorify': 'Explorify v1.6.6.mod.jar',
    'formations_overworld': 'formationsoverworld-1.0.5c-mc1.21+.jar',
    'graveyard': 'graveyard-NEOFORGE-4.0.0+mc26.3.jar',
    'betternether': 'BetterNether-26.3.8.jar',
    'bop': 'BiomesOPlenty-neoforge-26.3-26.3.0.0.7.jar',
    'ecologics': 'Ecologics-NeoFab-26.3-2.7.3.jar',
    'naturalist': 'naturalist-2.0.7-neoforge-26.3.jar',
    'variants': 'variantsandventures-neoforge-1.0.30+mc26.3.jar',
    'cropkettle': 'crop-and-kettle-v1.4.jar',
}

TABLES = {}   # id -> (source, json)
TAGS = {}     # item tag id -> list
SRC_OF = {}


def norm(s):
    return s if ':' in s else 'minecraft:' + s


def add_table(src, ns, path, data, override=True):
    tid = ns + ':' + path
    if tid in TABLES and not override:
        return
    TABLES[tid] = data
    SRC_OF.setdefault(tid, [])
    SRC_OF[tid].append(src)


def load_dir(src, root):
    for ns in sorted(os.listdir(root)):
        base = os.path.join(root, ns, 'loot_table')
        if os.path.isdir(base):
            for dp, _, fs in os.walk(base):
                for f in fs:
                    if f.endswith('.json'):
                        p = os.path.join(dp, f)
                        rel = os.path.relpath(p, base)[:-5].replace(os.sep, '/')
                        try:
                            add_table(src, ns, rel, json.load(open(p)))
                        except Exception as e:
                            print('bad', p, e, file=sys.stderr)
        tbase = os.path.join(root, ns, 'tags', 'item')
        if os.path.isdir(tbase):
            for dp, _, fs in os.walk(tbase):
                for f in fs:
                    if f.endswith('.json'):
                        p = os.path.join(dp, f)
                        rel = os.path.relpath(p, tbase)[:-5].replace(os.sep, '/')
                        try:
                            TAGS.setdefault(ns + ':' + rel, []).extend(json.load(open(p)).get('values', []))
                        except Exception:
                            pass


def load_jar(src, path):
    z = zipfile.ZipFile(path)
    roots = ['']
    try:
        pm = json.loads(z.read('pack.mcmeta').decode('utf-8', 'replace'))
        for o in pm.get('overlays', {}).get('entries', []):
            lo, hi = o.get('min_format'), o.get('max_format')
            if lo is None and o.get('formats'):
                fm = o['formats']
                lo, hi = (fm[0], fm[-1]) if isinstance(fm, list) else (fm.get('min_inclusive'), fm.get('max_inclusive'))
            lo = lo[0] if isinstance(lo, list) else lo
            hi = hi[0] if isinstance(hi, list) else hi
            if lo is not None and hi is not None and lo <= 121 <= hi:
                roots.append(o['directory'] + '/')
    except Exception:
        pass
    names = z.namelist()
    ordered = []
    for r in roots:
        ordered.extend((n, n[len(r):]) for n in names if n.startswith(r + 'data/'))
    for full, n in ordered:
        m = re.match(r'data/([^/]+)/loot_table/(.+)\.json$', n)
        if m:
            try:
                add_table(src, m.group(1), m.group(2), json.loads(z.read(full).decode('utf-8', 'replace')))
            except Exception as e:
                print('bad', src, n, e, file=sys.stderr)
            continue
        m = re.match(r'data/([^/]+)/tags/items?/(.+)\.json$', n)
        if m:
            try:
                TAGS.setdefault(m.group(1) + ':' + m.group(2), []).extend(json.loads(z.read(full).decode('utf-8', 'replace')).get('values', []))
            except Exception:
                pass


def num(v, rnd):
    if v is None:
        return 1
    if isinstance(v, (int, float)):
        return v
    t = v.get('type', 'minecraft:uniform' if 'min' in v else 'minecraft:constant')
    t = t.split(':')[-1]
    if t == 'constant':
        return num(v.get('value', 1), rnd)
    if t == 'uniform':
        lo, hi = num(v.get('min', 0), rnd), num(v.get('max', 0), rnd)
        if float(lo).is_integer() and float(hi).is_integer():
            return rnd.randint(int(lo), int(max(lo, hi)))
        return rnd.uniform(lo, hi)
    if t == 'binomial':
        n, p = int(num(v.get('n', 1), rnd)), num(v.get('p', 0.5), rnd)
        return sum(1 for _ in range(n) if rnd.random() < p)
    return 1


def cond(c, rnd, ctx):
    if isinstance(c, str):
        return True
    t = (c.get('type') or c.get('condition') or '')
    if not isinstance(t, str):
        t = ''
    t = t.split(':')[-1]
    if t == 'random_chance':
        ch = c.get('chance', 1)
        return rnd.random() < (num(ch, rnd) if not isinstance(ch, (int, float)) else ch)
    if t in ('random_chance_with_enchanted_bonus', 'random_chance_with_looting'):
        return rnd.random() < c.get('unenchanted_chance', c.get('chance', 1))
    if t == 'inverted':
        return not cond(c['term'], rnd, ctx)
    if t == 'any_of':
        return any(cond(x, rnd, ctx) for x in c.get('terms', []))
    if t == 'all_of':
        return all(cond(x, rnd, ctx) for x in c.get('terms', []))
    if t == 'arrived_by_movement':
        return ctx.get('movement', True)
    return True


def conds(lst, rnd, ctx):
    if lst is None:
        return True
    if isinstance(lst, (dict, str)):
        return cond(lst, rnd, ctx)
    return all(cond(c, rnd, ctx) for c in lst)


GAME = True  # True: read as 26.3 does (modifier/condition only); False: also honour the 1.21 keys


def C(o):
    """An object's condition(s) as the game would read them."""
    if 'condition' in o and not isinstance(o.get('condition'), str):
        return o['condition']
    if 'condition' in o and 'function' not in o and 'type' in o and isinstance(o['condition'], str) and 'conditions' not in o:
        return None  # a named predicate reference: assume it passes
    return None if GAME else o.get('conditions')


def F(o):
    """An object's modifier(s) as the game would read them."""
    m = o.get('modifier')
    if m is not None:
        return m if isinstance(m, list) else [m]
    return [] if GAME else (o.get('functions') or [])


def expand_tag(name, depth=0):
    out = []
    for v in TAGS.get(norm(name), []):
        if isinstance(v, dict):
            v = v.get('id', '')
        if v.startswith('#'):
            if depth < 6:
                out.extend(expand_tag(v[1:], depth + 1))
        elif v:
            out.append(norm(v))
    return out


def apply_fns(stack, fns, rnd, ctx):
    for f in fns or []:
        if not isinstance(f, dict):
            continue  # a modifier named by id: not followed
        if not conds(C(f) if 'type' in f else f.get('conditions'), rnd, ctx):
            continue
        t = (f.get('type') or f.get('function') or '').split(':')[-1]
        if t == 'set_count':
            c = num(f.get('count'), rnd)
            stack['n'] = (stack['n'] + c) if f.get('add') else c
        elif t in ('enchant_randomly', 'enchant_with_levels', 'set_enchantments', 'enchant_randomly_with_levels'):
            stack['ench'] = True
            if t == 'enchant_with_levels':
                stack['lv'] = num(f.get('levels', 0), rnd)
            if t == 'set_enchantments':
                stack['fixed'] = list((f.get('enchantments') or {}).keys())
        elif t == 'exploration_map':
            stack['id'] = 'minecraft:filled_map'
            stack['map'] = f.get('destination', 'buried_treasure')
        elif t == 'set_item':
            stack['id'] = norm(f.get('item', stack['id']))
        elif t == 'limit_count':
            lim = f.get('limit')
            if isinstance(lim, dict):
                lo, hi = lim.get('min'), lim.get('max')
                if lo is not None:
                    stack['n'] = max(stack['n'], num(lo, rnd))
                if hi is not None:
                    stack['n'] = min(stack['n'], num(hi, rnd))
            elif lim is not None:
                stack['n'] = min(stack['n'], lim)
        elif t == 'set_potion':
            stack['potion'] = f.get('id', '')
        elif t == 'set_name':
            nm = f.get('name')
            stack['named'] = nm if isinstance(nm, str) else json.dumps(nm)[:80]
        elif t == 'set_components':
            stack['comps'] = True
    return stack


def roll_entry(e, rnd, ctx, out, depth):
    t = e.get('type', 'minecraft:item').split(':')[-1]
    if t == 'item':
        if 'name' not in e:
            return
        s = {'id': norm(e['name']), 'n': 1}
        apply_fns(s, F(e), rnd, ctx)
        if s['n'] > 0:
            out.append(s)
    elif t in ('loot_table', 'nested_loot_table'):
        v = e.get('value', e.get('name'))
        sub = []
        if isinstance(v, dict):
            roll_table(v, rnd, ctx, sub, depth + 1)
        else:
            tb = TABLES.get(norm(v))
            if tb is not None and depth < 8:
                roll_table(tb, rnd, ctx, sub, depth + 1)
            else:
                sub.append({'id': 'MISSING:' + str(v), 'n': 1})
        for s in sub:
            apply_fns(s, F(e), rnd, ctx)
            out.append(s)
    elif t == 'tag':
        items = expand_tag(e['name'])
        if not items:
            out.append({'id': '#' + norm(e['name']), 'n': 1})
        elif e.get('expand'):
            s = {'id': rnd.choice(items), 'n': 1}
            apply_fns(s, F(e), rnd, ctx)
            out.append(s)
        else:
            for it in items:
                s = {'id': it, 'n': 1}
                apply_fns(s, F(e), rnd, ctx)
                out.append(s)
    elif t == 'alternatives':
        for ch in e.get('children', []):
            if conds(C(ch), rnd, ctx):
                roll_entry(ch, rnd, ctx, out, depth)
                break
    elif t in ('group', 'sequence'):
        for ch in e.get('children', []):
            if conds(C(ch), rnd, ctx):
                roll_entry(ch, rnd, ctx, out, depth)
            elif t == 'sequence':
                break
    # empty, dynamic: nothing


def roll_table(tb, rnd, ctx, out, depth=0):
    mine = []
    for pool in tb.get('pools', []):
        if not conds(C(pool), rnd, ctx):
            continue
        rolls = int(round(num(pool.get('rolls', 1), rnd)))
        entries = pool.get('entries', [])
        for _ in range(max(0, rolls)):
            live = [e for e in entries if conds(C(e), rnd, ctx)]
            if not live:
                continue
            tot = sum(max(0, e.get('weight', 1)) for e in live)
            if tot <= 0:
                continue
            x = rnd.uniform(0, tot)
            pick = live[-1]
            for e in live:
                x -= max(0, e.get('weight', 1))
                if x < 0:
                    pick = e
                    break
            got = []
            roll_entry(pick, rnd, ctx, got, depth)
            for s in got:
                apply_fns(s, F(pool), rnd, ctx)
            mine.extend(got)
    for s in mine:
        apply_fns(s, F(tb), rnd, ctx)
    out.extend(mine)


def key(s):
    k = s['id']
    if s.get('ench'):
        k += ' [enchanted]'
    if s.get('map'):
        k += ' [map]'
    return k


def simulate(tid, n=N, ctx=None, seed=7):
    rnd = random.Random(seed)
    tb = TABLES[tid]
    count = collections.Counter()
    seen = collections.Counter()
    stacks = 0
    empty = 0
    for _ in range(n):
        out = []
        roll_table(tb, rnd, ctx or {}, out)
        out = [s for s in out if s['n'] > 0]
        if not out:
            empty += 1
        stacks += len(out)
        ks = set()
        for s in out:
            count[key(s)] += s['n']
            ks.add(key(s))
        for k in ks:
            seen[k] += 1
    items = {k: {'avg': round(count[k] / n, 3), 'p': round(seen[k] / n, 4)} for k in count}
    return {'stacks': round(stacks / n, 2), 'empty': round(empty / n, 4), 'items': items}


def main():
    load_dir('vanilla', REF)
    load_dir('awaken', OURS)
    for src, f in JARS.items():
        p = os.path.join(SCAN, f)
        if os.path.exists(p):
            load_jar(src, p)
        else:
            print('missing jar', f, file=sys.stderr)
    res = {}
    for tid in sorted(TABLES):
        path = tid.split(':', 1)[1]
        top = path.split('/')[0]
        if top in ('blocks', 'block'):
            continue
        ctxs = [('', {})]
        raw = json.dumps(TABLES[tid])
        if 'arrived_by_movement' in raw:
            ctxs = [('', {'movement': True}), ('#built', {'movement': False})]
        for suffix, ctx in ctxs:
            try:
                r = simulate(tid, ctx=ctx)
            except Exception as e:
                r = {'error': repr(e)}
            r['src'] = SRC_OF.get(tid, [])
            r['oldgrammar'] = ('"functions"' in raw or '"conditions"' in raw) and '"modifier"' not in raw
            r['kind'] = TABLES[tid].get('type', '')
            res[tid + suffix] = r
    json.dump(res, open(sys.argv[1], 'w'))
    print(len(res), 'tables rolled')


if __name__ == '__main__':
    main()
