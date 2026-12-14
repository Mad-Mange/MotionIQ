package se.motioniq.core

/** Only vectors and the conditions they were recorded under. Never raw data. */
class ShakeProfile(
    val positive: List<DoubleArray>,
    val negative: List<DoubleArray>,
    val sensitivity: Sensitivity,
    val sampleRateHz: Int,
    val sensorType: Int = SENSOR_ACCELEROMETER,
    val version: Int = VERSION,
) {
    private val model by lazy { PersonalShake(positive, negative) }

    val isUsable: Boolean
        get() = version == VERSION &&
            sensorType == SENSOR_ACCELEROMETER &&
            positive.size >= PersonalShake.MIN_EXAMPLES &&
            negative.size >= PersonalShake.MIN_EXAMPLES &&
            (positive + negative).all { ShakeFeatures.isValid(it) }

    fun fits(settings: AppSettings): Boolean =
        isUsable && sensitivity == settings.sensitivity && sampleRateHz == settings.sampleRateHz

    fun accepts(v: DoubleArray): Boolean = model.accepts(v)

    fun withNegative(v: DoubleArray) = ShakeProfile(
        positive,
        (negative + listOf(v)).takeLast(MAX_NEGATIVE),
        sensitivity,
        sampleRateHz,
        sensorType,
        version,
    )

    companion object {
        const val VERSION = 1
        const val MAX_NEGATIVE = 40

        /** Same value as Sensor.TYPE_ACCELEROMETER. */
        const val SENSOR_ACCELEROMETER = 1
    }
}

data class ShadowCount(val baseline: Int = 0, val model: Int = 0)

/**
 * Active profile, candidate and previous one. The candidate controls nothing until the user activates
 * it, but is compared with the basic rule in shadow mode.
 */
data class ProfileBook(
    val active: ShakeProfile? = null,
    val candidate: ShakeProfile? = null,
    val previous: ShakeProfile? = null,
    /** False means standard mode even if a profile is saved. */
    val personal: Boolean = false,
    val shadow: ShadowCount = ShadowCount(),
) {
    val isEmpty: Boolean get() = active == null && candidate == null && previous == null
    val canUndo: Boolean get() = previous != null

    /** The profile that controls turning on, if personal mode is chosen and the settings match. */
    fun governing(settings: AppSettings): ShakeProfile? =
        active?.takeIf { personal && it.fits(settings) }

    /** The profile that is only compared. */
    fun shadowed(settings: AppSettings): ShakeProfile? =
        (candidate ?: active?.takeIf { !personal })?.takeIf { it.fits(settings) }

    /** The profile that an explicitly marked mistake would be added to. */
    fun correctable(settings: AppSettings): ShakeProfile? =
        (candidate ?: active)?.takeIf { it.fits(settings) }

    fun calibrated(profile: ShakeProfile) = copy(candidate = profile, shadow = ShadowCount())

    /** The user has explicitly said the gesture was wrong. The active profile is left alone. */
    fun rejected(v: DoubleArray): ProfileBook {
        val base = candidate ?: active ?: return this
        return copy(candidate = base.withNegative(v), shadow = ShadowCount())
    }

    fun activateCandidate(): ProfileBook {
        val next = candidate ?: return this
        return copy(
            active = next,
            candidate = null,
            previous = active,
            personal = true,
            shadow = ShadowCount(),
        )
    }

    fun discardCandidate() = copy(candidate = null, shadow = ShadowCount())

    fun usePersonal(on: Boolean) = copy(personal = on && active != null, shadow = ShadowCount())

    fun undo(): ProfileBook {
        val back = previous ?: return this
        return copy(active = back, previous = null, shadow = ShadowCount())
    }

    fun counted(modelAccepted: Boolean) =
        copy(shadow = ShadowCount(shadow.baseline + 1, shadow.model + if (modelAccepted) 1 else 0))
}

/** Text format for local storage. Broken text gives null instead of a crash. */
object ProfileCodec {
    fun encode(p: ShakeProfile): String = listOf(
        p.version.toString(),
        p.sensorType.toString(),
        p.sensitivity.name,
        p.sampleRateHz.toString(),
        rows(p.positive),
        rows(p.negative),
    ).joinToString(";")

    fun decode(text: String): ShakeProfile? = runCatching {
        val parts = text.split(";")
        require(parts.size == 6)
        ShakeProfile(
            version = parts[0].toInt(),
            sensorType = parts[1].toInt(),
            sensitivity = Sensitivity.valueOf(parts[2]),
            sampleRateHz = parts[3].toInt(),
            positive = vectors(parts[4]),
            negative = vectors(parts[5]),
        ).also { require(it.isUsable) }
    }.getOrNull()

    private fun rows(v: List<DoubleArray>) = v.joinToString("|") { it.joinToString(",") }

    private fun vectors(text: String) =
        text.split("|").map { row -> row.split(",").map { it.toDouble() }.toDoubleArray() }
}
