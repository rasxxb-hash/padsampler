package com.example.padsampler.data

import com.example.padsampler.model.Chord
import com.example.padsampler.model.ChordBar
import com.example.padsampler.model.ChordStyle
import com.example.padsampler.model.ChordType
import com.example.padsampler.model.ChordsLayout
import com.example.padsampler.model.ChordsState
import com.example.padsampler.model.SynthParams
import org.json.JSONArray
import org.json.JSONObject

/** CHORDS stanje (zvuk + progresija) u JSON: pads.json (sesija i printani pad). */
object ChordsJson {
    fun toJson(s: ChordsState): JSONObject = JSONObject()
        .put("version", 1)
        .put("params", KeysJson.paramsToJson(s.params))
        .put("preset", s.presetName)
        .put("root", s.root)
        .put("minor", s.minor)
        .put("bars", s.bars)
        .put("style", s.style.name)
        .put("octave", s.octave)
        .put("smooth", s.smooth)
        .put("bass", s.bass)
        .put("category", s.category)
        // takt: [] pauza, ["C", "MAJ"] = [korijen, vrsta], podijeljen: {"a": [..], "b": [..]}
        .put("chords", JSONArray(s.chords.map { b ->
            if (b.split) JSONObject().put("a", chordJson(b.a)).put("b", chordJson(b.b)) else chordJson(b.a)
        }))

    private fun chordJson(c: Chord?): JSONArray = if (c == null) JSONArray() else JSONArray(listOf(c.root, c.type.name))

    private fun chordFrom(a: JSONArray?): Chord? {
        if (a == null || a.length() < 2) return null
        val root = a.optInt(0, -1)
        val type = runCatching { ChordType.valueOf(a.optString(1)) }.getOrNull() ?: return null
        return if (root in 0..11) Chord(root, type) else null
    }

    fun fromJson(o: JSONObject?): ChordsState? {
        if (o == null) return null
        return try {
            val arr = o.optJSONArray("chords") ?: JSONArray()
            val bars = (0 until minOf(arr.length(), ChordsLayout.MAX_BARS)).map { i ->
                val obj = arr.optJSONObject(i)
                if (obj != null) ChordBar(chordFrom(obj.optJSONArray("a")), chordFrom(obj.optJSONArray("b")), split = true)
                else ChordBar(chordFrom(arr.optJSONArray(i)))
            }
            val params = KeysJson.paramsFromJson(o.optJSONArray("params")).toMutableList()
            params[SynthParams.ARP_ON] = 0f
            ChordsState(
                params = params,
                presetName = o.optString("preset", ChordsLayout.DEFAULT_PRESET),
                root = o.optInt("root", 0).coerceIn(0, 11),
                minor = o.optBoolean("minor", false),
                bars = o.optInt("bars", 4).let { if (it in ChordsLayout.BAR_OPTIONS) it else 4 },
                chords = bars,
                style = runCatching { ChordStyle.valueOf(o.optString("style", "HOLD")) }.getOrDefault(ChordStyle.HOLD),
                octave = o.optInt("octave", 0).coerceIn(ChordsLayout.MIN_OCTAVE, ChordsLayout.MAX_OCTAVE),
                smooth = o.optBoolean("smooth", true),
                bass = o.optBoolean("bass", false),
                category = o.optString("category", "Chords").ifBlank { "Chords" }
            )
        } catch (e: Exception) {
            null
        }
    }
}
