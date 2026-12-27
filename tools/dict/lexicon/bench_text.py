import sys,re,random,subprocess,lzma
import pyarrow.parquet as pq
random.seed(11)
out='/tmp/claude-0/s/805206999778/scratchpad/bench'; import os; os.makedirs(out,exist_ok=True)
def lines_pq(f):
    t=pq.ParquetFile(f)
    for b in t.iter_batches(2000,columns=['text']):
        for x in b.column(0).to_pylist(): yield from x.split('\n')
def tail_xz(f,skip):
    n=0
    with lzma.open(f,'rt',encoding='utf-8',errors='ignore') as h:
        h.buffer.seek(0) if False else None
        for x in h:
            n+=len(x)
            if n>skip: yield x
S={'ur':lambda:lines_pq('../corp2/urd12.pq'),'fa':lambda:lines_pq('../corp2/prs09.pq'),'ps':lambda:lines_pq('../corp2/pbt05.pq')}
l=sys.argv[1]
L=set(''.join(open(l+'.letters',encoding='utf-8').read().split()))|{'\u200c'}
src=S[l]() if l in S else tail_xz('../corp/%s.cc.xz'%l,int(sys.argv[2]))
got=[]; seen=0
for x in src:
    for s in re.split(r'[.!?؟۔:؛;\n"«»()\[\]…]+',x):
        s=re.sub('[،,]',' ',s); s=re.sub(r'\s+',' ',s).strip(); w=s.split(' ')
        if not 5<=len(w)<=14 or not all(ch.lower() in L or ch=="'" for ch in s if ch!=' '): continue
        seen+=1
        if len(got)<3000: got.append(s)
        else:
            j=random.randrange(seen)
            if j<3000: got[j]=s
    if seen>60000: break
open(out+'/%s.txt'%l,'w',encoding='utf-8').write('\n'.join(got)); print(l,seen,got[:2])
