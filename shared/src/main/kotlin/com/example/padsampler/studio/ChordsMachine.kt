package com.example.padsampler.studio

import com.example.padsampler.audio.NativeAudio
import com.example.padsampler.model.Chord
import com.example.padsampler.model.ChordBar
import com.example.padsampler.model.ChordProgression
import com.example.padsampler.model.ChordStyle
import com.example.padsampler.model.Chords
import com.example.padsampler.model.ChordsLayout
import com.example.padsampler.model.ChordsState
import com.example.padsampler.model.SynthParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/**
 * CHORDS (Studio): progresija akorda u tempu, svoj sintisajzer (PART_CHORDS). Stanje je u [state] (dio sesije,
 * pads.json "chords"); svaka promjena progresije ide odmah u motor kao pattern ([Chords.pattern]).
 * Zove se iz UI-a i iz MIDI niti (Launchpad).
 */
class ChordsMachine(private val onChanged: () -> Unit) {
    private val _state = MutableStateFlow(ChordsState())
    val state: StateFlow<ChordsState> = _state

    /** Note koje sviraju uživo (pad na Launchpadu ili preslušavanje), za prikaz. */
    private val _held = MutableStateFlow<Set<Int>>(emptySet())
    val held: StateFlow<Set<Int>> = _held

    /** Launchpad pad (red*10+kolona) -> note akorda koje je pokrenuo. */
    private val lpHeld = HashMap<Int, List<Int>>()
    /** Zadnji odsvirani akord uživo (za SMOOTH između padova). */
    private var lastLive: List<Int>? = null

    private val history = UndoHistory<ChordsState>()
    val undoAvailable: StateFlow<Pair<Boolean, Boolean>> = history.available

    /** Pokreće transport (ViewModel: uz Ableton Link). */
    var startTransport: () -> Unit = { NativeAudio.studioPlay(NativeAudio.PART_CHORDS) }

    /** Postavlja zvuk i progresiju (učitavanje sesije, "Edit in Chords", nova sesija). */
    fun setState(s: ChordsState) {
        NativeAudio.studioStop(NativeAudio.PART_CHORDS)
        allNotesOff()
        val cur = _state.value
        val params = chordSafe(s.params)
        _state.value = s.copy(params = params, selBar = 0, selHalf = 0, lpWrite = cur.lpWrite)
        history.clear()
        for (d in SynthParams.all) NativeAudio.synthPartSetParam(NativeAudio.PART_CHORDS, d.id, params.getOrElse(d.id) { d.def })
        sendPattern()
    }

    // ---------------------------------------------------------------- zvuk

    fun setParam(id: Int, value: Float) {
        val d = SynthParams.all.getOrNull(id) ?: return
        val v = if (id == SynthParams.ARP_ON) 0f else value.coerceIn(d.min, d.max)
        NativeAudio.synthPartSetParam(NativeAudio.PART_CHORDS, id, v)
        change { s -> if (s.params[id] == v) s else s.copy(params = s.params.toMutableList().also { it[id] = v }) }
    }

    /** Preset = zvuk; arp ostaje ugašen, efekti (reverb...) ostaju kakvi jesu. */
    fun loadPreset(p: SynthPreset) {
        val cur = _state.value.params
        val params = chordSafe(SynthParams.all.map { d ->
            when {
                d.id in SynthParams.KEEP_ON_PRESET -> cur.getOrElse(d.id) { d.def }
                else -> p.params.getOrElse(d.id) { d.def }
            }
        })
        for (d in SynthParams.all) NativeAudio.synthPartSetParam(NativeAudio.PART_CHORDS, d.id, params[d.id])
        change { s -> s.copy(params = params, presetName = p.name) }
    }

    /**
     * Zvuk za akorde: ARP isključen (ritam daje STYLE), uvijek poly 8 glasova i bez glide-a. Mnogi Keys preseti
     * (bas, lead, truba...) su mono, pa bi akord zvučao kao jedan ton (korisnik 3. 12. 2026).
     */
    private fun chordSafe(src: List<Float>): List<Float> = SynthParams.all.map { d ->
        when (d.id) {
            SynthParams.ARP_ON -> 0f
            SynthParams.VOICES -> 8f
            SynthParams.GLIDE -> 0f
            else -> src.getOrElse(d.id) { d.def }
        }
    }

    // ---------------------------------------------------------------- sviranje uživo

    private fun notesOn(notes: List<Int>, velocity: Float = 0.85f) {
        for (n in notes) NativeAudio.studioNoteOn(NativeAudio.PART_CHORDS, n, velocity)
        _held.update { it + notes }
    }

    private fun notesOff(notes: List<Int>) {
        for (n in notes) NativeAudio.studioNoteOff(NativeAudio.PART_CHORDS, n)
        _held.update { it - notes.toSet() }
    }

    private fun liveVoicing(c: Chord, octaveShift: Int = 0): List<Int> {
        val s = _state.value
        val v = Chords.voicing(c, s.octave + octaveShift, s.smooth, lastLive?.map { it + 12 * octaveShift })
        lastLive = v.map { it - 12 * octaveShift }
        return if (s.bass) v + Chords.bassNote(c, v) else v
    }

    /** Kratko odsvira akord (dodir na takt / dugme u panelu) dok progresija ne svira. */
    fun preview(c: Chord?) {
        if (c == null) return
        if (NativeAudio.studioTransport(NativeAudio.PART_CHORDS) != NativeAudio.STUDIO_STOPPED) return
        val notes = liveVoicing(c)
        notesOn(notes)
        Thread {
            try { Thread.sleep(450) } catch (_: InterruptedException) {}
            notesOff(notes)
        }.apply { isDaemon = true }.start()
    }

    /**
     * Launchpad, redovi 1..7 x kolone 0..6: akord tonaliteta (svira dok se drži). WRITE: akord se upiše u
     * izabrani takt (polovinu) i izbor pređe na sljedeći.
     */
    fun lpPad(row: Int, col: Int, down: Boolean) {
        val key = row * 10 + col
        if (down) {
            val s = _state.value
            val c = ChordsLayout.lpChord(s, row, col) ?: return
            val notes = liveVoicing(c, ChordsLayout.lpOctaveShift(row))
            synchronized(lpHeld) { lpHeld.put(key, notes) }?.let { notesOff(it) }
            notesOn(notes)
            if (s.lpWrite) {
                setChord(c)
                next()
            }
        } else {
            val notes = synchronized(lpHeld) { lpHeld.remove(key) } ?: return
            notesOff(notes)
        }
    }

    fun allNotesOff() {
        for (n in _held.value) NativeAudio.studioNoteOff(NativeAudio.PART_CHORDS, n)
        synchronized(lpHeld) { lpHeld.clear() }
        _held.value = emptySet()
    }

    fun togglePlay() {
        val p = NativeAudio.PART_CHORDS
        if (NativeAudio.studioTransport(p) == NativeAudio.STUDIO_STOPPED) startTransport() else NativeAudio.studioStop(p)
    }

    fun stop() = NativeAudio.studioStop(NativeAudio.PART_CHORDS)

    fun hasContent() = _state.value.hasContent()

    fun toggleWrite() = change(save = false) { it.copy(lpWrite = !it.lpWrite) }

    fun setPresetName(name: String) = change { it.copy(presetName = name) }

    // ---------------------------------------------------------------- progresija

    fun select(bar: Int, half: Int = 0) = change(save = false) { s ->
        val b = bar.coerceIn(0, s.bars - 1)
        val h = if (s.bar(b).split) half.coerceIn(0, 1) else 0
        if (b == s.selBar && h == s.selHalf) s else s.copy(selBar = b, selHalf = h)
    }

    /** Sljedeća polovina / takt (u krug). */
    fun next() = change(save = false) { s ->
        if (s.bar(s.selBar).split && s.selHalf == 0) s.copy(selHalf = 1)
        else s.copy(selBar = (s.selBar + 1) % s.bars, selHalf = 0)
    }

    fun prev() = change(save = false) { s ->
        if (s.selHalf == 1) s.copy(selHalf = 0)
        else {
            val b = (s.selBar - 1 + s.bars) % s.bars
            s.copy(selBar = b, selHalf = if (s.bar(b).split) 1 else 0)
        }
    }

    private fun withBar(s: ChordsState, i: Int, f: (ChordBar) -> ChordBar): ChordsState {
        val list = s.chords.toMutableList()
        while (list.size <= i) list += ChordBar()
        list[i] = f(list[i])
        return s.copy(chords = list)
    }

    /** Akord izabranog takta (polovine); null = pauza. */
    fun setChord(c: Chord?) = change(pattern = true, undo = UndoHistory.EDIT) { s ->
        withBar(s, s.selBar) { b -> if (b.split && s.selHalf == 1) b.copy(b = c) else b.copy(a = c) }
    }

    /** Vrsta akorda izabranog takta (korijen ostaje); prazan takt dobije toniku. */
    fun setType(t: com.example.padsampler.model.ChordType) {
        val s = _state.value
        val c = (s.selected ?: Chord(s.root, t)).copy(type = t)
        setChord(c)
        preview(c)
    }

    /** Korijen izabranog akorda (vrsta ostaje; prazan takt: dur ili mol prema tonalitetu). */
    fun setChordRoot(root: Int) {
        val s = _state.value
        val c = s.selected?.copy(root = root) ?: Chord(root, if (s.minor) com.example.padsampler.model.ChordType.MIN else com.example.padsampler.model.ChordType.MAJ)
        setChord(c)
        preview(c)
    }

    /** Akord stupnja tonaliteta (trozvuk) u izabrani takt. */
    fun setDegree(degree: Int) {
        val s = _state.value
        val c = Chords.diatonic(s.root, s.minor, degree)
        setChord(c)
        preview(c)
    }

    /** ½: podijeli takt na dvije polovine (druga dobije isti akord) ili spoji (ostaje prva). */
    fun toggleSplit() = change(pattern = true, undo = UndoHistory.EDIT) { s ->
        val out = withBar(s, s.selBar) { b -> if (b.split) ChordBar(b.a) else ChordBar(b.a, b.a, split = true) }
        out.copy(selHalf = 0)
    }

    fun setBars(bars: Int) {
        if (bars !in ChordsLayout.BAR_OPTIONS) return
        change(pattern = true, undo = UndoHistory.EDIT) { s ->
            if (bars == s.bars) s else s.copy(bars = bars, selBar = s.selBar.coerceAtMost(bars - 1), selHalf = if (s.selBar < bars) s.selHalf else 0)
        }
    }

    fun setStyle(st: ChordStyle) = change(pattern = true, undo = UndoHistory.EDIT) { s -> if (s.style == st) s else s.copy(style = st) }

    /** Tonika: svi akordi progresije se transponuju za razliku. */
    fun setRoot(root: Int) = change(pattern = true, undo = UndoHistory.EDIT) { s ->
        val r = ((root % 12) + 12) % 12
        if (r == s.root) return@change s
        var d = r - s.root
        if (d > 6) d -= 12
        if (d < -6) d += 12
        s.copy(root = r, chords = s.chords.map { b -> b.copy(a = b.a?.transpose(d), b = b.b?.transpose(d)) })
    }

    fun setMinor(minor: Boolean) = change(pattern = true, undo = UndoHistory.EDIT) { s -> if (s.minor == minor) s else s.copy(minor = minor) }

    fun shiftOctave(delta: Int) = change(pattern = true) { s ->
        s.copy(octave = (s.octave + delta).coerceIn(ChordsLayout.MIN_OCTAVE, ChordsLayout.MAX_OCTAVE))
    }

    fun setSmooth(on: Boolean) = change(pattern = true) { it.copy(smooth = on) }
    fun setBass(on: Boolean) = change(pattern = true) { it.copy(bass = on) }
    fun setCategory(c: String) = change { it.copy(category = c) }

    /** Gotova progresija: zamijeni akorde i dužinu, mod (dur/mol) iz progresije, tonika ostaje. */
    fun applyProgression(p: ChordProgression) = change(pattern = true, undo = UndoHistory.EDIT) { s ->
        s.copy(
            minor = p.minor,
            bars = p.chords.size,
            chords = p.chords.map { (off, t) -> ChordBar(Chord((s.root + off) % 12, t)) },
            selBar = 0, selHalf = 0
        )
    }

    fun clearAll() = change(pattern = true, undo = UndoHistory.EDIT) { s ->
        if (s.chords.isEmpty()) s else s.copy(chords = emptyList(), selHalf = 0)
    }

    fun undo() = restore { history.undo(it) }
    fun redo() = restore { history.redo(it) }

    private fun restore(pick: (ChordsState) -> ChordsState?) {
        val h = pick(_state.value) ?: return
        change(pattern = true) { s ->
            s.copy(
                chords = h.chords, bars = h.bars, style = h.style, root = h.root, minor = h.minor,
                selBar = s.selBar.coerceAtMost(h.bars - 1), selHalf = 0
            )
        }
    }

    // ---------------------------------------------------------------- interno

    private inline fun change(
        save: Boolean = true,
        pattern: Boolean = false,
        undo: String? = null,
        crossinline f: (ChordsState) -> ChordsState
    ) {
        val before = _state.value
        val after = _state.updateAndGet { f(it) }
        if (after === before) return
        if (undo != null) history.record(before, undo)
        if (pattern) sendPattern()
        if (save) onChanged()
    }

    private fun sendPattern() {
        val s = _state.value
        val ev = Chords.pattern(s).sortedWith(compareBy({ it.tick }, { it.pitch }))
        val ticks = IntArray(ev.size * 3)
        val vel = FloatArray(ev.size)
        for ((i, e) in ev.withIndex()) {
            ticks[3 * i] = e.tick
            ticks[3 * i + 1] = e.len
            ticks[3 * i + 2] = e.pitch
            vel[i] = e.vel.coerceIn(0.05f, 1f)
        }
        NativeAudio.studioSetPattern(NativeAudio.PART_CHORDS, s.bars, ticks, vel)
    }
}
