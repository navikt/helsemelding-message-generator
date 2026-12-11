package no.nav.helsemelding.messagegenerator.generator

import no.nav.helsemelding.messagegenerator.util.nowWithOffset
import no.nav.helsemelding.messagegenerator.util.readFileToString
import no.nav.helsemelding.messagegenerator.util.replaceInTemplate

internal class IncomingMessageTemplate(
    private val template: String = checkNotNull(readFileToString("templates/incomingMessage.xml")),
    private val attachmentTemplate: String = checkNotNull(readFileToString("templates/attachment.xml"))
) {
    fun render(messageId: String, patientName: String, message: String, attachmentsCount: Int): String =
        replaceInTemplate(
            template,
            mapOf(
                "{genDate}" to nowWithOffset(),
                "{messageId}" to messageId,
                "{senderHerId}" to EPJ_HERID,
                "{receiverHerId}" to FAGSYSTEM_HERID,
                "{patientName}" to patientName,
                "{message}" to message,
                "{attachments}" to (1..attachmentsCount).joinToString("\n") { index ->
                    replaceInTemplate(attachmentTemplate, mapOf("{index}" to index.toString()))
                }
            )
        )
}
