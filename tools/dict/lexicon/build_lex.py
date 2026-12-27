"""Packs a language's word list and n-gram counts into the KFX2 file that Lexicon.kt reads.

  python3 build_lex.py <lang> <dir> <out.lex.xz>

<dir> holds, per language: <l>.dict3.tsv (word<TAB>count, the final list), <l>.vocab.txt (the word ids the
n-gram counter used, id = line number), ng/<l>.bi and ng/<l>.tri (records u64 key, u32 count; key = a<<32|b,
or a<<40|b<<20|c; id 0 = start of a sentence), <l>.hidden.txt (words never to offer), and for English
<l>.merged.tsv with counts per letter case."""
import sys,lzma,struct,math,os,collections
import numpy as np
l,D,OUT=sys.argv[1:4]
V=60000; KMAX=16; TRI_CTX=32000; KTRI=4; STEP=.07; PSTEP=.12
os.chdir(D)
cnt={}
for line in open(l+'.dict3.tsv',encoding='utf-8'):
    w,c=line.rstrip('\n').split('\t')
    if l=='en': w=w.lower()
    if len(w)<=28: cnt[w]=max(cnt.get(w,0),int(c))
total=sum(cnt.values()); lnT=math.log(total)
words=sorted(cnt); n=len(words)
alpha=sorted({c for w in words for c in w}); ai={c:i for i,c in enumerate(alpha)}
assert len(alpha)<128,len(alpha)
hidden=set(open(l+'.hidden.txt',encoding='utf-8').read().split()) if os.path.exists(l+'.hidden.txt') else set()
flag={}
if l=='en':
    cap=set()
    for x in open('en.cur.tsv',encoding='utf-8'):
        w=x.split('\t')[0]
        if w[:1].isupper(): cap.add(w.lower())
        else: cap.discard(w)
    low={x.split('\t')[0] for x in open('en.cur.tsv',encoding='utf-8')}
    for line in open('en.merged.tsv',encoding='utf-8'):
        p=line.split('\t'); w=p[0]; lo,ti,up=map(int,p[4:7]); s=lo+ti+up
        if w not in cnt or s==0: continue
        if up>.6*s and len(w)<=5 and up>50: flag[w]=2
        elif ti+up>.88*s and (w not in low or ti+up>.95*s): flag[w]=1
    for w in cnt:
        if cnt[w]==0 and w in cap and w not in low: flag[w]=1
    for w in "i i'm i've i'd i'll".split(): flag[w]=1
for w in hidden: flag[w]=3
# ---- the trie, breadth first
label=bytearray([0]); kids=bytearray(); freq=bytearray(); flags=bytearray(); node={}
q=collections.deque([(0,n,0)]); nid=0; tot=1
def fq(c): return max(1,min(255,1+round(math.log(1+c)/STEP)))
while q:
    lo,hi,d=q.popleft()
    if len(words[lo])==d:
        w=words[lo]; freq.append(fq(cnt[w])); flags.append(flag.get(w,0)); node[w]=nid; lo+=1
    else: freq.append(0)
    k=0
    while lo<hi:
        c=words[lo][d]; a=lo+1; b=hi
        key=words[lo][:d]+c+'\uffff'
        while a<b:
            m=(a+b)//2
            if words[m]<key: a=m+1
            else: b=m
        label.append(ai[c]); q.append((lo,a,d+1)); k+=1; tot+=1; lo=a
    assert k<128; kids.append(k); nid+=1
N=nid; assert N==tot==len(label)==len(freq)
# ---- the model
vocab=[x.rstrip('\n') for x in open(l+'.vocab.txt',encoding='utf-8')]
mv=[w for w in sorted(cnt,key=lambda w:-cnt[w]) if cnt[w]>0 and len(w)<=28][:V]
mid={w:i+1 for i,w in enumerate(mv)}
old2new=np.zeros(len(vocab)+1,np.int64)-1; old2new[0]=0
for i,w in enumerate(vocab):
    j=mid.get(w.lower() if l=='en' else w)
    if j: old2new[i+1]=j
hid=np.zeros(len(mv)+1,bool); hid[0]=True
for w in hidden:
    if w in mid: hid[mid[w]]=True
uni=np.array([0]+[cnt[w] for w in mv],float)/total
r=np.fromfile('ng/%s.bi'%l,dtype=np.dtype([('k','<u8'),('n','<u4')]))
a=old2new[(r['k']>>np.uint64(32)).astype(np.int64)]; b=old2new[(r['k']&np.uint64(0xffffffff)).astype(np.int64)]; c=r['n'].astype(np.int64)
m=(a>=0)&(b>0); a,b,c=a[m],b[m],c[m]
o=np.lexsort((-c,a)); a,b,c=a[o],b[o],c[o]
ctx=np.bincount(a,c,len(mv)+1)
t=np.fromfile('ng/%s.tri'%l,dtype=np.dtype([('k','<u8'),('n','<u4')]))
ta=old2new[(t['k']>>np.uint64(40)).astype(np.int64)]; tb=old2new[((t['k']>>np.uint64(20))&np.uint64(0xfffff)).astype(np.int64)]
tc=old2new[(t['k']&np.uint64(0xfffff)).astype(np.int64)]; tn=t['n'].astype(np.int64)
m=(ta>=0)&(tb>0)&(tc>0); ta,tb,tc,tn=ta[m],tb[m],tc[m],tn[m]
tk=ta*(V+1)+tb
bcount=dict(zip((a*(V+1)+b).tolist(),c.tolist()))
uk,inv=np.unique(tk,return_inverse=True); tsum=np.bincount(inv,tn)
o=np.lexsort((-tn,inv)); tc,tn,inv=tc[o],tn[o],inv[o]
start=np.searchsorted(inv,np.arange(len(uk)+1))
order=sorted(range(len(uk)),key=lambda i:-bcount.get(int(uk[i]),0))
tri={}
for i in order:
    if len(tri)>=TRI_CTX: break
    k=int(uk[i]); bc=bcount.get(k,0); y=k%(V+1)
    if bc<60 or hid[y]: continue
    got=[]
    for j in range(start[i],min(start[i+1],start[i]+14)):
        w=int(tc[j]); p=tn[j]/bc
        if hid[w] or tn[j]<4 or p<.012: continue
        pb=bcount.get(y*(V+1)+w,0)/max(1,ctx[y])
        if p>=1.25*pb or len(got)<2: got.append((w,p))
        if len(got)>=KTRI: break
    if got: tri[k]=got
biN=bytearray(); hi=bytearray(); lo=bytearray(); bp=bytearray(); tn_=bytearray(); th=bytearray(); tl=bytearray(); tp=bytearray()
pq=lambda p:max(0,min(255,round(-math.log(p)/PSTEP)))
s=np.searchsorted(a,np.arange(len(mv)+2)); al,bl,cl=a.tolist(),b.tolist(),c.tolist()
for x in range(len(mv)+1):
    T=ctx[x]; e=0; plain=0
    # how much a context may say grows with how often it was seen
    room=KMAX if T>20000 else 10 if T>2500 else 6 if T>400 else 4
    for j in range(s[x],s[x+1]):
        y=bl[j]; k=x*(V+1)+y; p=cl[j]/T; force=k in tri
        if hid[y] or (cl[j]<6 and not force): continue
        if not force:
            if e>=room: continue
            if p<2*uni[y]:
                plain+=1
                if plain>2: continue
        if e>=250: break
        hi.append(y>>8); lo.append(y&255); bp.append(pq(p)); e+=1
        g=tri.get(k,()); tn_.append(len(g))
        for w,q3 in g: th.append(w>>8); tl.append(w&255); tp.append(pq(min(1,q3)))
    biN.append(e)
nodes=[node[w] for w in mv]
body=struct.pack('<4sIIIIIIf',b'KFX2',N,len(flags),len(alpha),len(mv),len(hi),len(th),lnT)
body+=''.join(alpha).encode('utf-16-le')+bytes(label)+bytes(kids)+bytes(freq)+bytes(flags)
body+=bytes(x>>16 for x in nodes)+bytes(x>>8&255 for x in nodes)+bytes(x&255 for x in nodes)
body+=bytes(biN)+bytes(hi)+bytes(lo)+bytes(bp)+bytes(tn_)+bytes(th)+bytes(tl)+bytes(tp)
F=[{'id':lzma.FILTER_LZMA2,'preset':9|lzma.PRESET_EXTREME,'lc':0,'lp':0,'pb':0,'dict_size':1<<23}]
best=None
for lc in (0,3):
    F[0]['lc']=lc; x=lzma.compress(body,lzma.FORMAT_XZ,check=lzma.CHECK_CRC32,filters=F)
    if best is None or len(x)<len(best): best=x
open(OUT,'wb').write(best)
print(l,'words',n,'nodes',N,'letters',len(alpha),'pairs',len(hi),'triples',len(th),'raw',len(body),'xz',len(best),'flags',collections.Counter(flags))
