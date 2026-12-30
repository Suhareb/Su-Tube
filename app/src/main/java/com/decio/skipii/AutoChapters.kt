package com.decio.skipii

import java.util.Locale
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Chapters for a video that has none, worked out on the phone from its captions. The transcript is cut into 20-second
 * blocks; where the words in use change most (a TextTiling-style dip in how alike the two minutes either side are, judged by
 * how deep the dip is, helped by a pause or a "next, let's move on" in the speech) a chapter starts, snapped to the moment the
 * speaker actually starts the new part. Each chapter is named by the phrase and words that are most its own against the other
 * chapters. Nothing leaves the phone and no account or key is needed.
 */
object AutoChapters {
    private const val BLOCK_MS = 20_000L
    private const val SPAN = 6 // blocks either side of an edge: two minutes
    private const val MIN_VIDEO_MS = 4 * 60_000L

    /** Phrases speakers use as they move on (English; other languages simply get no help from them). */
    private val MARKERS = listOf(
        "let's move", "lets move", "moving on", "move on", "next up", "next,", "the next", "now let's", "now lets", "so first", "first of all",
        "to start", "let's start", "let's begin", "let's get started", "in this section", "step number", "number one", "number two", "number three",
        "finally", "last but not least", "in conclusion", "to wrap up", "to sum up", "welcome back", "alright so", "all right so", "okay so", "so now",
        "the first", "the second", "the third", "part two", "part three", "chapter",
    )

    /** Chapters for a video of [durationMs] with these caption [cues]; empty when it is too short or too thin to cut. */
    suspend fun generate(cues: List<CaptionCue>, durationMs: Long, intro: String): List<Chapter> = withContext(Dispatchers.Default) {
        val end = maxOf(durationMs, cues.lastOrNull()?.endMs ?: 0L)
        if (end < MIN_VIDEO_MS) return@withContext emptyList()
        val speech = cues.filter { !it.sound && it.text.isNotBlank() }.sortedBy { it.startMs }
        if (speech.size < 20) return@withContext emptyList()

        // Words per block.
        val blocks = (end / BLOCK_MS + 1).toInt()
        val bags = Array(blocks) { HashMap<String, Int>() }
        val cueWords = speech.map { words(it.text) }
        speech.forEachIndexed { n, cue ->
            val bag = bags[(cue.startMs / BLOCK_MS).toInt().coerceIn(0, blocks - 1)]
            cueWords[n].forEach { bag[it] = (bag[it] ?: 0) + 1 }
        }
        // How many blocks use each word: a word in most blocks says nothing about where the topic is.
        val inBlocks = HashMap<String, Int>()
        bags.forEach { bag -> bag.keys.forEach { inBlocks[it] = (inBlocks[it] ?: 0) + 1 }  }
        fun weight(word: String) = Math.log((blocks + 1.0) / (1 + (inBlocks[word] ?: 0))) + 0.1

        fun sum(from: Int, to: Int): HashMap<String, Double> {
            val m = HashMap<String, Double>()
            for (i in from until to) if (i in 0 until blocks) bags[i].forEach { (w, n) -> m[w] = (m[w] ?: 0.0) + n * weight(w) }
            return m
        }
        fun cosine(a: Map<String, Double>, b: Map<String, Double>): Double {
            var dot = 0.0
            for ((w, x) in a) dot += x * (b[w] ?: 0.0)
            val na = sqrt(a.values.sumOf { it * it })
            val nb = sqrt(b.values.sumOf { it * it })
            return if (na == 0.0 || nb == 0.0) 1.0 else dot / (na * nb)
        }
        // How alike the two minutes before and after each block edge are (low = the topic changed), smoothed a little.
        val raw = DoubleArray(blocks) { 1.0 }
        for (edge in 3 until blocks - 2) {
            val l = sum(maxOf(0, edge - SPAN), edge)
            val r = sum(edge, minOf(blocks, edge + SPAN))
            raw[edge] = cosine(l, r)
        }
        val sim = DoubleArray(blocks) { i -> (raw[maxOf(0, i - 1)] + raw[i] + raw[minOf(blocks - 1, i + 1)]) / 3.0 }

        // Pauses and "moving on" phrases near an edge make it likelier to be a real break.
        fun nearEdgeBonus(edge: Int): Double {
            val t = edge * BLOCK_MS
            var longestGap = 0L
            var marker = false
            for (n in speech.indices) {
                val c = speech[n]
                if (c.startMs < t - 12_000L) continue
                if (c.startMs > t + 25_000L) break
                if (n > 0 && c.startMs <= t + 12_000L) longestGap = maxOf(longestGap, c.startMs - speech[n - 1].endMs)
                if (!marker && c.startMs >= t - 3_000L) {
                    val low = c.text.lowercase()
                    if (MARKERS.any { it in low }) marker = true
                }
            }
            return minOf(longestGap, 4_000L) / 4_000.0 * 0.12 + if (marker) 0.12 else 0.0
        }

        // Every dip, scored by how deep it is (how far the similarity climbs either side) plus the bonus.
        class Dip(val edge: Int, val score: Double)
        val dips = ArrayList<Dip>()
        for (i in SPAN / 2 until blocks - SPAN / 2) {
            if (!(sim[i] <= sim[i - 1] && sim[i] <= sim[i + 1])) continue
            var l = i; while (l > 0 && sim[l - 1] >= sim[l]) l--
            var r = i; while (r < blocks - 1 && sim[r + 1] >= sim[r]) r++
            dips += Dip(i, (sim[l] - sim[i]) + (sim[r] - sim[i]) + nearEdgeBonus(i))
        }
        if (dips.size < 2) return@withContext emptyList()
        val mean = dips.sumOf { it.score } / dips.size
        val deviation = sqrt(dips.sumOf { (it.score - mean) * (it.score - mean) } / dips.size)

        val target = (end / 300_000L).toInt().coerceIn(3, 14)
        val minGap = maxOf(120_000L, end / (target * 2))
        val chosen = ArrayList<Long>()
        for (d in dips.sortedByDescending { it.score }) {
            if (chosen.size >= target - 1) break
            // The first two are taken whatever they score; the rest must stand out from the ordinary dips.
            if (chosen.size >= 2 && d.score < mean + 0.2 * deviation) break
            val at = snap(speech, d.edge * BLOCK_MS)
            if (at < minGap / 2 || at > end - minGap / 2) continue
            if (chosen.all { kotlin.math.abs(it - at) >= minGap }) chosen += at
        }
        if (chosen.size < 2) return@withContext emptyList()
        val starts = (listOf(0L) + chosen.sorted())
        val ranges = starts.mapIndexed { n, from -> from to (starts.getOrNull(n + 1) ?: Long.MAX_VALUE) }

        // Name each chapter by what is most its own against the other chapters: a repeated two-word phrase if it has one, plus keywords.
        val count = ranges.size
        val unigrams = ranges.map { (from, to) ->
            val m = HashMap<String, Int>()
            speech.indices.forEach { n -> if (speech[n].startMs in from until to) cueWords[n].forEach { w -> val k = stem(w); m[k] = (m[k] ?: 0) + 1 } }
            m
        }
        val bigrams = ranges.map { (from, to) ->
            val m = HashMap<String, Int>()
            speech.indices.forEach { n ->
                if (speech[n].startMs in from until to) {
                    val ws = cueWords[n].filter { it.length >= 3 }.map(::stem)
                    for (k in 0 until ws.size - 1) if (ws[k] != ws[k + 1]) { val key = ws[k] + " " + ws[k + 1]; m[key] = (m[key] ?: 0) + 1 }
                }
            }
            m
        }
        fun df(maps: List<Map<String, Int>>) = HashMap<String, Int>().also { out -> maps.forEach { m -> m.keys.forEach { out[it] = (out[it] ?: 0) + 1 } } }
        val uniDf = df(unigrams)
        val biDf = df(bigrams)
        val maxDf = maxOf(1, count / 2)
        fun idf(d: Int) = Math.log((count + 1.0) / d)

        ranges.mapIndexed { n, (from, _) ->
            if (n == 0) return@mapIndexed Chapter(0L, intro)
            val phrase = bigrams[n].entries
                .filter { (k, c) -> c >= 2 && (biDf[k] ?: 1) <= maxDf }
                .maxByOrNull { (k, c) -> c * idf(biDf[k] ?: 1) }?.key
            val phraseWords = phrase?.split(' ').orEmpty().toSet()
            val keywords = unigrams[n].entries
                .filter { (k, _) -> k.length >= 4 && (uniDf[k] ?: 1) <= maxDf && k !in phraseWords }
                .sortedByDescending { (k, c) -> c * idf(uniDf[k] ?: 1) }
                .map { it.key }
                .take(if (phrase != null) 2 else 3)
            val parts = listOfNotNull(phrase?.let(::titled)) + keywords.map(::titled)
            Chapter(from, parts.joinToString(", ").ifBlank { intro })
        }.distinctBy { it.startMs }
    }

    /** The writing system most of [text]'s letters are in: 'A' Arabic, 'L' Latin, 'C' Chinese / Japanese, 'K' Korean, 'Y' Cyrillic, 'O' any other; null with too few letters. */
    fun script(text: String): Char? {
        val counts = HashMap<Char, Int>()
        var total = 0
        for (ch in text) {
            if (!ch.isLetter()) continue
            total++
            val key = when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.ARABIC -> 'A'
                Character.UnicodeScript.LATIN -> 'L'
                Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> 'C'
                Character.UnicodeScript.HANGUL -> 'K'
                Character.UnicodeScript.CYRILLIC -> 'Y'
                else -> 'O'
            }
            counts[key] = (counts[key] ?: 0) + 1
        }
        if (total < 6) return null
        val top = counts.maxByOrNull { it.value } ?: return null
        return if (top.value * 10 >= total * 6) top.key else null
    }

    private fun titled(s: String) = s.split(' ').joinToString(" ") { w -> w.replaceFirstChar { c -> c.titlecase(Locale.getDefault()) } }

    /** A crude singular (models → model) so a word and its plural count as one. */
    private fun stem(w: String): String =
        if (w.length > 4 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("is") && !w.endsWith("us")) w.dropLast(1) else w

    /** Near [t]: the start of the speech that follows the longest pause within ten seconds either way (the speaker starting the new part). */
    private fun snap(speech: List<CaptionCue>, t: Long): Long {
        var best = t
        var bestGap = -1L
        for (n in 1 until speech.size) {
            val c = speech[n]
            if (c.startMs < t - 10_000L) continue
            if (c.startMs > t + 10_000L) break
            val gap = c.startMs - speech[n - 1].endMs
            if (gap > bestGap || (gap == bestGap && kotlin.math.abs(c.startMs - t) < kotlin.math.abs(best - t))) { bestGap = gap; best = c.startMs }
        }
        return best
    }

    private val splitter = Regex("[^\\p{L}']+")

    private fun words(text: String): List<String> {
        val out = ArrayList<String>()
        for (token in text.lowercase().split(splitter)) {
            if (token.isEmpty()) continue
            if (token.any(::isUnspaced)) {
                // Chinese, Japanese and Thai are written without spaces: runs of them become two-character pieces
                // (overlapping), which carry the topic words well enough; anything else in the token stays a word.
                val run = StringBuilder()
                val rest = StringBuilder()
                fun flush() {
                    if (run.length == 1) out += run.toString()
                    for (i in 0 until run.length - 1) out += run.substring(i, i + 2)
                    run.setLength(0)
                }
                for (ch in token) {
                    if (isUnspaced(ch)) { if (rest.isNotEmpty()) { rest.toString().takeIf { it.length >= 3 && it !in STOP }?.let(out::add); rest.setLength(0) }; run.append(ch) }
                    else { flush(); rest.append(ch) }
                }
                flush()
                rest.toString().takeIf { it.length >= 3 && it !in STOP }?.let(out::add)
            } else if (token.length >= 3 && token !in STOP) out += token
        }
        return out
    }

    private fun isUnspaced(ch: Char): Boolean {
        val block = Character.UnicodeBlock.of(ch)
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            block == Character.UnicodeBlock.HIRAGANA || block == Character.UnicodeBlock.KATAKANA || block == Character.UnicodeBlock.THAI
    }

    private val STOP = setOf(
        "the", "and", "that", "this", "with", "for", "you", "your", "are", "was", "were", "have", "has", "had", "not",
        "but", "can", "will", "just", "like", "from", "they", "them", "there", "their", "what", "when", "which", "who",
        "about", "would", "could", "should", "been", "its", "it's", "i'm", "you're", "that's", "don't", "got", "get",
        "going", "know", "really", "yeah", "okay", "right", "then", "than", "into", "out", "all", "one", "some", "very",
        "here", "how", "now", "also", "because", "thing", "things", "gonna", "much", "more", "over", "only", "even",
        "make", "made", "makes", "want", "need", "look", "looks", "looking", "see", "say", "said", "use", "using", "used", "let's", "lets", "well",
        "good", "way", "time", "little", "bit", "kind", "sort", "actually", "basically", "literally", "maybe", "probably", "guys", "today", "video",
        "channel", "subscribe", "comment", "share", "please", "back", "come", "take", "goes", "every", "something", "anything", "everything", "still",
        "again", "first", "second", "next", "last", "two", "three", "other", "many", "those", "these", "after", "before", "where", "while", "each",
        "same", "most", "think", "thought", "doing", "done", "does", "did", "let", "put", "work", "works", "working", "start", "starts", "keep",
        "show", "shows", "tell", "talk", "talking", "mean", "means", "stuff", "lot", "lots", "pretty", "quite", "never", "always", "sure", "else",
        "though", "though", "around", "being", "through", "different", "whole", "another", "enough", "least", "might", "must", "shall", "anyway",
    )
}
