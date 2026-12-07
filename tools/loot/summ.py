import json,re,sys
import os
r=json.load(open(os.environ.get('ROLLED','rolled.json')))
GEAR=re.compile(r'_(sword|axe|pickaxe|shovel|hoe|helmet|chestplate|leggings|boots|spear)$|:(bow|crossbow|trident|mace|shield|elytra)$')
def cls(k):
    base=k.split(' ')[0]
    name=base.split(':')[1] if ':' in base else base
    ench='[enchanted]' in k
    if GEAR.search(base):
        return ('gearE' if ench else 'gearp', name.split('_')[0])
    if name in('enchanted_book','book') and ench: return ('book',None)
    if name in ('diamond','diamond_block'): return ('diamond',None)
    if name in ('netherite_scrap','netherite_ingot','ancient_debris','netherite_upgrade_smithing_template'): return ('netherite',None)
    if name in ('totem_of_undying','enchanted_golden_apple','heart_of_the_sea','nether_star','heavy_core','music_disc_otherside'): return ('trophy',None)
    if name=='emerald' : return ('emerald',None)
    return ('other',None)
def summ(tid):
    d=r[tid]
    if 'error' in d: return None
    out={'gearp':0,'gearE':0,'book':0,'diamond':0,'netherite':0,'trophy':0,'emerald':0}
    mats={}
    for k,v in d['items'].items():
        c,m=cls(k)
        if c in('gearp','gearE'): out[c]+=v['avg']; mats[m]=mats.get(m,0)+v['avg']
        elif c in out: out[c]+=v['avg']
    return d['stacks'],out,mats
def line(tid):
    s=summ(tid)
    if not s: print(tid,'ERR'); return
    st,o,m=s
    mm=','.join(f"{k}:{v:.2f}" for k,v in sorted(m.items(),key=lambda kv:-kv[1])[:4])
    og=' OLD' if r[tid].get('oldgrammar') else ''
    print(f"{tid[:58]:58s} st={st:5.1f} gear={o['gearp']:.2f} ench={o['gearE']:.2f} book={o['book']:.2f} dia={o['diamond']:.2f} neth={o['netherite']:.2f} tr={o['trophy']:.2f} em={o['emerald']:.1f}{og} | {mm}")
def show(tid, top=14):
    d=r[tid]
    items=sorted(d['items'].items(), key=lambda kv:-kv[1]['p'])
    print(f"  {tid} st={d['stacks']} " + '; '.join(f"{k.replace('minecraft:','')} {v['p']*100:.0f}%x{(v['avg']/v['p'] if v['p'] else 0):.1f}" for k,v in items[:top]))
if __name__=='__main__':
    pat=sys.argv[1]; mode=sys.argv[2] if len(sys.argv)>2 else 'line'
    for t in sorted(r):
        if re.search(pat,t) or any(re.search(pat,'src='+s) for s in r[t].get('src',[])):
            (line if mode=='line' else show)(t)
