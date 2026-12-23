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
    val cancelled: Boolean = false    // true se il lanciatore ha annullato l'Extreme Coffee
) {
    /** Millisecondi rimanenti prima della scadenza dell'Extreme Coffee */
    fun remainingMillis(now: Long = System.currentTimeMillis()): Long =
        (createdAt + minutes * 60_000L) - now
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
