package com.example.padsampler.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.padsampler.SamplerViewModel
import com.example.padsampler.audio.NativeAudio
import com.example.padsampler.model.Chord
import com.example.padsampler.model.ChordStyle
import com.example.padsampler.model.ChordType
import com.example.padsampler.model.Chords
import com.example.padsampler.model.ChordsLayout
import com.example.padsampler.model.ChordsState
import com.example.padsampler.model.LiveState
import com.example.padsampler.model.SynthParams as P

// Boje po funkciji stupnja (kao LED-ovi na Launchpadu): tonika plava, subdominanta mint, dominanta narandžasta
private val TonicColor = SoloBlue
private val SubColor = Accent
private val DomColor = MuteOrange

private fun functionColor(c: Chord?, s: ChordsState): Color {
    val d = c?.let { Chords.degreeOf(it.root, s.root, s.minor) } ?: return TextDim
    return when (Chords.function(d)) {
        0 -> TonicColor
        1 -> SubColor
        else -> DomColor
    }
}

/**
 * CHORDS: progresija akorda u tempu (svoj sintisajzer), krupan prikaz trenutnog i sljedećeg akorda, trake taktova
 * i panel za izabrani takt (stupnjevi tonaliteta, vrsta, korijen, ½, pauza). Vidi SPECIFIKACIJA "CHORDS".
 */
@Composable
fun ChordsScreen(vm: SamplerViewModel, live: LiveState, modifier: Modifier = Modifier) {
    val c by vm.chords.state.collectAsState()
    var clearDialog by remember { mutableStateOf(false) }
    var printDialog by remember { mutableStateOf(false) }
    var presetDialog by remember { mutableStateOf(false) }
    val compact = LocalUiPlatform.current.screenWidthDp() < 1000

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
        // ------------------------------------------------------------ transport, dužina, stil, gotove progresije
        CompositionLocalProvider(LocalDense provides compact) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val playing = live.chordsTransport == NativeAudio.STUDIO_PLAYING
                val queued = live.chordsTransport == NativeAudio.STUDIO_QUEUED
                FlatButton(
                    when {
                        playing -> "■  STOP"
                        queued -> "▶  ..."
                        else -> "▶  PLAY"
                    },
                    modifier = Modifier.width(if (compact) 92.dp else 110.dp),
                    color = if (playing || queued) Color(0xFF2E4A3E) else PanelColor
                ) { vm.chordsTogglePlay() }
                Row(
                    modifier = Modifier.weight(1f).hScroll(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LengthMenu(c.bars, ChordsLayout.BAR_OPTIONS) { vm.chords.setBars(it) }
                    ChoiceMenu("STYLE  ${c.style.label}", ChordStyle.values().map { it.label }, c.style.ordinal) {
                        vm.chords.setStyle(ChordStyle.values()[it])
                    }
                    ChoiceMenu("PROGRESSION", Chords.PROGRESSIONS.map { it.name }, -1) {
                        vm.chords.applyProgression(Chords.PROGRESSIONS[it])
                    }
                }
                if (compact) {
                    FlatButton("PRINT", color = Accent, textColor = Ink) { printDialog = true }
                    ChordsMoreMenu(onClear = { clearDialog = true })
                } else {
                    FlatButton("CLEAR ALL") { clearDialog = true }
                    FlatButton("PRINT TO PAD", color = Accent, textColor = Ink) { printDialog = true }
                }
            }
        }

        // ------------------------------------------------------------ tonalitet, glasovi, zvuk
        val settings: @Composable () -> Unit = {
            Row(
                modifier = Modifier.fillMaxWidth().hScroll(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Label("KEY")
                val names = (0..11).map { Chords.noteName(it, c.flats) }
                ChoiceMenu(names[c.root], names, c.root) { vm.chords.setRoot(it) }
                StudioChip("MAJOR", !c.minor) { vm.chords.setMinor(false) }
                StudioChip("MINOR", c.minor) { vm.chords.setMinor(true) }
                Spacer(Modifier.width(6.dp))
                Label("OCTAVE")
                StudioChip("−", false) { vm.chords.shiftOctave(-1) }
                Text("%+d".format(c.octave), color = TextMain, fontSize = 12.sp, modifier = Modifier.width(24.dp), textAlign = TextAlign.Center)
                StudioChip("+", false) { vm.chords.shiftOctave(+1) }
                Spacer(Modifier.width(6.dp))
                StudioChip("SMOOTH", c.smooth) { vm.chords.setSmooth(!c.smooth) }
                StudioChip("BASS", c.bass) { vm.chords.setBass(!c.bass) }
                Spacer(Modifier.width(6.dp))
                Label("SOUND")
                Text(
                    c.presetName, color = AccentBright, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .width(if (compact) 120.dp else 150.dp)
                        .clip(rShape(6))
                        .background(Lcd)
                        .clickable { presetDialog = true }
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                )
                StudioChip("◀", false) { stepChordsPreset(vm, c, -1) }
                StudioChip("▶", false) { stepChordsPreset(vm, c, +1) }
                StudioChip("…", false) { presetDialog = true }
                ParamKnob(vm, c, P.VOLUME, "VOLUME")
                ParamKnob(vm, c, P.FX_REVERB_MIX, "REVERB")
            }
        }

        if (compact) {
            // telefon: sve ispod gornje trake se skroluje gore/dolje
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompositionLocalProvider(LocalDense provides true) { settings() }
                ChordDisplay(c, live, compact = true, modifier = Modifier.fillMaxWidth().height(130.dp))
                BarGrid(vm, c, live, compact = true, modifier = Modifier.fillMaxWidth())
                CompositionLocalProvider(LocalDense provides true) { EditPanel(vm, c) }
            }
        } else {
            settings()
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChordDisplay(c, live, compact = false, modifier = Modifier.weight(0.42f).fillMaxHeight())
                BarGrid(vm, c, live, compact = false, modifier = Modifier.weight(0.58f).fillMaxHeight())
            }
            EditPanel(vm, c)
        }
    }

    // ---------------------------------------------------------------- dijalozi
    if (printDialog) {
        StudioPrintDialog(
            vm, "Print chords to pad",
            "${c.bars} bar${if (c.bars > 1) "s" else ""} at the current tempo, as a loop (sound: ${c.presetName}, ${c.style.label.lowercase()}).",
            categories = ChordsLayout.CATEGORIES,
            category = c.category,
            onPrint = { slot, cat -> vm.printChordsToPad(slot, cat) }
        ) { printDialog = false }
    }
    if (presetDialog) PresetDialog(vm, c.presetName, { vm.chordsLoadPreset(it) }, { vm.saveChordsPreset(it) }) { presetDialog = false }
    if (clearDialog) {
        AlertDialog(
            onDismissRequest = { clearDialog = false },
            title = { Text("Clear chords") },
            text = { Text("Remove all chords? The sound and key stay.") },
            confirmButton = { TextButton(onClick = { vm.chords.clearAll(); clearDialog = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { clearDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Label(text: String) = Text(text, color = TextFaint, fontSize = 11.sp, letterSpacing = 1.sp)

private fun stepChordsPreset(vm: SamplerViewModel, c: ChordsState, dir: Int) {
    val all = vm.builtInPresets + vm.userPresets.value
    if (all.isEmpty()) return
    val i = all.indexOfFirst { it.name == c.presetName }
    val next = if (i < 0) (if (dir > 0) 0 else all.size - 1) else (i + dir + all.size) % all.size
    vm.chordsLoadPreset(all[next])
}

/** Mali potenciometar parametra zvuka CHORDS (povuci gore/dolje, dupli dodir = početna vrijednost). */
@Composable
private fun ParamKnob(vm: SamplerViewModel, c: ChordsState, id: Int, label: String) {
    val def = P.all[id]
    SimpleKnob(
        label = label,
        value = def.toKnob(c.params[id]),
        color = Accent,
        default = def.toKnob(def.def),
        format = { def.format(def.fromKnob(it)) },
        onChange = { vm.chords.setParam(id, def.fromKnob(it)) },
        onRelease = { vm.chords.setParam(id, def.fromKnob(it)) },
        knobSize = 26.dp,
        showValue = false
    )
}

/** Padajući meni sa natpisom; selected = indeks označen kvačicom (-1 = nijedan). */
@Composable
private fun ChoiceMenu(label: String, items: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        StudioChip("$label  ▾", false) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEachIndexed { i, s ->
                DropdownMenuItem(text = { Text(s + if (i == selected) "  ✓" else "") }, onClick = { onSelect(i); open = false })
            }
        }
    }
}

/** Telefon: meni ⋯ (CLEAR ALL). Undo na CHORDS nema (korisnik 3. 12. 2026: mali koraci, zauzima prostor). */
@Composable
private fun ChordsMoreMenu(onClear: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        StudioChip("⋯", false) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("CLEAR ALL") }, onClick = { onClear(); open = false })
        }
    }
}

// -------------------------------------------------------------------- krupan prikaz

/**
 * Trenutni akord krupno (gore, uvijek u jednom redu), ispod traka: sljedeći akord, tačke dobova i takt. Kad progresija ne svira: izabrani takt
 * (i akord poslije njega).
 */
@Composable
private fun ChordDisplay(c: ChordsState, live: LiveState, compact: Boolean, modifier: Modifier) {
    val pos = live.chordsPos
    val playing = pos >= 0f
    val selStart = c.selBar * Chords.TICKS_PER_BAR + if (c.bar(c.selBar).split && c.selHalf == 1) Chords.TICKS_PER_BAR / 2 else 0
    val now: Chord?
    val next: Chord?
    val barIdx: Int
    if (playing) {
        now = Chords.chordAt(c, pos)?.chord
        next = Chords.nextAfter(c, pos)?.chord
        barIdx = (pos / Chords.TICKS_PER_BAR).toInt()
    } else {
        now = c.selected
        next = Chords.nextAfter(c, selStart.toFloat())?.chord
        barIdx = c.selBar
    }
    val beat = if (playing) ((pos % Chords.TICKS_PER_BAR) / Chords.TICKS_PER_BEAT).toInt() else -1
    val shape = rShape(14)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Lcd)
            .border(1.dp, Color.White.copy(alpha = 0.06f), shape)
            .padding(horizontal = 16.dp, vertical = if (compact) 6.dp else 12.dp)
    ) {
        // trenutni akord: sam gore, uvijek u jednom redu (dugo ime npr. "Asus4" dobije manja slova)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            FitText(
                now?.name(c.flats) ?: "–",
                color = if (now == null) TextFaint else functionColor(now, c),
                maxSize = if (compact) 40f else 110f,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                now?.let { Chords.roman(it, c.root, c.minor) } ?: if (playing) "rest" else "",
                color = TextDim, fontSize = if (compact) 12.sp else 18.sp, maxLines = 1
            )
        }
        // traka ispod: sljedeći akord lijevo, dobovi i takt desno
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("NEXT", color = TextFaint, fontSize = 10.sp, letterSpacing = 1.5.sp)
            Spacer(Modifier.width(10.dp))
            FitText(
                next?.name(c.flats) ?: "–",
                color = if (next == null) TextFaint else TextMain,
                maxSize = if (compact) 22f else 36f,
                align = TextAlign.Start,
                modifier = Modifier.weight(1f)
            )
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (b in 0 until 4) {
                        Box(
                            Modifier
                                .size(if (compact) 8.dp else 11.dp)
                                .clip(rShape(6))
                                .background(if (b == beat) AccentBright else if (b < beat) AccentDim else Color.White.copy(alpha = 0.12f))
                        )
                    }
                }
                Text("BAR ${barIdx + 1} / ${c.bars}", color = TextDim, fontSize = if (compact) 11.sp else 13.sp, maxLines = 1)
            }
        }
    }
}

/**
 * Ime akorda u fontu Audiowide, uvijek u jednom redu: veličina se smanji da stane u širinu (Audiowide je širok,
 * ~0.78 em po znaku), najviše [maxSize] sp.
 */
@Composable
private fun FitText(text: String, color: Color, maxSize: Float, modifier: Modifier, align: TextAlign = TextAlign.Center) {
    BoxWithConstraints(modifier) {
        val fit = maxWidth.value / (text.length.coerceAtLeast(1) * 0.78f)
        Text(
            text, color = color, fontFamily = AppFonts.audiowide, maxLines = 1, softWrap = false,
            fontSize = minOf(maxSize, fit).sp, textAlign = align, modifier = Modifier.fillMaxWidth(),
            overflow = TextOverflow.Clip
        )
    }
}

// -------------------------------------------------------------------- trake taktova

/** Taktovi po 4 u redu; trenutni svijetli, izabrani žuto uokviren. Dodir bira takt (polovinu) i svira akord. */
@Composable
private fun BarGrid(vm: SamplerViewModel, c: ChordsState, live: LiveState, compact: Boolean, modifier: Modifier) {
    val playBar = if (live.chordsPos >= 0f) (live.chordsPos / Chords.TICKS_PER_BAR).toInt() else -1
    val playHalf = if (live.chordsPos >= 0f) ((live.chordsPos % Chords.TICKS_PER_BAR) / (Chords.TICKS_PER_BAR / 2)).toInt() else -1
    val rows = (c.bars + 3) / 4
    BoxWithConstraints(modifier) {
        val gap = 6.dp
        // tablet: redovi dijele visinu (malo taktova = više ćelije, do 150 dp); telefon: fiksna visina reda
        val rowH: Dp = if (compact || maxHeight == Dp.Infinity) 54.dp else ((maxHeight - gap * (rows - 1)) / rows).coerceIn(44.dp, 150.dp)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (r in 0 until rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap), modifier = Modifier.fillMaxWidth().height(rowH)) {
                    for (col in 0 until 4) {
                        val i = r * 4 + col
                        if (i < c.bars) {
                            BarCell(vm, c, i, playBar == i, if (playBar == i) playHalf else -1, Modifier.weight(1f).fillMaxHeight())
                        } else Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun BarCell(vm: SamplerViewModel, c: ChordsState, i: Int, playing: Boolean, playHalf: Int, modifier: Modifier) {
    val b = c.bar(i)
    val shape = rShape(10)
    val selected = c.selBar == i
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (playing) Color(0xFF243A31) else PanelColor)
            .border(if (selected) 2.dp else 1.dp, if (selected) EditBorder else Color.White.copy(alpha = 0.06f), shape)
    ) {
        val halves = if (b.split) listOf(0, 1) else listOf(0)
        for (h in halves) {
            val ch = b.at(h)
            val halfSel = selected && (!b.split || c.selHalf == h)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(
                        when {
                            b.split && playing && playHalf == h -> Color(0xFF2E4A3E)
                            b.split && halfSel -> EditBorder.copy(alpha = 0.12f)
                            else -> Color.Transparent
                        }
                    )
                    .pointerInput(i, h) {
                        detectTapGestures {
                            vm.chords.select(i, h)
                            vm.chords.preview(ch)
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    ch?.name(c.flats) ?: "–", color = if (ch == null) TextFaint else functionColor(ch, c),
                    fontSize = if (b.split) 15.sp else 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val roman = ch?.let { Chords.roman(it, c.root, c.minor) }
                if (roman != null) Text(roman, color = TextFaint, fontSize = 10.sp, maxLines = 1)
            }
            if (b.split && h == 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.1f)))
        }
    }
}

// -------------------------------------------------------------------- panel izabranog takta

/** Izabrani takt: stupnjevi tonaliteta, vrsta akorda, korijen, ½ (podijeli), pauza, prethodni/sljedeći. */
@Composable
private fun EditPanel(vm: SamplerViewModel, c: ChordsState) {
    val shape = rShape(12)
    val sel = c.selected
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PanelColor)
            .border(1.dp, Color.White.copy(alpha = 0.06f), shape)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().hScroll(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val b = c.bar(c.selBar)
            Text(
                "BAR ${c.selBar + 1}" + if (b.split) (if (c.selHalf == 0) "  · 1st half" else "  · 2nd half") else "",
                color = EditBorder, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(118.dp)
            )
            StudioChip("◀", false) { vm.chords.prev() }
            StudioChip("▶", false) { vm.chords.next() }
            StudioChip("½ SPLIT", b.split) { vm.chords.toggleSplit() }
            StudioChip("REST", sel == null) { vm.chords.setChord(null) }
            Spacer(Modifier.width(8.dp))
            // stupnjevi tonaliteta (trozvuk), obojeni po funkciji
            for (d in 0 until 7) {
                val ch = Chords.diatonic(c.root, c.minor, d)
                DegreeButton(ch, c, sel == ch) { vm.chords.setDegree(d) }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().hScroll(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Label("TYPE")
            for (t in ChordType.values()) StudioChip(t.label, sel?.type == t) { vm.chords.setType(t) }
        }
        Row(
            modifier = Modifier.fillMaxWidth().hScroll(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Label("ROOT")
            for (r in 0..11) StudioChip(Chords.noteName(r, c.flats), sel?.root == r) { vm.chords.setChordRoot(r) }
        }
    }
}

@Composable
private fun DegreeButton(ch: Chord, c: ChordsState, selected: Boolean, onClick: () -> Unit) {
    val shape = rShape(9)
    val color = functionColor(ch, c)
    Column(
        modifier = Modifier
            .width(62.dp)
            .clip(shape)
            .background(if (selected) color.copy(alpha = 0.28f) else color.copy(alpha = 0.1f))
            .border(1.dp, if (selected) color else color.copy(alpha = 0.35f), shape)
            .clickable { onClick() }
            .padding(vertical = if (LocalDense.current) 3.dp else 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(Chords.roman(ch, c.root, c.minor) ?: "", color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(ch.name(c.flats), color = TextMain, fontSize = 13.sp, maxLines = 1)
    }
}
