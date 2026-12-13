package cn.stb.feature.vocab

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/**
 * 朗读单词：直接用系统 TTS，不内置音频、不联网。
 *
 * 设备没有装英文语音引擎时 [available] 为 false，界面会把喇叭按钮藏起来，
 * 而不是点下去没反应。
 */
class VocabTts(context: Context) {

    private lateinit var engine: TextToSpeech

    var available by mutableStateOf(false)
        private set

    init {
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = runCatching { engine.setLanguage(Locale.US) }
                    .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                available = result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    fun speak(word: String) {
        if (!available || word.isBlank()) return
        runCatching { engine.speak(word, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID) }
    }

    fun shutdown() {
        runCatching { engine.shutdown() }
        available = false
    }

    private companion object {
        const val UTTERANCE_ID = "stb-vocab"
    }
}

@Composable
fun rememberVocabTts(): VocabTts {
    val context = LocalContext.current
    val tts = remember { VocabTts(context) }
    DisposableEffect(tts) {
        onDispose { tts.shutdown() }
    }
    return tts
}
