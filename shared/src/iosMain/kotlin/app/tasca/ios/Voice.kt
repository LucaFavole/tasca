@file:OptIn(ExperimentalForeignApi::class)

package app.tasca.ios

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.tasca.ui.Message
import app.tasca.ui.VoiceFailure
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.AVFAudio.AVAudioApplication
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDuckOthers
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.AVAudioSessionModeMeasurement
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.inputAvailable
import platform.AVFAudio.setActive
import platform.Foundation.NSLocale
import platform.Foundation.NSURL
import platform.Speech.SFSpeechAudioBufferRecognitionRequest
import platform.Speech.SFSpeechRecognitionTask
import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatus
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Voice entry: Android's RecognizerIntent in Italian, rebuilt on SFSpeechRecognizer with a small listening dialog.
 * It stops by itself after a pause, like Google's dialog, and hands over what it heard.
 */
internal object Voice {
    private const val PAUSE_MS = 1_500L
    private const val NOTHING_SAID_MS = 8_000L
    private val scope = MainScope()
    /** What was heard so far, shown in the dialog; null when not listening. */
    private var heard by mutableStateOf<String?>(null)
    private var finish: ((deliver: Boolean) -> Unit)? = null

    // To verify on a Mac: "3 euro e 50 caffè" opens the keypad with 3,50 € in Caffè. A refused permission, voice
    // started during a call, or recognition failing before a word, opens the empty keypad with a line saying why; the
    // refused one's Settings opens Tasca's page.
    /** Listens, and hands [onHeard] what was said; [onUnavailable] gets the line to show when it can't listen. */
    fun listen(onHeard: (String) -> Unit, onUnavailable: (Message) -> Unit) {
        if (heard != null) return
        val refused = Message(VoiceFailure.REFUSED.message, "Settings", long = true) {
            UIApplication.sharedApplication.openURL(NSURL(string = UIApplicationOpenSettingsURLString), options = emptyMap<Any?, Any>(), completionHandler = null)
        }
        SFSpeechRecognizer.requestAuthorization { status ->
            onMain {
                if (status != SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized) return@onMain onUnavailable(refused)
                AVAudioApplication.requestRecordPermissionWithCompletionHandler { granted ->
                    onMain { if (granted) start(onHeard) { onUnavailable(Message(it.message)) } else onUnavailable(refused) }
                }
            }
        }
    }

    private fun start(onHeard: (String) -> Unit, onUnavailable: (VoiceFailure) -> Unit) {
        val recognizer = SFSpeechRecognizer(locale = NSLocale(localeIdentifier = "it-IT"))
        if (!recognizer.isAvailable()) return onUnavailable(VoiceFailure.UNAVAILABLE)
        val audio = AVAudioSession.sharedInstance()
        val release = { audio.setActive(false, withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, error = null) }
        // Another app holding the microphone, as during a call, refuses the session, leaves no input or an input with no
        // format, and a tap on an input of 0 Hz or no channels raises an exception that closes the app.
        val ready = audio.setCategory(AVAudioSessionCategoryRecord, mode = AVAudioSessionModeMeasurement, options = AVAudioSessionCategoryOptionDuckOthers, error = null) &&
            audio.setActive(true, withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, error = null) && audio.inputAvailable
        val engine = AVAudioEngine()
        val input = if (ready) engine.inputNode else null
        val format = input?.outputFormatForBus(0u)?.takeIf { it.sampleRate > 0.0 && it.channelCount > 0u }
        if (input == null || format == null) {
            release()
            return onUnavailable(VoiceFailure.MICROPHONE_BUSY)
        }
        val request = SFSpeechAudioBufferRecognitionRequest().apply { shouldReportPartialResults = true }
        input.installTapOnBus(0u, bufferSize = 1024u, format = format) { buffer, _ ->
            buffer?.let { request.appendAudioPCMBuffer(it) }
        }
        engine.prepare()
        if (!engine.startAndReturnError(null)) {
            input.removeTapOnBus(0u)
            release()
            return onUnavailable(VoiceFailure.MICROPHONE_BUSY)
        }

        var task: SFSpeechRecognitionTask? = null
        var timer: Job? = null
        val done: (Boolean) -> Unit = { deliver ->
            heard?.let { text ->
                timer?.cancel()
                engine.stop()
                input.removeTapOnBus(0u)
                request.endAudio()
                task?.cancel()
                release()
                heard = null
                finish = null
                if (deliver && text.isNotBlank()) onHeard(text.trim())
            }
        }
        fun stopAfter(ms: Long) {
            timer?.cancel()
            timer = scope.launch {
                delay(ms)
                done(true)
            }
        }
        heard = ""
        finish = done
        stopAfter(NOTHING_SAID_MS)
        task = recognizer.recognitionTaskWithRequest(request) { result, error ->
            onMain {
                if (heard == null) return@onMain
                result?.let { heard = it.bestTranscription.formattedString }
                when {
                    // Failing before a word was heard, as with no network for the recognizer.
                    error != null && heard.isNullOrBlank() -> {
                        done(false)
                        onUnavailable(VoiceFailure.UNAVAILABLE)
                    }
                    error != null || result?.isFinal() == true -> done(true)
                    else -> stopAfter(PAUSE_MS)
                }
            }
        }
    }

    @Composable
    fun Dialog() {
        val text = heard ?: return
        AlertDialog(
            onDismissRequest = { finish?.invoke(false) },
            title = { Text("Listening…") },
            text = { Text(text.ifEmpty { "Es. \"15 euro pranzo\"" }) },
            confirmButton = { TextButton(onClick = { finish?.invoke(true) }) { Text("Done") } },
            dismissButton = { TextButton(onClick = { finish?.invoke(false) }) { Text("Cancel") } },
        )
    }

    private fun onMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue(), block)
}
