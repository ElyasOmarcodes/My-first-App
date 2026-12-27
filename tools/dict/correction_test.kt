import android.content.Context
import nw.WordStore

val psRowsUnused = listOf("ضصثقفغعهخحجچ", "شسیبلاتنمکګ", "ظطزرذدړوږ")
fun confusion(): Map<Char, Set<Char>> = nw.Layouts.confusionMap("ps")
fun confusionOld(): Map<Char, Set<Char>> {
    val m = HashMap<Char, HashSet<Char>>()
    fun add(a: Char, b: Char) { if (a != b) { m.getOrPut(a) { HashSet() }.add(b); m.getOrPut(b) { HashSet() }.add(a) } }
    for ((ri, row) in psRowsUnused.withIndex()) for ((li, c) in row.withIndex()) {
        row.getOrNull(li - 1)?.let { add(c, it) }; row.getOrNull(li + 1)?.let { add(c, it) }
        for (nri in intArrayOf(ri - 1, ri + 1)) { val n = psRowsUnused.getOrNull(nri) ?: continue
            val j = (li.toFloat() * (n.length - 1) / (row.length - 1) + 0.5f).toInt(); n.getOrNull(j)?.let { add(c, it) } }
    }
    // shifted letters (Pashto layout)
    for ((a, b) in listOf('ه' to 'ۀ', 'خ' to 'ځ', 'ح' to 'څ', 'ش' to 'ښ', 'س' to 'ۍ', 'ی' to 'ي', 'ب' to 'پ', 'ت' to 'ټ', 'ن' to 'ڼ', 'ک' to 'ك', 'ګ' to 'گ', 'ط' to 'ې', 'ز' to 'ژ', 'د' to 'ډ', 'ظ' to 'ئ', 'ی' to 'ې', 'ی' to 'ى')) add(a, b)
    return m
}
fun target(s: WordStore, word: String, cands: List<WordStore.Cand>, conf: Map<Char, Set<Char>>): WordStore.Cand? {
    if (s.contains(word) || s.isLearnedVisible(word) || s.isRevoked(word)) return null
    val rd = HashMap<String, WordStore.Reading>()
    for (c in cands) if (c.word !in rd) rd[c.word] = s.replaceReading(word, c.word, conf)
    fun lk(c: WordStore.Cand) = c.freq - (rd.getValue(c.word).cost * 70f).toInt()
    fun el(c: WordStore.Cand): Boolean { val r = rd.getValue(c.word); if (!c.static || !r.withinLimits || c.word.equals(word, true)) return false; return r.completion == 0 || (word.length >= 4 && c.word.length >= 6) }
    val t = cands.filter { el(it) }.maxByOrNull { lk(it) } ?: return null
    val r = cands.filter { it.word != t.word }.maxByOrNull { lk(it) }
    val tr = rd.getValue(t.word)
    val need = if (tr.cost - tr.completion * 2.0f > 0.001f) 28 else 92
    if (lk(t) - 40 < need) return null
    if (r != null && lk(t) - lk(r) < need) return null
    return t
}
fun main(args: Array<String>) {
    val s = WordStore(Context(), System.getProperty("lang", "ps")); s.preload()
    val kept = s.learnedWords().map { it.first }.toSet()
    if (args.size > 1) {
        for (w in java.io.File(args[1]).readLines(Charsets.UTF_8).filter { it.isNotBlank() }) {
            val c = s.suggestSmart(w, 12, true, confusion()); println("$w -> ${target(s, w, c, confusion())?.word ?: "—"}  [known=${s.contains(w)} learned=${s.isLearnedVisible(w)} cands=${c.joinToString(",") { it.word }}]")
        }
    }
    val all = java.io.File(args[0]).readLines(Charsets.UTF_8).mapNotNull { it.split('\t').firstOrNull()?.takeIf { w -> w.isNotBlank() } }
    val removed = all.filter { it !in kept }
    println("learned before ${all.size}, kept ${kept.size}, purged ${removed.size}")
    println("PURGED: " + removed.joinToString(" "))
    val conf = confusion()
    var fixed = 0
    val lines = ArrayList<String>()
    for (w in removed) {
        val c = s.suggestSmart(w, 12, true, conf)
        val t = target(s, w, c, conf)
        if (t != null) fixed++
        lines.add("$w -> ${t?.word ?: "—"}")
    }
    println("auto-corrected $fixed of ${removed.size} purged words:")
    println(lines.joinToString("   "))
    System.exit(0)
}
