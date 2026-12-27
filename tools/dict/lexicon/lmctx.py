import sys,numpy as np
l=sys.argv[1]; LMV=65000
vocab=[x.rstrip('\n') for x in open(l+'.vocab.txt',encoding='utf-8')]
keep={x.split('\t')[0] for x in open(l+'.dict2.tsv',encoding='utf-8')}
ok=np.zeros(LMV+1,bool); ok[0]=True
for i,w in enumerate(vocab[:LMV]): ok[i+1]=(w.lower() if l=='en' else w) in keep
bi=np.fromfile('ng/%s.bi'%l,dtype='<u4').reshape(-1,3); a=bi[:,1]; b=bi[:,0]; n=bi[:,2]
m=ok[a]&ok[b]&(b>0); a,b,n=a[m],b[m],n[m]
print(l,'vocab ok',ok.sum(),'pairs',len(a))
o=np.argsort(-n.astype(np.int64),kind='stable')[:60000]
print('min ctx count',n[o[-1]])
open('ng/%s.ctx'%l,'w').write(''.join('%d %d\n'%(x,y) for x,y in zip(a[o],b[o])))
