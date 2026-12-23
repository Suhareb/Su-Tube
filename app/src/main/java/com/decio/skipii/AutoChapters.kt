package com.decio.skipii

import java.util.Locale
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Chapters for a video that has none, worked out on the phone from its captions: the transcript is cut into
 * half-minute blocks, and where the words being used change most (the topic moves on) a new chapter starts.
 * Each chapter is named by the words that set it apart from the rest of the video. Nothing leaves the phone
 * and no account or key is needed.
 */
object AutoChapters {
    private const val BLOCK_MS = 30_000L
    private const val MIN_VIDEO_MS = 4 * 60_000L

    /** Chapters for a video of [durationMs] with these caption [cues]; empty when it is too short or too thin to cut. */
    suspend fun generate(cues: List<CaptionCue>, durationMs: Long, intro: String): List<Chapter> = withContext(Dispatchers.Default) {
        val end = maxOf(durationMs, cues.lastOrNull()?.endMs ?: 0L)
        if (end < MIN_VIDEO_MS) return@withContext emptyList()
        val speech = cues.filter { !it.sound && it.text.isNotBlank() }
        if (speech.size < 20) return@withContext emptyList()

        // Words per block.
        val blocks = (end / BLOCK_MS + 1).toInt()
        val bags = Array(blocks) { HashMap<String, Int>() }
        for (cue in speech) {
            val bag = bags[(cue.startMs / BLOCK_MS).toInt().coerceIn(0, blocks - 1)]
            words(cue.text).forEach { bag[it] = (bag[it] ?: 0) + 1 }
        }
        // How many blocks use each word: a word in most blocks says nothing about where the topic is.
        val inBlocks = HashMap<String, Int>()
        bags.forEach { bag -> bag.keys.forEach { inBlocks[it] = (inBlocks[it] ?: 0) + 1 } }
        fun weight(word: String) = Math.log((blocks + 1.0) / (1 + (inBlocks[word] ?: 0))) + 0.1

        // How alike the minute before and the minute after each block edge are (low = the topic changed).
        val span = 4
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
        val similarity = DoubleArray(blocks) { 1.0 }
        for (edge in span until blocks - span) similarity[edge] = cosine(sum(edge - span, edge), sum(edge, edge + span))

        // The deepest dips, far enough apart, make the chapter starts.
        val target = (end / 240_000L).toInt().coerceIn(3, 12)
        val minGap = maxOf(90_000L, end / (target * 2)) / BLOCK_MS
        val candidates = (span until blocks - span)
            .filter { i -> similarity[i] <= similarity[i - 1] && similarity[i] <= similarity[i + 1] }
            .sortedBy { similarity[it] }
        val starts = sortedSetOf(0)
        for (c in candidates) {
            if (starts.size >= target) break
            if (starts.all { kotlin.math.abs(it - c) >= minGap }) starts.add(c)
        }
        if (starts.size < 3) return@withContext emptyList()

        // Name each chapter by what is most its own.
        val order = starts.toList()
        val used = HashSet<String>()
        order.mapIndexed { n, from ->
            val to = order.getOrNull(n + 1) ?: blocks
            val own = sum(from, to)
            val title = if (n == 0) intro else own.entries
                .filter { (w, _) -> w.length >= 4 }
                .sortedByDescending { it.value }
                .map { it.key }
                .filter { used.add(it) }
                .take(3)
                .joinToString(", ") { it.replaceFirstChar { c -> c.titlecase(Locale.getDefault()) } }
                .ifBlank { intro }
            Chapter(from * BLOCK_MS, title)
        }.distinctBy { it.startMs }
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
    )
}
