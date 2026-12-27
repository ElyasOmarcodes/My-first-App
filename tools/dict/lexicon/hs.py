import sys, hunspell
base,inp,out=sys.argv[1:4]
h=hunspell.Hunspell(base.rsplit('/',1)[1],hunspell_data_dir=base.rsplit('/',1)[0])
import time; t=time.time(); n=ok=0
with open(out,'w',encoding='utf-8') as f:
    for l in open(inp,encoding='utf-8'):
        w=l.rstrip('\n').split('\t')[0]; n+=1
        try: g=h.spell(w)
        except Exception: g=False
        if g: ok+=1; f.write(w+'\n')
print(inp,n,ok,'%.1fs'%(time.time()-t))
