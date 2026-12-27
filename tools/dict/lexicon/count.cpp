// usage: count <lang> <letters-file> <common-words-file> <out> [maxMB]   text on stdin
// word<TAB>count<TAB>docs<TAB>lower<TAB>title<TAB>upper  (case columns: words not at a sentence start)
#include <bits/stdc++.h>
#include <ext/pb_ds/assoc_container.hpp>
using namespace std; typedef uint64_t u64; typedef uint32_t u32;
static unsigned char cls[65536]; // 0 break 1 letter 2 foreign letter 3 drop 4 zwnj 5 apostrophe
static char16_t mapc[65536];
struct H{ size_t operator()(const u16string&s)const{u64 h=1469598103934665603ULL;for(char16_t c:s){h^=c;h*=1099511628211ULL;}return h^(h>>29);} };
struct S{u32 n=0,d=0,last=0,lo=0,ti=0,up=0;};
static u32 dec(const char*&p,const char*e){unsigned char c=*p++;if(c<0x80)return c;int n=c>=0xF0?3:c>=0xE0?2:1;u32 v=c&(0x3F>>n);while(n--&&p<e)v=(v<<6)|((unsigned char)*p++&0x3F);return v;}
static string enc(const u16string&s){string o;for(char16_t c:s){if(c<0x80)o+=c;else if(c<0x800){o+=0xC0|(c>>6);o+=0x80|(c&63);}else{o+=0xE0|(c>>12);o+=0x80|((c>>6)&63);o+=0x80|(c&63);}}return o;}
static u16string d16(const string&s){u16string o;const char*p=s.data(),*e=p+s.size();while(p<e){u32 c=dec(p,e);if(c<65536)o+=(char16_t)c;}return o;}
static char16_t low(char16_t c){if(c>='A'&&c<='Z')return c+32;if((c>=0xC0&&c<=0xDE)&&c!=0xD7)return c+32;return c;}
int main(int a,char**v){
  string lang=v[1]; bool en=lang=="en";
  for(int i=0;i<65536;i++){mapc[i]=i;cls[i]=0;}
  auto f2=[&](int x,int y){for(int i=x;i<=y;i++)cls[i]=2;};
  f2(0x41,0x5A);f2(0x61,0x7A);f2(0xC0,0x24F);f2(0x370,0x5FF);f2(0x620,0x64A);f2(0x66E,0x6D3);f2(0x6D5,0x6D5);f2(0x6EE,0x6EF);f2(0x6FA,0x6FF);f2(0x750,0x77F);f2(0x8A0,0x8C7);f2(0x900,0xFFF);f2(0xFB50,0xFDFF);f2(0xFE70,0xFEFC);f2(0x4E00,0x9FFF);f2(0x3040,0x30FF);f2(0xAC00,0xD7A3);
  cls[0xD7]=cls[0xF7]=0;
  for(int i='0';i<='9';i++)cls[i]=2; for(int i=0x660;i<=0x669;i++)cls[i]=2; for(int i=0x6F0;i<=0x6F9;i++)cls[i]=2;
  {ifstream f(v[2]);string s;getline(f,s);for(char16_t c:d16(s)){cls[c]=1;if(en&&c>='a'&&c<='z')cls[c-32]=1;if(en&&c>=0xE0&&c<=0xFE)cls[c-32]=1;}}
  for(int i=0x64B;i<=0x655;i++)cls[i]=3; cls[0x670]=3;cls[0x640]=3;cls[0x200D]=3;cls[0x200E]=3;cls[0x200F]=3;cls[0xAD]=3;cls[0x6D6]=3;for(int i=0x6D6;i<=0x6ED;i++)cls[i]=3; cls[0x656]=3;cls[0x657]=3;
  if(lang=="ps"||lang=="fa")cls[0x200C]=4;
  if(en){cls['\'']=5;cls[0x2019]=5;cls['_']=2;cls['@']=2;}
  auto mp=[&](int x,int y){mapc[x]=y;cls[x]=1;};
  if(lang=="fa"||lang=="ur"||lang=="ps"){mp(0x643,0x6A9);mp(0x649,0x6CC);mp(0x6AA,0x6A9);}
  if(lang=="fa"){mp(0x64A,0x6CC);mp(0x6D2,0x6CC);mp(0x6C1,0x647);mp(0x6D5,0x647);}
  if(lang=="ur"){mp(0x64A,0x6CC);mp(0x647,0x6C1);mp(0x6D5,0x6C1);mp(0x6C0,0x6C2);}
  if(lang=="ps"){mp(0x6AF,0x6AB);mp(0x6C1,0x647);mp(0x6D5,0x647);mp(0x6BE,0x647);}
  if(lang=="ar"){mp(0x6CC,0x64A);mp(0x6A9,0x643);mp(0x6D2,0x64A);}
  unordered_set<u16string,H> common; {ifstream f(v[3]);string s;while(getline(f,s)){u16string w=d16(s);for(auto&c:w)c=low(c);common.insert(w);}}
  unordered_map<u16string,S,H> M; M.reserve(1<<22);
  __gnu_pbds::gp_hash_table<u64,__gnu_pbds::null_type> seen;
  u64 maxb=a>5?strtoull(v[5],0,10)<<20:~0ULL,bytes=0,lines=0,used=0,toks=0; u32 doc=1;
  static char buf[1<<22]; setvbuf(stdin,0,_IOFBF,1<<22);
  vector<u16string> ws; vector<char> init;
  while(fgets(buf,sizeof buf,stdin)){
    size_t n=strlen(buf); bytes+=n; if(bytes>maxb)break; lines++;
    if(n<=1){doc++;continue;}
    if(n<12)continue;
    u64 h=1469598103934665603ULL;for(size_t i=0;i<n;i++){h^=(unsigned char)buf[i];h*=1099511628211ULL;}
    if(seen.find(h)!=seen.end())continue; seen.insert(h);
    ws.clear();init.clear(); u16string w; bool bad=false,start=true; const char*p=buf,*e=buf+n;
    auto flush=[&](bool sentEnd){ if(!w.empty()){ while(!w.empty()&&(w.back()==0x200C||w.back()=='\''))w.pop_back(); if(!bad&&!w.empty()&&w.size()<=28){ws.push_back(w);init.push_back(start);} else if(bad){ws.push_back(u"");init.push_back(0);} w.clear(); start=false;} bad=false; if(sentEnd)start=true; };
    while(p<e){u32 c=dec(p,e); if(c>65535){flush(false);continue;} int k=cls[c];
      if(k==1)w+=mapc[c]; else if(k==2){w+=u'?';bad=true;} else if(k==3){} else if(k==4){if(!w.empty()&&w.back()!=0x200C)w+=(char16_t)0x200C;} else if(k==5){if(!w.empty())w+=u'\'';} else flush(c=='.'||c=='!'||c=='?'||c==0x61F||c==0x6D4||c==':'||c=='"'||c==0x201C||c=='\n'||c=='-'||c==0x2022);
    } flush(true);
    int tot=ws.size(),hit=0; if(tot<3)continue;
    for(auto&x:ws){ if(!x.empty()){ if(en){u16string l=x;for(auto&c:l)c=low(c);if(common.count(l))hit++;} else if(common.count(x))hit++; } }
    if(hit*100<tot*(en?45:38))continue;
    used++; 
    for(size_t i=0;i<ws.size();i++){auto&x=ws[i];if(x.empty())continue;toks++;
      if(en){u16string l=x;for(auto&c:l)c=low(c); S&s=M[l]; s.n++; if(s.last!=doc){s.last=doc;s.d++;} if(!init[i]){ if(l==x)s.lo++; else if(x.size()>1&&low(x[1])!=x[1])s.up++; else s.ti++; } }
      else {S&s=M[x]; s.n++; if(s.last!=doc){s.last=doc;s.d++;}}
    }
  }
  vector<pair<u32,const u16string*>> o; for(auto&k:M)if(k.second.n>=2)o.push_back({k.second.n,&k.first});
  sort(o.begin(),o.end(),[](auto&x,auto&y){return x.first!=y.first?x.first>y.first:*x.second<*y.second;});
  FILE*f=fopen(v[4],"w"); for(auto&x:o){S&s=M[*x.second];fprintf(f,"%s\t%u\t%u\t%u\t%u\t%u\n",enc(*x.second).c_str(),s.n,s.d,s.lo,s.ti,s.up);} fclose(f);
  fprintf(stderr,"%s MB=%llu lines=%llu used=%llu tokens=%llu types=%zu kept=%zu docs=%u\n",v[1],(unsigned long long)(bytes>>20),(unsigned long long)lines,(unsigned long long)used,(unsigned long long)toks,M.size(),o.size(),doc);
}
