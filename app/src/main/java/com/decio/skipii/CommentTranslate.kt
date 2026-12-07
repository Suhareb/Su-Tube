package com.decio.skipii

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.tasks.Task
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Comments translated into a language you pick (the translate button in the comments header). Done on the phone with
 * the same models the captions use (a language is a one-time download of about 30 MB): each comment's language is
 * guessed from its letters and common words, and a comment already in your language, or too short to tell, is left
 * as written. A translated comment says so and has See original under it.
 */
object CommentTranslation {
    private const val KEY = "comment_translate_to"
    private var prefs: SharedPreferences? = null

    /** The language comments are translated into (an ML Kit code), "" = off. */
    var target by mutableStateOf("")
        private set
    val enabled get() = target.isNotEmpty()

    /** Translations ready, by comment id; an empty text means "leave this one as it is". */
    private val done = mutableStateMapOf<String, String>()
    private val sourceOf = mutableStateMapOf<String, String>()
    /** Comments whose original is shown though a translation exists. */
    private val original = mutableStateMapOf<String, Boolean>()
    private val clients = HashMap<String, Translator>()
    private val gate = Mutex()
    /** Language pairs whose model couldn't be had (offline): not asked again this run. */
    private val failed = HashSet<String>()
    var failedOnce by mutableStateOf(false)
        private set

    /** What to offer: the languages the captions translate into most. */
    val languages = listOf("en", "es", "fr", "de", "pt", "it", "ru", "ar", "hi", "id", "tr", "ja", "ko", "zh", "vi", "nl", "pl")

    fun init(context: Context) {
        // Translation is per video and only on request: nothing is remembered between videos or runs.
        val p = context.getSharedPreferences("appearance", Context.MODE_PRIVATE).also { prefs = it }
        p.edit().remove(KEY).apply()
    }

    /** A new video: translation is off again until the person asks for it. */
    fun reset() { if (target.isNotEmpty() || done.isNotEmpty()) choose("") }

    fun choose(language: String) {
        target = language
        done.clear(); sourceOf.clear(); original.clear(); failed.clear(); failedOnce = false
        if (language.isNotEmpty()) CaptionTranslator.refresh()
    }

    /** The translated text of [comment], or null (not yet, not needed, or the original is being shown). */
    fun textFor(comment: Comment): String? {
        if (!enabled || original[comment.id] == true) return null
        return done[comment.id]?.takeIf { it.isNotEmpty() }
    }

    fun isTranslated(comment: Comment) = enabled && done[comment.id]?.isNotEmpty() == true

    fun languageOf(comment: Comment): String? = sourceOf[comment.id]

    fun showOriginal(comment: Comment, on: Boolean) { original[comment.id] = on }
    fun originalShown(comment: Comment) = original[comment.id] == true

    private fun client(source: String, to: String): Translator =
        clients.getOrPut("$source>$to") {
            Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(to).build())
        }

    /** Translates [comment] if it isn't in [target] already; the result lands in [textFor]. One at a time, so the phone isn't flooded. */
    suspend fun request(comment: Comment) {
        val to = target.ifEmpty { return }
        if (done.containsKey(comment.id)) return
        val guess = LanguageGuess.detect(comment.text)
        val source = guess?.let(CaptionTranslator::code)
        if (source == null || source == to) { done[comment.id] = ""; return }
        val pair = "$source>$to"
        if (pair in failed) return
        gate.withLock {
            if (to != target || done.containsKey(comment.id)) return
            try {
                CaptionTranslator.prepare(source, to)
                val out = client(source, to).translate(comment.text).awaitTask()
                if (to == target) {
                    sourceOf[comment.id] = source
                    done[comment.id] = out.takeIf { it.isNotBlank() && it != comment.text }.orEmpty()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Skipii", "comments: couldn't translate $pair (${e.message})")
                failed += pair
                failedOnce = true
            }
        }
    }
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}

/** A cheap guess at a comment's language: its script, then (for Latin letters) which language's common words it holds. Null when unsure. */
object LanguageGuess {
    private val words = mapOf(
        "en" to "the and is are you this that with for was have not but what they just so very like love good great".split(' '),
        "es" to "el la los las que de y en es un una por con para pero muy como yo esto del se lo mi más".split(' '),
        "fr" to "le la les des est et une un que pas pour dans je vous nous très avec c'est ce qui sur mais".split(' '),
        "de" to "der die das und ist nicht ich ein eine zu mit auf für aber sehr auch von den dem es".split(' '),
        "pt" to "o a os as que de e não uma um para com mas muito você isso é ele ela foi são mais".split(' '),
        "it" to "il lo la gli che di e è non un una per con ma molto sono questo anche del della si".split(' '),
        "id" to "yang dan di ini itu tidak untuk dengan saya aku kamu ada juga banget sangat bisa nya".split(' '),
        "tr" to "ve bir bu çok için ama ben de da ne mi değil güzel ile kadar çok daha".split(' '),
        "nl" to "de het een en is niet ik je dat van met op voor maar zeer ook heel".split(' '),
        "pl" to "i w nie na to jest się z że do jak ale bardzo tak co".split(' '),
    )

    fun detect(text: String): String? {
        val letters = text.filter { it.isLetter() }
        if (letters.length < 8) return null
        var cyr = 0; var arab = 0; var deva = 0; var kana = 0; var han = 0; var hang = 0; var thai = 0; var hebr = 0; var greek = 0
        for (ch in letters) {
            when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.CYRILLIC -> cyr++
                Character.UnicodeScript.ARABIC -> arab++
                Character.UnicodeScript.DEVANAGARI -> deva++
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> kana++
                Character.UnicodeScript.HAN -> han++
                Character.UnicodeScript.HANGUL -> hang++
                Character.UnicodeScript.THAI -> thai++
                Character.UnicodeScript.HEBREW -> hebr++
                Character.UnicodeScript.GREEK -> greek++
                else -> {}
            }
        }
        val n = letters.length
        fun share(x: Int) = x * 10 >= n * 4
        when {
            kana * 10 >= n -> return "ja"
            share(han) -> return "zh"
            share(cyr) -> return "ru"
            share(arab) -> return "ar"
            share(deva) -> return "hi"
            share(hang) -> return "ko"
            share(thai) -> return "th"
            share(hebr) -> return "he"
            share(greek) -> return "el"
        }
        val latin = letters.count { it.code < 0x250 }
        if (latin * 10 < n * 8) return null
        val tokens = text.lowercase().split(Regex("[^\\p{L}']+")).filter { it.isNotEmpty() }
        if (tokens.size < 3) return null
        val scores = words.mapValues { (_, list) -> tokens.count { it in list } }
        val best = scores.maxByOrNull { it.value } ?: return null
        val second = scores.filterKeys { it != best.key }.values.maxOrNull() ?: 0
        // Needs a couple of hits and a clear lead over the next language.
        return if (best.value >= 2 && best.value > second) best.key else null
    }
}

/** The translate button of the comments header: tap for the languages, pick one (or Off). */
@Composable
fun TranslateButton() {
    val c = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val on = CommentTranslation.enabled
    Box {
        Box(
            Modifier.size(32.dp)
                .pressable { open = true }
                .clip(CircleShape)
                .background(if (on) c.primary else c.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Translate, stringResource(R.string.comments_translate),
                tint = if (on) c.onPrimary else c.onSurfaceVariant, modifier = Modifier.size(18.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                stringResource(R.string.comments_translate_into),
                color = c.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.comments_translate_off), fontWeight = if (!on) FontWeight.ExtraBold else FontWeight.Normal) },
                trailingIcon = { if (!on) Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp)) },
                onClick = { CommentTranslation.choose(""); open = false },
            )
            CommentTranslation.languages.forEach { tag ->
                val chosen = CommentTranslation.target == tag
                DropdownMenuItem(
                    text = { Text(CaptionNames.language(tag), fontWeight = if (chosen) FontWeight.ExtraBold else FontWeight.Normal) },
                    trailingIcon = { if (chosen) Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp)) },
                    onClick = { CommentTranslation.choose(tag); open = false },
                )
            }
        }
    }
}

/** Under a translated comment: where it was translated from, and a tap to read it as written (and back). */
@Composable
fun TranslatedNote(comment: Comment) {
    if (!CommentTranslation.isTranslated(comment)) return
    val c = MaterialTheme.colorScheme
    val shown = CommentTranslation.originalShown(comment)
    val from = CommentTranslation.languageOf(comment)?.let { CaptionNames.language(it) }.orEmpty()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Icon(Icons.Rounded.Translate, null, tint = c.onSurfaceVariant, modifier = Modifier.size(12.dp))
        Spacer4()
        Text(
            if (shown) stringResource(R.string.comments_translate_original) else stringResource(R.string.comments_translated_from, from),
            color = c.onSurfaceVariant, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
        )
        Text(
            " · " + stringResource(if (shown) R.string.comments_translate_show else R.string.comments_translate_see_original),
            color = c.primary, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.pressable { CommentTranslation.showOriginal(comment, !shown) },
        )
    }
}

@Composable
private fun Spacer4() = androidx.compose.foundation.layout.Spacer(Modifier.width(4.dp))
