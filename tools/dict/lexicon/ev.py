import sys,lzma,gzip,re,collections,random,glob
l=sys.argv[1]; random.seed(3)
old=[]
for f in glob.glob('/home/user/My-first-App/app/src/main/assets/dict/*%s*'%l)+glob.glob('/home/user/My-first-App/app/src/main/assets/dict_%s*'%l):
    print(f)
    op=lzma.open if f.endswith('xz') else open
    old+= [x.rstrip('\n') for x in op(f,'rt',encoding='utf-8')]
print(len(old),old[:5])
ow=[re.split('[\t ]',x)[0] for x in old]
new={x.split('\t')[0] for x in open(l+'.dict.tsv',encoding='utf-8')}
dr={x.split('\t')[0]:x.rstrip('\n').split('\t')[2] for x in open(l+'.drop.tsv',encoding='utf-8')}
mg={x.split('\t')[0]:x.split('\t')[1:3] for x in open(l+'.merged.tsv',encoding='utf-8')}
miss=[w for w in ow if w not in new]
c=collections.Counter('drop' if w in dr else 'rare' if w in mg else 'none' for w in miss)
print(l,'old',len(ow),'missing',len(miss),c)
for k in c: 
    s=[w for w in miss if ('drop' if w in dr else 'rare' if w in mg else 'none')==k]
    print(k,' '.join(random.sample(s,min(60,len(s)))))
