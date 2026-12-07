# plain sustained DPS of each style's chain, no stats, rhythm 50%; and against vanilla items through the same system
import json,re,sys
R=__import__('os').path.abspath(__import__('os').path.join(__import__('os').path.dirname(__import__('os').path.abspath(__file__)),'../../..'))+'/'
A={a['id']:a for a in json.load(open(R+'src/main/resources/data/awaken/arms/archetypes.json'))['archetypes']}
def mv(a):
    m=a['moves'];return {x.get('move',x.get('id')):x for x in m} if isinstance(m,list) else m
W=re.findall(r'new Weapon\("(\w+)", "(\w+)", "(\w)", ([\d.]+)F, (-[\d.]+)F',open(R+'src/main/java/dev/awaken/arms/ArmsData.java').read())
p=.5
def chain(style,speed,agi=0):
    a=A[style];m=mv(a);bs=a.get('base_speed',a.get('baseSpeed'))
    sc=min(1.6,max(.6,speed*(1+agi)/bs)); t=0;mo=0;c=0
    for i,k in enumerate(a['chain']):
        x=m[k]; rec=max(2,round(x['recovery']/sc)); full=x['windup']+x['active']+rec
        cad=x.get('cadence')
        # next press inside the cadence window cuts recovery: press at first tick of window (p), else at window end
        if cad and i+1<len(a['chain']): step=cad[0]+ (0.5)*(cad[1]-cad[0])
        else: step=full
        t+=step; mo+=x['motion']*(1+.08*c); c=min(3,p*(1+c))
    return mo,t/20
def dps(style,dmg,speed,agi=0):
    mo,t=chain(style,speed,agi); return dmg*mo/t
if __name__=='__main__':
    V=[('wooden sword','longsword',4,1.6),('stone sword','longsword',5,1.6),('iron sword','longsword',6,1.6),('diamond sword','longsword',7,1.6),('netherite sword','longsword',8,1.6),('stone axe','axe',9,.8),('iron axe','axe',9,.9),('diamond axe','axe',9,1.0),('netherite axe','axe',10,1.0)]
    for n,s,d,sp in V: print(f'{n:18} hit {d:5} dps {dps(s,d,sp):6.2f}')
    print()
    for s in A:
        row=[]
        for i,st,t,d,sp in W:
            if st==s and i.split('_')[0] in('wildhide','beastbound','gatewrought','veilwoven','lordscale','sovereign'): row.append((t,float(d)+1,dps(s,float(d)+1,4+float(sp))))
        mo,t=chain(s,A[s].get('base_speed',A[s].get('baseSpeed')))
        print(f'{s:12} motion {mo:4.2f} in {t:4.2f}s rate {mo/t:4.2f}/s | '+'  '.join(f'{t} {h:4.1f}/{x:5.1f}' for t,h,x in row))
