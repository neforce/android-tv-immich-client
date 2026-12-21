package com.immichclient.tv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/**
 * Spraakzoeken (issue #12). De app roept zelf de spraakdienst van het systeem aan via [SpeechRecognizer] en toont een
 * eigen luistervenster. Vroeger startte hij het systeemvenster (RECOGNIZE_SPEECH-activity), maar op de NVIDIA SHIELD
 * (Android 11) weigert de Google-spraakdienst die route voor elke aanvrager ("call for recognition service without
 * RECORD_AUDIO permissions"): het venster viel meteen terug op het toetsenbord. Met SpeechRecognizer is deze app zelf
 * de aanvrager, en die heeft het microfoonrecht. De app neemt geen geluid op: dat doet de spraakdienst, die alleen
 * tekst teruggeeft. Weigert ook die route, dan blijft het oude systeemvenster als knop beschikbaar.
 */
object Spraak {
    /** dienst voor SpeechRecognizer aanwezig */
    fun dienst(c: Context) = runCatching { SpeechRecognizer.isRecognitionAvailable(c) }.getOrDefault(false)
    /** systeemvenster (RECOGNIZE_SPEECH-activity) aanwezig */
    fun venster(c: Context) = c.packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isNotEmpty()
    fun beschikbaar(c: Context) = dienst(c) || venster(c)

    fun verzoek(c: Context, prompt: String? = null): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Taal.locale.toLanguageTag())
        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, c.packageName)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        .apply { if (prompt != null) putExtra(RecognizerIntent.EXTRA_PROMPT, prompt) }
}

private enum class Fase { START, LUISTERT, VERWERKT, FOUT }

/**
 * Luistervenster: start de herkenning, toont het geluidsniveau en de tekst tot nu toe. [klaar] = herkende tekst,
 * [typen] = toch het toetsenbord, [systeem] = het oude systeemvenster proberen (null als dat er niet is).
 */
@Composable
fun SpraakScherm(sluit: () -> Unit, typen: () -> Unit, systeem: (() -> Unit)?, klaar: (String) -> Unit) {
    Lagen.Open()
    val ctx = LocalContext.current
    val knop = remember { FocusRequester() }
    var ronde by remember { mutableIntStateOf(0) }
    var fase by remember { mutableStateOf(Fase.START) }
    var fout by remember { mutableIntStateOf(0) }
    var deel by remember { mutableStateOf("") }
    var niveau by remember { mutableFloatStateOf(0f) }
    BackHandler { sluit() }

    DisposableEffect(ronde) {
        fase = Fase.START; deel = ""; niveau = 0f
        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(ctx) }.getOrNull()
        if (sr == null) { fout = SpeechRecognizer.ERROR_CLIENT; fase = Fase.FOUT }
        sr?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { Log.i("Fotos", "spraak: luistert"); fase = Fase.LUISTERT }
            override fun onBeginningOfSpeech() { fase = Fase.LUISTERT }
            override fun onRmsChanged(db: Float) { niveau = ((db + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { fase = Fase.VERWERKT; niveau = 0f }
            override fun onError(code: Int) {
                Log.w("Fotos", "spraak: fout $code")
                fout = code; fase = Fase.FOUT; niveau = 0f
            }
            override fun onResults(r: Bundle?) {
                val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                Log.i("Fotos", "spraak: resultaat ${if (t.isNullOrEmpty()) "leeg" else "${t.length} tekens"}")
                if (t.isNullOrEmpty()) { fout = SpeechRecognizer.ERROR_NO_MATCH; fase = Fase.FOUT } else klaar(t)
            }
            override fun onPartialResults(r: Bundle?) {
                r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { deel = it }
            }
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        runCatching { sr?.startListening(Spraak.verzoek(ctx)) }.onFailure {
            Log.w("Fotos", "spraak: starten mislukt", it); fout = SpeechRecognizer.ERROR_CLIENT; fase = Fase.FOUT
        }
        onDispose { runCatching { sr?.cancel() }; runCatching { sr?.destroy() } }
    }
    // geen enkel teken van de dienst: niet eeuwig blijven wachten
    LaunchedEffect(ronde) {
        delay(8000)
        if (fase == Fase.START) { Log.w("Fotos", "spraak: geen reactie van de dienst"); fout = -1; fase = Fase.FOUT }
    }
    LaunchedEffect(fase) { if (fase == Fase.FOUT || fase == Fase.START) { delay(30); runCatching { knop.requestFocus() } } }

    val tekst = when (fase) {
        Fase.START, Fase.LUISTERT -> stringResource(R.string.spraak_prompt)
        Fase.VERWERKT -> stringResource(R.string.spraak_verwerken)
        Fase.FOUT -> when (fout) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> stringResource(R.string.spraak_niets)
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> stringResource(R.string.spraak_net)
            SpeechRecognizer.ERROR_AUDIO -> stringResource(R.string.spraak_audio)
            else -> stringResource(R.string.spraak_fout, fout)
        }
    }
    // weigert de dienst zelf (rechten, client, geen reactie): het systeemvenster als uitweg aanbieden
    val dienstWeigert = fase == Fase.FOUT && fout !in setOf(
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_AUDIO,
    )
    val schaal by animateFloatAsState(1f + niveau * 0.35f, tween(90), label = "mic")

    Venster(stringResource(R.string.spraak), null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(80.dp).scale(if (fase == Fase.LUISTERT) schaal else 1f)
                    .background(if (fase == Fase.FOUT) Kleur.vlakHoog else Kleur.primair.copy(alpha = if (fase == Fase.LUISTERT) 1f else 0.5f), CircleShape))
                Icon(Icons.Filled.Mic, null, Modifier.size(40.dp), tint = if (fase == Fase.FOUT) Kleur.zacht else Kleur.opPrimair)
            }
            Spacer(Modifier.width(28.dp))
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tekst, style = MaterialTheme.typography.headlineSmall, color = if (fase == Fase.FOUT) Color(0xFFFCD34D) else Kleur.tekst)
                if (deel.isNotEmpty() && fase != Fase.FOUT) Text("“$deel”", style = MaterialTheme.typography.titleLarge, color = Kleur.zacht, maxLines = 2)
            }
        }
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (fase == Fase.FOUT) Knop(stringResource(R.string.spraak_opnieuw), null, Modifier.width(200.dp).focusRequester(knop)) { ronde++ }
            if (dienstWeigert && systeem != null) Knop(stringResource(R.string.spraak_systeem), null, Modifier.width(340.dp)) { systeem() }
            Knop(stringResource(R.string.spraak_typen), null, Modifier.width(200.dp).then(if (fase != Fase.FOUT) Modifier.focusRequester(knop) else Modifier)) { typen() }
        }
    }
}
