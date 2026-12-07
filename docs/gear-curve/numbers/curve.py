import sys; sys.path.insert(0,__import__('os').path.dirname(__import__('os').path.abspath(__file__)))
from dps import *
RK='EDCBAS'; LV=dict(zip(RK,[5,17,35,57,85,118]))
HIT_OLD=dict(zip(RK,[6.5,7.5,8.5,9.5,10.5,11.5])); HIT_NEW=dict(zip(RK,[5,7,10,14,19.5,27]))
def stats(L): p=3*(L-1); return dict(STR=.42*p,VIT=.30*p,AGI=.18*p,PER=.10*p)
def absorb(d,a,t):
    r=min(20,max(a*.2,a-d/(2+t/4))); return d*(1-r/25)
def hp(L): return 20+.6*stats(L)['VIT']
def res(L): return min(.35,.005*stats(L)['VIT'])
# total armour, total toughness, extra hearts(hp) by full set (Hunter line), today incl. D helm 3
ARM=dict(E=(10,0,0),D=(16,2,4),C=(20,8,0),B=(21,10,0),A=(22,12,0),S=(24,14,0))
VAN=dict(leather=(7,0),copper=(10,0),iron=(15,0),diamond=(20,8),netherite=(20,12))
def hits_die(L,arm,raw):
    a,t,h=arm; d=absorb(raw*(1-res(L)),min(30,a),min(20,t)); return (hp(L)+h)/d
def strike(hit,L):
    s=stats(L); return hit*(1+.025*s['STR'])*(1+.6*min(.35,.004*s['PER']))
import math
def htk(hit,L,base,mult,motion=[.9,.95*1.04,1.4*1.06],arm=None):
    h=base*mult; a=L/12 if arm is None else arm;k=0
    while h>0: h-=absorb(strike(hit,L)*motion[k%3],a,0);k+=1
    return k
def htkf(hit,L,base,mult):
    m=(.9+.95*1.04+1.4*1.06)/3; return base*mult/absorb(strike(hit,L)*m,L/12,0)
if __name__=='__main__':
    print('TODAY hits to die: normal(3 base), warden(6.5)')
    for i,r in enumerate(RK):
        L=LV[r]; dm=1+.04*L
        row=[]
        for j in (i-1,i,i+1):
            if 0<=j<6: row.append((RK[j],round(hits_die(L,ARM[RK[j]],3*dm),1),round(hits_die(L,ARM[RK[j]],6.5*dm),1)))
        print(r,L,'hp',round(hp(L)),'mob dmg',round(3*dm,1),round(6.5*dm,1),row,'iron',round(hits_die(L,(*VAN['iron'],0),3*dm),1),'dia',round(hits_die(L,(*VAN['diamond'],0),3*dm),1))
    print('TODAY hits to kill base 20hp on level; weapon one below/same/above')
    for i,r in enumerate(RK):
        L=LV[r]; m=1+.075*L
        print(r,[(RK[j],round(htkf(HIT_OLD[RK[j]],L,20,m),1)) for j in (i-1,i,i+1) if 0<=j<6], 'on arrival at rank level')
