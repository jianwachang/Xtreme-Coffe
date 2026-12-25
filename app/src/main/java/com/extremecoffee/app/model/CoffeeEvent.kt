package com.extremecoffee.app.model

/**
 * Un "Extreme Coffee" lanciato da un utente.
 * mode = "CERCHIA" (cerchia ristretta) oppure "AMICIZIA" (un caffè in amicizia, aperto a tutti)
 */
data class CoffeeEvent(
    val id: String = "",
    val launcherId: String = "",
    val launcherName: String = "",
    val barName: String = "",
    val barLat: Double = 0.0,
    val barLng: Double = 0.0,
    val minutes: Int = 15,
    val createdAt: Long = System.currentTimeMillis(),
    val mode: String = "CERCHIA",
    val offerCount: Int = 0,          // AMICIZIA: a quante persone si offre il caffè
    val acceptedCount: Int = 0,
    val invitedIds: List<String> = emptyList(),
    val launcherPhoto: String = "",   // avatar piccolo (base64) di chi ha lanciato
    val cancelled: Boolean = false,   // true se il lanciatore ha annullato l'Extreme Coffee
    val launcherArrived: Boolean = false,  // chi ha lanciato è sul posto (GPS o tasto "Sono arrivato")
    val completedAt: Long = 0L        // quando sono arrivati TUTTI, lanciatore compreso: timer chiuso (0 = in corso)
) {
    /** Millisecondi rimanenti prima della scadenza dell'Extreme Coffee (0 se sono già arrivati tutti) */
    fun remainingMillis(now: Long = System.currentTimeMillis()): Long =
        if (completedAt > 0L) 0L else (createdAt + minutes * 60_000L) - now

    /**
     * true quando ogni invitato che non ha rifiutato è sul posto (rilevato dalla posizione o dal
     * tasto "Sono arrivato"). Chi non ha ancora risposto conta come NON arrivato; se hanno
     * rifiutato tutti non è arrivato nessuno, quindi il timer prosegue.
     */
    fun allGuestsArrived(responses: List<InviteResponse>, locations: List<ParticipantLocation>): Boolean {
        val declined = responses.filter { it.eventId == id && it.status == "declined" }.map { it.fromId }.toSet()
        val expected = invitedIds.toSet() - declined - launcherId
        val arrived = locations.filter { it.arrived }.map { it.userId }.toSet()
        return expected.isNotEmpty() && arrived.containsAll(expected)
    }

    /** Il timer di chi ha lanciato si chiude quando ci sono sia lui sia tutti gli invitati non rifiutati. */
    fun everyoneArrived(responses: List<InviteResponse>, locations: List<ParticipantLocation>): Boolean =
        launcherArrived && allGuestsArrived(responses, locations)

    /** true se il punto è abbastanza vicino al bar da essere "sul posto". */
    fun isAtBar(lat: Double, lng: Double): Boolean {
        val r = FloatArray(1)
        android.location.Location.distanceBetween(lat, lng, barLat, barLng, r)
        return r[0] <= ARRIVAL_RADIUS_M
    }

    companion object {
        /** Distanza dal bar entro cui si è considerati arrivati. */
        const val ARRIVAL_RADIUS_M = 120f
    }
}

/** Posizione live di un partecipante in viaggio verso il bar */
data class ParticipantLocation(
    val userId: String = "",
    val name: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val arrived: Boolean = false,
    val updatedAt: Long = 0L,
    val photo: String = ""   // avatar (base64) del partecipante, per il segnaposto
)

/** Risposta di un invitato (accetta/rifiuta) verso chi ha lanciato il caffè */
data class InviteResponse(
    val eventId: String = "",
    val launcherId: String = "",
    val fromId: String = "",
    val fromName: String = "",
    val status: String = "",   // "accepted" oppure "declined"
    val updatedAt: Long = 0L,
    val barName: String = "",
    val distanceKm: Double = 0.0,  // quanto lontano è arrivato il partecipante (badge "amico vero")
    val auto: Boolean = false      // true = rifiuto automatico (l'invitato è rimasto fermo 5 minuti)
)

/** Utente registrato nel registro "users" (chi ha l'app). */
data class AppUser(
    val id: String = "",
    val name: String = "",
    val phone: String = ""
)
