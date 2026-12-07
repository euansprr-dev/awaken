from curve import *
import numpy as np
K=[HIT_NEW[r]/HIT_OLD[r] for r in RK]; Ls=[LV[r] for r in RK]
k=lambda L: float(np.interp(L,Ls,K)); mh=lambda L:max(1.,(1+.075*L)*k(L))
W={}
for s in A:
    mo,t=chain(s,A[s].get('base_speed',A[s].get('baseSpeed'))); W[s]=mo/t
SF=dict(longsword=1,axe=1.15,maul=1.2,spear=1.05,greatblade=1.2,rapier=1.0,daggers=.95,katana=1.1,twinblades=1.1,glaive=1.05,scythe=1.15,gauntlets=1.0,chainblade=1.0,shieldblade=1.0,warstaff=1.0,precursor=1.1)
OLDE=dict(longsword=15.7,axe=20.7,maul=22.3,spear=17.7,greatblade=21.7,rapier=15.5,daggers=12.2,katana=18.5,twinblades=17.6,glaive=17.4,scythe=19.4,gauntlets=13.9,chainblade=14.9,shieldblade=16.0,warstaff=14.9,precursor=18.4)
T={}
for s in A:
    row=[round(HIT_NEW[r]*W['longsword']/W[s]*SF[s]*4)/4 for r in RK]; T[s]=row
    print(f'| {s} | {OLDE[s]} |',' | '.join(map(str,row)),'| %.1f | %.1f | %.1f |'%(row[0]*W[s],row[1]*W[s],row[2]*W[s]))
print('vanilla hits/dps', {n:round(h*W['longsword'],1) for n,h in (('stone',5),('iron',6),('dia',7),('neth',8))})
# vanilla axes target
for n,h in (('wood',5.5),('stone',5.5),('iron',6.5),('dia',7.5),('neth',8.5)): print('axe',n,h)
# step check: temper VI (1.24) & lord-forged 1.1
print('steps',[round(HIT_NEW[b]/HIT_NEW[a],3) for a,b in zip('EDCBA','DCBAS')],'temperVI 1.24, lordforged 1.10, both',1.24*1.1)
# armour temper .75% a level a piece, full VI = 18%
HE=dict(E=0,D=4,C=4,B=12,A=20,S=40); A2={r:(ARM[r][0],ARM[r][1],HE[r]) for r in RK}; M=dict(zip(RK,[1,1,1.08,1.18,1.26,1.48]))
for a,b in zip('EDCBA','DCBAS'):
    L=LV[b]; d=3*(1+.04*L)*M[b]
    print(a,'temper VI at',b,'level:',round(hits_die(L,A2[a],d)/.82,1),'vs plain',b,round(hits_die(L,A2[b],d),1),'| today',round(hits_die(L,(ARM[a][0]+12,ARM[a][1]+6,ARM[a][2]),3*(1+.04*L)),1),'vs',round(hits_die(L,ARM[b],3*(1+.04*L)),1))
# his save at lv 11: STR16
L=11; mul=1+.025*11; m=(.9+.95*1.04+1.4*1.06)/3
for n,h,kk in (('BellWarden today',11.5,1+.075*L),('Beast maul today',11.5,1+.075*L),('BellWarden new',T['maul'][0]*1.1,mh(L)),('Beast maul new',T['maul'][1],mh(L)),('Beast katana today',None,None)):
    if h: print(n,round(20*kk/absorb(h*mul*m,L/12,0),2))
dm=3*(1+.04*L)
for n,a in (('his set today',(17,4.5,0)),('E plain10',(10,0,0)),('12 armour',(12,2,0)),('D',(16,2,4))):
    r=.005*11; a_,t_,h_=a; print(n,round((20+.6*11+h_)/absorb(dm*(1-r),a_,t_),1))
F0=[1.06,1.09,1.12,1.15,1.18,1.22];F1=[1.06,1.15,1.25,1.36,1.48,1.62]
print('power level factor',[round(k(L)*a/b,3) for L,a,b in zip(Ls,F0,F1)],'focus steps old',[round(b/a,3) for a,b in zip(F0,F0[1:])],'new',[round(b/a,3) for a,b in zip(F1,F1[1:])])
