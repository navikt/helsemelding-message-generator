package no.nav.helsemelding.messagegenerator.generator

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import no.nav.helsemelding.messagegenerator.config
import kotlin.uuid.Uuid

private val log = KotlinLogging.logger {}

class Edi1MessageGenerator(
    private val edi1HttpClient: HttpClient
) {
    private val url = config().edi1IncomingMessages.url

    private val endpoint = Url(url)
    private val messageTemplate = IncomingMessageTemplate()
    private var nextMessageHasAttachment = true

    suspend fun generateMessage() {
        val addAttachment = nextMessageHasAttachment
        nextMessageHasAttachment = !addAttachment
        postMessage(addAttachment)
    }

    suspend fun generateMessageWithAttachment(): HttpStatusCode = postMessage(addAttachment = true)

    private suspend fun postMessage(addAttachment: Boolean): HttpStatusCode {
        val msgId = Uuid.random().toString()
        val xml = messageTemplate.render(
            messageId = msgId,
            patientName = "Test",
            message = "Syntetisk EDI 1.0-melding. Testreferanse: $msgId.",
            attachmentsCount = if (addAttachment) 1 else 0
        )
        val response = edi1HttpClient.post(endpoint) {
            setBody(TextContent(xml, ContentType.Application.Xml))
        }
        val status = response.status
        when (status) {
            HttpStatusCode.Accepted ->
                log.info { "Inbound Message Service accepted EDI 1.0 message: msgId=$msgId attachment=$addAttachment" }

            else ->
                log.error { "Inbound Message Service did not accept EDI 1.0 message: msgId=$msgId (HTTP: ${status.value})" }
        }
        return status
    }
}
