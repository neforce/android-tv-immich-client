package com.immichclient.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Pagina's met resultaten (zoeken, plaats): laadt de volgende pagina als je bij het einde komt. */
class Resultaten(private val scope: CoroutineScope) {
    var assets by mutableStateOf<List<Asset>>(emptyList())
    var bezig by mutableStateOf(false)
    var fout by mutableStateOf<String?>(null)
    var gezocht by mutableStateOf(false)
    private var volgende: Int? = null
    private var laad: (suspend (Int) -> Pagina)? = null
    private var job: Job? = null
    val raster = RasterStaat()

    fun start(l: suspend (Int) -> Pagina) {
        job?.cancel()
        laad = l; assets = emptyList(); volgende = 1; fout = null; gezocht = true; bezig = false
        scope.launch { raster.lijst.scrollToItem(0) }
        meer()
    }

    /** Terug naar de beginstand (suggesties). */
    fun wis() {
        job?.cancel()
        laad = null; assets = emptyList(); volgende = null; fout = null; gezocht = false; bezig = false
    }

    fun meer() {
        val p = volgende ?: return
        val l = laad ?: return
        if (bezig) return
        bezig = true
        job = scope.launch {
            val uit = runCatching { l(p) }
            if (laad !== l) return@launch  // intussen een nieuwe zoekopdracht of gewist (ook: geannuleerd)
            uit.onSuccess { r -> assets = assets + r.assets.filter { a -> assets.none { it.id == a.id } }; volgende = r.volgende }
                .onFailure { fout = it.message; volgende = null; Log.w("Fotos", "zoeken", it) }
            bezig = false
        }
    }
}

private const val TOP_PERSONEN = 10

enum class ZoekModus(@StringRes val label: Int) { SLIM(R.string.modus_slim), TEKST(R.string.modus_tekst), NAAM(R.string.modus_naam) }
enum class ZoekType(@StringRes val label: Int, val video: Boolean?) { ALLES(R.string.type_alles, null), FOTO(R.string.type_fotos, false), VIDEO(R.string.type_videos, true) }
enum class ZoekVolgorde(@StringRes val label: Int) { RELEVANTIE(R.string.volg_relevantie), NIEUW(R.string.volg_nieuw), OUD(R.string.volg_oud) }

class ZoekStaat(scope: CoroutineScope) {
    var tekst by mutableStateOf("")
    var modus by mutableStateOf(ZoekModus.SLIM)
    var type by mutableStateOf(ZoekType.ALLES)
    var volgorde by mutableStateOf(ZoekVolgorde.RELEVANTIE)
    val res = Resultaten(scope)
    /** na een nieuwe zoekopdracht het eerste resultaat focus geven */
    var focusOpResultaat = false
    var personen by mutableStateOf<List<Persoon>>(emptyList())

    init {
        scope.launch { runCatching { Immich.personen() }.onSuccess { personen = it } }
        scope.launch { Immich.warmZoeken() }
    }

    /** Zoekopdracht zonder tekst, alleen het type (alle video's / alle foto's, op datum). */
    val alleenType get() = tekst.isBlank() && type != ZoekType.ALLES

    fun zoek(c: Context) {
        val t = tekst.trim()
        val ty = type
        if (t.isEmpty()) {
            // geen tekst: met Foto's/Video's gekozen = alles van dat type op datum, anders niets te zoeken
            if (ty.video == null) { if (res.gezocht) res.wis(); return }
            if (volgorde == ZoekVolgorde.RELEVANTIE) volgorde = ZoekVolgorde.NIEUW
            focusOpResultaat = true
            res.start { p -> Immich.zoekTekst(null, "", p, ty.video) }
            return
        }
        Recent.voegToe(c, t)
        focusOpResultaat = true
        val m = modus
        res.start { p ->
            when (m) {
                ZoekModus.SLIM -> Immich.zoekSlim(t, p, ty.video)
                ZoekModus.TEKST -> Immich.zoekTekst(t, "ocr", p, ty.video)
                ZoekModus.NAAM -> Immich.zoekTekst(t, "originalFileName", p, ty.video)
            }
        }
    }
}

object Recent {
    private const val MAX = 10
    fun lijst(c: Context): List<String> =
        c.getSharedPreferences("zoeken", Context.MODE_PRIVATE).getString("recent", "").orEmpty().split('\n').filter { it.isNotBlank() }
    fun voegToe(c: Context, t: String) {
        val l = (listOf(t) + lijst(c).filter { !it.equals(t, true) }).take(MAX)
        c.getSharedPreferences("zoeken", Context.MODE_PRIVATE).edit().putString("recent", l.joinToString("\n")).apply()
    }
}

@Composable
fun ZoekScherm(staat: ZoekStaat, nav: Nav) {
    val ctx = LocalContext.current
    var invoer by remember { mutableStateOf(false) }
    val veld = remember { FocusRequester() }
    val micKnop = remember { FocusRequester() }
    // microfoon-uitleg dicht: focus terug op de microfoonknop (anders pakt de inhoud het eerste element = het zoekveld)
    var micWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Microfoon.open) {
        if (micWasOpen && !Microfoon.open) { kotlinx.coroutines.delay(50); runCatching { micKnop.requestFocus() } }
        micWasOpen = Microfoon.open
    }
    // oude route: het spraakvenster van het systeem (alleen nog als uitweg vanuit het eigen luistervenster)
    val spraak = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == Activity.RESULT_OK && !t.isNullOrBlank()) { staat.tekst = t; staat.zoek(ctx) }
    }
    val spraakPrompt = stringResource(R.string.spraak_prompt)
    val kanSpraak = remember { Spraak.beschikbaar(ctx) }
    var luistert by remember { mutableStateOf(false) }
    fun systeemSpraak() = runCatching { spraak.launch(Spraak.verzoek(ctx, spraakPrompt)) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val breedte = breedteVoor(maxWidth.value)
        val gesorteerd = remember(staat.res.assets, staat.volgorde) {
            when (staat.volgorde) {
                ZoekVolgorde.RELEVANTIE -> staat.res.assets
                ZoekVolgorde.NIEUW -> staat.res.assets.sortedByDescending { it.datum }
                ZoekVolgorde.OUD -> staat.res.assets.sortedBy { it.datum }
            }
        }
        val rijHoogte = Instellingen.rijMaat.hoogte
        val rijen = remember(gesorteerd, breedte, rijHoogte) { rijenVoor(gesorteerd, breedte, perDag = staat.volgorde != ZoekVolgorde.RELEVANTIE, hoogte = rijHoogte) }
        val bron = remember(gesorteerd) { LijstBron(gesorteerd) }
        LaunchedEffect(rijen) {
            if (staat.focusOpResultaat && gesorteerd.isNotEmpty()) { staat.focusOpResultaat = false; staat.res.raster.focusDoel = gesorteerd.first().id }
        }
        // volgende pagina als het einde in zicht komt
        LaunchedEffect(rijen) {
            snapshotFlow { staat.res.raster.lijst.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 3 } }
                .distinctUntilChanged().collect { if (it && rijen.isNotEmpty()) staat.res.meer() }
        }
        FotoRaster(
            rijen = rijen, staat = staat.res.raster, bovenAantal = 1,
            onKlik = { a -> nav.bekijk(bron, gesorteerd.indexOf(a), if (staat.alleenType) ctx.getString(staat.type.label) else ctx.getString(R.string.zoeken_titel, staat.tekst), false, staat.res.raster) },
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "boven") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    SchermKop(stringResource(R.string.zoeken), null)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(
                            onClick = { invoer = true },
                            modifier = Modifier.weight(1f).height(56.dp).focusRequester(veld),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(28.dp)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                            colors = ClickableSurfaceDefaults.colors(containerColor = Kleur.vlakHoog, focusedContainerColor = Color(0xFF34343A)),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, Kleur.primair), shape = RoundedCornerShape(28.dp)),
                            ),
                        ) {
                            Row(Modifier.fillMaxSize().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Search, null, tint = Kleur.zacht)
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    staat.tekst.ifEmpty { stringResource(R.string.zoek_hint) },
                                    style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                                    color = if (staat.tekst.isEmpty()) Kleur.zacht else Kleur.tekst,
                                )
                            }
                        }
                        if (kanSpraak) Surface(
                            // eerst het microfoonrecht (met uitleg); sommige spraakdiensten weigeren anders (issue #12)
                            onClick = {
                                Microfoon.metRecht(ctx) {
                                    if (Spraak.dienst(ctx)) luistert = true else systeemSpraak()
                                }
                            },
                            modifier = Modifier.size(56.dp).focusRequester(micKnop),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(28.dp)),
                            colors = ClickableSurfaceDefaults.colors(containerColor = Kleur.vlakHoog, focusedContainerColor = Kleur.primair, focusedContentColor = Kleur.opPrimair),
                        ) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Mic, stringResource(R.string.spraak)) } }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (m in ZoekModus.entries) Keuze(selected = staat.modus == m, onClick = { staat.modus = m; staat.zoek(ctx) }, tekst = stringResource(m.label))
                        Spacer(Modifier.width(18.dp))
                        for (t in ZoekType.entries) Keuze(selected = staat.type == t, onClick = { staat.type = t; staat.zoek(ctx) }, tekst = stringResource(t.label))
                    }
                    if (staat.res.assets.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (v in ZoekVolgorde.entries) Keuze(selected = staat.volgorde == v, onClick = { staat.volgorde = v }, tekst = stringResource(v.label))
                    }
                    when {
                        staat.res.bezig && staat.res.assets.isEmpty() -> Text(stringResource(R.string.zoeken_bezig), style = MaterialTheme.typography.bodyLarge, color = Kleur.zacht)
                        staat.res.fout != null && staat.res.assets.isEmpty() -> Text(stringResource(R.string.zoeken_mislukt, staat.res.fout.orEmpty()), color = Kleur.zacht)
                        staat.res.gezocht && staat.res.assets.isEmpty() -> Text(stringResource(R.string.niets_gevonden), style = MaterialTheme.typography.bodyLarge, color = Kleur.zacht)
                        staat.res.gezocht -> Text(pluralStringResource(R.plurals.resultaten, gesorteerd.size, Taal.getal(gesorteerd.size) + if (staat.res.bezig) "+" else ""), style = MaterialTheme.typography.bodySmall)
                        else -> Suggesties(staat, nav) { staat.tekst = it; staat.zoek(ctx) }
                    }
                }
            }
        }
        LijstBalk(staat.res.raster, rijen, gesorteerd.size, staat.res.bezig, Modifier.align(Alignment.CenterEnd))
    }
    LaunchedEffect(Unit) { delay(30); if (!staat.res.gezocht) runCatching { veld.requestFocus() } }
    // laag dicht: focus terug op het zoekveld (anders springt Android naar de lade); resultaten nemen hem daarna over
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(invoer) { if (wasOpen && !invoer) { delay(16); runCatching { veld.requestFocus() } }; wasOpen = invoer }
    if (invoer) TekstInvoer(stringResource(R.string.zoeken), staat.tekst, sluit = { invoer = false }) { staat.tekst = it; invoer = false; staat.zoek(ctx) }
    // luistervenster dicht zonder resultaat: focus terug op de microfoon
    var micTerug by remember { mutableStateOf(false) }
    LaunchedEffect(luistert) { if (!luistert && micTerug) { micTerug = false; delay(30); runCatching { micKnop.requestFocus() } } }
    if (luistert) SpraakScherm(
        sluit = { micTerug = true; luistert = false },
        typen = { luistert = false; invoer = true },
        systeem = if (Spraak.venster(ctx)) ({ luistert = false; systeemSpraak() }) else null,
    ) { t -> luistert = false; staat.tekst = t; staat.zoek(ctx) }
}

@Composable
private fun Suggesties(staat: ZoekStaat, nav: Nav, zoek: (String) -> Unit) {
    val ctx = LocalContext.current
    val recent = remember { Recent.lijst(ctx) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 10.dp)) {
        if (recent.isNotEmpty()) {
            Text(stringResource(R.string.recent_gezocht), style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(recent) { t ->
                    Keuze(selected = false, onClick = { zoek(t) }, leadingIcon = { Icon(Icons.Filled.History, null, Modifier.width(18.dp)) }, tekst = t)
                }
            }
        }
        Text(stringResource(R.string.probeer), style = MaterialTheme.typography.titleMedium)
        val suggesties = stringArrayResource(R.array.suggesties).toList()
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(suggesties) { t ->
                Keuze(selected = false, onClick = { zoek(t) }, tekst = t)
            }
        }
        if (staat.personen.isNotEmpty()) {
            Text(stringResource(R.string.personen), style = MaterialTheme.typography.titleMedium)
            val persoon = stringResource(R.string.persoon)
            // de tien die het vaakst voorkomen (volgorde van Immich: favorieten, dan het aantal foto's) + "Alle personen"
            // (raster met gezichten, zoeken en sorteren); vroeger 30 chips in één rij = veel scrollen
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(staat.personen.take(TOP_PERSONEN), key = { it.id }) { p ->
                    Keuze(
                        selected = false,
                        onClick = { nav.open(Scherm.Tijdlijn(p.naam, persoon, Filter(persoonId = p.id), true, false, nav.scope)) },
                        leadingIcon = { Gezicht(p, 26.dp) }, tekst = p.naam,
                    )
                }
                if (staat.personen.size > TOP_PERSONEN) item(key = "alle") {
                    Keuze(
                        selected = false, onClick = { nav.open(Scherm.Personen(staat.personen)) },
                        leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.width(18.dp)) },
                        tekst = stringResource(R.string.alle_personen, staat.personen.size),
                    )
                }
            }
        }
    }
}

/**
 * Eigen schermtoetsenbord: het standaard-invoerpaneel van Google TV is de telefoon-brug ("gebruik het toetsenbord op je
 * mobiele apparaat"), niet iets wat je met de afstandsbediening bedient. Gewoon alleen a-z en cijfers (slim zoeken en de
 * albumfilter zijn ongevoelig voor accenten); een fysiek toetsenbord typt gewoon mee, met accenten.
 * [volledig] = ook hoofdletters en alle leestekens (serveradres, e-mail, wachtwoord, API-sleutel bij het inloggen op de tv);
 * [verborgen] = toont stipjes, met een toets om de tekst even te tonen.
 * [live] krijgt elke wijziging (albums filteren tijdens het typen).
 */
@Composable
fun TekstInvoer(
    titel: String, begin: String, live: ((String) -> Unit)? = null, actie: String = stringResource(R.string.actie_zoeken),
    volledig: Boolean = false, verborgen: Boolean = false, icoon: ImageVector = Icons.Filled.Search, hint: String? = null,
    sluit: () -> Unit, klaar: (String) -> Unit,
) {
    // systeemtoetsenbord (issue #13): niet bij het inloggen (volledig), daar blijft het eigen toetsenbord
    if (!volledig && Instellingen.toetsenbord == Toetsenbord.SYSTEEM) {
        SysteemInvoer(titel, begin, live, actie, icoon, sluit, klaar); return
    }
    var tekst by remember { mutableStateOf(begin) }
    val eerste = remember { FocusRequester() }
    var heeftFocus by remember { mutableStateOf(false) }
    var hoofd by remember { mutableStateOf(false) }   // hoofdletters (volledig)
    var tekens by remember { mutableStateOf(false) }  // leestekenlaag (volledig)
    var toon by remember { mutableStateOf(false) }    // verborgen tekst even tonen
    fun zet(t: String) { tekst = t; live?.invoke(t) }
    BackHandler { sluit() }
    val qwerty = Instellingen.toetsenbord == Toetsenbord.QWERTY
    val rijen = when {
        !volledig && qwerty -> listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
        !volledig -> listOf("abcdefghij", "klmnopqrst", "uvwxyz", "1234567890")
        tekens -> listOf("1234567890", "!#$%&*()+=", "-_[]{}<>\\|", ";'\",?^`~:/")
        qwerty && hoofd -> listOf("1234567890", "QWERTYUIOP", "ASDFGHJKL@", "ZXCVBNM.:/")
        qwerty -> listOf("1234567890", "qwertyuiop", "asdfghjkl@", "zxcvbnm.:/")
        hoofd -> listOf("ABCDEFGHIJ", "KLMNOPQRST", "UVWXYZ.:/@", "1234567890")
        else -> listOf("abcdefghij", "klmnopqrst", "uvwxyz.:/@", "1234567890")
    }
    // eerste focus op de eerste letter (bij QWERTY staan de cijfers bovenaan)
    val focusRij = if (qwerty && !tekens) 1 else 0
    Box(
        // volledig (inloggen): dekkend, anders schemert het formulier door de titel heen
        Modifier.fillMaxSize().background(if (volledig) Kleur.achtergrond else Color(0xF00A0A0A)).onFocusChanged { heeftFocus = it.hasFocus }.focusVangen().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val n = e.nativeKeyEvent
            when {
                n.keyCode == android.view.KeyEvent.KEYCODE_DEL -> { zet(tekst.dropLast(1)); true }
                n.keyCode == android.view.KeyEvent.KEYCODE_SEARCH -> { klaar(tekst); true }
                // Enter op een echt toetsenbord = klaar (de OK van een afstandsbediening blijft de gefocuste schermtoets)
                n.keyCode in setOf(android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) &&
                    n.device?.keyboardType == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC -> { klaar(tekst); true }
                // alleen afdrukbare tekens (geen tab/newline van een toetsenbord)
                n.unicodeChar >= 0x20 && n.unicodeChar != 0x7f && n.keyCode !in setOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) -> {
                    zet(tekst + n.unicodeChar.toChar()); true
                }
                else -> false
            }
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.padding(top = if (hint != null) 36.dp else 56.dp).width(700.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(titel, style = MaterialTheme.typography.headlineSmall)
            Row(
                Modifier.fillMaxWidth().height(56.dp).background(Kleur.vlakHoog, RoundedCornerShape(28.dp))
                    .border(2.dp, Kleur.primair, RoundedCornerShape(28.dp)).padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icoon, null, tint = Kleur.zacht)
                Spacer(Modifier.width(14.dp))
                // lange tekst (serveradres, sleutel): het eind blijft zichtbaar, waar je typt
                val zichtbaar = if (verborgen && !toon) "•".repeat(tekst.length) else tekst
                Text(if (zichtbaar.length > 44) "…" + zichtbaar.takeLast(43) else zichtbaar, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                Box(Modifier.width(2.dp).height(26.dp).background(Kleur.primair))
            }
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Kleur.zacht, maxLines = 1) }
            Spacer(Modifier.height(6.dp))
            rijen.forEachIndexed { ri, rij ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rij.forEachIndexed { ci, c ->
                        Toets(c.toString(), Modifier.weight(1f).then(if (ri == focusRij && ci == 0) Modifier.focusRequester(eerste) else Modifier)) { zet(tekst + c) }
                    }
                    // laatste rij aanvullen tot 10, zodat alles netjes onder elkaar staat
                    repeat(10 - rij.length) { Spacer(Modifier.weight(1f)) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (volledig) {
                    Toets(if (hoofd && !tekens) "abc" else "ABC", Modifier.weight(1.3f)) { hoofd = !(hoofd && !tekens); tekens = false }
                    Toets(if (tekens) "abc" else "#+=", Modifier.weight(1.3f)) { tekens = !tekens }
                    Toets(stringResource(R.string.toets_spatie), Modifier.weight(1.6f)) { zet("$tekst ") }
                } else {
                    Toets(stringResource(R.string.toets_spatie), Modifier.weight(3f)) { zet("$tekst ") }
                }
                Toets("⌫", Modifier.weight(1f)) { zet(tekst.dropLast(1)) }
                Toets(stringResource(R.string.toets_wissen), Modifier.weight(if (volledig) 1.4f else 2f)) { zet("") }
                if (verborgen) Toets(stringResource(if (toon) R.string.toets_verberg else R.string.toets_toon), Modifier.weight(1.4f)) { toon = !toon }
                Toets(actie, Modifier.weight(if (volledig) 2.6f else 4f), hoofd = true) { klaar(tekst) }
            }
        }
    }
    // Focus naar de eerste toets. Eén poging na 40 ms was op sommige boxen te vroeg (laag nog niet geplaatst): dan
    // bleef de focus op het scherm erachter en scrolden de pijltjes daar. Daarom herhalen tot de laag echt focus heeft.
    LaunchedEffect(Unit) {
        repeat(40) {
            delay(if (it == 0) 40L else 25L)
            if (heeftFocus) return@LaunchedEffect
            runCatching { eerste.requestFocus() }
        }
    }
}

/**
 * Invoer met het toetsenbord van de tv zelf (Gboard e.d.): QWERTY, accenten, cursor. Het tekstveld krijgt meteen focus,
 * dan opent Android het toetsenbord; de zoek-/klaartoets daarvan of de knop eronder = klaar, Terug sluit.
 */
@Composable
private fun SysteemInvoer(
    titel: String, begin: String, live: ((String) -> Unit)?, actie: String, icoon: ImageVector, sluit: () -> Unit, klaar: (String) -> Unit,
) {
    var waarde by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(begin, androidx.compose.ui.text.TextRange(begin.length))) }
    val veld = remember { FocusRequester() }
    var heeftFocus by remember { mutableStateOf(false) }
    val toetsenbord = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    BackHandler { sluit() }
    Box(
        Modifier.fillMaxSize().background(Color(0xF00A0A0A)).onFocusChanged { heeftFocus = it.hasFocus }.focusVangen(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.padding(top = 56.dp).width(700.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(titel, style = MaterialTheme.typography.headlineSmall)
            var veldFocus by remember { mutableStateOf(false) }
            androidx.compose.foundation.text.BasicTextField(
                value = waarde,
                onValueChange = { v -> val oud = waarde.text; waarde = v; if (v.text != oud) live?.invoke(v.text) },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.copy(color = Kleur.tekst),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Kleur.primair),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = if (live == null) androidx.compose.ui.text.input.ImeAction.Search else androidx.compose.ui.text.input.ImeAction.Done,
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onAny = { toetsenbord?.hide(); klaar(waarde.text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(veld).onFocusChanged { veldFocus = it.isFocused }
                    // na Terug is het toetsenbord dicht: OK op het veld opent het weer
                    .onPreviewKeyEvent { e ->
                        val n = e.nativeKeyEvent
                        if (n.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || (n.keyCode == android.view.KeyEvent.KEYCODE_ENTER && n.device?.keyboardType != android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC)) {
                            if (e.type == KeyEventType.KeyUp) toetsenbord?.show()
                            true
                        } else false
                    },
                decorationBox = { binnen ->
                    Row(
                        Modifier.fillMaxWidth().height(56.dp).background(Kleur.vlakHoog, RoundedCornerShape(28.dp))
                            .border(2.dp, if (veldFocus) Kleur.primair else Kleur.vlak, RoundedCornerShape(28.dp)).padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(icoon, null, tint = Kleur.zacht)
                        Spacer(Modifier.width(14.dp))
                        Box(Modifier.weight(1f)) { binnen() }
                    }
                },
            )
            Text(stringResource(R.string.tb_systeem_hint), style = MaterialTheme.typography.bodySmall, color = Kleur.zacht)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Toets(stringResource(R.string.toets_wissen), Modifier.width(160.dp)) { waarde = androidx.compose.ui.text.input.TextFieldValue(""); live?.invoke("") }
                Toets(actie, Modifier.width(240.dp), hoofd = true) { klaar(waarde.text) }
            }
        }
    }
    LaunchedEffect(Unit) {
        repeat(40) {
            delay(if (it == 0) 40L else 25L)
            if (heeftFocus) { toetsenbord?.show(); return@LaunchedEffect }
            runCatching { veld.requestFocus() }
        }
    }
}

@Composable
private fun Toets(label: String, modifier: Modifier, hoofd: Boolean = false, onKlik: () -> Unit) {
    // tekstkleur zelf zetten: de kleur uit de typografie wint anders van de contentkleur (lichte tekst op lichtblauw)
    var focus by remember { mutableStateOf(false) }
    Surface(
        onClick = onKlik, modifier = modifier.height(52.dp).onFocusChanged { focus = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (hoofd) Kleur.primair.copy(alpha = 0.25f) else Kleur.vlak, contentColor = Kleur.tekst,
            focusedContainerColor = Kleur.primair, focusedContentColor = Kleur.opPrimair,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // Overpass heeft geen backtick: die met het systeemlettertype
            val stijl = MaterialTheme.typography.titleMedium.let { if (label == "`") it.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Default) else it }
            Text(label, style = stijl, color = if (focus) Kleur.opPrimair else Kleur.tekst)
        }
    }
}

/** Platte lijst met pagina's (bijv. alle foto's uit één plaats), per dag met jaartal. */
@Composable
fun LijstScherm(scherm: Scherm.Lijst, nav: Nav) {
    val res = scherm.res
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val breedte = breedteVoor(maxWidth.value)
        val rijHoogte = Instellingen.rijMaat.hoogte
        val rijen = remember(res.assets, breedte, rijHoogte) { rijenVoor(res.assets, breedte, perDag = scherm.perDag, hoogte = rijHoogte) }
        val bron = remember(res.assets) { LijstBron(res.assets) }
        LaunchedEffect(rijen) {
            snapshotFlow { res.raster.lijst.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 3 } }
                .distinctUntilChanged().collect { if (it && rijen.isNotEmpty()) res.meer() }
        }
        LaunchedEffect(rijen.isNotEmpty()) {
            if (rijen.isNotEmpty() && res.raster.laatsteFocus == null) res.raster.focusDoel = res.assets.firstOrNull()?.id
        }
        FotoRaster(
            rijen = rijen, staat = res.raster, bovenAantal = 1,
            onKlik = { a -> nav.bekijk(bron, res.assets.indexOf(a), scherm.titel, false, res.raster) },
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "boven") {
                SchermKop(scherm.titel, listOfNotNull(scherm.sub, if (res.assets.isNotEmpty()) pluralStringResource(R.plurals.items, res.assets.size, res.assets.size) + (if (res.bezig) "+" else "") else null).joinToString("  ·  "))
                if (res.fout != null && res.assets.isEmpty()) Text(stringResource(R.string.laden_mislukt, res.fout.orEmpty()), color = Kleur.zacht)
            }
        }
        LijstBalk(res.raster, rijen, res.assets.size, res.bezig, Modifier.align(Alignment.CenterEnd))
    }
}

/**
 * Scrollbalk voor een platte lijst (zoekresultaten, plaats): dagkop van de eerste zichtbare rij + "N / M". Bedienbaar:
 * een stap = een dag (rij met kop), of bij een lijst zonder dagen 5 % van de lijst.
 */
@Composable
fun LijstBalk(raster: RasterStaat, rijen: List<Rij>, totaal: Int, bezig: Boolean, modifier: Modifier, boven: Int = 1) {
    if (rijen.isEmpty()) return
    val lijst = raster.lijst
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val eerste = remember(rijen) { eersteFotoPerRij(rijen) }
    fun rijNu() = (lijst.firstVisibleItemIndex - boven).coerceIn(0, rijen.lastIndex)
    fun kopVan(rij: Int): String? {
        var r = rij
        while (r > 0 && (rijen[r] as? RijFotos)?.regel?.metKop != true) r--
        return (rijen[r] as? RijFotos)?.regel?.stukken?.firstOrNull()?.kop
    }
    val stappen = remember(rijen, totaal) {
        val koppen = rijen.indices.filter { (rijen[it] as? RijFotos)?.regel?.metKop == true }
        val ankers = if (koppen.size >= 3) koppen else (0 until 20).map { it * rijen.size / 20 }.distinct()
        BalkStappen(
            aantal = ankers.size,
            fractie = { i -> eerste[ankers[i]].toFloat() / (totaal - 1).coerceAtLeast(1) },
            label = { i -> kopVan(ankers[i]) },
            sub = { i -> "${Taal.getal(eerste[ankers[i]] + 1)} / ${Taal.getal(totaal)}" },
            groot = grootPer(10, ankers.size),
            huidige = { ankers.indexOfLast { it <= rijNu() }.coerceAtLeast(0) },
            ga = { i ->
                val r = ankers[i]
                scope.launch {
                    lijst.scrollToItem(r + boven)
                    raster.focusDoel = (rijen[r] as? RijFotos)?.regel?.stukken?.firstOrNull()?.vakken?.firstOrNull()?.asset?.id
                }
            },
            terug = { raster.focusDoel = raster.laatsteFocus?.id },
        )
    }
    ScrolBalk(
        fractie = { fractieVan(lijst, boven) },
        beweging = { lijst.firstVisibleItemIndex * 7919 + lijst.firstVisibleItemScrollOffset / 200 },
        scrolbaar = { lijst.canScrollForward || lijst.canScrollBackward },
        label = { kopVan(rijNu()) },
        sub = { "${Taal.getal(eerste[rijNu()] + 1)} / ${Taal.getal(totaal)}" + if (bezig) "+" else "" },
        modifier = modifier,
        stappen = stappen,
    )
}

/** Herinneringen van de afgelopen week: per dag de jaren, zoals "Op deze dag" in Immich. */
@Composable
fun HerinneringenScherm(staat: HerinneringStaat, nav: Nav) {
    val eerste = remember { FocusRequester() }
    androidx.compose.foundation.lazy.LazyColumn(
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { SchermKop(stringResource(R.string.sectie_herinneringen), stringResource(R.string.herinneringen_sub)) }
        if (staat.klaar && staat.dagen.all { it.second.isEmpty() }) item { Melding(stringResource(R.string.geen_herinneringen), null) }
        staat.dagen.forEachIndexed { di, (dag, lijst) ->
            if (lijst.isEmpty()) return@forEachIndexed
            item(key = dag.toString()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(dagTitel(dag, false), style = MaterialTheme.typography.titleLarge)
                    LazyRow(
                        Modifier.offset(x = (-10).dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        items(lijst, key = { it.id }) { h ->
                            Box(if (di == staat.dagen.indexOfFirst { it.second.isNotEmpty() } && h == lijst.first()) Modifier.focusRequester(eerste) else Modifier) {
                                HerinneringKaart(h, nav, breedte = 190f)
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(staat.klaar) { delay(50); runCatching { eerste.requestFocus() } }
}

class HerinneringStaat(scope: CoroutineScope) {
    var dagen by mutableStateOf<List<Pair<java.time.LocalDate, List<Herinnering>>>>(emptyList())
    var klaar by mutableStateOf(false)

    init {
        scope.launch {
            val vandaag = java.time.LocalDate.now()
            val l = (0..6).map { vandaag.minusDays(it.toLong()) }
            dagen = l.map { it to emptyList() }
            l.forEachIndexed { i, d ->
                runCatching { Immich.herinneringen(d) }.onSuccess { h -> dagen = dagen.toMutableList().also { it[i] = d to h } }
            }
            klaar = true
        }
    }
}
