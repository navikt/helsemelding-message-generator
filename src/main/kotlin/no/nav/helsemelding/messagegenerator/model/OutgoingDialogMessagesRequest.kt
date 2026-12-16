package no.nav.helsemelding.messagegenerator.model

import kotlinx.serialization.Serializable
import no.nav.helsemelding.jsonschema.core.model.OutgoingDialogMessageType
import kotlin.uuid.Uuid

@Serializable
data class OutgoingDialogMessagesRequest(
    val type: OutgoingDialogMessageType = OutgoingDialogMessageType.PATIENT_REQUEST,
    val patientIdent: String? = null,
    val providerId: Uuid? = null,
    val message: String? = null
)
