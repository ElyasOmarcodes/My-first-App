package com.elyas.multiling

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * The spatial half of a keyboard decoder.
 *
 * Standard keyboards (Gboard, Samsung) do not decide what you typed from the
 * letter alone — they keep the touch POINT and score every nearby key by how
 * far the finger landed from its centre, then let the language model pick the
 * word. Gboard calls this its "spatial model": a Gaussian around each key
 * centre, combined with a language score to rank candidates.
 *
 * We keep the same shape, minus the learned covariances:
 *
 *  * [Tap] records where the finger actually landed, not just which key won.
 *  * [alternativesFor] turns a tap back into "which characters could this
 *    plausibly have been, and how unlikely is each" — normalised by key size,
 *    so it behaves the same on a phone and on a tablet.
 *  * [TOUCH_BIAS_Y] corrects the systematic offset every touch keyboard has
 *    to deal with: fingers land BELOW the point the user believes they are
 *    pressing, because the contact patch is centred under the fingertip while
 *    the user aims with what they can see above it.
 *
 * Costs are -ln of a likelihood, so they add up with the language model's.
 */
object SpatialModel {

    /** One key of the live layout: its centre and half-extents, in pixels. */
    class KeyBox(val ch: Char, val cx: Float, val cy: Float, val hw: Float, val hh: Float)

    /** Where a finger landed for one typed character. */
    class Tap(
        val ch: Char, val x: Float, val y: Float,
        /** Offset from the key centre in half-key units, for the touch model. */
        val offX: Float = 0f, val offY: Float = 0f
    )

    /**
     * Fingers land low. The user aims at what they can see in front of the
     * fingertip, but the digitiser reports the centroid of the contact patch,
     * which sits lower — so the raw point drifts toward the row below. A
     * fraction of a key height upward is the correction; the same trick is
     * why other keyboards feel "surer" under a fast thumb.
     */
    const val TOUCH_BIAS_Y = 0.22f

    /** How far touches scatter around the point aimed at, as a share of a
     *  key's width and height. */
    private const val SPREAD_X = 0.35f
    private const val SPREAD_Y = 0.30f
    /** The typed key always stays the likeliest reading of its own tap. */
    private const val LEAST = 0.45f

    /**
     * The letters this tap could have meant, likeliest first, each with -ln
     * of how much less likely it is than the key that was hit (0).
     *
     * Two things put a finger on the wrong key. It lands a little off, which
     * the distance from the touch to each key's centre measures (a Gaussian,
     * as in Gboard's spatial model); or it was aimed at the wrong neighbour
     * altogether, which happens about as often in each of the eight
     * directions, wherever the touch lies within the key.
     */
    fun alternativesFor(tap: Tap, keys: List<KeyBox>): List<Pair<Char, Float>> {
        val hit = keys.firstOrNull { it.ch == tap.ch } ?: return listOf(tap.ch to 0f)
        val out = ArrayList<Pair<Char, Float>>(12)
        out.add(tap.ch to 0f)
        fun far(k: KeyBox): Float {
            val dx = (tap.x - k.cx) / max(1e-3f, 2 * hit.hw) / SPREAD_X
            val dy = (tap.y - k.cy) / max(1e-3f, 2 * hit.hh) / SPREAD_Y
            return (dx * dx + dy * dy) / 2
        }
        val own = far(hit)
        for (k in keys) {
            if (k === hit) continue
            val gx = abs(k.cx - hit.cx) / (2 * hit.hw)
            val gy = abs(k.cy - hit.cy) / (2 * hit.hh)
            if (gx > 2.3f || gy > 1.4f) continue
            // a neighbour touches the key hit, by a side or a corner
            val aim = if (gx < 1.35f) 5.0f else 6.6f
            val g = max(far(k) - own, 0f)
            val cost = -ln(exp(-g) + exp(-aim))
            if (cost < 6.8f) out.add(k.ch to max(LEAST, cost))
        }
        out.sortBy { it.second }
        return out
    }
}
