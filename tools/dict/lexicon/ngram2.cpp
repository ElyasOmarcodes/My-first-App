// ngram <lang> <letters> <common> <vocab.txt> <lmV> <glue.txt|-> <out-prefix> <maxMB> [ctxfile]   text on stdin
// vocab.txt: words, most frequent first (id = line+1, 0 = sentence start). Pairs with both ids<=lmV are counted.
// glue.txt: "A<TAB>B" pairs to count as well. With ctxfile (pairs "id1 id2") counts trigrams of those contexts instead.
#include "tok.h"
struct HM{ // open addressing u64->u32
  vector<u64>k; vector<u32>v; size_t n=0,m; HM(size_t c=1<<24):k(c,~0ULL),v(c,0),m(c-1){}
  void add(u64 x,u32 c){ if(n*10>k.size()*7)grow(); size_t i=(x*0x9E3779B97F4A7C15ULL)>>20&m; while(k[i]!=~0ULL&&k[i]!=x)i=(i+1)&m; if(k[i]==~0ULL){k[i]=x;n++;} v[i]+=c; }
  u32 get(u64 x)const{ size_t i=(x*0x9E3779B97F4A7C15ULL)>>20&m; while(k[i]!=~0ULL&&k[i]!=x)i=(i+1)&m; return k[i]==x?v[i]:0; }
  void grow(){ vector<u64>ok;vector<u32>ov; ok.swap(k);ov.swap(v); k.assign(ok.size()*2,~0ULL);v.assign(ok.size()*2,0);m=k.size()-1;n=0; for(size_t i=0;i<ok.size();i++)if(ok[i]!=~0ULL)add(ok[i],ov[i]); }
};
int main(int a,char**v){
  setupTok(v[1],v[2]); unordered_set<u16string,H> common; {ifstream f(v[3]);string s;while(getline(f,s)){u16string w=d16(s);for(auto&c:w)c=low(c);common.insert(w);}}
  unordered_map<u16string,u32,H> id; {ifstream f(v[4]);string s;u32 i=0;while(getline(f,s)){u16string w=d16(s);if(en)for(auto&c:w)c=low(c);id.emplace(w,++i);}}
  u32 V=atoi(v[5]); u64 maxb=strtoull(v[8],0,10)<<20;
  struct MX{size_t operator()(u64 x)const{x^=x>>31;x*=0x9E3779B97F4A7C15ULL;x^=x>>29;x*=0xBF58476D1CE4E5B9ULL;return x^(x>>32);}}; __gnu_pbds::gp_hash_table<u64,__gnu_pbds::null_type,MX> glue,ctx,seen;
  if(string(v[6])!="-"){ifstream f(v[6]);string s;while(getline(f,s)){size_t t=s.find('\t');auto x=id.find(d16(s.substr(0,t))),y=id.find(d16(s.substr(t+1)));if(x!=id.end()&&y!=id.end())glue.insert((u64)x->second<<32|y->second);}}
  bool tri=a>9; if(tri){ifstream f(v[9]);u64 x,y;while(f>>x>>y)ctx.insert(x<<32|y);}
  HM M(1<<25); HM G(1<<20);
  static char buf[1<<22]; setvbuf(stdin,0,_IOFBF,1<<22); u64 bytes=0,toks=0; u32 mult=1;
  while(fgets(buf,sizeof buf,stdin)){
    size_t n=strlen(buf); if(!strncmp(buf,"@@MULT ",7)){mult=atoi(buf+7);continue;} bytes+=n; if(bytes>maxb)break; if(n<=1)continue;
    if(n<8)continue; u64 h=1469598103934665603ULL;for(size_t i=0;i<n;i++){h^=(unsigned char)buf[i];h*=1099511628211ULL;}
    if(n>60){ if(seen.find(h)!=seen.end())continue; seen.insert(h); }
    tokenize(buf,n); int tot=tokv.size(),hit=0; if(tot<2)continue; if(en)for(auto&x:tokv)for(auto&c:x)c=low(c);
    for(auto&x:tokv)if(!x.empty()&&common.count(x))hit++; if(hit*100<tot*(en?45:38))continue;
    const u32 BAD=~0u; u32 p1=BAD,p2=BAD;
    for(int i=0;i<tot;i++){ if(tinit[i]){p2=BAD;p1=0;} auto it=tokv[i].empty()?id.end():id.find(tokv[i]); u32 c=it==id.end()?BAD:it->second; toks++;
      if(c!=BAD&&p1!=BAD){ if(!tri){ if(c<=V&&p1<=V)M.add((u64)p1<<32|c,mult); u64 g=(u64)p1<<32|c; if(glue.find(g)!=glue.end())G.add(g,1); }
        else if(p2!=BAD&&c<=V&&p1<65536&&p2<65536){ u64 g=(u64)p2<<32|p1; if(ctx.find(g)!=ctx.end())M.add((u64)p2<<40|(u64)p1<<20|c,mult);} }
      p2=p1;p1=c; }
  }
  string o=v[7]; FILE*f=fopen((o+(tri?".tri":".bi")).c_str(),"wb"); u64 w=0; for(size_t i=0;i<M.k.size();i++)if(M.k[i]!=~0ULL&&M.v[i]>=(tri?3u:3u)){fwrite(&M.k[i],8,1,f);fwrite(&M.v[i],4,1,f);w++;} fclose(f);
  if(!tri){f=fopen((o+".glue").c_str(),"w");for(size_t i=0;i<G.k.size();i++)if(G.k[i]!=~0ULL)fprintf(f,"%u\t%u\t%u\n",(u32)(G.k[i]>>32),(u32)G.k[i],G.v[i]);fclose(f);}
  fprintf(stderr,"%s MB=%llu tokens=%llu uniq=%zu written=%llu glue=%zu\n",v[1],(unsigned long long)(bytes>>20),(unsigned long long)toks,M.n,(unsigned long long)w,G.n);
}
