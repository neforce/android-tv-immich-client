package com.immichclient.tv

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/**
 * Microfoonrecht voor spraakzoeken (issue #12). De app neemt zelf nooit geluid op: hij start alleen de spraakinvoer van
 * het systeem (RecognizerIntent). Sommige spraakdiensten (o.a. de Google-app op de Shield) weigeren een aanvraag van een
 * app zonder RECORD_AUDIO, daarom vraagt de app dat recht — pas als iemand op de microfoon drukt, en altijd eerst met
 * uitleg. Geweigerd? Dan kan het later opnieuw: via de microfoonknop of Instellingen → Account → Microfoon; heeft
 * Android de vraag geblokkeerd ("Weigeren en niet meer vragen", of 2× geweigerd), dan opent de knop de app-instellingen
 * van het systeem.
 */
object Microfoon {
    /** uitlegvenster open (getekend in MainActivity, boven alles) */
    var open by mutableStateOf(false)
    /** wat er moet gebeuren zodra het recht er is (spraakinvoer starten); null = alleen het recht regelen */
    var daarna: (() -> Unit)? = null

    fun toegestaan(c: Context) = c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun prefs(c: Context) = c.getSharedPreferences("microfoon", Context.MODE_PRIVATE)
    fun gevraagd(c: Context) = prefs(c).getBoolean("gevraagd", false)
    fun zetGevraagd(c: Context) = prefs(c).edit().putBoolean("gevraagd", true).apply()

    /**
     * Android toont de vraag niet meer (na twee keer weigeren): eerder gevraagd, nu niet toegestaan en geen
     * "rationale" meer. Dan helpt alleen nog de app-pagina in de systeeminstellingen.
     */
    fun geblokkeerd(c: Context): Boolean {
        if (toegestaan(c) || !gevraagd(c)) return false
        val a = activiteit(c) ?: return false
        return !a.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
    }

    /** Microfoonknop: meteen luisteren als het mag, anders eerst de uitleg. */
    fun metRecht(c: Context, start: () -> Unit) {
        if (toegestaan(c)) start() else { daarna = start; open = true }
    }

    /** App-pagina in de systeeminstellingen (Rechten → Microfoon); valt terug op de instellingen zelf. */
    fun openAppInstellingen(c: Context) {
        val app = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.packageName, null))
        for (i in listOf(app, Intent(Settings.ACTION_SETTINGS))) {
            // CLEAR_TASK: anders komt het scherm boven op een oude instellingen-stapel en leidt Terug daar doorheen
            if (runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }.isSuccess) return
        }
        Log.w("Fotos", "microfoon: geen instellingenscherm te openen")
    }

    private fun activiteit(c: Context): Activity? {
        var x: Context? = c
        while (x is ContextWrapper) { if (x is Activity) return x; x = x.baseContext }
        return null
    }
}

/** Uitleg + vraag om het microfoonrecht; ook de plek om het later alsnog toe te staan of in te trekken. */
@Composable
fun MicrofoonScherm(sluit: () -> Unit) {
    Lagen.Open()
    val ctx = LocalContext.current
    val knop = remember { FocusRequester() }
    // opnieuw lezen na de systeemvraag en na terugkomst uit de systeeminstellingen
    var ronde by remember { mutableIntStateOf(0) }
    var geweigerd by remember { mutableStateOf(false) }
    val mag = remember(ronde) { Microfoon.toegestaan(ctx) }
    val geblokkeerd = remember(ronde) { Microfoon.geblokkeerd(ctx) }
    val levensloop = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(levensloop) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) ronde++ }
        levensloop.addObserver(o); onDispose { levensloop.removeObserver(o) }
    }
    fun klaar() { Microfoon.daarna = null; sluit() }
    val vraag = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ja ->
        Microfoon.zetGevraagd(ctx)
        Log.i("Fotos", "microfoon: recht ${if (ja) "toegestaan" else "geweigerd"}")
        ronde++
        if (ja) { val d = Microfoon.daarna; klaar(); d?.invoke() } else geweigerd = true
    }
    BackHandler { klaar() }
    LaunchedEffect(mag, geblokkeerd, geweigerd) { delay(30); runCatching { knop.requestFocus() } }

    Venster(stringResource(R.string.mic_titel), stringResource(if (mag) R.string.mic_stand_aan else R.string.mic_stand_uit)) {
        for (regel in stringArrayResource(R.array.mic_uitleg)) Text("•  $regel", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(18.dp))
        when {
            mag -> Text(stringResource(R.string.mic_intrekken), style = MaterialTheme.typography.bodyMedium, color = Kleur.zacht)
            geblokkeerd -> Text(stringResource(R.string.mic_geblokkeerd), style = MaterialTheme.typography.bodyLarge, color = Color(0xFFFCD34D))
            geweigerd -> Text(stringResource(R.string.mic_geweigerd), style = MaterialTheme.typography.bodyLarge, color = Color(0xFFFCD34D))
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            when {
                mag -> {
                    // toegestaan via de systeeminstellingen en je kwam van de microfoonknop: meteen luisteren
                    Knop(stringResource(R.string.actie_klaar), null, Modifier.width(160.dp).focusRequester(knop)) { val d = Microfoon.daarna; klaar(); d?.invoke() }
                    Knop(stringResource(R.string.mic_app_instellingen), null, Modifier.width(320.dp)) { Microfoon.openAppInstellingen(ctx) }
                }
                geblokkeerd -> {
                    Knop(stringResource(R.string.mic_app_instellingen), null, Modifier.width(320.dp).focusRequester(knop)) { Microfoon.openAppInstellingen(ctx) }
                    Knop(stringResource(R.string.mic_niet_nu), null, Modifier.width(200.dp)) { klaar() }
                }
                else -> {
                    Knop(stringResource(R.string.mic_toestaan), null, Modifier.width(240.dp).focusRequester(knop)) {
                        geweigerd = false; vraag.launch(Manifest.permission.RECORD_AUDIO)
                    }
                    Knop(stringResource(R.string.mic_niet_nu), null, Modifier.width(200.dp)) { klaar() }
                }
            }
        }
    }
}
