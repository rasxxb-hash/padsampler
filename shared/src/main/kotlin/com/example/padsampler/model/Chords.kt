package com.example.padsampler.model

import kotlin.math.abs

/**
 * CHORDS (Studio, 3. 12. 2026): progresija akorda u tempu, svoj sintisajzer (dio motora PART_CHORDS).
 * Vidi SPECIFIKACIJA "CHORDS". Ovdje je sva teorija (akordi tonaliteta, imena, raspored glasova) i pravljenje
 * patterna iz progresije; čiste funkcije, bez motora.
 */

/** Vrsta akorda: intervali od korijena (polutonovi) i nastavak imena ("m7", "sus4"...). */
enum class ChordType(val suffix: String, val intervals: IntArray) {
    MAJ("", intArrayOf(0, 4, 7)),
    MIN("m", intArrayOf(0, 3, 7)),
    DIM("dim", intArrayOf(0, 3, 6)),
    AUG("aug", intArrayOf(0, 4, 8)),
    SUS2("sus2", intArrayOf(0, 2, 7)),
    SUS4("sus4", intArrayOf(0, 5, 7)),
    SIX("6", intArrayOf(0, 4, 7, 9)),
    MIN6("m6", intArrayOf(0, 3, 7, 9)),
    DOM7("7", intArrayOf(0, 4, 7, 10)),
    MAJ7("maj7", intArrayOf(0, 4, 7, 11)),
    MIN7("m7", intArrayOf(0, 3, 7, 10)),
    M7B5("m7b5", intArrayOf(0, 3, 6, 10)),
    DIM7("dim7", intArrayOf(0, 3, 6, 9)),
    ADD9("add9", intArrayOf(0, 4, 7, 14)),
    MADD9("m(add9)", intArrayOf(0, 3, 7, 14));

    /** Akord sa velikom tercom (rimski broj velikim slovima). */
    val major get() = 4 in intervals

    /** Natpis na dugmetu vrste ("maj" za dur, jer je nastavak prazan). */
    val label get() = if (this == MAJ) "maj" else suffix
}

/** Akord: korijen 0..11 (0 = C) i vrsta. */
data class Chord(val root: Int, val type: ChordType) {
    fun name(flats: Boolean = false): String = Chords.noteName(root, flats) + type.suffix
    fun transpose(semis: Int) = copy(root = ((root + semis) % 12 + 12) % 12)
}

/**
 * Jedan takt progresije: jedan akord (a) ili, kad je [split], dvije polovine (a = prva, b = druga).
 * null = pauza (ništa ne svira).
 */
data class ChordBar(val a: Chord? = null, val b: Chord? = null, val split: Boolean = false) {
    fun at(half: Int): Chord? = if (split && half == 1) b else a
    /** Akord koji zvuči u polovini (cijeli takt: a u obje). */
    val isEmpty get() = a == null && (!split || b == null)
}

/** Ritam sviranja akorda. */
enum class ChordStyle(val label: String) {
    HOLD("HOLD"), PULSE("PULSE"), STABS("STABS"), OFFBEAT("OFFBEAT"), EIGHTHS("8THS"), STRUM("STRUM"),
    ARP_UP("ARP UP"), ARP_UPDN("ARP UP/DN")
}

data class ChordsState(
    /** Zvuk (svoj sintisajzer, isti parametri kao Keys; arp uvijek ugašen). */
    val params: List<Float> = ChordsLayout.defaultParams(),
    val presetName: String = ChordsLayout.DEFAULT_PRESET,
    val root: Int = 0,                  // tonika 0..11
    val minor: Boolean = false,
    val bars: Int = 4,
    /** Taktovi progresije (može ih biti više od [bars]: skraćivanje ih ne briše). */
    val chords: List<ChordBar> = emptyList(),
    val style: ChordStyle = ChordStyle.HOLD,
    val octave: Int = 0,                // pomak raspona glasova u oktavama (-2..+2), 0 = oko C3..C4 (Ableton)
    val smooth: Boolean = true,         // voice leading: obrat najbliži prethodnom akordu
    val bass: Boolean = false,          // korijen oktavu ispod
    val category: String = "Chords",    // labela printa
    // ne sprema se: izabrani takt i polovina, Launchpad WRITE
    val selBar: Int = 0,
    val selHalf: Int = 0,
    val lpWrite: Boolean = false
) {
    fun bar(i: Int): ChordBar = chords.getOrNull(i) ?: ChordBar()
    val selected: Chord? get() = bar(selBar).at(selHalf)
    val flats: Boolean get() = Chords.useFlats(root, minor)
    fun hasContent() = (0 until bars).any { !bar(it).isEmpty }
}

/** Gotova progresija: akordi kao (polutonova od tonike, vrsta), jedan po taktu. */
class ChordProgression(val name: String, val minor: Boolean, val chords: List<Pair<Int, ChordType>>)

object Chords {
    private val SHARP = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val FLAT = listOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
    private val MAJOR_SCALE = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    private val MINOR_SCALE = intArrayOf(0, 2, 3, 5, 7, 8, 10)
    private val ROMAN = listOf("I", "II", "III", "IV", "V", "VI", "VII")

    fun noteName(pc: Int, flats: Boolean) = (if (flats) FLAT else SHARP)[((pc % 12) + 12) % 12]

    /** Tonaliteti koji se pišu sa b (F, Bb, Eb... dur; d, g, c, f... mol). */
    fun useFlats(root: Int, minor: Boolean): Boolean {
        val majorRoot = if (minor) (root + 3) % 12 else root
        return majorRoot in setOf(5, 10, 3, 8, 1, 6)   // F, Bb, Eb, Ab, Db, Gb
    }

    fun scale(minor: Boolean) = if (minor) MINOR_SCALE else MAJOR_SCALE

    /** Akord tonaliteta na stupnju 0..6: trozvuk ili (seventh) septakord, slaganjem terci iz skale. */
    fun diatonic(root: Int, minor: Boolean, degree: Int, seventh: Boolean = false): Chord {
        val sc = scale(minor)
        fun at(i: Int) = sc[i % 7] + 12 * (i / 7)
        val base = at(degree)
        val third = at(degree + 2) - base
        val fifth = at(degree + 4) - base
        val sev = at(degree + 6) - base
        val type = when {
            !seventh && third == 4 && fifth == 7 -> ChordType.MAJ
            !seventh && third == 3 && fifth == 7 -> ChordType.MIN
            !seventh && third == 3 && fifth == 6 -> ChordType.DIM
            !seventh -> ChordType.AUG
            third == 4 && sev == 11 -> ChordType.MAJ7
            third == 4 -> ChordType.DOM7
            fifth == 6 -> ChordType.M7B5
            else -> ChordType.MIN7
        }
        return Chord((root + base) % 12, type)
    }

    /** Stupanj (0..6) korijena u tonalitetu, ili null ako korijen nije u skali. */
    fun degreeOf(chordRoot: Int, root: Int, minor: Boolean): Int? {
        val iv = ((chordRoot - root) % 12 + 12) % 12
        val i = scale(minor).indexOf(iv)
        return if (i >= 0) i else null
    }

    /** Rimski broj ("V7", "ii", "bVII", "vii°"); null kad korijen nije ni u skali ni pola tona ispod stupnja. */
    fun roman(c: Chord, root: Int, minor: Boolean): String? {
        var prefix = ""
        var d = degreeOf(c.root, root, minor)
        if (d == null) {
            d = degreeOf((c.root + 1) % 12, root, minor) ?: return null
            prefix = "b"
        }
        val num = ROMAN[d]
        val base = if (c.type.major || c.type == ChordType.SUS2 || c.type == ChordType.SUS4) num else num.lowercase()
        val suffix = when (c.type) {
            ChordType.MAJ, ChordType.MIN -> ""
            ChordType.DIM -> "°"
            ChordType.AUG -> "+"
            ChordType.DIM7 -> "°7"
            ChordType.M7B5 -> "ø7"
            ChordType.MIN7 -> "7"
            ChordType.MIN6 -> "6"
            ChordType.MADD9 -> "add9"
            else -> c.type.suffix
        }
        return prefix + base + suffix
    }

    /** Funkcija stupnja: 0 tonika (I, iii, vi), 1 subdominanta (ii, IV), 2 dominanta (V, vii). */
    fun function(degree: Int) = when (degree) {
        1, 3 -> 1
        4, 6 -> 2
        else -> 0
    }

    /** Središte raspona glasova (MIDI nota): C3 (60, Ableton) + oktave. */
    fun center(octave: Int) = 60 + 12 * octave

    /** Akord u osnovnom položaju, korijen najbliži ispod/oko središta. */
    fun rootPosition(c: Chord, octave: Int): List<Int> {
        val center = center(octave)
        var r = center - 5 + ((c.root - (center - 5)) % 12 + 12) % 12   // korijen u [center-5, center+6]
        if (r > 127 - 14) r -= 12
        return c.type.intervals.map { (r + it).coerceIn(0, 127) }
    }

    /**
     * Glasovi akorda. smooth: od svih obrata (i pomaka za oktavu) u rasponu oko središta bira onaj najbliži
     * prethodnom akordu (najmanje pomjeranja glasova); bez prethodnog = osnovni položaj.
     */
    fun voicing(c: Chord, octave: Int, smooth: Boolean, prev: List<Int>?): List<Int> {
        val base = rootPosition(c, octave)
        if (!smooth || prev.isNullOrEmpty()) return base
        val center = center(octave)
        var best = base
        var bestCost = Int.MAX_VALUE
        val n = base.size
        for (inv in 0 until n) {
            val v = base.mapIndexed { i, p -> if (i < inv) p + 12 else p }.sorted()
            for (shift in intArrayOf(-12, 0, 12)) {
                val cand = v.map { it + shift }
                val mean = cand.sum() / n
                if (abs(mean - center - 3) > 8 || cand.first() < 24 || cand.last() > 108) continue
                // pomjeranje: svaka nota do najbliže note prethodnog akorda, i obrnuto
                val cost = cand.sumOf { p -> prev.minOf { abs(it - p) } } + prev.sumOf { p -> cand.minOf { abs(it - p) } }
                if (cost < bestCost) { bestCost = cost; best = cand }
            }
        }
        return best
    }

    /** Bas: korijen oktavu ispod najniže note akorda. */
    fun bassNote(c: Chord, voices: List<Int>): Int {
        val low = voices.minOrNull() ?: 48
        var b = low - 12 + ((c.root - (low - 12)) % 12 + 12) % 12
        if (b >= low - 4) b -= 12
        return b.coerceIn(0, 127)
    }

    // ---------------------------------------------------------------- pattern

    const val TICKS_PER_BEAT = 96
    const val TICKS_PER_BAR = 4 * TICKS_PER_BEAT

    /** Nota patterna u tickovima (96 po četvrtini). */
    data class Ev(val tick: Int, val len: Int, val pitch: Int, val vel: Float)

    /** Segment progresije: akord od [start] do [end] (tickovi u patternu). */
    data class Segment(val start: Int, val end: Int, val chord: Chord)

    fun segments(s: ChordsState): List<Segment> {
        val out = ArrayList<Segment>()
        for (i in 0 until s.bars) {
            val b = s.bar(i)
            val t = i * TICKS_PER_BAR
            if (b.split) {
                b.a?.let { out += Segment(t, t + TICKS_PER_BAR / 2, it) }
                b.b?.let { out += Segment(t + TICKS_PER_BAR / 2, t + TICKS_PER_BAR, it) }
            } else b.a?.let { out += Segment(t, t + TICKS_PER_BAR, it) }
        }
        return out
    }

    /**
     * Glasovi svakog segmenta redom. Prvi akord je u osnovnom položaju (sidro, da progresija ne "odluta" kroz
     * prolaze); SMOOTH: svaki sljedeći bira obrat najbliži prethodnom.
     */
    fun voicings(s: ChordsState, segs: List<Segment> = segments(s)): List<List<Int>> {
        val out = ArrayList<List<Int>>()
        var p: List<Int>? = null
        for (g in segs) {
            val v = voicing(g.chord, s.octave, s.smooth, p)
            out += v
            p = v
        }
        return out
    }

    /** Note patterna za motor (PART_CHORDS): ritam [ChordsState.style], prvi dob u taktu malo jači. */
    fun pattern(s: ChordsState): List<Ev> {
        val segs = segments(s)
        val voices = voicings(s, segs)
        val out = ArrayList<Ev>()
        for ((i, g) in segs.withIndex()) {
            val v = voices[i].sorted()
            val len = g.end - g.start
            fun vel(t: Int) = if (t % TICKS_PER_BAR == 0) 1f else 0.82f
            if (s.bass) out += Ev(g.start, len - 2, bassNote(g.chord, v), 0.9f)
            when (s.style) {
                ChordStyle.HOLD -> for (p in v) out += Ev(g.start, len - 2, p, 0.9f)
                ChordStyle.PULSE -> beats(g, TICKS_PER_BEAT) { t -> for (p in v) out += Ev(t, 88, p, vel(t)) }
                ChordStyle.STABS -> beats(g, TICKS_PER_BEAT) { t -> for (p in v) out += Ev(t, 20, p, vel(t)) }
                ChordStyle.OFFBEAT -> beats(g, TICKS_PER_BEAT) { t ->
                    val o = t + TICKS_PER_BEAT / 2
                    if (o < g.end) for (p in v) out += Ev(o, 20, p, 0.88f)
                }
                ChordStyle.EIGHTHS -> beats(g, TICKS_PER_BEAT / 2) { t -> for (p in v) out += Ev(t, 40, p, vel(t)) }
                ChordStyle.STRUM -> beats(g, TICKS_PER_BEAT) { t ->
                    val up = (t / TICKS_PER_BEAT) % 2 == 1          // 2. i 4. dob: odozgo (kao gitara)
                    val order = if (up) v.reversed() else v
                    for ((k, p) in order.withIndex()) {
                        val st = t + 4 * k
                        if (st < g.end) out += Ev(st, (TICKS_PER_BEAT - 6 - 4 * k).coerceAtLeast(12), p, vel(t) - 0.04f * k)
                    }
                }
                ChordStyle.ARP_UP, ChordStyle.ARP_UPDN -> {
                    val seq = if (s.style == ChordStyle.ARP_UP || v.size < 3) v else v + v.subList(1, v.size - 1).reversed()
                    var k = 0
                    beats(g, TICKS_PER_BEAT / 2) { t -> out += Ev(t, 44, seq[k % seq.size], if (k == 0) 0.95f else 0.8f); k++ }
                }
            }
        }
        return out.filter { it.len > 0 && it.pitch in 0..127 }
    }

    private inline fun beats(g: Segment, step: Int, f: (Int) -> Unit) {
        var t = g.start
        while (t < g.end) { f(t); t += step }
    }

    /** Segment koji svira na poziciji (tick u patternu), ili null (pauza). */
    fun chordAt(s: ChordsState, tick: Float): Segment? {
        val t = tick.toInt()
        return segments(s).firstOrNull { t >= it.start && t < it.end }
    }

    /** Sljedeći akord poslije pozicije (preskače pauze, ide u krug); null ako nema akorda. */
    fun nextAfter(s: ChordsState, tick: Float): Segment? {
        val segs = segments(s)
        if (segs.isEmpty()) return null
        val t = tick.toInt()
        return segs.firstOrNull { it.start > t } ?: segs.first()
    }

    // ---------------------------------------------------------------- gotove progresije

    val PROGRESSIONS = listOf(
        ChordProgression("Pop  I–V–vi–IV", false, listOf(0 to ChordType.MAJ, 7 to ChordType.MAJ, 9 to ChordType.MIN, 5 to ChordType.MAJ)),
        ChordProgression("Axis  vi–IV–I–V", false, listOf(9 to ChordType.MIN, 5 to ChordType.MAJ, 0 to ChordType.MAJ, 7 to ChordType.MAJ)),
        ChordProgression("50s  I–vi–IV–V", false, listOf(0 to ChordType.MAJ, 9 to ChordType.MIN, 5 to ChordType.MAJ, 7 to ChordType.MAJ)),
        ChordProgression(
            "Canon  I–V–vi–iii–IV–I–IV–V", false,
            listOf(0, 7, 9, 4, 5, 0, 5, 7).zip(listOf(0, 0, 1, 1, 0, 0, 0, 0)) { r, m -> r to if (m == 1) ChordType.MIN else ChordType.MAJ }
        ),
        ChordProgression("Jazz  ii–V–I", false, listOf(2 to ChordType.MIN7, 7 to ChordType.DOM7, 0 to ChordType.MAJ7, 0 to ChordType.MAJ7)),
        ChordProgression(
            "12-bar Blues", false,
            listOf(0, 0, 0, 0, 5, 5, 0, 0, 7, 5, 0, 7).map { it to ChordType.DOM7 }
        ),
        ChordProgression("Minor  i–VI–III–VII", true, listOf(0 to ChordType.MIN, 8 to ChordType.MAJ, 3 to ChordType.MAJ, 10 to ChordType.MAJ)),
        ChordProgression("Minor  i–iv–V–i", true, listOf(0 to ChordType.MIN, 5 to ChordType.MIN, 7 to ChordType.MAJ, 0 to ChordType.MIN)),
        ChordProgression("Andalusian  i–VII–VI–V", true, listOf(0 to ChordType.MIN, 10 to ChordType.MAJ, 8 to ChordType.MAJ, 7 to ChordType.MAJ))
    )
}

object ChordsLayout {
    val BAR_OPTIONS = listOf(1, 2, 4, 8, 12, 16)
    const val MAX_BARS = 16
    const val MIN_OCTAVE = -2
    const val MAX_OCTAVE = 2
    const val DEFAULT_PRESET = "Warm Pad"
    val CATEGORIES = listOf("Chords", "Keys", "Pads", "Strings", "Brass", "Synth")

    /** Zvuk bez preseta: Init sa ugašenim arpom (CHORDS sam pravi ritam). */
    fun defaultParams(): List<Float> = SynthParams.defaults().toMutableList().also { it[SynthParams.ARP_ON] = 0f }

    // Launchpad (CHORDS): redovi 7..1 x kolone 0..6 = varijanta x stupanj; red 0 = funkcije
    const val COL_PLAY = 0
    const val COL_OCT_DOWN = 1
    const val COL_OCT_UP = 2
    const val COL_WRITE = 7

    /** Akord pada (red 1..7, kolona 0..6) u tonalitetu stanja; null = pad bez akorda. */
    fun lpChord(s: ChordsState, row: Int, col: Int): Chord? {
        if (row !in 1..7 || col !in 0..6) return null
        val tri = Chords.diatonic(s.root, s.minor, col)
        return when (row) {
            7, 1 -> tri
            6 -> Chords.diatonic(s.root, s.minor, col, seventh = true)
            5 -> tri.copy(type = ChordType.SUS2)
            4 -> tri.copy(type = ChordType.SUS4)
            3 -> tri.copy(type = if (tri.type == ChordType.MIN) ChordType.MADD9 else ChordType.ADD9)
            2 -> tri.copy(
                type = when (tri.type) {
                    ChordType.MIN -> ChordType.MIN6
                    ChordType.DIM -> ChordType.DIM7
                    else -> ChordType.SIX
                }
            )
            else -> null
        }
    }

    /** Pomak oktave pada (red 1 = trozvuk oktavu niže). */
    fun lpOctaveShift(row: Int) = if (row == 1) -1 else 0
}
