package com.amchogoem.tiatr.model

data class TiatrSchedule(
    val generatedAt: String,
    val targetVenue: String,
    val windowMonths: List<String>,
    val shows: List<TiatrShow>
)

data class TiatrShow(
    val title: String,
    val director: String?,
    val date: String,
    val time: String?,
    val venue: String,
    val taluka: String?,
    val bookingPhone: String?,
    val ticketInfo: String?,
    val thumbnailPath: String?,
    val source: String?,
    val verified: Boolean
) {
    val yearMonth: String
        get() = if (date.length >= 7) date.substring(0, 7) else ""

    fun shortVenueLabel(): String {
        val v = venue.lowercase()
        return when {
            "pai" in v || "ravindra bhavan, margao" in v -> "Pai Hall"
            "gvn" in v || "g.v.n" in v || "gomantak" in v -> "GVN Margao"
            "sanvordem" in v || "curchorem" in v -> "Sanvordem"
            "vasco" in v || "baina" in v -> "Vasco"
            "canacona" in v -> "Canacona"
            else -> venue
        }
    }

    fun phoneNumbers(): List<String> {
        if (bookingPhone.isNullOrBlank()) return emptyList()
        return bookingPhone
            .split("/", ",", "|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}
