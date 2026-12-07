"""Loot tables in Minecraft 26.3's grammar.

26.3 reads `modifier` and `condition` (LootPool, LootPoolEntryContainer, LootTable in the game's sources). 1.21's
`functions` and `conditions` are unknown keys to its codecs and are skipped without an error: counts are never set and
conditions never checked. Every generator that writes a loot table passes it through `loot26` first; `convert.py`
rewrites tables already on disk; SPEC §73.1.
"""
import json
import os
import sys


def _condition(c):
    """One 1.21 condition object ({"condition": type, ...}) as 26.3 writes it ({"type": type, ...})."""
    if not isinstance(c, dict) or "condition" not in c or "type" in c:
        return c
    kind = c["condition"]
    rest = {k: v for k, v in c.items() if k != "condition"}
    if kind == "minecraft:block_state_property":  # gone in 26.3: match_block carries the block predicate inline
        out = {"type": "minecraft:match_block", "blocks": rest.pop("block")}
        if "properties" in rest:
            out["state"] = rest.pop("properties")
        out.update(rest)
        return out
    out = {"type": kind}
    for k, v in rest.items():
        if k == "terms":
            out[k] = [_condition(t) for t in v]
        elif k == "term":
            out[k] = _condition(v)
        else:
            out[k] = v
    return out


def _conditions(cs):
    cs = [_condition(c) for c in cs]
    return cs[0] if len(cs) == 1 else {"type": "minecraft:all_of", "terms": cs}


def _function(f):
    if not isinstance(f, dict) or "function" not in f or "type" in f:
        return f
    out = {"type": f["function"]}
    for k, v in f.items():
        if k == "function":
            continue
        if k == "conditions":
            if v:
                out["condition"] = _conditions(v)
        elif k == "functions":  # a sequence's own list keeps its name; its members are converted
            out[k] = [_function(x) for x in v]
        else:
            out[k] = _walk(v)
    return out


def _walk(o):
    if isinstance(o, list):
        return [_walk(x) for x in o]
    if not isinstance(o, dict):
        return o
    out = {}
    for k, v in o.items():
        if k == "conditions" and isinstance(v, list):
            if v:
                out["condition"] = _conditions(v)
        elif k == "functions" and isinstance(v, list) and o.get("type") != "minecraft:sequence":
            fs = [_function(f) for f in v]
            if fs:
                out["modifier"] = fs[0] if len(fs) == 1 else fs
        else:
            out[k] = _walk(v)
    return out


def old(table):
    """True when a table still carries 1.21's keys anywhere."""
    if isinstance(table, list):
        return any(old(x) for x in table)
    if not isinstance(table, dict):
        return False
    if "function" in table or ("condition" in table and "type" not in table and isinstance(table["condition"], str) and len(table) >= 1
                               and not any(k in table for k in ("name", "entries", "rolls", "children", "value"))):
        return True
    for k, v in table.items():
        if k == "conditions" and isinstance(v, list):
            return True
        if k == "functions" and isinstance(v, list) and table.get("type") != "minecraft:sequence":
            return True
        if old(v):
            return True
    return False


def loot26(path, data):
    """`data` in the 26.3 grammar when `path` is a loot table; anything else untouched."""
    return _walk(data) if "loot_table" in str(path).replace("\\", "/") else data


def main(argv):
    """python3 loot_grammar.py check|fix <data dir>: list, or rewrite in place, the loot tables still in 1.21's grammar."""
    mode, root = argv[1], argv[2]
    bad = []
    for d, _, fs in os.walk(root):
        if "loot_table" not in d.replace("\\", "/"):
            continue
        for f in fs:
            if not f.endswith(".json"):
                continue
            p = os.path.join(d, f)
            with open(p) as h:
                text = h.read()
            t = json.loads(text)
            if not old(t):
                continue
            bad.append(p)
            if mode == "fix":
                with open(p, "w") as h:
                    json.dump(_walk(t), h, indent=2, ensure_ascii=False)
    print(f"{len(bad)} loot table(s) in the 1.21 grammar" + (" rewritten" if mode == "fix" else ""))
    if mode == "check":
        for p in bad[:40]:
            print("  " + p)
        return 1 if bad else 0
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
