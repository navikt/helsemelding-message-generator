package no.nav.helsemelding.messagegenerator.scheduler

import kotlinx.coroutines.CoroutineScope
import no.nav.helsemelding.messagegenerator.config.Config
import no.nav.helsemelding.messagegenerator.generator.Edi1MessageGenerator
import no.nav.helsemelding.messagegenerator.generator.IncomingMessageGenerator
import no.nav.helsemelding.messagegenerator.generator.JsonDialogMessageGenerator
import no.nav.helsemelding.messagegenerator.generator.XmlDialogMessageGenerator

class SchedulerService(
    scope: CoroutineScope,
    config: Config,
    xmlDialogMessageGenerator: XmlDialogMessageGenerator,
    jsonDialogMessageGenerator: JsonDialogMessageGenerator,
    incomingMessageGenerator: IncomingMessageGenerator,
    edi1MessageGenerator: Edi1MessageGenerator
) {
    val xmlDialogMessages = ManagedScheduler(
        name = "xml-dialog-messages",
        initialEnabled = config.kafka.topics.dialogMessageXml.enabled,
        initialInterval = config.kafka.topics.dialogMessageXml.interval,
        scope = scope,
        action = {
            xmlDialogMessageGenerator.generateMessages(scope)
        }
    )

    val jsonDialogMessages = ManagedScheduler(
        name = "json-dialog-messages",
        initialEnabled = config.kafka.topics.dialogMessageJson.enabled,
        initialInterval = config.kafka.topics.dialogMessageJson.interval,
        scope = scope,
        action = {
            jsonDialogMessageGenerator.generateMessages(scope)
        }
    )

    val incomingMessages = ManagedScheduler(
        name = "incoming-messages",
        initialEnabled = config.incomingMessages.enabled,
        initialInterval = config.incomingMessages.interval,
        scope = scope,
        action = {
            incomingMessageGenerator.generateIncomingMessage()
        }
    )

    val edi1Messages = ManagedScheduler(
        name = "incoming-edi1-messages",
        initialEnabled = config.edi1IncomingMessages.enabled,
        initialInterval = config.edi1IncomingMessages.interval,
        scope = scope,
        action = edi1MessageGenerator::generateMessage
    )

    suspend fun init() {
        xmlDialogMessages.init()
        jsonDialogMessages.init()
        incomingMessages.init()
        edi1Messages.init()
    }
}
