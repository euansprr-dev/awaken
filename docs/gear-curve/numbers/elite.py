from final import *
mo,t=chain('longsword',1.6); ps=t/3
print('sec per hit',round(ps,2))
for i,r in enumerate(RK):
    L=LV[r]
    f=lambda H,m:' '.join(f"{RK[j]}:{htkf(H[RK[j]],L,50,m):.1f}h/{htkf(H[RK[j]],L,50,m)*ps:.1f}s" for j in (i-1,i,i+1) if 0<=j<6)
    print(r,'elite today',f(HIT_OLD,1+.075*L),'| new',f(HIT_NEW,mh(L)))
for n,h in (('stone',5),('iron',6),('diamond',7),('netherite',8),('Wildhide old',6.5),('Wh new',5)): print(n,'elite L5 today',round(htkf(h,5,50,1.375)*ps,1),'new',round(htkf(h,5,50,mh(5))*ps,1))
