"""Second stage. Reads what build.py kept and dropped and
 - removes words typed without a space that the first pass could not see (three or more words, rare pairs),
 - brings back rare words that something besides the web vouches for (titles, a neighbour language, a curated list),
 - fa: writes rare joined forms the way they are spelled, with a zero-width non-joiner."""
import sys,re,gzip,collections,numpy as np
l=sys.argv[1]; Z='\u200c'
cnt={}; docs={}; vocab=[]
for line in open(l+'.merged.tsv',encoding='utf-8'):
    p=line.rstrip('\n').split('\t'); vocab.append(p[0]); cnt[p[0]]=int(p[1]); docs[p[0]]=int(p[2])
vid={w:i+1 for i,w in enumerate(vocab)}
keep={}
for line in open(l+'.dict.tsv',encoding='utf-8'):
    w,c=line.rstrip('\n').split('\t'); keep[w]=int(c)
drop={x.split('\t')[0] for x in open(l+'.drop.tsv',encoding='utf-8')}
cur=set()
if l=='fa': cur={x.strip() for x in open('fa.cur.txt',encoding='utf-8')}
bi=np.fromfile('ng/%s.bi'%l,dtype='<u4').reshape(-1,3)
key=(bi[:,1].astype(np.int64)<<20)|bi[:,0]; o=np.argsort(key); key=key[o]; num=bi[:,2][o]
def pair(a,b):
    k=(vid.get(a,0)<<20)|vid.get(b,0); i=np.searchsorted(key,k)
    return int(num[i]) if i<len(key) and key[i]==k else 0
NOJ=set('اآأإدڈډذرڑړزژږوؤےۀةء')
FUN={'ur':(set('اور کے کی کو نے سے میں کا یہ اس ان جو کہ ہے ہیں وہ پر ہر جس ایک نہ یقینا اگر مگر لیکن'.split()),
           set('کے کی کو نے سے میں کا ہے ہیں اور کہ پر تھا تھی تھے ہو کر گا گی گے بھی ہی تو جو ہوں یہ وہ نہ'.split())),
     'ps':(set('د په او چې چي پر له دا دې کې یې یوه یو ټول هر'.split()),
           set('کې کي کښې چې چي یې يې او سره څخه باندې د په پورې لپاره دي کړي شي شوي کوي'.split())),
     'fa':(set('از در به با این آن که را هر تا برای یک و'.split()),set('را که از در به با است این آن و هم یک شد شده کرد'.split())),
     'ar':(set(),set()),'en':(set(),set())}[l]
ENDS=set('های هایی ترین ونه ونو ګانې ګانو والی والي توب تیا یان یانو ګر ګري ګرۍ ستان خانه خانو خانې پال وال والا والے والی والوں وار نامه کار کاران کاری دار داران داری سازی سازان گری گران گرا گرایی شناس شناسی نگار نگاری خوان نویس نویسی باز بازی بازان یوں نگ زادہ زاده پور نیا'.split())
def glued(w):
    c=max(1,keep.get(w,cnt.get(w,1))); n=len(w)
    if c>3000 or w in cur or Z in w or n<5: return None
    pre,suf=FUN
    if c<400:
        for k in (1,2,3,4,5):
            a,b=w[:k],w[k:]
            if a in pre and len(b)>=3 and (cnt.get(b,0)>=max(300,6*c)) and not (l=='fa' and a=='و' and len(b)<4): return a+'+'+b
            a,b=w[:-k],w[-k:]
            if b in suf and len(a)>=3 and cnt.get(a,0)>=max(300,6*c) and (a[-1] in NOJ or k>=2): return a+'+'+b
    if c<80:
        for i in range(3,n-2):
            a,b=w[:i],w[i:]
            if w[i-1] in NOJ and cnt.get(a,0)>=max(600,50*c) and cnt.get(b,0)>=max(600,50*c):
                if b in ENDS: continue
                return a+'+'+b
    if n>=7 and c<1000:
        for i in range(1,n-3):
            a=w[:i]
            if i<2 and a not in pre or cnt.get(a,0)<400: continue
            for j in range(i+1,n-1):
                m=w[i:j]; e=w[j:]
                if cnt.get(m,0)<400 or cnt.get(e,0)<400 or (len(m)<2 and m not in pre): continue
                x=pair(a,m); y=pair(m,e)
                if x and y and x*y/cnt[m]>=2*c: return a+'+'+m+'+'+e
                if c<60 and x and (w[j-1] in NOJ or w[i-1] in NOJ) and e not in ENDS and \
                    all(len(q)>=3 or q in pre or q in suf for q in (a,m,e)) and sum(len(q)>=3 for q in (a,m,e))>=2: return a+'+'+m+'+'+e
    if c<60:                                                 # four or more
        best=[0]+[99]*n
        for j in range(2,n+1):
            for i in range(max(0,j-9),j-1):
                if best[i]<99 and cnt.get(w[i:j],0)>=2000: best[j]=min(best[j],best[i]+1)
        if 4<=best[n]<99 and n/best[n]>=2.75: return 'x%d'%best[n]
    return None
why=collections.Counter(); gone={}
for w in list(keep):
    g=glued(w)
    if g: gone[w]=g; why['glue']+=1; del keep[w]
print(l,'after glue',len(keep))
# ---- vouched-for rare words
tit=collections.Counter()
L=set(open(l+'.letters',encoding='utf-8').read().split()) or set()
L=set(''.join(L))-set({'ur':'يكىهإأةځڅښږټډړڼۍېګ','fa':'يكىةڑ','ps':'','ar':'','en':''}[l])
if l=='fa': L|={Z}
for line in gzip.open('../corp2/%s.titles.gz'%l,'rt',encoding='utf-8'):
    for t in set(re.split(r"[_\s()\-–—,،.:;/!?؟\"'«»“”0-9۰-۹]+",line.strip())):
        if len(t)>=3 and all(ch in L for ch in t): tit[t]+=1
def norm(w): return w.replace('ي','ی').replace('ى','ی').replace('ك','ک').replace('ګ','گ').replace('ہ','ه').replace('ھ','ه').replace('ې','ی').replace('ے','ی').replace(Z,'')
other=set()
if l!='en':
    for o2 in ('ps','fa','ur','ar'):
        if o2==l: continue
        for line in open(o2+'.dict.tsv',encoding='utf-8'):
            w,c=line.rstrip('\n').split('\t')
            if int(c)>=30 and len(w)>=4: other.add(norm(w))
add=0
def bad(w): return w in drop or re.search(r'(.)\1\1',w) or w[0]==Z or w[-1]==Z or (l=='ps' and w[0] in 'ئي')
for w in vocab:
    if w in keep or w in gone or bad(w) or len(w)<4: continue
    if tit[w]>=1 or (norm(w) in other and docs[w]>=2) or w in cur:
        if not glued(w): keep[w]=cnt[w]; add+=1
print(l,'vouched',add)
a2=0; late=[]
other2=set()
if l=='ur':
    for o2 in ('ps','fa','ar'):
        for line in open(o2+'.dict.tsv',encoding='utf-8'): other2.add(norm(line.split('\t')[0]))
for w,n in tit.items():
    if n>=(1 if l=='ur' else 2 if l!='fa' else 3) and w not in keep and w not in gone and w not in cnt and len(w)>=4 and not bad(w):
        cnt[w]=0
        if l=='ur' and n<2 and norm(w) not in other2: late.append(w); continue
        if not glued(w): keep[w]=0; a2+=1
print(l,'titles only',a2)
if l=='fa':
    SUF=sorted('ها های هایی هایم هایت هایش هایشان هایمان هایتان ترین تر'.split(),key=len,reverse=True)
    conv=0; seen=0
    for w in list(keep):
        if Z in w or keep[w]>=1500 or w in cur: continue
        for s in SUF:
            if w.endswith(s) and len(w)-len(s)>=3:
                b=w[:-len(s)]
                if s in('تر','ها') and b not in keep: continue
                if b in keep and keep[b]>=2*keep[w]:
                    z=b+Z+s; seen+=1
                    if z not in keep: conv+=1
                    keep[z]=max(keep.get(z,0),keep[w]); del keep[w]
                break
    print('fa joined→zwnj',seen,'new',conv)
    a3=collections.Counter(); PL='ها های هایی هایم هایت هایش هایمان هایتان هایشان'.split()
    good=set('ابتثجچحخدذرزژسشصضطظعغفقکگلمنوهیپآئءأؤ'+Z)
    for w in cur:
        if w in keep or not set(w)<=good or w[-1]==Z or w.count(Z)>1: continue
        if Z in w:
            b,x=w.split(Z)
            if x in PL and max(cnt.get(b+Z+'ها',0),cnt.get(b+'ها',0),cnt.get(b+Z+'های',0),cnt.get(b+'های',0))>=12 and cnt.get(b,0)>=60: k='plural'
            elif b in('می','نمی') and max(cnt.get(x,0),cnt.get('می'+Z+x,0),cnt.get('نمی'+Z+x,0),cnt.get('می'+x,0),cnt.get('ب'+x,0))>=8: k='verb'
            elif x in('ام','ای','ایم','اید','اند','اش','ات') and cnt.get(b,0)>=200 and b[-1]=='ه': k='he'
            elif x in('تر','ترین') and max(cnt.get(b+'تر',0),cnt.get(b+Z+'تر',0),cnt.get(b+Z+'ترین',0))>=10: k='degree'
            else: continue
        else:
            k=None
            if any(w.endswith(q) and len(w)>len(q)+2 for q in PL): continue
            for q in ('مان','تان','شان','ام','م','ت','ش','ی','یم','ید','ند','ایی','یی'):
                b=w[:-len(q)]
                if w.endswith(q) and len(b)>=3 and b[-1]!='ه' and cnt.get(b,0)>=(150 if len(q)<3 else 400): k='poss'; break
            if not k: continue
        keep[w]=0; a3[k]+=1
    print('fa curated',dict(a3))
    a5=0
    for b in [w for w in keep if keep[w]>=60 and Z not in w and len(w)>=3 and not any(w.endswith(q) for q in ('ها','های','هایی','ان','ین','ات'))]:
        if max(cnt.get(b+Z+'ها',0),cnt.get(b+'ها',0),cnt.get(b+Z+'های',0),cnt.get(b+'های',0))<10: continue
        F=[b+Z+q for q in PL]
        if keep[b]>=300 and b[-1] not in 'هاویآ': F+=[b+q for q in ('م','ت','ش','مان','تان','شان','ی')]
        if keep[b]>=300 and b[-1]=='ه': F+=[b+Z+q for q in ('ام','ات','اش','ای')]+[b+q for q in('مان','تان','شان')]
        for w in F:
            if w not in keep and w not in drop: keep[w]=0; a5+=1
    print('fa forms',a5)
# ---- paradigms: when most forms of a word are in use, the rest exist too
PAR={'ps':[(4,'ول ولو وي وم وې وو وئ وله ولې ولی ولي ولای ولم ولئ ونکی ونکي ونکې ونکو ونه ونې'.split()),
           (4,'ېدل ېدو ېږي ېږم ېږې ېږو ېږئ ېدم ېدې ېده ېدلی ېدلي ېدلې ېدئ ېدونکی ېدونکي ېدونکې ېدونکو ېدنه ېدنې'.split()),
           (4,'یدل یدو یږي یږم یږې یږو یږئ یدم یدې یده یدلی یدلي یدلې یدئ یدونکی یدونکي یدونکې یدونکو'.split()),
           (1,'ونه ونو'.split()),(1,'ګانې ګانو'.split()),(2,'توب توبه توبونه توبونو'.split()),(1,'یان یانو'.split()),(1,'والی والي'.split()),(1,'تیا تیاوې تیاوو'.split())],
     'ur':[(5,'نا نے نی تا تے تی تیں وں و ے یں'.split()),(5,'انا انے انی اتا اتے اتی اتیں اؤں اؤ ائے ائیں ایا ائی ائیے'.split()),
           (5,'وانا وانے وانی واتا واتے واتی واتیں واؤں واؤ وائے وائیں وایا وائی وائیے'.split())],
     'fa':[],'ar':[],'en':[]}[l]
a4=0
for k,forms in PAR:
    st=collections.defaultdict(int)
    for w in keep:
        if keep[w]<8: continue
        for f in forms:
            if w.endswith(f) and len(w)-len(f)>=(3 if k<4 else 2): st[w[:-len(f)]]+=1
    for b,n in st.items():
        if n<k or (k<=2 and cnt.get(b,0)<15): continue
        for f in forms:
            w=b+f
            if w not in keep and w not in gone and w not in drop and len(w)>=4: keep[w]=cnt.get(w,0); a4+=1
print(l,'paradigm',a4)
import hashlib
if l=='ur' and len(keep)<366000:
    late=[w for w in late if w not in keep and 4<=len(w)<=11 and w not in gone and not glued(w)]
    late.sort(key=lambda w:(len(w)>9,hashlib.md5(w.encode()).digest()))
    for w in late[:366000-len(keep)]: keep[w]=0
print(l,'final',len(keep),dict(why))
out=sorted(keep,key=lambda w:-keep[w])
open(l+'.dict2.tsv','w',encoding='utf-8').write(''.join('%s\t%d\n'%(w,keep[w]) for w in out))
open(l+'.gone.tsv','w',encoding='utf-8').write(''.join('%s\t%d\t%s\n'%(w,cnt[w],r) for w,r in gone.items()))
