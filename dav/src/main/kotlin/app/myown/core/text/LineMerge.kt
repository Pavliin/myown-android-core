package app.myown.core.text

/**
 * Différence et fusion de texte ligne à ligne, pour les notes partagées.
 *
 * Cas visé : la liste de courses éditée par deux personnes en même temps. L'une coche « lait »
 * pendant que l'autre ajoute « pain » : les deux changements touchent des lignes différentes,
 * la fusion est propre. Si les deux modifient la *même* ligne, on garde les deux versions :
 * on ne perd jamais de texte.
 */
object LineMerge {

    sealed class Op {
        data class Equal(val line: String) : Op()
        data class Delete(val line: String) : Op()
        data class Insert(val line: String) : Op()
    }

    data class Result(val text: String, val hadConflict: Boolean)

    fun lines(s: String): List<String> = if (s.isEmpty()) emptyList() else s.split('\n')

    /** Diff LCS classique. Les notes sont courtes : O(n·m) suffit (garde-fou au-delà). */
    fun diff(a: List<String>, b: List<String>): List<Op> {
        // Préfixe et suffixe communs retirés d'abord : le cas courant (petite modification) devient trivial.
        var pre = 0
        while (pre < a.size && pre < b.size && a[pre] == b[pre]) pre++
        var suf = 0
        while (suf < a.size - pre && suf < b.size - pre && a[a.size - 1 - suf] == b[b.size - 1 - suf]) suf++
        val am = a.subList(pre, a.size - suf)
        val bm = b.subList(pre, b.size - suf)
        val mid = if (am.size.toLong() * bm.size > 4_000_000L) {
            am.map { Op.Delete(it) } + bm.map { Op.Insert(it) }
        } else lcs(am, bm)
        return a.take(pre).map { Op.Equal(it) } + mid + a.takeLast(suf).map { Op.Equal(it) }
    }

    private fun lcs(a: List<String>, b: List<String>): List<Op> {
        val n = a.size; val m = b.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
        val out = ArrayList<Op>(n + m)
        var i = 0; var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> { out += Op.Equal(a[i]); i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> { out += Op.Delete(a[i]); i++ }
                else -> { out += Op.Insert(b[j]); j++ }
            }
        }
        while (i < n) out += Op.Delete(a[i++])
        while (j < m) out += Op.Insert(b[j++])
        return out
    }

    /** Indices (dans [new]) des lignes ajoutées ou modifiées depuis [old] : ce qu'on surligne. */
    fun changedLines(old: String, new: String): Set<Int> {
        val out = mutableSetOf<Int>()
        var j = 0
        for (op in diff(lines(old), lines(new))) when (op) {
            is Op.Equal -> j++
            is Op.Insert -> { out += j; j++ }
            is Op.Delete -> {}
        }
        return out
    }

    /** Nombre de lignes retirées (pour dire « 2 éléments retirés » dans la notification). */
    fun removedCount(old: String, new: String) = diff(lines(old), lines(new)).count { it is Op.Delete }

    private data class Hunk(val start: Int, val end: Int, val lines: List<String>, val local: Boolean)

    private fun hunks(base: List<String>, other: List<String>, local: Boolean): List<Hunk> {
        val out = mutableListOf<Hunk>()
        var bi = 0
        var start = -1
        val ins = mutableListOf<String>()
        fun flush() {
            if (start >= 0) { out += Hunk(start, bi, ins.toList(), local); ins.clear(); start = -1 }
        }
        for (op in diff(base, other)) when (op) {
            is Op.Equal -> { flush(); bi++ }
            is Op.Delete -> { if (start < 0) start = bi; bi++ }
            is Op.Insert -> { if (start < 0) start = bi; ins += op.line }
        }
        flush()
        return out
    }

    /** Fusion à trois : [base] = dernière version synchronisée, [local] = mes changements, [remote] = serveur. */
    fun merge(base: String, local: String, remote: String): Result {
        if (local == remote) return Result(local, false)
        if (local == base) return Result(remote, false)
        if (remote == base) return Result(local, false)
        val b = lines(base)
        val all = (hunks(b, lines(local), true) + hunks(b, lines(remote), false)).sortedWith(compareBy({ it.start }, { it.end }))
        val out = mutableListOf<String>()
        var conflict = false
        var pos = 0
        var i = 0
        while (i < all.size) {
            // Grappe de hunks qui se chevauchent (ou insertions au même endroit).
            val cluster = mutableListOf(all[i])
            var cEnd = all[i].end
            var j = i + 1
            while (j < all.size && (all[j].start < cEnd ||
                    (all[j].start == all[j].end && all[j].start == cStartOf(cluster) && cluster.all { it.start == it.end }))) {
                cluster += all[j]; cEnd = maxOf(cEnd, all[j].end); j++
            }
            val cStart = cluster.first().start
            while (pos < cStart) out += b[pos++]
            val sides = cluster.groupBy { it.local }
            if (sides.size == 1) {
                // Un seul côté a touché cette zone.
                var p = cStart
                for (h in cluster) { while (p < h.start) out += b[p++]; out += h.lines; p = h.end }
                while (p < cEnd) out += b[p++]
            } else {
                val l = apply(b, cStart, cEnd, sides.getValue(true))
                val r = apply(b, cStart, cEnd, sides.getValue(false))
                val pureInserts = cluster.all { it.start == it.end }
                when {
                    l == r -> out += l
                    pureInserts -> { out += r; out += l.filter { it !in r } }
                    else -> { conflict = true; out += r; out += l.filter { it !in r } }
                }
            }
            pos = cEnd
            i = j
        }
        while (pos < b.size) out += b[pos++]
        return Result(out.joinToString("\n"), conflict)
    }

    private fun cStartOf(c: List<Hunk>) = c.first().start

    private fun apply(base: List<String>, start: Int, end: Int, hs: List<Hunk>): List<String> {
        val out = mutableListOf<String>()
        var p = start
        for (h in hs.sortedBy { it.start }) { while (p < h.start) out += base[p++]; out += h.lines; p = h.end }
        while (p < end) out += base[p++]
        return out
    }
}
