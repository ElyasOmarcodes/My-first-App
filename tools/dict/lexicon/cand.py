"""Merge the per-corpus counts of one language -> <l>.vocab.txt (most frequent first), <l>.merged.tsv, <l>.glue.txt"""
import sys, collections
l=sys.argv[1]; srcs=sys.argv[2:]
cnt=collections.Counter(); docs=collections.Counter(); nsrc=collections.Counter(); case={}
for s in srcs:
    for line in open('%s.%s.tsv'%(l,s),encoding='utf-8'):
        w,n,d,lo,ti,up=line.rstrip('\n').split('\t'); n=int(n); d=int(d)
        cnt[w]+=n; docs[w]+=d if s!='sub' else min(n,50)//2; nsrc[w]+=1
        if l=='en':
            c=case.setdefault(w,[0,0,0]); c[0]+=int(lo); c[1]+=int(ti); c[2]+=int(up)
V=[w for w,n in cnt.most_common() if docs[w]>=3 or n>=6]
open(l+'.vocab.txt','w').write('\n'.join(V)+'\n')
with open(l+'.merged.tsv','w') as f:
    for w in V:
        f.write('%s\t%d\t%d\t%d%s\n'%(w,cnt[w],docs[w],nsrc[w],'\t%d\t%d\t%d'%tuple(case[w]) if l=='en' else ''))
g=0
with open(l+'.glue.txt','w') as f:
    for w in V:
        c=cnt[w]; n=len(w)
        if n<4: continue
        for i in range(1,n):
            a,b=w[:i],w[i:]
            if a[-1]=='‌' or b[0]=='‌': a=a.strip('‌'); b=b.strip('‌')
            if len(b)<2 and b not in ('و',): continue
            ca,cb=cnt.get(a,0),cnt.get(b,0)
            if ca>=4*c and cb>=2*c: f.write(a+'\t'+b+'\n'); g+=1
print(l,'vocab',len(V),'glue pairs',g, 'tokens',sum(cnt.values()))
