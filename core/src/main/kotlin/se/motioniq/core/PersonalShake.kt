package se.motioniq.core

import kotlin.math.pow
import kotlin.math.sqrt

/** Kalibrerad klassificerare med närmaste medelvektor. Indata är redan normerad med fasta skalor. */
class PersonalShake(yes: List<DoubleArray>, no: List<DoubleArray>) {
    private val positive = center(yes)
    private val negative = center(no)

    fun accepts(v: DoubleArray): Boolean {
        require(v.size == ShakeFeatures.SIZE)
        val d = distance(v, positive)
        return d <= MAX_DISTANCE && d + MARGIN < distance(v, negative)
    }

    private fun distance(v: DoubleArray, c: DoubleArray) = sqrt(v.indices.sumOf { (v[it] - c[it]).pow(2) })

    private fun center(rows: List<DoubleArray>): DoubleArray {
        require(rows.size >= MIN_EXAMPLES && rows.all { ShakeFeatures.isValid(it) })
        return DoubleArray(ShakeFeatures.SIZE) { i -> rows.map { it[i] }.average() }
    }

    companion object {
        const val MIN_EXAMPLES = 5
        const val MAX_DISTANCE = 0.7
        const val MARGIN = 0.10
    }
}
