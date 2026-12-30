package io.github.arnavdugad.healthvault.core.util

data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
    override fun compareTo(other: Version) = compareValuesBy(this, other, Version::major, Version::minor, Version::patch)
    override fun toString() = "$major.$minor.$patch"
    companion object {
        fun parse(s: String): Version? = Regex("^v?(\\d{1,5})\\.(\\d{1,5})(?:\\.(\\d{1,5}))?$").find(s.trim())?.let { m -> Version(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].ifEmpty { "0" }.toInt()) }
    }
}
