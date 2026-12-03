package com.immichclient.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Storage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.ui.focus.onFocusChanged
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import kotlinx.coroutines.delay

/**
 * Eerste start (of "Opnieuw koppelen"): QR-code naar de telefoonpagina van Koppel.kt, links de uitleg en de voortgang.
 * [terug] is null als er nog geen account is (Terug sluit dan de app); [klaar] wordt aangeroepen na een geslaagde koppeling.
 */
@Composable
fun InstelScherm(test: Boolean, terug: (() -> Unit)?, klaar: () -> Unit, finish: () -> Unit) {
    val ctx = LocalContext.current
    DisposableEffect(Unit) {
        Koppel.start(ctx, test)
        onDispose { Koppel.stop() }
    }
    // tijdens het koppelen niet weg kunnen: de achtergrondthread zou anders een nieuw account zetten zonder dat de
    // app herstart (en bij de eerste start sloot Terug de app midden in het koppelen)
    BackHandler { if (!Koppel.bezigOfKlaar) terug?.invoke() ?: finish() }
    val stand = Koppel.stand
    val url = Koppel.url
    if (stand is Koppel.Stand.Klaar) LaunchedEffect(stand) { delay(2800); klaar() }
    // issue #9: inloggen op de tv zelf, als de telefoon de tv niet kan bereiken
    var hier by remember { mutableStateOf(false) }
    val hierKnop = remember { FocusRequester() }
    val focusBeheer = androidx.compose.ui.platform.LocalFocusManager.current
    if (hier) { TvInlog(terug = { hier = false }); return }
    LaunchedEffect(Unit) {
        // Terug uit TvInlog: Android zet de focus al op de knop in het frame waarin hij ontstaat, vóór de Surface naar
        // focus-interacties luistert → wel focus, geen focusweergave. Daarom eerst loslaten en dan opnieuw zetten.
        delay(80)
        focusBeheer.clearFocus(force = true)
        repeat(40) { delay(25L); if (runCatching { hierKnop.requestFocus() }.isSuccess) return@LaunchedEffect }
    }

    // Het scherm is 960×540 dp: links uitleg + voortgang, rechts de QR (320 dp); alles moet zonder scrollen passen.
    Row(Modifier.fillMaxSize().background(Kleur.achtergrond).padding(horizontal = 64.dp, vertical = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 40.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.background(Kleur.vlak, CircleShape).padding(12.dp)) { Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(26.dp), tint = Kleur.primair) }
                Column(Modifier.padding(start = 16.dp)) {
                    Text(stringResource(R.string.koppel_titel), style = MaterialTheme.typography.displaySmall.copy(fontSize = 28.sp), maxLines = 1)
                    Text(stringResource(if (test) R.string.koppel_test else R.string.koppel_eenmalig), style = MaterialTheme.typography.bodyMedium, color = Kleur.zacht, maxLines = 2)
                    Text(stringResource(R.string.onofficieel_kort), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
            Spacer(Modifier.height(26.dp))
            Stap(1, stringResource(R.string.stap1), stringResource(R.string.stap1_sub))
            Stap(2, stringResource(R.string.stap2), stringResource(R.string.stap2_sub))
            Stap(3, stringResource(R.string.stap3), stringResource(R.string.stap3_sub))
            Spacer(Modifier.height(10.dp))
            Voortgang(telefoon = url != null)
        }
        // QR rechts
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(300.dp).background(Color.White, RoundedCornerShape(20.dp)).padding(20.dp), contentAlignment = Alignment.Center) {
                when {
                    stand is Koppel.Stand.Klaar -> Icon(Icons.Filled.CheckCircle, null, Modifier.size(140.dp), tint = Color(0xFF16A34A))
                    url != null -> {
                        val qr = remember(url) { Koppel.qr(url).asImageBitmap() }
                        Image(qr, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.None)
                    }
                    else -> Text(stringResource(R.string.geen_netwerk), style = MaterialTheme.typography.titleLarge, color = Color(0xFF52525B))
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.typ_adres), style = MaterialTheme.typography.bodySmall)
            Text(url ?: "–", style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 17.sp, letterSpacing = 0.5.sp), color = Kleur.primair, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(12.dp))
            Knop(stringResource(R.string.hier_knop), stringResource(R.string.hier_knop_sub), Modifier.width(320.dp).focusRequester(hierKnop)) { hier = true }
        }
    }
}

@Composable
private fun Stap(n: Int, titel: String, sub: String) {
    Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(30.dp).background(Kleur.primair, CircleShape), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.labelLarge, color = Kleur.opPrimair)
        }
        Column(Modifier.padding(start = 16.dp)) {
            Text(titel, style = MaterialTheme.typography.titleMedium)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = Kleur.zacht)
        }
    }
}

/** Zacht pulserend stipje: er gebeurt nog niets. */
@Composable
private fun Puls() {
    val t = rememberInfiniteTransition(label = "puls")
    val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "a")
    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(12.dp).background(Kleur.primair.copy(alpha = a), CircleShape)) }
}

/** Draaiend ringetje tijdens het koppelen. */
@Composable
private fun Ring() {
    val t = rememberInfiniteTransition(label = "ring")
    val hoek by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "hoek")
    Canvas(Modifier.size(28.dp).padding(3.dp)) {
        val dikte = 3.dp.toPx()
        drawCircle(Color(0x33FFFFFF), style = Stroke(dikte))
        drawArc(Kleur.primair, hoek, 100f, false, style = Stroke(dikte, cap = StrokeCap.Round))
    }
}

/** Voortgang / resultaat van het koppelen. [telefoon] = koppelen via de QR (anders: inloggen op de tv zelf). */
@Composable
private fun Voortgang(telefoon: Boolean) {
    val stand = Koppel.stand
    AnimatedContent(stand::class, transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) }, label = "stand") { _ ->
        when (val s = Koppel.stand) {
            is Koppel.Stand.Wacht -> if (telefoon) Row(verticalAlignment = Alignment.CenterVertically) {
                Puls(); Text(stringResource(R.string.wacht_telefoon), style = MaterialTheme.typography.bodyLarge, color = Kleur.zacht, modifier = Modifier.padding(start = 12.dp))
            } else Spacer(Modifier.height(1.dp))
            is Koppel.Stand.Bezig -> Row(verticalAlignment = Alignment.CenterVertically) {
                Ring(); Text(s.stap.toString(), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp), maxLines = 2)
            }
            is Koppel.Stand.Klaar -> Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.CheckCircle, null, Modifier.size(28.dp), tint = Color(0xFF86EFAC))
                Column(Modifier.padding(start = 12.dp)) {
                    Text(stringResource(if (telefoon) R.string.klaar_titel else R.string.klaar_hier), style = MaterialTheme.typography.titleLarge, color = Color(0xFF86EFAC))
                    Text(stringResource(R.string.gekoppeld_als, s.naam, s.server), style = MaterialTheme.typography.bodyMedium, color = Kleur.zacht)
                    s.waarschuwingen.forEach { Text(it.toString(), style = MaterialTheme.typography.bodyMedium, color = Color(0xFFFCD34D), modifier = Modifier.padding(top = 6.dp)) }
                }
            }
            is Koppel.Stand.Fout -> Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.ErrorOutline, null, Modifier.size(28.dp), tint = Color(0xFFFCA5A5))
                Column(Modifier.padding(start = 12.dp)) {
                    Text(stringResource(R.string.koppel_mislukt), style = MaterialTheme.typography.titleLarge, color = Color(0xFFFCA5A5))
                    Text(s.melding.toString(), style = MaterialTheme.typography.bodyMedium, color = Kleur.tekst, maxLines = 4)
                    if (telefoon) Text(stringResource(R.string.probeer_opnieuw), style = MaterialTheme.typography.bodyMedium, color = Kleur.zacht, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/**
 * Inloggen op de tv zelf (issue #9): serveradres + e-mail/wachtwoord of een bestaande API-sleutel, getypt met het eigen
 * schermtoetsenbord (volledige tekenset) of een fysiek toetsenbord. Het koppelen zelf is hetzelfde als via de telefoon.
 * Het QR-servertje blijft ondertussen gewoon draaien; Terug = terug naar de QR.
 */
@Composable
private fun TvInlog(terug: () -> Unit) {
    var server by remember { mutableStateOf(Immich.server) }
    var metSleutel by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var wachtwoord by remember { mutableStateOf("") }
    var sleutel by remember { mutableStateOf("") }
    var invoer by remember { mutableStateOf<String?>(null) } // open veld: "server", "email", "ww", "sleutel"
    var focusOp by remember { mutableStateOf("server") }
    val focus = remember { mapOf("server" to FocusRequester(), "methode" to FocusRequester(), "email" to FocusRequester(), "ww" to FocusRequester(), "sleutel" to FocusRequester(), "koppel" to FocusRequester()) }
    BackHandler(enabled = invoer == null) { if (!Koppel.bezigOfKlaar) terug() }
    LaunchedEffect(Unit) { Koppel.wisFout() }

    fun koppel() {
        Koppel.koppelHier(server, if (metSleutel) "" else email, if (metSleutel) "" else wachtwoord, if (metSleutel) sleutel else "")
    }
    // na het sluiten van het toetsenbord (of bij openen) de focus op het juiste veld zetten
    LaunchedEffect(invoer, focusOp) {
        if (invoer != null) return@LaunchedEffect
        repeat(40) { delay(if (it == 0) 60L else 25L); if (runCatching { focus.getValue(focusOp).requestFocus() }.isSuccess) return@LaunchedEffect }
    }

    Box(Modifier.fillMaxSize().background(Kleur.achtergrond)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 36.dp)) {
            Column(Modifier.width(400.dp).padding(end = 32.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.background(Kleur.vlak, CircleShape).padding(12.dp)) { Icon(Icons.Filled.Keyboard, null, Modifier.size(26.dp), tint = Kleur.primair) }
                    Text(stringResource(R.string.hier_titel), style = MaterialTheme.typography.displaySmall.copy(fontSize = 26.sp), maxLines = 2, modifier = Modifier.padding(start = 16.dp))
                }
                Spacer(Modifier.height(18.dp))
                Text(stringResource(R.string.hier_uitleg), style = MaterialTheme.typography.bodyMedium, color = Kleur.zacht)
                Spacer(Modifier.height(10.dp))
                Text(stringResource(if (metSleutel) R.string.hier_uitleg_sleutel else R.string.stap2_sub), style = MaterialTheme.typography.bodyMedium, color = Kleur.zacht)
                if (metSleutel) Text(Koppel.RECHTEN.joinToString(", "), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = Kleur.zacht, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(18.dp))
                Voortgang(telefoon = false)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Veld(stringResource(R.string.html_adres), server, stringResource(R.string.html_adres_voorbeeld_kort), Icons.Filled.Storage, focus.getValue("server")) { focusOp = "server"; invoer = "server" }
                Veld(stringResource(R.string.hier_methode), stringResource(if (metSleutel) R.string.hier_methode_sleutel else R.string.hier_methode_ww), null, Icons.Filled.SwapHoriz, focus.getValue("methode")) {
                    focusOp = "methode"; metSleutel = !metSleutel
                }
                if (metSleutel) {
                    Veld(stringResource(R.string.html_sleutel), if (sleutel.isEmpty()) "" else "•".repeat(sleutel.length.coerceAtMost(24)), null, Icons.Filled.Key, focus.getValue("sleutel")) { focusOp = "sleutel"; invoer = "sleutel" }
                } else {
                    Veld(stringResource(R.string.html_email), email, null, Icons.Filled.Person, focus.getValue("email")) { focusOp = "email"; invoer = "email" }
                    Veld(stringResource(R.string.html_wachtwoord), "•".repeat(wachtwoord.length), null, Icons.Filled.Lock, focus.getValue("ww")) { focusOp = "ww"; invoer = "ww" }
                }
                Spacer(Modifier.height(4.dp))
                Knop(stringResource(if (metSleutel) R.string.html_koppelen_sleutel else R.string.html_koppelen), null, Modifier.fillMaxWidth().focusRequester(focus.getValue("koppel"))) {
                    focusOp = "koppel"; koppel()
                }
            }
        }
        val veld = invoer
        if (veld != null) {
            fun sluit() { invoer = null }
            fun volgende(): String = when (veld) { "server" -> if (metSleutel) "sleutel" else "email"; "email" -> "ww"; else -> "koppel" }
            when (veld) {
                "server" -> TekstInvoer(stringResource(R.string.html_adres), server, actie = stringResource(R.string.hier_verder), volledig = true, icoon = Icons.Filled.Storage,
                    hint = stringResource(R.string.html_adres_voorbeeld), sluit = ::sluit) { server = it.trim(); focusOp = volgende(); sluit() }
                "email" -> TekstInvoer(stringResource(R.string.html_email), email, actie = stringResource(R.string.hier_verder), volledig = true, icoon = Icons.Filled.Person,
                    sluit = ::sluit) { email = it.trim(); focusOp = volgende(); sluit() }
                "ww" -> TekstInvoer(stringResource(R.string.html_wachtwoord), wachtwoord, actie = stringResource(R.string.html_koppelen), volledig = true, verborgen = true, icoon = Icons.Filled.Lock,
                    sluit = ::sluit) { wachtwoord = it; focusOp = "koppel"; sluit(); if (server.isNotBlank() && email.isNotBlank() && it.isNotEmpty()) koppel() }
                "sleutel" -> TekstInvoer(stringResource(R.string.html_sleutel), sleutel, actie = stringResource(R.string.html_koppelen_sleutel), volledig = true, verborgen = true, icoon = Icons.Filled.Key,
                    sluit = ::sluit) { sleutel = it.trim(); focusOp = "koppel"; sluit(); if (server.isNotBlank() && sleutel.isNotEmpty()) koppel() }
            }
        }
    }
}

/** Eén invoerregel: label + waarde (of een grijs voorbeeld); OK opent het toetsenbord. */
@Composable
private fun Veld(label: String, waarde: String, leeg: String?, icoon: ImageVector, fr: FocusRequester, onKlik: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    Surface(
        onClick = onKlik, modifier = Modifier.fillMaxWidth().height(62.dp).focusRequester(fr).onFocusChanged { focus = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Kleur.vlak, focusedContainerColor = Kleur.vlakHoog),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Kleur.primair), shape = RoundedCornerShape(12.dp))),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icoon, null, Modifier.size(22.dp), tint = if (focus) Kleur.primair else Kleur.zacht)
            Column(Modifier.padding(start = 14.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = Kleur.zacht, maxLines = 1)
                val tekst = waarde.ifEmpty { leeg.orEmpty() }
                Text(if (tekst.length > 48) "…" + tekst.takeLast(47) else tekst, style = MaterialTheme.typography.titleMedium,
                    color = if (waarde.isEmpty()) Kleur.zacht.copy(alpha = 0.6f) else Kleur.tekst, maxLines = 1)
            }
        }
    }
}
