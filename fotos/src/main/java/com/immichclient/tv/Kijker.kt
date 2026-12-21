package com.immichclient.tv

import android.content.Context
import android.os.Handler
import android.util.Log
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/**
 * Test (`--ez video_zonder_placeholder true`): doet alsof dit apparaat geen placeholder-surface mag gebruiken, zoals
 * Media3 dat voor o.a. veel Fire TV-modellen beslist (codecNeedsSetOutputSurfaceWorkaround). Dan start de decoder pas
 * als er een echt oppervlak is.
 */
@Volatile var videoZonderPlaceholder = false

class KijkerStaat(val bron: BeeldBron, start: Int, val titel: String?, diashow: Boolean) {
    var index by mutableIntStateOf(start)
    var richting = 1
    var diashow by mutableStateOf(diashow)
    var info by mutableStateOf(false)
    /** laatste toetsdruk; de balk onderin verdwijnt na een paar seconden */
    var actief by mutableLongStateOf(System.currentTimeMillis())
    var speeltVideo by mutableStateOf(false)
    var videoFout by mutableStateOf(false)
    var speler: ExoPlayer? = null
    /** Spoelbalk van een video heeft focus (issue #11): ◀▶ spoelen in plaats van bladeren. ▼ = aan/uit. */
    var spoel by mutableStateOf(false)
    /** Gekozen plek tijdens het spoelen (ms), -1 = niets. Pas na loslaten (of OK) echt gezocht: geen seek per stap. */
    var spoelNaar by mutableLongStateOf(-1L)
    /** volgende foto van de diashow, alvast gekozen (en vooraf geladen) zodra de huidige in beeld staat */
    var diaVolgende = -1

    /** willekeurige diashow zonder herhaling (zie [Schudder]) */
    private val schudder = Schudder()

    /** Volgende foto voor de diashow: op volgorde of willekeurig, video's zo nodig overgeslagen; -1 = klaar. */
    fun diaDoel(): Int {
        val n = bron.aantal
        if (Instellingen.diaWillekeurig)
            return schudder.volgende(n, index) { Instellingen.diaVideos || bron.op(it)?.video != true }
        var i = index + 1
        while (i < n && !Instellingen.diaVideos && bron.op(i)?.video == true) i++
        return if (i < n) i else -1
    }

    /** Diashow een stap verder (of stoppen aan het eind). */
    fun diaVerder() {
        val d = diaVolgende.takeIf { it >= 0 && it != index && it < bron.aantal } ?: diaDoel()
        diaVolgende = -1
        if (d < 0) { diashow = false; return }
        richting = if (Instellingen.diaSchuiven) 1 else 0
        index = d
        if (Instellingen.diaWillekeurig) schudder.markeer(d)
    }
}

@Composable
fun Kijker(staat: KijkerStaat, opKaart: ((Asset) -> Unit)? = null, sluit: (Asset?) -> Unit) {
    val ctx = LocalContext.current
    val fr = remember { FocusRequester() }
    val huidig = staat.bron.op(staat.index)
    BackHandler {
        when {
            // Terug in de spoelbalk = annuleren: de gekozen plek vervalt, de video loopt door waar hij was
            staat.spoel -> { staat.spoelNaar = -1; staat.spoel = false }
            staat.info -> staat.info = false
            else -> sluit(staat.bron.op(staat.index))
        }
    }
    LaunchedEffect(Unit) { fr.requestFocus() }
    // Tijdens een diashow het scherm aan houden: anders start de systeem-screensaver (op o.a. de Google TV
    // Streamer niet uit te zetten) midden in de diashow. Gepauzeerd of gestopt geldt weer de gewone timeout.
    val view = LocalView.current
    DisposableEffect(staat.diashow) {
        view.keepScreenOn = staat.diashow
        onDispose { view.keepScreenOn = false }
    }

    fun ga(d: Int) {
        val n = (staat.index + d)
        if (n < 0 || n >= staat.bron.aantal) return
        // video meteen stoppen (buffers vrij) in plaats van pas na de overgang: minder piek naast de nieuwe preview
        if (huidig?.video == true) { staat.speler?.stop(); staat.speeltVideo = false }
        staat.richting = d
        staat.index = n
        staat.actief = System.currentTimeMillis()
    }

    // Spoelen (issue #11): elke stap zet alleen de gekozen plek; ~0,7 s na de laatste stap (loslaten) wordt er één keer
    // gezocht. Afspelen/pauze blijft zoals het was (ExoPlayer houdt playWhenReady bij een seek).
    // Stapgrootte: kort indrukken = basis (1/20 van de video, 2-10 s); vasthouden versnelt via de toetsherhaling.
    fun spoelStap(richting: Int, herhaling: Int) {
        val sp = staat.speler ?: return
        val duur = sp.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: return
        val basis = (duur / 20).coerceIn(2_000L, 10_000L)
        val stap = when {
            herhaling == 0 -> basis
            herhaling < 20 -> basis / 10
            herhaling < 50 -> basis * 3 / 10
            else -> maxOf(basis, duur / 150)
        }
        val van = if (staat.spoelNaar >= 0) staat.spoelNaar else sp.currentPosition
        // niet precies op het eind: dan is de video meteen "klaar" (en gaat een diashow door naar de volgende)
        staat.spoelNaar = (van + richting * stap).coerceIn(0L, (duur - 1_000).coerceAtLeast(0))
    }
    fun spoelNu() {
        val p = staat.spoelNaar
        if (p >= 0) { staat.speler?.seekTo(p); staat.spoelNaar = -1 }
    }
    LaunchedEffect(staat.spoelNaar) { if (staat.spoelNaar >= 0) { delay(700); spoelNu() } }
    // spoelbalk gaat vanzelf weer uit als je even niets doet; andere foto/video = uit
    LaunchedEffect(staat.spoel, staat.actief) { if (staat.spoel) { delay(6_000); if (staat.spoelNaar < 0) staat.spoel = false } }
    LaunchedEffect(staat.index) { staat.spoel = false; staat.spoelNaar = -1 }

    // Buren vooraf laden, zuinig: eerst de volgende, dan de vorige, en pas als je blijft nog eentje verder.
    // Niet tijdens een video (de speler heeft het geheugen nodig); previews ≈ 6 MB per stuk als hardware-bitmap.
    LaunchedEffect(staat.index, staat.speeltVideo, staat.diashow) {
        if (staat.speeltVideo) return@LaunchedEffect
        // willekeurige diashow: de buren zijn dan niet de volgende; die laadt de diashow-lus zelf vooraf
        if (staat.diashow && Instellingen.diaWillekeurig) return@LaunchedEffect
        val loader = SingletonImageLoader.get(ctx)
        fun laad(d: Int) { staat.bron.op(staat.index + d)?.takeIf { !it.video }?.let { loader.enqueue(previewVerzoek(ctx, it.id)) } }
        laad(1)
        delay(300); laad(-1)
        delay(700); laad(2)
    }
    // diashow: volgende alvast kiezen en vooraf laden (ook bij willekeurig of overgeslagen video's), dan verder
    LaunchedEffect(staat.diashow, staat.index, staat.speeltVideo) {
        if (!staat.diashow || staat.speeltVideo) return@LaunchedEffect
        val t0 = System.currentTimeMillis()
        val doel = staat.diaDoel()
        staat.diaVolgende = doel
        if (doel >= 0) {
            val loader = SingletonImageLoader.get(ctx)
            // de maand van een willekeurige foto is misschien nog niet geladen (op() start dat): even later nog eens
            for (poging in 0 until 3) {
                val a = staat.bron.op(doel)
                if (a != null) { if (!a.video) loader.enqueue(previewVerzoek(ctx, a.id)); break }
                delay(500)
            }
        }
        delay((Instellingen.diaMs - (System.currentTimeMillis() - t0)).coerceAtLeast(300))
        staat.diaVerder()
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(fr).focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val k = e.key.nativeKeyCode
            val herhaling = e.nativeKeyEvent.repeatCount
            // een video met speler: ▼ zet de spoelbalk aan/uit, ⏩⏪ spoelen (ook zonder spoelbalk)
            val video = huidig?.video == true && staat.speler != null
            if (!video && staat.spoel) { staat.spoel = false; staat.spoelNaar = -1 }
            when (k) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val r = if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                    if (staat.spoel) spoelStap(r, herhaling) else { staat.diashow = false; ga(r) }
                    staat.actief = System.currentTimeMillis(); true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_INFO -> {
                    // vasthouden telt niet: anders klapt het paneel/de balk aan en uit
                    if (herhaling == 0) when {
                        // ▲ ▼ INFO in de spoelbalk: klaar (een gekozen plek wordt nog gezocht)
                        staat.spoel -> staat.spoel = false
                        // ▼ bij een video: spoelbalk (ook vanuit het infopaneel); ▲ en INFO blijven het infopaneel
                        k == KeyEvent.KEYCODE_DPAD_DOWN && video -> { staat.info = false; staat.spoel = true }
                        else -> staat.info = !staat.info
                    }
                    staat.actief = System.currentTimeMillis(); true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    val sp = staat.speler
                    // OK in de spoelbalk met een gekozen plek: meteen daarheen (afspelen/pauze blijft zoals het was)
                    if (staat.spoel && staat.spoelNaar >= 0 && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) {
                        spoelNu(); staat.actief = System.currentTimeMillis(); return@onPreviewKeyEvent true
                    }
                    // infopaneel open bij een foto met plek: OK springt naar de wereldkaart
                    if (staat.info && opKaart != null && huidig != null && huidig.lat != null) opKaart(huidig)
                    else if (huidig?.video == true && sp != null && !staat.diashow) sp.playWhenReady = !sp.playWhenReady
                    else staat.diashow = !staat.diashow
                    staat.actief = System.currentTimeMillis(); true
                }
                // ⏩ / ⏪: in een video spoelen (zelfde stappen en versnelling als de spoelbalk), anders 10 foto's
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    val r = if (k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) 1 else -1
                    if (video) spoelStap(r, herhaling) else ga(10 * r)
                    staat.actief = System.currentTimeMillis(); true
                }
                else -> false
            }
        },
    ) {
        val dicht = LocalDensity.current
        val breedtePx = with(dicht) { maxWidth.roundToPx() }
        val hoogtePx = with(dicht) { maxHeight.roundToPx() }

        // Bewust geen fadeIn/fadeOut hier: die zetten een schermvullende offscreen-laag (8 MB) per pagina op en HWUI houdt
        // die lagen in zijn cache. De crossfade zit in Beeld (ModulateAlpha = alpha per tekenopdracht, zonder laag);
        // de slide/zoom bepaalt alleen hoe lang de oude pagina nog bestaat.
        AnimatedContent(
            targetState = staat.index,
            transitionSpec = {
                when (staat.richting) {
                    // diashow: de nieuwe foto vloeit erin en 'landt' met een kleine zoom
                    0 -> scaleIn(tween(1400), initialScale = 1.03f) togetherWith scaleOut(tween(900), targetScale = 1f)
                    else -> slideInHorizontally(tween(260)) { it / 6 * staat.richting.coerceIn(-1, 1) } togetherWith
                        slideOutHorizontally(tween(260)) { -it / 6 * staat.richting.coerceIn(-1, 1) }
                }
            },
            label = "foto",
        ) { i ->
            val a = staat.bron.op(i)
            val zicht by transition.animateFloat(transitionSpec = { tween(if (staat.richting == 0) 900 else 200) }, label = "zicht") {
                if (it == EnterExitState.Visible) 1f else 0f
            }
            if (a != null) Beeld(a, staat, actief = i == staat.index, zicht = { zicht })
            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.laden), style = MaterialTheme.typography.bodyLarge, color = Kleur.zacht) }
        }

        // Landkaart (zoals in een fotolijst-screensaver): alleen bij foto's met GPS, niet bij video of info. De laag zelf wacht even
        // bij een nieuw land en laat bij hetzelfde land alleen de stip glijden. Instelling: uit / klein / groot.
        // "alleen de foto" tijdens een lopende diashow: geen kaart, balk, badge of ringetje (gepauzeerd komt alles terug)
        val schoon = staat.diashow && Instellingen.diaBeeld == DiaBeeld.ALLEEN_FOTO
        val kaartMaat = Instellingen.viewerKaart.schaal
        KaartLaag(
            doel = huidig?.takeIf { kaartMaat > 0f && !it.video && it.lat != null && it.lon != null && !staat.info && !schoon },
            breedtePx = breedtePx, hoogtePx = hoogtePx, maat = kaartMaat,
        )

        // balk onderin: datum en plaats, verdwijnt vanzelf (instelbaar, 0 = altijd)
        var balk by remember { mutableStateOf(true) }
        LaunchedEffect(staat.actief, staat.index) { balk = true; val ms = Instellingen.balkMs; if (ms > 0) { delay(ms.toLong()); balk = false } }
        AnimatedVisibility(
            ((balk && !schoon) || staat.info) && huidig != null && !staat.speeltVideo && !staat.spoel && staat.spoelNaar < 0, Modifier.align(Alignment.BottomStart),
            enter = fadeIn(), exit = fadeOut(),
        ) {
            if (huidig != null) OnderBalk(huidig, staat, metKaart = huidig.lat != null && !huidig.video && kaartMaat > 0f)
        }
        AnimatedVisibility(
            staat.info && huidig != null, Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut(),
        ) {
            if (huidig != null) InfoPaneel(huidig, opKaart != null && huidig.lat != null)
        }
        // Diashow rechtsboven: een badge (play-icoon + "Diashow") bij het starten, en kort "Diashow gepauzeerd" bij het
        // stoppen (OK, of handmatig bladeren); niet bij elke automatische wissel. Hij vervaagt na een paar seconden.
        // Het voortgangsringetje houdt zijn vaste plek: de badge vervaagt alleen (alpha) en houdt zijn ruimte.
        var badge by remember { mutableStateOf<Boolean?>(null) }
        var badgeRonde by remember { mutableIntStateOf(0) }
        var eersteKeer by remember { mutableStateOf(true) }
        LaunchedEffect(staat.diashow) {
            // viewer geopend zonder diashow: geen "gepauzeerd"
            if (eersteKeer) { eersteKeer = false; if (!staat.diashow) return@LaunchedEffect }
            // geen "▶ Diashow" bij alleen de foto; "gepauzeerd" wel (dat is een reactie op je eigen toets)
            badge = staat.diashow.takeIf { !(it && Instellingen.diaBeeld == DiaBeeld.ALLEEN_FOTO) }; badgeRonde++
        }
        LaunchedEffect(badgeRonde) { if (badge != null) { delay(if (badge == true) 5000 else 3000); badge = null } }
        Row(Modifier.align(Alignment.TopEnd).padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
            val b = badge
            val badgeAlpha by animateFloatAsState(if (b != null) 1f else 0f, tween(450), label = "badge")
            var laatste by remember { mutableStateOf(true) } // laatste inhoud, zodat hij met die tekst uitfadet
            if (b != null) laatste = b
            Row(
                Modifier.padding(end = 10.dp).graphicsLayer { alpha = badgeAlpha }
                    .background(Color(0xA6000000), RoundedCornerShape(14.dp)).padding(start = 9.dp, end = 13.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (laatste) Icons.Filled.PlayArrow else Icons.Filled.Pause, null, Modifier.size(17.dp), tint = Color.White)
                Spacer(Modifier.width(5.dp))
                Text(stringResource(if (laatste) R.string.diashow else R.string.diashow_pauze), style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)
            }
            AnimatedVisibility(staat.diashow && Instellingen.diaBeeld == DiaBeeld.ALLES, enter = fadeIn(), exit = fadeOut()) { DiaRing(staat) }
        }
    }
}

/** Ringetje dat in de diashow-tijd volloopt en bij elke foto opnieuw begint; staat stil zolang een video speelt. */
@Composable
private fun DiaRing(staat: KijkerStaat) {
    val deel = remember { Animatable(0f) }
    LaunchedEffect(staat.index, staat.speeltVideo) {
        deel.snapTo(0f)
        if (!staat.speeltVideo) deel.animateTo(1f, tween(Instellingen.diaMs.toInt(), easing = LinearEasing))
    }
    VoortgangRing({ deel.value })
}

@Composable
private fun Beeld(a: Asset, staat: KijkerStaat, actief: Boolean, zicht: () -> Float) {
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = zicht(); compositingStrategy = CompositingStrategy.ModulateAlpha }, contentAlignment = Alignment.Center) {
        // diashow: heel langzaam inzoomen (Ken Burns, instelbaar), anders stil
        // Alleen op de diashow-schakelaar: de vertrekkende pagina houdt zijn zoom (anders springt hij terug tijdens de
        // crossfade), en na het stoppen glijdt de foto terug naar 1,0 in plaats van te springen.
        val zoom = remember { Animatable(1f) }
        LaunchedEffect(staat.diashow) {
            if (staat.diashow && Instellingen.kenBurns) { if (actief) zoom.animateTo(1.06f, tween((Instellingen.diaMs + 1500).toInt(), easing = LinearEasing)) }
            else if (zoom.value != 1f) zoom.animateTo(1f, tween(500, easing = FastOutSlowInEasing))
        }
        val mod = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }
        // 1) thumbhash 2) thumbnail (al in de cache van het raster) 3) preview: er staat dus altijd meteen iets
        val hash = remember(a.thumbhash) { a.thumbhash?.let { ThumbHash.bitmap(it) } }
        if (hash != null && Instellingen.wazig) {
            // achtergrond i.p.v. zwarte balken: de thumbhash (32 px) schermvullend opgerekt = gratis 'blur', verdonkerd
            Image(hash, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.7f)
            Box(Modifier.fillMaxSize().background(Color(0x8C000000)))
            val vorm = Modifier.aspectRatio(a.ratio.coerceIn(0.3f, 4f), matchHeightConstraintsFirst = true)
            Image(hash, null, vorm, contentScale = ContentScale.FillBounds)
        }
        AsyncImage(beeld(Immich.thumb(a.id)), null, mod, contentScale = ContentScale.Fit)
        if (!a.video) AsyncImage(preview(a.id), null, mod, contentScale = ContentScale.Fit)
        if (a.video && actief) Video(a, staat)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Video(a: Asset, staat: KijkerStaat) {
    val ctx = LocalContext.current
    val speler = remember {
        // Kleine buffers: standaard reserveert ExoPlayer tot ~140 MB (50 s) aan video; op een box met 2 GB is dat
        // genoeg om de app vooraan te laten opruimen. Een server in het eigen netwerk heeft aan 4-15 s genoeg.
        val buffers = DefaultLoadControl.Builder()
            .setBufferDurationsMs(4_000, 15_000, 1_000, 2_000)
            .setTargetBufferBytes(16 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(0, false)
            .build()
        val renderers = if (!videoZonderPlaceholder) DefaultRenderersFactory(ctx) else object : DefaultRenderersFactory(ctx) {
            override fun buildVideoRenderers(
                context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector, enableDecoderFallback: Boolean,
                eventHandler: Handler, eventListener: VideoRendererEventListener, allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>,
            ) {
                out.add(object : MediaCodecVideoRenderer(context, codecAdapterFactory, mediaCodecSelector, allowedVideoJoiningTimeMs,
                    enableDecoderFallback, eventHandler, eventListener, 50) {
                    override fun codecNeedsSetOutputSurfaceWorkaround(name: String) = true
                })
            }
        }
        ExoPlayer.Builder(ctx, renderers).setLoadControl(buffers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(Immich.http))).build()
    }
    // Eigen weergave i.p.v. PlayerView: verhouding uit onVideoSizeChanged (bij 90°/270° al omgewisseld) en voor
    // gedraaide video's (staande telefoonvideo's, vaak MOV) een TextureView. Met een SurfaceView laat Android de
    // draaiing aan de hardware-overlay over en die negeert hem op sommige tv-boxen: de video staat dan op zijn kant.
    // Een TextureView tekent via de GPU met de transformatie van de decoder, die klopt overal. Ongedraaide video's
    // houden de SurfaceView (zuiniger, en HDR werkt alleen daar).
    var verhouding by remember { mutableFloatStateOf(0f) }
    var gedraaid by remember { mutableStateOf(false) }
    DisposableEffect(a.id) {
        staat.videoFout = false
        verhouding = 0f; gedraaid = false
        speler.setMediaItem(MediaItem.fromUri(Immich.video(a.id)))
        speler.prepare()
        speler.playWhenReady = true
        val luister = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { staat.speeltVideo = isPlaying }
            override fun onVideoSizeChanged(v: VideoSize) {
                if (v.width > 0 && v.height > 0) verhouding = v.width * v.pixelWidthHeightRatio / v.height
            }
            override fun onTracksChanged(tracks: Tracks) {
                val f = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }?.getTrackFormat(0) ?: return
                gedraaid = f.rotationDegrees == 90 || f.rotationDegrees == 270
                if (gedraaid) Log.i("Fotos", "video ${a.id}: gedraaid ${f.rotationDegrees}°, TextureView")
            }
            override fun onPlaybackStateChanged(s: Int) {
                // diashow: na de video door naar de volgende
                if (s == Player.STATE_ENDED) { staat.speeltVideo = false; if (staat.diashow) staat.diaVerder() }
            }
            override fun onPlayerError(error: PlaybackException) {
                Log.w("Fotos", "video ${a.id}", error)
                staat.speeltVideo = false; staat.videoFout = true // diashow loopt dan na de diashow-tijd gewoon door
            }
        }
        speler.addListener(luister)
        staat.speler = speler
        // vrijgeven zodra deze pagina weg is; bij video→video heeft de nieuwe pagina staat.speler dan al overgenomen
        onDispose {
            speler.removeListener(luister); speler.stop(); speler.release()
            if (staat.speler === speler) { staat.speler = null; staat.speeltVideo = false }
        }
    }
    Box(Modifier.fillMaxSize()) {
        // Het oppervlak moet er METEEN zijn: op apparaten zonder placeholder-surface (Media3: o.a. veel Fire TV's) start de
        // decoder pas met een echt oppervlak, dus wachten op de videomaat bleef daar eeuwig wachten (2.7: geen enkele video
        // speelde). Tot de maat bekend is de verhouding uit Immich (staande video = staand), daarna die van de video zelf.
        val r = if (verhouding > 0f) verhouding else a.ratio
        key(gedraaid) {
            AndroidView(
                factory = { c ->
                    if (gedraaid) TextureView(c).also { speler.setVideoTextureView(it) }
                    else SurfaceView(c).also { speler.setVideoSurfaceView(it) }
                },
                onRelease = { v ->
                    if (v is TextureView) speler.clearVideoTextureView(v)
                    else if (v is SurfaceView) speler.clearVideoSurfaceView(v)
                },
                // past binnen het scherm, staand of liggend (aspectRatio probeert eerst de hoogte, anders de breedte)
                modifier = Modifier.align(Alignment.Center).aspectRatio(r.coerceIn(0.2f, 5f), matchHeightConstraintsFirst = true),
            )
        }
        if (staat.videoFout) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.VideocamOff, null, Modifier.size(44.dp), tint = Kleur.zacht)
            Text(stringResource(R.string.video_fout), style = MaterialTheme.typography.bodyLarge, color = Kleur.zacht, modifier = Modifier.padding(top = 8.dp))
        }
        VideoBalk(speler, staat, Modifier.align(Alignment.BottomStart))
    }
}

/**
 * Voortgang onderin. Normaal een dun balkje; in de spoelbalk (▼) of tijdens ⏩⏪ dikker, met een knop op de gekozen
 * plek, "2:35 / 18:42" en een korte hint. Alleen de onderste rand van het beeld: de video blijft vrij.
 */
@Composable
private fun VideoBalk(speler: ExoPlayer, staat: KijkerStaat, modifier: Modifier) {
    val stand by produceState(0L to 0L, speler) {
        while (true) {
            value = speler.currentPosition to speler.duration.takeIf { it != C.TIME_UNSET }.let { (it ?: 0L).coerceAtLeast(0L) }
            delay(if (staat.spoel) 100 else 250)
        }
    }
    val (nu, duur) = stand
    val kiest = staat.spoelNaar >= 0
    val groot = staat.spoel || kiest
    val plek = if (kiest) staat.spoelNaar else nu
    val deel = if (duur > 0) (plek.toFloat() / duur).coerceIn(0f, 1f) else 0f
    val dikte by animateDpAsState(if (groot) 8.dp else 4.dp, label = "spoeldikte")
    Column(modifier.fillMaxWidth()) {
        AnimatedVisibility(groot, enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${spoelTijd(plek)} / ${spoelTijd(duur)}", style = MaterialTheme.typography.titleMedium, color = Color.White,
                    modifier = Modifier.background(Color(0xB3000000), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                if (staat.spoel) Text(
                    stringResource(R.string.spoel_hint), style = MaterialTheme.typography.labelMedium, color = Color(0xDDFFFFFF),
                    modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
        // groot: ingesprongen en iets boven de rand (de knop valt anders half buiten beeld); klein: dun balkje op de rand
        val rand by animateDpAsState(if (groot) 40.dp else 0.dp, label = "spoelrand")
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(start = rand, end = rand, bottom = rand / 2).height(if (groot) 18.dp else dikte),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(dikte).background(if (groot) Color(0x66FFFFFF) else Color(0x33FFFFFF), RoundedCornerShape(dikte / 2))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(deel).background(Kleur.primair, RoundedCornerShape(dikte / 2)))
            }
            // knop op de gekozen plek
            if (groot) Box(
                Modifier.offset(x = (maxWidth * deel - 9.dp).coerceIn(0.dp, maxWidth - 18.dp)).size(18.dp)
                    .background(Color.White, CircleShape).padding(3.dp).background(Kleur.primair, CircleShape),
            )
        }
    }
}

/** 2:35, of 1:02:35 bij een uur of langer */
private fun spoelTijd(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun OnderBalk(a: Asset, staat: KijkerStaat, metKaart: Boolean) {
    Box(Modifier.fillMaxWidth().height(170.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))) {
        Column(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 28.dp)) {
            // teller bij de titel, links: rechtsonder staat de landkaart (die liep over de teller heen)
            Row(verticalAlignment = Alignment.Bottom) {
                staat.titel?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = Kleur.primair, modifier = Modifier.padding(end = 12.dp)) }
                if (Instellingen.teller) Text("${staat.index + 1} / ${Taal.getal(staat.bron.aantal)}", style = MaterialTheme.typography.labelMedium, color = Color(0xAAFFFFFF), modifier = Modifier.padding(bottom = 1.dp))
            }
            Text(datumLang(a.datum), style = MaterialTheme.typography.titleLarge, color = Color.White)
            val plaats = listOfNotNull(a.stad, a.land).joinToString(", ")
            // met kaart (foto met GPS) staat de plaats zo bij de stip
            if (plaats.isNotEmpty() && !metKaart) Text(plaats, style = MaterialTheme.typography.bodyLarge, color = Color(0xDDFFFFFF))
            // album(s) van de foto; het album dat je nu bekijkt niet nog eens
            if (Instellingen.albumNaam) {
                val namen = albumNamen(a.id).filter { it != staat.titel }
                if (namen.isNotEmpty()) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(16.dp), tint = Color(0xBBFFFFFF))
                    Text("  " + albumRegel(namen), style = MaterialTheme.typography.bodyMedium, color = Color(0xBBFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun InfoPaneel(a: Asset, metKaartSprong: Boolean) {
    val details by produceState<Details?>(null, a.id) { value = runCatching { Immich.details(a.id) }.getOrNull() }
    Column(Modifier.fillMaxHeight().width(380.dp).background(Color(0xF0121214)).padding(28.dp)) {
        // De hintregel staat vast onderaan; de inhoud erboven mag langer zijn dan het scherm (veel personen, lange
        // omschrijving) en scrolt dan weg, in plaats van de hint uit beeld te duwen. Lange lijsten worden afgekapt.
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(stringResource(R.string.info), style = MaterialTheme.typography.headlineSmall)
            InfoRegel(Icons.Filled.Schedule, datumLang(a.datum), null)
            val d = details
            if (d != null) {
                d.omschrijving?.let { Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                if (d.mensen.isNotEmpty()) InfoRegel(Icons.Filled.People, d.mensen.joinToString(", "), null, maxRegels = 3)
                val albums = albumNamen(a.id)
                if (albums.isNotEmpty()) InfoRegel(Icons.Filled.PhotoLibrary, albums.joinToString(", "), null, maxRegels = 3)
                d.plaats?.let { InfoRegel(Icons.Filled.Place, it, null) }
                if (a.lat != null && a.lon != null) {
                    KaartKlein(a.lat, a.lon, Modifier.fillMaxWidth().height(150.dp).background(Kleur.vlak, RoundedCornerShape(12.dp)))
                }
                InfoRegel(Icons.Filled.Image, d.bestand, d.afmeting)
                d.camera?.let { InfoRegel(Icons.Filled.CameraAlt, it, listOfNotNull(d.lens, d.instellingen).joinToString("\n").ifEmpty { null }) }
            } else {
                Text(stringResource(R.string.laden), style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Info, null, Modifier.size(16.dp), tint = Kleur.zacht)
            Text("  " + stringResource(if (metKaartSprong) R.string.hint_info_kaart else R.string.hint_info), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun InfoRegel(icoon: ImageVector, titel: String, sub: String?, maxRegels: Int = Int.MAX_VALUE) {
    Row {
        Icon(icoon, null, Modifier.size(22.dp).padding(top = 2.dp), tint = Kleur.zacht)
        Column(Modifier.padding(start = 14.dp)) {
            Text(titel, style = MaterialTheme.typography.bodyLarge, maxLines = maxRegels, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Albums waar deze foto in zit (leeg zolang ze laden of als er geen zijn). */
@Composable
fun albumNamen(id: String): List<String> =
    produceState(emptyList(), id) { delay(150); value = Immich.albumsVan(id) }.value

/** "Vakantie 2023", of "Vakantie 2023 + 2" bij meer albums. */
fun albumRegel(namen: List<String>) = if (namen.size <= 1) namen.firstOrNull().orEmpty() else namen[0] + "  + " + (namen.size - 1)
