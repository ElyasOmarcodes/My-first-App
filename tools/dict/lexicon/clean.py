"""Third stage, the last look before packing: <l>.dict2.tsv -> <l>.dict3.tsv.
Takes out short slips next to very frequent words, common English misspellings, and function words written on to
their neighbour (Pashto "دحق" for "د حق") where the two apart are several times as common."""
import sys,collections,random,numpy as np
l=sys.argv[1]; Z='\u200c'
ROWS={'ps':['ضصثقفغعهخحجچ','شسیبلاتنمکګ','ظطزرذدړوږ'],'fa':['ضصثقفغعهخحجچ','شسیبلاتنمکگ','ظطزرذدپو'],
 'ar':['ضصثقفغعهخحجد','شسيبلاتنمكط','ذئءؤرىةوزظ'],'ur':['قوعرتےہیپ','اسدفگحجکل','زشچطبنم'],'en':['qwertyuiop','asdfghjkl','zxcvbnm']}[l]
adj=collections.defaultdict(set)
for r,row in enumerate(ROWS):
    for i,c in enumerate(row):
        for r2 in (r-1,r,r+1):
            if 0<=r2<3:
                x=round((i+.5)*len(ROWS[r2])/len(row)-.5)
                for j in (x-1,x,x+1):
                    if 0<=j<len(ROWS[r2]) and (r2,j)!=(r,i): adj[c].add(ROWS[r2][j])
cnt={};docs={};case={};vocab=[]
for line in open(l+'.merged.tsv',encoding='utf-8'):
    p=line.rstrip('\n').split('\t'); cnt[p[0]]=int(p[1]); vocab.append(p[0])
    if l=='en': case[p[0]]=tuple(map(int,p[4:7]))
keep=collections.OrderedDict((x.split('\t')[0],int(x.split('\t')[1])) for x in open(l+'.dict2.tsv',encoding='utf-8'))
keep.pop('ء',0); keep.pop('ئ',0)
if l=='ps': keep['د']=cnt['د']          # the first stage takes no single letters; this one is the commonest word
cur=set()
if l=='en':
    for x in open('en.cur.tsv',encoding='utf-8'):
        w,v=x.rstrip('\n').split('\t')
        if int(v)<=80 and w==w.lower(): cur.add(w)
if l=='ar': cur={x.strip() for x in open('ar.hs.txt',encoding='utf-8')}
if l=='fa': cur={x.strip() for x in open('fa.cur.txt',encoding='utf-8')}
vid={w:i+1 for i,w in enumerate(vocab)}
gone={}
F={'ps':('د په له او چې نه به هم یو دا هر','کې کښې ته چې یې دی ده دي او سره څخه باندې'),
   'ur':('کے کی کا کو سے میں اور یہ وہ اس ان ہر ایک کہ نہ پر','کے کی کا کو سے میں نے ہے ہیں اور پر تھا تھی تھے کہ بھی گا گی گے'),
   'fa':('از در به با این آن که هر تا','را است که از در به با این آن و شد شده کرد'),'ar':('',''),'en':('','')}[l]
pre,suf=[set(x.split()) for x in F]
bi=np.fromfile('ng/%s.bi'%l,dtype='<u4').reshape(-1,3); key=(bi[:,1].astype(np.int64)<<20)|bi[:,0]; o=np.argsort(key); key=key[o]; num=bi[:,2][o]
def pair(a,b):
    k=(vid.get(a,0)<<20)|vid.get(b,0); i=np.searchsorted(key,k); return int(num[i]) if i<len(key) and key[i]==k else 0
def glue(w):
    c=max(1,cnt.get(w,0)); n=len(w)
    if n<4 or c>20000 or Z in w: return None
    for k in range(1,min(6,n-1)):
        a,b=w[:k],w[k:]
        if a in pre and len(b)>=(3 if k==1 else 2) and cnt.get(b,0)>=4*c and pair(a,b)>=4*c+20: return a+'+'+b
        a,b=w[:-k],w[-k:]
        if b in suf and len(a)>=2 and cnt.get(a,0)>=4*c and pair(a,b)>=4*c+20: return a+'+'+b
letters=sorted({c for w in vocab[:60000] for c in w if c!=Z})
def slip(w):
    n=len(w); c=max(1,cnt.get(w,0))
    if n<3 or n>12: return None
    # how much more frequent the other word must be
    T,A,D,M=(600,2500,6000,6000) if n==3 else (120,500,700,500) if n==4 else (40,150,120,100) if n==5 else (25,60,150,60)
    if l!='en': T,A,D,M=T*2,A*2,D*2,M*2
    if cnt.get(w,0)==0: return None
    for i in range(n-1):
        if w[i]!=w[i+1] and cnt.get(w[:i]+w[i+1]+w[i]+w[i+2:],0)>=T*c: return w[:i]+w[i+1]+w[i]+w[i+2:]
    for i in range(n):
        for ch in adj.get(w[i],()):
            v=w[:i]+ch+w[i+1:]
            if cnt.get(v,0)>=A*c: return v
    if l=='en':
        for i in range(n):
            v=w[:i]+w[i+1:]
            if cnt.get(v,0)>=D*c and not w.startswith(v): return v
        for i in range(n):
            for ch in letters:
                v=w[:i]+ch+w[i:]
                if cnt.get(v,0)>=M*c: return v
        V='aeiou'
        for i in range(n):
            if w[i] in V:
                for ch in V:
                    if ch!=w[i] and cnt.get(w[:i]+ch+w[i+1:],0)>=M*c: return w[:i]+ch+w[i+1:]
    return None
why=collections.Counter()
for w in list(keep):
    if w in cur: continue
    g=glue(w)
    if g: gone[w]=g; why['glue']+=1; del keep[w]; continue
    if l=='en':
        lo,ti,up=case.get(w,(0,0,0))
        if ti+up>lo: continue
    s=slip(w)
    if s: gone[w]=s; why['slip']+=1; del keep[w]
if l=='en':
    for w in 'teh hte wich thier adn yhe hsa taht nad fo ot ti si tje thw thr becuse whcih wihch recieve beleive untill definately seperate occured alot wierd goverment tommorow tomorow neccessary accomodate arguement calender begining embarass existance foriegn freind happend independant knowlege occassion prefered publically religous remeber succesful suprise truely wether writting'.split():
        if w in keep: gone[w]='known slip'; del keep[w]
need={'ps':350200,'fa':497400,'ar':499600,'ur':365200,'en':399100}[l]; new=[]
def add(w):
    if w not in keep and w not in gone and len(w)>=4: keep[w]=cnt.get(w,0); new.append(w)
if len(keep)<need and l=='ur':
    V='اوےیآئؤ'
    for w in list(keep):
        if 'چود' in w: continue
        if w.endswith('نا') and len(w)>=5 and keep[w]>=15 and w[-3] not in V:
            b=w[:-2]
            if sum(cnt.get(b+x,0)>=5 for x in ('تا','تے','تی','نے','یں'))>=3:
                for x in 'نا نے نی تا تے تی تیں وں و یں'.split(): add(b+x)
        elif w.endswith('انا') and len(w)>=5 and keep[w]>=15:
            b=w[:-2]
            if sum(cnt.get(b+x,0)>=5 for x in ('تا','تے','تی','نے','ئے','یا'))>=4:
                for x in 'نے نی تا تے تی تیں ؤں ؤ ئے ئیں یا ئی'.split(): add(b+x)
    print('forms',len(new),random.sample(new,min(40,len(new))))
    import gzip,re
    L=set(''.join(open('ur.letters',encoding='utf-8').read().split()))-set('يكىهإأةځڅښږټډړڼۍېګ')
    tit=collections.Counter()
    for line in gzip.open('../corp2/ur.titles.gz','rt',encoding='utf-8'):
        for t in set(re.split(r"[_\s()\-–—,،.:;/!?؟\"'«»“”0-9۰-۹]+",line.strip())):
            if 4<=len(t)<=10 and all(ch in L for ch in t): tit[t]+=1
    pool=[w for w in tit if w not in keep and w not in gone and not any(w.startswith(a) and cnt.get(w[len(a):],0)>300 or w.endswith(a) and cnt.get(w[:-len(a)],0)>300 for a in pre|suf|{'والی','والا','والے'})]
    pool.sort(key=lambda w:(-tit[w],-cnt.get(w,0),len(w))); print('titles',len(pool))
    for w in pool:
        if len(keep)>=need: break
        add(w)
if len(keep)<need and l=='fa':
    PL='ها های هایی هایش هایشان'.split()
    base=[w for w in keep if keep[w]>=10 and Z not in w and len(w)>=3 and not w.endswith(('ها','های','هایی','ان','ین','ات','دن','تن','ده','ته','ی','تر','م','ند','ید'))]
    base=[b for b in base if cnt.get(b+Z+'ها',0)+cnt.get(b+Z+'های',0)>=4]
    for q in PL:
        for b in base:
            if len(keep)<need: add(b+Z+q)
    print('bases',len(base),len(keep))
if new: print('added',len(new),random.sample(new,min(60,len(new))))
random.seed(4); g=list(gone)
print(l,len(keep),dict(why)); print('  '.join('%s:%d>%s'%(w,cnt.get(w,0),gone[w]) for w in random.sample(g,min(90,len(g)))))
open(l+'.dict3.tsv','w',encoding='utf-8').write(''.join('%s\t%d\n'%x for x in sorted(keep.items(),key=lambda x:-x[1])))
open(l+'.gone3.tsv','w',encoding='utf-8').write(''.join('%s\t%s\n'%x for x in gone.items()))
