import re,collections,gzip
lev={}
for x in open('en.cur.tsv',encoding='utf-8'):
    w,v=x.rstrip('\n').split('\t'); 
    k=w.lower(); lev[k]=min(int(v),lev.get(k,99))
cnt={};docs={};case={}
for line in open('en.merged.tsv',encoding='utf-8'):
    p=line.rstrip('\n').split('\t'); cnt[p[0]]=int(p[1]); docs[p[0]]=int(p[2]); case[p[0]]=tuple(map(int,p[4:7]))
keep={x.split('\t')[0]:int(x.split('\t')[1]) for x in open('en.dict.tsv',encoding='utf-8')}
R=re.compile(r"[a-z]+('[a-z]+)?$"); c=collections.Counter(base=len(keep))
for w,v in lev.items():
    if w in keep or not R.match(w) or w.endswith("'s") or len(w)<3: continue
    if v<=80: keep[w]=cnt.get(w,0); c['80']+=1
    elif v<=95 and (len(w)<=14): keep[w]=cnt.get(w,0); c['95']+=1
print(c,len(keep))
# contractions typed without their apostrophe are slips, unless they are words themselves
REAL=set("cant wont lets well were shell hell ill its id shed wed won don".split())
for w in list(keep):
    if "'" in w:
        k=w.replace("'","")
        if k in keep and k not in REAL and lev.get(k,99)>60 and cnt.get(w,0)>=cnt.get(k,0)*1.2: del keep[k]; c['contraction']+=1
z=[w for w in keep if keep[w]==0]
import random; random.seed(1); print(len(z),' '.join(random.sample(z,80)))
d=sorted(keep,key=lambda w:-keep[w]); print(' '.join('%s:%d'%(w,keep[w]) for w in random.sample(d[60000:160000],60)))
open('en.dict2.tsv','w').write(''.join('%s\t%d\n'%(w,keep[w]) for w in d))
