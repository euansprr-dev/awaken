import sys,copy,json
sys.path.insert(0,__import__('os').path.join(__import__('os').path.dirname(__import__('os').path.abspath(__file__)),'../../../tools/sim'))
import combat_sim as C
from concurrent.futures import ProcessPoolExecutor
import numpy as np
RK='EDCBAS'; OLD=dict(zip(RK,[6.5,7.5,8.5,9.5,10.5,11.5])); NEW=dict(zip(RK,[5,7,10,14,19.5,27]))
LV=[5,17,35,57,85,118]; K=[NEW[r]/OLD[r] for r in RK]
def k(L): return float(np.interp(L,LV,K))
FIN=dict({-2:.7,-1:.85,0:1,1:1.3,2:1.6})
def main():
    W=C.load_world(); base=C.default_config(W); jobs=[]; N=120
    L=[('ember_tyrant','E',5),('bell_warden','E',5),('gearwright_colossus','D',17),('drowned_archivist','D',17),('mirror_knight','C',35),('abbot_of_frost','C',35),('sky_leviathan','B',57),('hollow_herald','A',85),('proving_ringer','E',10),('proving_examiner','D',25)]
    for lord,rk,lv in L:
        j=RK.index(rk)
        for prof in ('parrier','hunter'):
            for d in (-1,0,1):
                if not 0<=j+d<6: continue
                w=RK[j+d]
                jobs.append(dict(lord=lord,profile=prof,weapon='x',weapon_damage=OLD[w]-1,seeds=N,seed=1,cfg=base,row=('today',d)))
                c=copy.deepcopy(base); c['lords'][lord]['hp']*=k(lv)
                jobs.append(dict(lord=lord,profile=prof,weapon='x',weapon_damage=NEW[w]-1,seeds=N,seed=1,cfg=c,row=('numbers',d)))
                c2=copy.deepcopy(c)
                for q in ('LORD_FINISHER_MIN','LORD_FINISHER_MAX','DUEL_FINISHER_MIN','DUEL_FINISHER_MAX'): c2['rules'][q]*=FIN[d]
                jobs.append(dict(lord=lord,profile=prof,weapon='x',weapon_damage=NEW[w]-1,seeds=N,seed=1,cfg=c2,row=('full',d)))
    out={}
    with ProcessPoolExecutor(4) as ex:
        for j,s in ex.map(C.run_job,jobs): out.setdefault((j['lord'],j['profile']),{})[j['row']]=(s['win'],s['ttk'])
    res=[]
    for kx,v in out.items():
        f=lambda m:' '.join(f"{d:+d}:{v[(m,d)][1] or 0:5.0f}s/{v[(m,d)][0]*100:3.0f}%" for d in(-1,0,1) if (m,d) in v)
        print(f"{kx[0]:20}{kx[1]:8} today {f('today')} | numbers {f('numbers')} | full {f('full')}")
        res.append(dict(lord=kx[0],prof=kx[1],**{f"{m}{d}":v[(m,d)] for (m,d) in v}))

if __name__=='__main__': main()
