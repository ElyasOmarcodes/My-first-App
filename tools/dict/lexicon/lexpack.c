// Packs a lexicon (KFX2, see build_lex.py) far tighter than xz can: a
// context-mixing coder that knows what it is looking at — a trie, word
// frequencies, word pairs — and predicts every bit from the letters around it.
//
//   lexpack p in.lex out.kfp     pack
//   lexpack u in.kfp out.lex     unpack (what LexUnpack.kt does on the phone)
//   lexpack s in.lex             sizes of the parts
//
// Words of the model that share a frequency are put in trie order first (their
// order carries no meaning), so the list of model words costs nothing.
// Integer arithmetic only: every device must decode the same bits.
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
typedef uint32_t u32; typedef uint8_t u8;

static int enc; static u8 *buf; static long pos, cap;
static u32 x1 = 0, x2 = 0xffffffffu, xx;
static double cost;            // bits, for the statistics
#include <math.h>

#define TB 18
#define MAXC 12
static int *tab; static int st[4096], sq[4096], rec[256], conf[256];
static int wt[1024 * MAXC], idx[MAXC], in[MAXC], nc, ms; static u32 ctx[MAXC];
static int LIM = 250; static u32 at0[MAXC]; static long decisions, visits;

static int squash(int x) { if (x > 2047) x = 2047; if (x < -2047) x = -2047; return sq[x + 2048]; }
static void init(void) {
  // squash: 65536 / (1 + e^(-x/256)), from powers of e^(1/256) in 30-bit fixed point
  int64_t e = 1 << 30; int64_t r = 1077944429; // e^(1/256) * 2^30
  sq[2048] = 32768;
  for (int i = 1; i < 2048; i++) { e = (e * r) >> 30; // e^(i/256)
    int64_t d = e + (1 << 30); int p = (int)((e << 16) / d); if (p > 65535 - 16) p = 65535 - 16;
    sq[2048 + i] = p; sq[2048 - i] = 65536 - p; }
  sq[0] = sq[1];
  int k = 0; for (int i = 0; i < 4096; i++) { int p = i * 16 + 8; while (k < 4095 && sq[k] < p) k++; st[i] = k - 2048; }
  for (int i = 0; i < 256; i++) { rec[i] = 65536 * 5 / (5 * i + 9); }
  tab = malloc(sizeof(int) << TB);
}
static void reset(void) { for (int i = 0; i < 1 << TB; i++) tab[i] = 32768 << 8; for (int i = 0; i < 1024 * MAXC; i++) wt[i] = 18000; }

static int bit(int b, u32 node) {
  int base = ms * MAXC; int64_t dot = 0; decisions++; visits += nc;
  int fresh = 0, loc = 0;
  if (node) { int d = 31 - __builtin_clz(node); fresh = d % 3 == 0; loc = fresh ? 1 : (node & ((1 << d % 3) - 1)) | 1 << d % 3; }
  for (int i = 0; i < nc; i++) {
    if (!node || fresh) { u32 h = (ctx[i] + node * 0x9E3779B1u) * 0x2545F491u; h ^= h >> 15; h *= 0x85EBCA6Bu; at0[i] = h >> (32 - TB); if (node) at0[i] &= ~7; }
    int j = idx[i] = at0[i] + (node ? loc : 0); int v = tab[j]; int n = v & 255;
    int s = st[(v >> 8) >> 4 & 4095]; in[i] = n == 0 ? 0 : s * conf[n] >> 8; dot += (int64_t)in[i] * wt[base + i];
  }
  int d = (int)(dot >> 16); int p = squash(d);
  u32 xm = x1 + (u32)(((uint64_t)(x2 - x1) * (u32)p) >> 16);
  if (enc) { if (b) x2 = xm; else x1 = xm + 1; cost -= log2((b ? p : 65536 - p) / 65536.0); }
  else { b = xx <= xm; if (b) x2 = xm; else x1 = xm + 1; }
  while (((x1 ^ x2) & 0xff000000u) == 0) {
    if (enc) { if (pos == cap) buf = realloc(buf, cap = cap * 2 + 65536); buf[pos++] = x2 >> 24; }
    else xx = xx << 8 | (pos < cap ? buf[pos] : 0), pos++;
    x1 <<= 8; x2 = x2 << 8 | 255;
  }
  int err = ((b << 16) - p);
  for (int i = 0; i < nc; i++) {
    wt[base + i] += (int)(((int64_t)in[i] * err * 3 + (1 << 17)) >> 18);
    int j = idx[i], v = tab[j], n = v & 255, q = v >> 8;
    q += (int)(((int64_t)((b ? 65535 : 0) - q) * rec[n]) >> 16);
    if (n < LIM) n++;
    tab[j] = q << 8 | n;
  }
  return b;
}
static int sym(int bits, int v) { int n = 1; for (int i = bits - 1; i >= 0; i--) n = n * 2 + bit(v >> i & 1, n); return n - (1 << bits); }
static void C(u32 v) { ctx[nc] = (v + nc + 1) * 0x9E3779B1u ^ (v >> 7) * 0xC2B2AE35u ^ (u32)nc << 24; nc++; }
static int lg(int v) { int n = 0; while (v) { n++; v >>= 1; } return n; }

static u32 rd(const u8 *p) { return p[0] | p[1] << 8 | p[2] << 16 | (u32)p[3] << 24; }
static void part(const char *s) { if (enc == 2) { static double last; printf("%8s %7.1fK", s, (cost - last) / 8192); last = cost; printf("   %.1fM %.1fM\n", decisions / 1e6, visits / 1e6); } }

// every part of the file; in packing they are read, in unpacking written
static u8 *b; static int size, words, A, V, B, T;
static u8 *L, *K, *F, *G, *N, *BN, *BH, *BL, *BP, *TN, *TH, *TL, *TP;
static long layout(void) {
  long at = 32 + 2 * A;
  L = b + at; at += size; K = b + at; at += size; F = b + at; at += size; G = b + at; at += words; N = b + at; at += 3 * V;
  BN = b + at; at += V + 1; BH = b + at; at += B; BL = b + at; at += B; BP = b + at; at += B; TN = b + at; at += B;
  TH = b + at; at += T; TL = b + at; at += T; TP = b + at; at += T; return at;
}
static int node(int id) { return N[id - 1] << 16 | N[V + id - 1] << 8 | N[2 * V + id - 1]; }

static void order(void) { // model words of one frequency, in trie order
  int *nd = malloc(4 * (V + 1)), *old = malloc(4 * (V + 1)), *map = malloc(4 * (V + 2));
  static int *key; key = nd;
  for (int i = 1; i <= V; i++) { nd[i - 1] = node(i); }
  // counting by frequency, stable in node order
  int m = 0; int *idof = calloc(size, 4); for (int i = 1; i <= V; i++) idof[nd[i - 1]] = i;
  for (int f = 255; f > 0; f--) for (int n = 0; n < size; n++) if (F[n] == f && idof[n]) old[m++] = idof[n];
  if (m != V) { fprintf(stderr, "model word that is no word\n"); exit(1); }
  map[0] = 0; for (int i = 0; i < V; i++) map[old[i]] = i + 1;
  u8 *nn = malloc(3 * V); for (int i = 0; i < V; i++) { int n = nd[old[i] - 1]; nn[i] = n >> 16; nn[V + i] = n >> 8; nn[2 * V + i] = n; }
  memcpy(N, nn, 3 * V);
  int *ba = malloc(4 * (V + 2)), *ta = malloc(4 * (B + 1)); ba[0] = 0; for (int i = 0; i <= V; i++) ba[i + 1] = ba[i] + BN[i];
  ta[0] = 0; for (int i = 0; i < B; i++) ta[i + 1] = ta[i] + TN[i];
  u8 *c = malloc(V + 1 + 4 * B + 3 * T), *bn = c, *bh = bn + V + 1, *bl = bh + B, *bp = bl + B, *tn = bp + B, *th = tn + B, *tl = th + T, *tp = tl + T;
  int e = 0, t = 0;
  for (int i = 0; i <= V; i++) { int o = i ? old[i - 1] : 0; bn[i] = BN[o];
    for (int x = ba[o]; x < ba[o + 1]; x++) { int w = map[BH[x] << 8 | BL[x]]; bh[e] = w >> 8; bl[e] = w; bp[e] = BP[x]; tn[e] = TN[x];
      for (int y = ta[x]; y < ta[x + 1]; y++) { w = map[TH[y] << 8 | TL[y]]; th[t] = w >> 8; tl[t] = w; tp[t++] = TP[y]; } e++; } }
  memcpy(BN, c, V + 1 + 4 * B + 3 * T);
}

#define KID(n, l) ({ int r_ = -1; for (int c_ = fk[n]; c_ < fk[n] + K[n]; c_++) if (L[c_] == (l)) { r_ = c_; break; } r_; })

static void code(void) {
  int *par = calloc(size + 1, 4), *fk = calloc(size + 1, 4), *lk = calloc(size + 1, 4); u8 *dep = calloc(size + 1, 1), *ex = calloc(size + 1, 1);
  int next = 1, kb = 1; reset(); while (1 << kb <= A) kb++;
  int g = 0; u8 lastflag = 0;
  L[0] = sym(8, L[0]); u8 *fg = calloc(size + 1, 1);
  for (int n = 0; n < size; n++) {
    int p = par[n], q = par[p], r = par[q], s = par[r], k = lk[n];
    u32 l1 = n ? L[n] + 1 : 0, l2 = p ? L[p] + 1 : 0, l3 = q ? L[q] + 1 : 0, l4 = r ? L[r] + 1 : 0, l5 = s ? L[s] + 1 : 0;
    u32 o2 = l1 << 6 | l2, o3 = o2 << 6 | l3, o4 = o3 << 6 | l4, o5 = o4 << 6 | l5;
    int d = dep[n], first = n == 0 || fk[p] == n, pf = n ? F[p] : 0, sf = first ? 0 : F[n - 1], lf = F[k], x = ex[n];
    int nk = n ? K[p] : 0; if (nk > 7) nk = 7;
    // frequency
    int fl = x ? lf : 0;
    nc = 0; C(o2 << 1 | (pf > 0)); C(o5); C(d << 12 | l1 << 4 | nk << 1 | first);
    ms = (d > 15 ? 15 : d) * 2 + x;
    int z = bit(F[n] > 0, 0);
    if (z) { nc = 0; C(fl << 1 | x); C((pf >> 3) << 14 | (fl >> 3) << 8 | (sf >> 3) << 2 | x); C(d << 4 | nk);
      int f = F[n], a = 1; for (int i = 7; i >= 0; i--) { ms = 64 + i * 2 + x; a = a * 2 + bit(f >> i & 1, a); } F[n] = a - 256;
      if (g < words) { nc = 0; C(lastflag); C(d); C(pf > 0 ? fg[p] : 9); ms = 90; G[g] = sym(2, G[g]); fg[n] = lastflag = G[g]; } g++;
    } else F[n] = 0;
    // children: "another one?" and its letter
    int f = F[n], c = 0, prev = 0, lc = n ? fk[k] : 0, le = n ? lc + K[k] : 0; fk[n] = next;
    int f3 = f ? 1 + (f >> 4) : 0;
    for (;; c++) {
      while (lc < le && (int)L[lc] < prev) lc++;       // the link's next letter
      int hint = lc < le ? L[lc] + 1 : 0, c2 = c > 3 ? 3 : c;
      nc = 0; C(o2 << 8 | prev << 2 | c2); C(o3 << 3 | c2 << 1 | (f > 0)); C((o5 * 4 + c2) * 2 + (f > 0)); C(hint << 12 | l1 << 4 | c2 << 1 | x); C(d << 12 | c << 7 | f3 << 1 | x); C((hint > 0) << 16 | (F[k] >> 2) << 8 | f3 << 3 | c2 << 1 | x);
      ms = 100 + (d > 15 ? 15 : d) * 8 + c2 * 2 + x;
      int more = bit(c < K[n], 0); if (!more) break;
      nc = 0; C(l1 << 6 | prev); C(o2 << 6 | prev); C(o4 * 61 + prev); C(o5 * 61 + prev); C(hint << 7 | prev << 1 | x); C(prev << 6 | d);
      int l = enc ? L[next] : 0, a = 1, h = hint - 1, on = hint > 0;
      for (int i = kb - 1; i >= 0; i--) { int e2 = on ? 1 + (h >> i & 1) : 0; ms = 260 + (kb - 1 - i) * 12 + e2 * 4 + x * 2 + (c > 0); a = a * 2 + bit(l >> i & 1, a); if (on && (a & 1) != (h >> i & 1)) on = 0; }
      l = a - (1 << kb); L[next] = l; prev = l + 1; par[next] = n; dep[next] = d + 1;
      // the same word without its first letter: shorter, so already known
      if (n == 0) { lk[next] = 0; ex[next] = 0; } else { int y = k, e1 = x || d == 1; for (;;) { int kid = KID(y, l); if (kid >= 0) { lk[next] = kid; ex[next] = e1; break; } if (y == 0) { lk[next] = 0; ex[next] = 0; break; } y = lk[y]; e1 = 0; } }
      next++;
    }
    K[n] = c;
  }
  part("trie");
  // ---- model words: which of the rarest frequency are in
  int minf = 255; if (enc) for (int i = 1; i <= V; i++) if (F[node(i)] < minf) minf = F[node(i)];
  nc = 1; ctx[0] = 77; ms = 500; minf = sym(8, minf);
  u8 *isin = calloc(size, 1); if (enc) for (int i = 1; i <= V; i++) isin[node(i)] = 1;
  int m = 0; for (int f = 255; f >= minf; f--) for (int n = 0; n < size; n++) if (F[n] == f) {
    int y = f > minf; if (f == minf) { nc = 0; C(dep[n]); C(L[n]); ms = 501; y = bit(isin[n], 1); }
    else if (enc && !isin[n]) { fprintf(stderr, "gap in the model\n"); exit(1); }
    if (y) { if (m < V) { N[m] = n >> 16; N[V + m] = n >> 8; N[2 * V + m] = n; } m++; } }
  part("model");
  // ---- pairs
  reset(); int *ba = calloc(V + 2, 4); int e = 0, t = 0; int *cls = calloc(V + 1, 4);
  for (int i = 1; i <= V; i++) { int n = node(i); cls[i] = (L[n] + 1) << 6 | (L[par[n]] + 1); }
  int n1 = 0;
  for (int i = 0; i <= V; i++) { int li = lg(i) * 4 + (i ? (i << 2 >> (lg(i) - 1)) & 3 : 0); nc = 0; C(li << 8 | n1); ms = 510; BN[i] = sym(8, BN[i]); n1 = BN[i]; ba[i + 1] = ba[i] + BN[i]; }
  part("pairs n");
  for (int i = 0; i <= V; i++) { int pp = 0, p2 = 0, bn = BN[i];
    for (int j = 0; j < bn; j++, e++) { nc = 0; C((pp << 8 | p2)); C(pp << 6 | (bn > 63 ? 63 : bn));
      ms = 520 + (j > 7 ? 7 : j); BP[e] = sym(8, BP[e]); p2 = pp; pp = BP[e]; } }
  part("pairs p");
  reset(); e = 0;
  for (int i = 0; i <= V; i++) { int bn = BN[i], q1 = 0, q2 = 0;
    for (int j = 0; j < bn; j++, e++) { int pq = BP[e] >> 2; int v = BH[e] << 8 | BL[e];
      int nb = lg(v);
      nc = 0; C(pq); C(q1); C(q2); C(cls[q1]);
      int a = 1; for (int k2 = 4; k2 >= 0; k2--) { ms = 540 + (4 - k2) * 8 + (j > 7 ? 7 : j); a = a * 2 + bit(nb >> k2 & 1, a); } nb = a - 32;
      int w = 1; for (int c3 = 0; c3 < nc; c3++) ctx[c3] ^= nb * 0x1234567u; for (int k2 = nb - 2; k2 >= 0; k2--) { ms = 600 + nb * 4 + (nb - 2 - k2 > 3 ? 3 : nb - 2 - k2); w = w * 2 + bit(v >> k2 & 1, w); }
      if (nb == 0) w = 0; BH[e] = w >> 8; BL[e] = w; q2 = q1; q1 = w; } }
  part("pairs id");
  // ---- triples: usually a word the pair's second word is already followed by
  reset(); e = 0;
  for (int i = 0; i <= V; i++) for (int j = 0; j < BN[i]; j++, e++) { int w = BH[e] << 8 | BL[e]; nc = 0; C((BP[e] >> 2) << 5 | lg(i)); C(w); ms = 700; TN[e] = sym(4, TN[e]); }
  part("trip n");
  e = 0; for (int i = 0; i <= V; i++) for (int j = 0; j < BN[i]; j++, e++) { int w = BH[e] << 8 | BL[e], n0 = ba[w + 1] - ba[w]; u32 used = 0; int pp = 0, q1 = 0;
    for (int y = 0; y < TN[e]; y++, t++) {
      nc = 0; C(pp << 3 | y); C(BP[e] >> 2 << 3 | y); C(pp << 8 | (n0 ? BP[ba[w]] : 255)); C(y << 5 | TN[e]); C(lg(i) << 8 | pp); ms = 710 + y; TP[t] = sym(8, TP[t]); int dp = TP[t] >> 2; pp = TP[t];
      int v = TH[t] << 8 | TL[t], hit = 0;
      for (int z = 0; z < n0 && z < 32; z++) { if (used >> z & 1) continue; int id = BH[ba[w] + z] << 8 | BL[ba[w] + z];
        nc = 0; int zz = z > 15 ? 15 : z; C(z << 3 | y); C(id); C(cls[i] << 6 | (cls[id] >> 6)); ms = 730 + zz * 2 + (y > 0);
        if (bit(v == id, 1)) { hit = 1; used |= 1u << z; q1 = id; v = id; break; } }
      if (!hit) { nc = 0; C(dp); C(cls[w]); C(cls[i] | 1 << 14); C(w); C(q1); C(i);
        int nb = lg(v), a = 1; for (int k2 = 4; k2 >= 0; k2--) { ms = 780; a = a * 2 + bit(nb >> k2 & 1, a); } nb = a - 32; int w2 = 1; for (int c3 = 0; c3 < nc; c3++) ctx[c3] ^= nb * 0x1234567u; for (int k2 = nb - 2; k2 >= 0; k2--) { ms = 790 + nb; w2 = w2 * 2 + bit(v >> k2 & 1, w2); } if (nb == 0) w2 = 0; v = w2; q1 = v; }
      TH[t] = v >> 8; TL[t] = v; } }
  part("triples");
}

int main(int ac, char **av) {
  FILE *f = fopen(av[2], "rb"); fseek(f, 0, 2); long n = ftell(f); rewind(f); u8 *a = malloc(n + 8); if (fread(a, 1, n, f) != (size_t)n) return 1; fclose(f);
  init(); for (int i = 0; i < 256; i++) conf[i] = 256 * (2 * i + 1) / (2 * i + 6); 
  b = a; size = rd(b + 4); words = rd(b + 8); A = rd(b + 12); V = rd(b + 16); B = rd(b + 20); T = rd(b + 24);
  if (av[1][0] != 'u') { if (layout() != n) return 2; order(); enc = av[1][0] == 's' ? 2 : 1; code(); for (int i = 0; i < 4; i++) { if (pos == cap) buf = realloc(buf, cap += 64); buf[pos++] = x1 >> 24; x1 <<= 8; }
    printf("%s %ld -> %ld\n", av[2], n, pos + 32 + 2 * A);
    if (ac > 3) { f = fopen(av[3], "wb"); b[3] = '3'; fwrite(b, 1, 32 + 2 * A, f); fwrite(buf, 1, pos, f); fclose(f);
      b[3] = '2'; char nm[999]; snprintf(nm, 999, "%s.ref", av[3]); f = fopen(nm, "wb"); fwrite(b, 1, n, f); fclose(f); } }
  else { cap = n - 32 - 2 * A; buf = a + 32 + 2 * A; b = 0; long sz = layout(); b = calloc(sz, 1); memcpy(b, a, 32 + 2 * A); b[3] = '2'; layout();
    for (int i = 0; i < 4; i++) xx = xx << 8 | (pos < cap ? buf[pos] : 0), pos++;
    code(); f = fopen(av[3], "wb"); fwrite(b, 1, sz, f); fclose(f); }
  return 0;
}
