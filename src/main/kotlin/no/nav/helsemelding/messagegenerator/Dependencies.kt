package no.nav.helsemelding.messagegenerator

import arrow.fx.coroutines.ExitCase
import arrow.fx.coroutines.ResourceScope
import arrow.fx.coroutines.await.awaitAll
import io.github.nomisRev.kafka.publisher.KafkaPublisher
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.micrometer.prometheus.PrometheusConfig.DEFAULT
import io.micrometer.prometheus.PrometheusMeterRegistry
import no.nav.helsemelding.ediadapter.client.EdiAdapterClient
import no.nav.helsemelding.ediadapter.client.HttpEdiAdapterClient
import no.nav.helsemelding.ediadapter.client.scopedAuthHttpClient
import no.nav.helsemelding.messagegenerator.config.EdiAdapter
import no.nav.helsemelding.messagegenerator.config.Kafka
import no.nav.helsemelding.messagegenerator.config.Scope

private val log = KotlinLogging.logger {}

data class Dependencies(
    val meterRegistry: PrometheusMeterRegistry,
    val kafkaPublisher: KafkaPublisher<String?, ByteArray>,
    val jsonKafkaPublisher: KafkaPublisher<String?, String>,
    val ediAdapterClient: EdiAdapterClient,
    val edi1HttpClient: HttpClient
)

internal suspend fun ResourceScope.metricsRegistry(): PrometheusMeterRegistry =
    install({ PrometheusMeterRegistry(DEFAULT) }) { p, _: ExitCase ->
        p.close().also { log.info { "Closed prometheus registry" } }
    }

internal suspend fun ResourceScope.kafkaPublisher(kafka: Kafka): KafkaPublisher<String?, ByteArray> =
    install({ KafkaPublisher(kafka.toPublisherSettings()) }) { p, _: ExitCase ->
        p.close().also { log.info { "Closed kafka publisher" } }
    }

internal suspend fun ResourceScope.ediAdapterClient(ediAdapter: EdiAdapter): EdiAdapterClient =
    install({ HttpEdiAdapterClient(scopedAuthHttpClient(ediAdapter.scope.value)) }) { p, _: ExitCase ->
        p.close().also { log.info { "Closed Edi Adapter Client" } }
    }

internal suspend fun ResourceScope.jsonKafkaPublisher(kafka: Kafka): KafkaPublisher<String?, String> =
    install({ KafkaPublisher(kafka.toJsonPublisherSettings()) }) { p, _: ExitCase ->
        p.close().also { log.info { "Closed JSON kafka publisher" } }
    }

private suspend fun ResourceScope.edi1HttpClient(scope: Scope): HttpClient =
    install({ scopedAuthHttpClient(scope.value)() }) { e, _: ExitCase ->
        e.close().also { log.info { "Closed EDI 1.0 HTTP client" } }
    }

suspend fun ResourceScope.dependencies(): Dependencies = awaitAll {
    val config = config()

    val metricsRegistry = async { metricsRegistry() }
    val kafkaPublisher = async { kafkaPublisher(config.kafka) }
    val jsonKafkaPublisher = async { jsonKafkaPublisher(config.kafka) }
    val ediAdapterClient = async { ediAdapterClient(config.ediAdapter) }
    val edi1HttpClient = async { edi1HttpClient(config.edi1IncomingMessages.scope) }

    Dependencies(
        metricsRegistry.await(),
        kafkaPublisher.await(),
        jsonKafkaPublisher.await(),
        ediAdapterClient.await(),
        edi1HttpClient.await()
    )
}
