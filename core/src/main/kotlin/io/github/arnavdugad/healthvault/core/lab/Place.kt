package io.github.arnavdugad.healthvault.core.lab

/** Whether a result lies outside the range its own laboratory printed, or differs from the answer it expects. */
val RangeStatus.outside get() = this == RangeStatus.ABOVE || this == RangeStatus.BELOW || this == RangeStatus.DIFFERS

/** The parts of the body the map draws, and the tests that are shown there. */
enum class Place(vararg val groups: LabGroup) {
    BLOOD(LabGroup.BLOOD), HEART(LabGroup.HEART), LUNGS, LIVER(LabGroup.LIVER), KIDNEYS(LabGroup.KIDNEY), THYROID(LabGroup.THYROID), PANCREAS(LabGroup.SUGAR, LabGroup.PANCREAS),
    GUT(LabGroup.VITAMINS), BONES(LabGroup.BONE), DEFENCES(LabGroup.INFLAMMATION), URINE(LabGroup.URINE);

    companion object {
        /** Tests that belong to no single part have no place and are listed beside the figure. */
        fun of(group: LabGroup): Place? = entries.firstOrNull { group in it.groups }
    }
}

/** What the latest results of one part say together. It only counts what the laboratories printed; it rates nothing itself. */
data class PlaceLook(val tests: Int, val outside: Int, val status: RangeStatus) {
    companion object {
        fun of(latest: List<RangeStatus>): PlaceLook {
            val above = latest.count { it == RangeStatus.ABOVE }; val below = latest.count { it == RangeStatus.BELOW }; val differs = latest.count { it == RangeStatus.DIFFERS }
            val status = when {
                differs > 0 || above > 0 && below > 0 -> RangeStatus.DIFFERS
                above > 0 -> RangeStatus.ABOVE
                below > 0 -> RangeStatus.BELOW
                latest.any { it == RangeStatus.WITHIN } -> RangeStatus.WITHIN
                else -> RangeStatus.UNKNOWN
            }
            return PlaceLook(latest.size, above + below + differs, status)
        }
    }
}
