import sys,re,statistics as st
S=(sys.argv[1] if len(sys.argv)>1 else '.')+'/'
arms=sys.argv[2:] or ['v3.3.0','cand','v4'];data={}
for a in arms:
    try: L=open(S+a+'.log').read().split('\n')
    except OSError: continue
    d={}
    for l in L:
        if l.startswith('WL\t'):
            p=l.split('\t');f=dict(x.split('=',1) for x in p[2:])
            e=f['expect'].lower();g=f['ghost'].strip("'").lower();typed=f['typed'].lower()
            last=re.split(r'[\s.(]',typed)[-1]
            tail=re.match(r'[\w$]*',g).group(0) if g!='none' else ''
            ghit = tail!='' and e.rstrip('(').startswith(last+tail)
            rank=int(f['rank']);ms=int(f['listMs']) if rank else (int(f['ghostMs']) if ghit else -1)
            d[p[1]]=(('G' if ghit else '')+('L%d'%rank if rank else '') or ('X%s'%f['explicit'] if f.get('explicit','0') not in ('0','-1') else '-'),ms,f['ghost'])
    data[a]=d
ids=list(data[arms[-1]] if arms[-1] in data else next(iter(data.values())))
print('step'.ljust(24)+''.join(a.ljust(18) for a in data))
for i in ids:
    print(i.ljust(24)+''.join(('%s %s'%(d[i][0],d[i][1] if d[i][1]>=0 else '')).ljust(18) if i in d else '?'.ljust(18) for d in data.values()))
for a,d in data.items():
    hits=[v for v in d.values() if v[0]!='-' and not v[0].startswith('X')];ms=sorted(v[1] for v in hits if v[1]>=0)
    print(a,'useful',len(hits),'of',len(d),'median ms',st.median(ms) if ms else None,'max',ms[-1] if ms else None,'ghost shown',sum(v[2]!='none' for v in d.values()))
    top=sum(v[0].startswith('G') or (v[0].startswith('L') and int(v[0][1:])<=10) for v in hits)
    print(a,'useful with ghost or list rank <= 10:',top)
