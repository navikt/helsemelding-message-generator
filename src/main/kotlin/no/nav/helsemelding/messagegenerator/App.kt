package no.nav.helsemelding.messagegenerator

import arrow.continuations.SuspendApp
import arrow.continuations.ktor.server
import arrow.core.raise.result
import arrow.fx.coroutines.resourceScope
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.server.application.Application
import io.ktor.server.netty.Netty
import io.ktor.utils.io.CancellationException
import io.micrometer.prometheus.PrometheusMeterRegistry
import kotlinx.coroutines.awaitCancellation
import no.nav.helsemelding.messagegenerator.generator.Edi1MessageGenerator
import no.nav.helsemelding.messagegenerator.generator.IncomingMessageGenerator
import no.nav.helsemelding.messagegenerator.generator.JsonDialogMessageGenerator
import no.nav.helsemelding.messagegenerator.generator.XmlDialogMessageGenerator
import no.nav.helsemelding.messagegenerator.plugin.configureContentNegotiation
import no.nav.helsemelding.messagegenerator.plugin.configureMetrics
import no.nav.helsemelding.messagegenerator.plugin.configureRoutes
import no.nav.helsemelding.messagegenerator.publisher.JsonDialogMessagePublisher
import no.nav.helsemelding.messagegenerator.publisher.XmlDialogMessagePublisher
import no.nav.helsemelding.messagegenerator.scheduler.SchedulerService
import no.nav.helsemelding.messagegenerator.util.coroutineScope

private val log = KotlinLogging.logger {}

fun main() = SuspendApp {
    result {
        resourceScope {
            val deps = dependencies()
            val scope = coroutineScope(coroutineContext)

            val xmlDialogMessagePublisher = XmlDialogMessagePublisher(deps.kafkaPublisher)
            val xmlDialogMessageGenerator = XmlDialogMessageGenerator(xmlDialogMessagePublisher)

            val jsonDialogMessagePublisher = JsonDialogMessagePublisher(deps.jsonKafkaPublisher)
            val jsonDialogMessageGenerator = JsonDialogMessageGenerator(jsonDialogMessagePublisher)

            val incomingMessageGenerator = IncomingMessageGenerator(deps.ediAdapterClient)
            val edi1MessageGenerator = Edi1MessageGenerator(deps.edi1HttpClient)

            val schedulerService = SchedulerService(
                scope = scope,
                config = config(),
                xmlDialogMessageGenerator = xmlDialogMessageGenerator,
                jsonDialogMessageGenerator = jsonDialogMessageGenerator,
                incomingMessageGenerator = incomingMessageGenerator,
                edi1MessageGenerator = edi1MessageGenerator
            )

            server(
                Netty,
                port = config().server.port.value,
                preWait = config().server.preWait,
                module = messageGeneratorModule(
                    deps.meterRegistry,
                    xmlDialogMessageGenerator,
                    jsonDialogMessageGenerator,
                    incomingMessageGenerator,
                    edi1MessageGenerator,
                    schedulerService
                )
            )

            schedulerService.init()

            awaitCancellation()
        }
    }
        .onFailure { error -> if (error !is CancellationException) logError(error) }
}

internal fun messageGeneratorModule(
    meterRegistry: PrometheusMeterRegistry,
    xmlDialogMessageGenerator: XmlDialogMessageGenerator,
    jsonDialogMessageGenerator: JsonDialogMessageGenerator,
    incomingMessageGenerator: IncomingMessageGenerator,
    edi1MessageGenerator: Edi1MessageGenerator,
    schedulerService: SchedulerService
): Application.() -> Unit {
    return {
        configureMetrics(meterRegistry)
        configureContentNegotiation()
        configureRoutes(
            meterRegistry,
            xmlDialogMessageGenerator,
            jsonDialogMessageGenerator,
            incomingMessageGenerator,
            edi1MessageGenerator,
            schedulerService
        )
    }
}

private fun logError(t: Throwable) = log.error { "Shutdown message-generator due to: ${t.stackTraceToString()}" }
