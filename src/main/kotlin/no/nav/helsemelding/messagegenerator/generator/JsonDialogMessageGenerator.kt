package no.nav.helsemelding.messagegenerator.generator

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.json.Json
import no.nav.helsemelding.jsonschema.core.model.OutgoingDialogMessage
import no.nav.helsemelding.jsonschema.core.model.OutgoingDialogMessageType
import no.nav.helsemelding.messagegenerator.publisher.MessagePublisher
import no.nav.helsemelding.messagegenerator.util.readFileToList
import no.nav.helsemelding.messagegenerator.util.readFileToString
import kotlin.random.Random
import kotlin.uuid.Uuid

class JsonDialogMessageGenerator(
    private val messagePublisher: MessagePublisher,
    private val messages: List<String> = readFileToList("messages.txt").orEmpty(),
    private val patientIdents: List<String> = readFileToList("patient-idents.txt").orEmpty(),
    private val providerIds: List<String> = readFileToList("provider-ids.txt").orEmpty(),
    private val attachment: String? = readFileToString("attachment.txt"),
    private val random: Random = Random.Default
) {
    private val json = Json { encodeDefaults = true }

    fun generateMessages(scope: CoroutineScope) =
        flowOf(Unit)
            .onEach { publishNext() }
            .flowOn(Dispatchers.IO)
            .launchIn(scope)

    internal fun buildMessage(
        id: Uuid,
        type: OutgoingDialogMessageType,
        attachment: String? = null,
        patientIdent: String? = null,
        providerId: Uuid? = null,
        message: String? = null
    ) = OutgoingDialogMessage(
        version = 1,
        id = id,
        patientIdent = patientIdent ?: patientIdents.random(),
        providerId = providerId?.toString() ?: providerIds.random(),
        conversationReference = null,
        type = type,
        message = message ?: messages.random(),
        attachment = attachment
    )

    suspend fun publishNext(
        type: OutgoingDialogMessageType,
        patientIdent: String? = null,
        providerId: Uuid? = null,
        message: String? = null
    ) {
        val uuid = Uuid.random()
        val outgoingMessage = buildMessage(
            id = uuid,
            type = type,
            patientIdent = patientIdent,
            providerId = providerId,
            message = message ?: "This is a test message from Nav"
        )
        val validJson = json.encodeToString(OutgoingDialogMessage.serializer(), outgoingMessage)
        messagePublisher.publish(uuid.toString(), validJson)
    }

    internal suspend fun publishNext() {
        val uuid = Uuid.random()
        val message = buildMessage(
            id = uuid,
            type = OutgoingDialogMessageType.entries.random(),
            attachment = if (random.nextBoolean()) attachment else null
        )
        val validJson = json.encodeToString(OutgoingDialogMessage.serializer(), message)
        when (random.nextInt(10)) {
            0 -> messagePublisher.publish(uuid.toString(), "{ invalid json {{{")
            1 -> messagePublisher.publish(uuid.toString(), """{"foo": "bar"}""")
            2 -> messagePublisher.publishWithoutHeader(uuid.toString(), validJson)
            else -> messagePublisher.publish(uuid.toString(), validJson)
        }
    }

    internal companion object {
        val supportedTypes = setOf(
            OutgoingDialogMessageType.MEETING_INVITATION_2,
            OutgoingDialogMessageType.PATIENT_REQUEST,
            OutgoingDialogMessageType.NAV_INFORMATION
        )
        val supportedTypeNames = supportedTypes.joinToString { it.name }
    }
}
