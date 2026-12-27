"""Final word list of a language: <l>.dict.tsv = word<TAB>count, plus <l>.drop.tsv with why each word went.
A word stays when a curated lexicon has it, or when the web uses it often enough and it is not
 (a) two words typed without a space, (b) a slip next to a far more frequent word, (c) a foreign quotation."""
import sys, collections, math, re, unicodedata
l=sys.argv[1]; TARGET=int(sys.argv[2]); MIND=int(sys.argv[3])
Z='‌'
cnt={}; docs={}; ns={}; case={}; vocab=[]
for line in open(l+'.merged.tsv',encoding='utf-8'):
    p=line.rstrip('\n').split('\t'); w=p[0]; vocab.append(w)
    cnt[w]=int(p[1]); docs[w]=int(p[2]); ns[w]=int(p[3])
    if l=='en': case[w]=tuple(map(int,p[4:7]))
cur=set()
if l=='ar': cur={x.strip() for x in open('ar.hs.txt',encoding='utf-8')}
if l=='fa': cur={x.strip() for x in open('fa.cur.txt',encoding='utf-8')}
lev={}
if l=='en':
    for x in open('en.cur.tsv',encoding='utf-8'):
        w,v=x.rstrip('\n').split('\t'); k=w.lower(); lev[k]=min(int(v),lev.get(k,99))
    cur={w for w,v in lev.items() if v<=80}
drop={}
# ---------------------------------------------------------------- glued words
glue=collections.defaultdict(list)
for line in open('ng/%s.glue'%l):
    a,b,n=map(int,line.split()); glue[vocab[a-1]+vocab[b-1]].append((n,vocab[a-1],vocab[b-1]))
    if l in('ps','fa'): glue[vocab[a-1]+Z+vocab[b-1]].append((n,vocab[a-1],vocab[b-1]))
FA_SUF=set('ها های هایی هایم هایت هایش ام ات اش ای ایم اید اند تر ترین تری تان مان شان ی گر گری گاه پذیر ناپذیر مند ور وار بان چی کار ساز دار آور انگیز شناس شناسی نامه خانه'.split())
FA_PRE=set('می نمی بی هم پیش پس باز فرا نا بر در ابر پیرا چند تک خود دیگر کم پر'.split())
PS_SUF=set('والی والي وال ونه ونو ګانې ګانو توب تیا ګر ګري ګرې یز یزه یزې من منه منې جن چي ستان ښت لوی پوه پوهنه پوهنې خپل'.split())
PS_PRE=set('نا بې هم نه را ور در پر وا و ونه مه غیر'.split())
def glued(w):
    for n,a,b in glue.get(w,()):
        r=n/max(1,cnt[w])
        if l=='fa' and (b in FA_SUF or a in FA_PRE):
            continue
        if l=='ps' and (b in PS_SUF or a in PS_PRE) : 
            if not (a in('نه','و') and r>=20): continue
        if l=='ar' and (len(a)<=2 or len(b)<=2) and r<200: continue
        if l=='ur' and len(b)<=2 and r<30: continue
        if r>=(3 if l in('ps','ur') else 5): return a+'+'+b
    return None
# --------------------------------------------------------------------- slips
ROWS={'ps':['ضصثقفغعهخحجچ','شسیبلاتنمکګ','ظطزرذدړوږ'],'fa':['ضصثقفغعهخحجچ','شسیبلاتنمکگ','ظطزرذدپو'],
 'ar':['ضصثقفغعهخحجد','شسيبلاتنمكط','ذئءؤرىةوزظ'],'ur':['قوعرتےہیپ','اسدفگحجکل','زشچطبنم'],'en':['qwertyuiop','asdfghjkl','zxcvbnm']}[l]
adj=set()
for r,row in enumerate(ROWS):
    for i,c in enumerate(row):
        for r2 in (r-1,r,r+1):
            if 0<=r2<3:
                for j in (i-1,i,i+1):
                    if 0<=j<len(ROWS[r2]) and (r2,j)!=(r,i): adj.add((c,ROWS[r2][j]))
CONF={'ps':'یېۍئي کك ګگ ذزضظ سصث تط هح اآع غق ړر ښخش ږګ ټت ډد څځج ںنڼ','fa':'اآ یئ کك ذزضظ سصث تط هح غق','ar':'اأإآ يىئ هة ذزضظ سصث تط','ur':'یئے کك ذزضظ سصث تط ہھح ںن رڑ دڈ تٹ اآع','en':''}[l]
for g in CONF.split():
    for a in g:
        for b in g:
            if a!=b: adj.add((a,b))
letters=sorted({c for w in vocab[:60000] for c in w if c!=Z})
def slip(w):
    n=len(w); c=cnt[w]
    if n<4: return None
    best=None
    for i in range(1 if n<6 else 0,n-1):                                  # transposition
        if w[i]!=w[i+1]:
            v=w[:i]+w[i+1]+w[i]+w[i+2:]; f=cnt.get(v,0)
            if f>=50*c: return v
    if n<5: return None
    first=1 if l in('ar',) else 0
    for i in range(max(first,1),n-1):                                         # a letter too many
        v=w[:i]+w[i+1:]; f=cnt.get(v,0)
        if f>=(60 if w[i]!=w[i-1] else 30)*c: return v
    for i in range(1,n):                                                    # a letter missing
        for ch in letters:
            v=w[:i]+ch+w[i:]; f=cnt.get(v,0)
            if f>=80*c: return v
    for i in range(first,n-1):
        for ch in letters:
            if ch==w[i]: continue
            v=w[:i]+ch+w[i+1:]; f=cnt.get(v,0)
            if f<80*c: continue
            if (w[i],ch) in adj and (n>=6 or f>=300*c): return v
            if n>=7 and f>=400*c: return v
    return None
arcnt={}
if l in('ps','fa','ur'):
    for line in open('ar.merged.tsv',encoding='utf-8'):
        p=line.split('\t'); arcnt[p[0]]=int(p[1])
    tr=str.maketrans('یکہګ','يكهك'); T={'ps':527,'fa':556,'ur':535}[l]/329.0
out=[]; why=collections.Counter()
for w in vocab:
    c=cnt[w]; d=docs[w]; k=w in cur
    if len(w)<2 and not (l=='en' and w in('a','i')) and not (l in('ps','fa','ar','ur') and w in 'وئءآ'): why['one']+=1; continue
    if re.search(r'(.)\1\1',w): why['rep']+=1; continue
    if w[0]==Z or w[-1]==Z or Z*2 in w: why['zwnj']+=1; continue
    if l=='en':
        v=lev.get(w,99)
        if v>95:
            lo,ti,up=case[w]
            if d<25 or '-' in w: why['rare']+=1; continue
        elif v>80 and d<1: why['rare']+=1; continue
    elif not k and (d<MIND or (ns[w]<2 and d<3*MIND)): why['rare']+=1; continue
    if not k:
        if l=='en' and lev.get(w,99)<=95: pass
        else:
            g=glued(w)
            if g: drop[w]='glue '+g; why['glue']+=1; continue
            s=slip(w)
            if s: drop[w]='slip '+s; why['slip']+=1; continue
        if arcnt:
            aw=w.translate(tr); ac=arcnt.get(aw,0)*T
            if ac>25*c and (aw.startswith('ال') or c<60) and len(w)>=4: drop[w]='arabic'; why['arabic']+=1; continue
        if l=='ar' and w[:1]=='ا' and any((h+w[1:]) in cur and cnt.get(h+w[1:],0)>=c/2 for h in 'أإآ'): drop[w]='hamza'; why['hamza']+=1; continue
        if l=='ar' and w.startswith('ال') and w[2:3]=='ا' and any(('ال'+h+w[3:]) in cur for h in 'أإآ'): drop[w]='hamza'; why['hamza']+=1; continue
    if l=='ps' and any(x in w for x in 'يیېۍئ') and len(w)>3 and c<400:
        # one spelling of the ye family per word unless the other is really used
        alt=0
        for i,ch in enumerate(w):
            if ch in 'يیېۍئ':
                for o in 'يیېۍئ':
                    if o!=ch: alt=max(alt,cnt.get(w[:i]+o+w[i+1:],0))
        if alt>60*c: drop[w]='ye'; why['ye']+=1; continue
    out.append(w)
# curated words the corpora never showed: worth knowing, least likely
if l=='en':
    for w,v in lev.items():
        if v<=70 and w not in cnt and re.fullmatch(r"[a-z]+('[a-z]+)?",w) and not w.endswith("'s"): out.append(w); cnt[w]=0
print(l,'kept',len(out),'curated',sum(w in cur for w in out),dict(why))
if len(out)>TARGET:
    out.sort(key=lambda w:(-(w in cur and docs.get(w,0)>=3),-min(docs.get(w,0),200),-cnt[w])); out=out[:TARGET]
out.sort(key=lambda w:-cnt[w])
open(l+'.dict.tsv','w',encoding='utf-8').write(''.join('%s\t%d\n'%(w,cnt[w]) for w in out))
open(l+'.drop.tsv','w',encoding='utf-8').write(''.join('%s\t%d\t%s\n'%(w,cnt[w],r) for w,r in drop.items()))
print(l,'final',len(out))
