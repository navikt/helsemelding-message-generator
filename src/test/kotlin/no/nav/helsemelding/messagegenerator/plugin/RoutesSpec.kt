package no.nav.helsemelding.messagegenerator.plugin

import com.sksamuel.hoplite.Masked
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.micrometer.prometheus.PrometheusConfig
import io.micrometer.prometheus.PrometheusMeterRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import no.nav.helsemelding.messagegenerator.config
import no.nav.helsemelding.messagegenerator.config.Config
import no.nav.helsemelding.messagegenerator.config.EdiAdapter
import no.nav.helsemelding.messagegenerator.config.IncomingMessages
import no.nav.helsemelding.messagegenerator.config.Kafka
import no.nav.helsemelding.messagegenerator.config.Port
import no.nav.helsemelding.messagegenerator.config.Scope
import no.nav.helsemelding.messagegenerator.config.Server
import no.nav.helsemelding.messagegenerator.config.TopicConfig
import no.nav.helsemelding.messagegenerator.config.Topics
import no.nav.helsemelding.messagegenerator.generator.Edi1MessageGenerator
import no.nav.helsemelding.messagegenerator.generator.FakeEdiAdapterClient
import no.nav.helsemelding.messagegenerator.generator.IncomingMessageGenerator
import no.nav.helsemelding.messagegenerator.generator.JsonDialogMessageGenerator
import no.nav.helsemelding.messagegenerator.generator.XmlDialogMessageGenerator
import no.nav.helsemelding.messagegenerator.model.SchedulerStatus
import no.nav.helsemelding.messagegenerator.publisher.FakeDialogMessagePublisher
import no.nav.helsemelding.messagegenerator.scheduler.SchedulerService
import kotlin.time.Duration.Companion.minutes

class RoutesSpec : StringSpec({
    "/generate/xml-dialog-messages endpoint triggers dialog message generation" {
        routesTestApplication { client ->
            val testCases = listOf(
                "/generate/xml-dialog-messages" to 1,
                "/generate/xml-dialog-messages?count=3" to 3
            )

            testCases.forEach { (urlString, messageCount) ->
                val response = client.get(urlString)

                response.status shouldBe HttpStatusCode.OK
                response.bodyAsText() shouldBe "Published $messageCount xml dialog messages."
            }
        }
    }

    "/generate/json-dialog-messages endpoint triggers json dialog message generation" {
        routesTestApplication { client ->
            val testCases = listOf(
                "/generate/json-dialog-messages" to 1,
                "/generate/json-dialog-messages?count=3" to 3
            )

            testCases.forEach { (urlString, messageCount) ->
                val response = client.get(urlString)

                response.status shouldBe HttpStatusCode.OK
                response.bodyAsText() shouldBe "Published $messageCount json dialog messages."
            }
        }
    }

    "/generate/incoming-messages endpoint triggers incoming message generation" {
        routesTestApplication { client ->
            val testCases = listOf(
                "/generate/incoming-messages" to 1,
                "/generate/incoming-messages?count=3" to 3
            )

            testCases.forEach { (urlString, messageCount) ->
                val response = client.get(urlString)

                response.status shouldBe HttpStatusCode.OK
                response.bodyAsText() shouldBe "Published $messageCount incoming messages."
            }
        }
    }

    "/generate/incoming-edi1-messages endpoint triggers incoming EDI 1.0 message generation with PDF attachments" {
        val engine = MockEngine { request ->
            val body = request.body
            check(body is TextContent)
            body.text shouldContain "<MimeType>application/pdf</MimeType>"
            respond("", HttpStatusCode.Accepted)
        }
        HttpClient(engine).use { inboundClient ->
            routesTestApplication(enableSchedulers = false, inboundClient = inboundClient) { client ->
                val testCases = listOf(
                    "/generate/incoming-edi1-messages" to 1,
                    "/generate/incoming-edi1-messages?count=3" to 3,
                    "/generate/incoming-edi1-messages?count=0" to 0
                )

                testCases.forEach { (urlString, messageCount) ->
                    val requestsBefore = engine.requestHistory.size
                    val response = client.get(urlString)

                    response.status shouldBe HttpStatusCode.OK
                    response.bodyAsText() shouldBe "Published $messageCount incoming EDI 1.0 messages."
                    engine.requestHistory.size - requestsBefore shouldBe messageCount
                }
            }
        }
    }

    "/generate/incoming-edi1-messages endpoint stops on the first inbound error and forwards its status" {
        val engine = MockEngine { respond("", HttpStatusCode.UnsupportedMediaType) }
        HttpClient(engine).use { inboundClient ->
            routesTestApplication(enableSchedulers = false, inboundClient = inboundClient) { client ->
                val response = client.get("/generate/incoming-edi1-messages?count=3")
                response.status shouldBe HttpStatusCode.UnsupportedMediaType
                response.bodyAsText() shouldBe ""
                engine.requestHistory.size shouldBe 1
            }
        }
    }

    "/scheduler/status endpoint returns json payload" {
        routesTestApplication { client ->
            val response = client.get("/scheduler/status") {
                accept(ContentType.Application.Json)
            }

            response.status shouldBe HttpStatusCode.OK

            val statusResponse = response.body<Map<String, SchedulerStatus>>()

            val dialogMessageScheduler = statusResponse["xmlDialogMessages"]
            dialogMessageScheduler.shouldNotBeNull()
            dialogMessageScheduler.enabled shouldBe true
            dialogMessageScheduler.interval shouldBe 3.minutes

            val jsonDialogMessageScheduler = statusResponse["jsonDialogMessages"]
            jsonDialogMessageScheduler.shouldNotBeNull()
            jsonDialogMessageScheduler.enabled shouldBe true
            jsonDialogMessageScheduler.interval shouldBe 3.minutes

            val incomingMessagesScheduler = statusResponse["incomingMessages"]
            incomingMessagesScheduler.shouldNotBeNull()
            incomingMessagesScheduler.enabled shouldBe true
            incomingMessagesScheduler.interval shouldBe 4.minutes

            val edi1Scheduler = statusResponse.getValue("edi1IncomingMessages")
            edi1Scheduler.enabled shouldBe false
            edi1Scheduler.interval shouldBe 5.minutes
        }
    }

    "/stop endpoints disable schedulers" {
        routesTestApplication { client ->
            val testCases = listOf(
                listOf("/scheduler/xml-dialog-messages/stop", "xmlDialogMessages"),
                listOf("/scheduler/json-dialog-messages/stop", "jsonDialogMessages"),
                listOf("/scheduler/incoming-messages/stop", "incomingMessages")
            )

            testCases.forEach { (stopEndpoint, schedulerKey) ->
                client.post(stopEndpoint)

                val response = client.get("/scheduler/status") {
                    accept(ContentType.Application.Json)
                }

                response.status shouldBe HttpStatusCode.OK

                val statusResponse = response.body<Map<String, SchedulerStatus>>()

                val scheduler = statusResponse[schedulerKey]
                scheduler.shouldNotBeNull()
                scheduler.enabled shouldBe false
            }
        }
    }

    "/start endpoints enable schedulers" {
        routesTestApplication(enableSchedulers = false) { client ->
            val testCases = listOf(
                listOf("/scheduler/xml-dialog-messages/start", "xmlDialogMessages"),
                listOf("/scheduler/json-dialog-messages/start", "jsonDialogMessages"),
                listOf("/scheduler/incoming-messages/start", "incomingMessages")
            )

            testCases.forEach { (startEndpoint, schedulerKey) ->
                client.post(startEndpoint)

                val response = client.get("/scheduler/status") {
                    accept(ContentType.Application.Json)
                }

                response.status shouldBe HttpStatusCode.OK

                val statusResponse = response.body<Map<String, SchedulerStatus>>()

                val scheduler = statusResponse[schedulerKey]
                scheduler.shouldNotBeNull()
                scheduler.enabled shouldBe true
            }
        }
    }

    "/interval/{intervalSeconds} endpoint changes interval for scheduler" {
        routesTestApplication { client ->
            val testCases = listOf(
                listOf("/scheduler/xml-dialog-messages/interval", "xmlDialogMessages"),
                listOf("/scheduler/json-dialog-messages/interval", "jsonDialogMessages"),
                listOf("/scheduler/incoming-messages/interval", "incomingMessages")
            )

            testCases.forEach { (intervalEndpoint, schedulerKey) ->
                client.post("$intervalEndpoint/600")

                val response = client.get("/scheduler/status") {
                    accept(ContentType.Application.Json)
                }

                val statusResponse = response.body<Map<String, SchedulerStatus>>()

                val scheduler = statusResponse[schedulerKey]
                scheduler.shouldNotBeNull()
                scheduler.enabled shouldBe true
                scheduler.interval shouldBe 10.minutes
            }
        }
    }

    "/interval/{intervalSeconds} endpoint rejects non-positive values" {
        routesTestApplication { client ->
            val testCases = listOf(
                listOf("/scheduler/xml-dialog-messages/interval", 0),
                listOf("/scheduler/xml-dialog-messages/interval", -60),
                listOf("/scheduler/json-dialog-messages/interval", 0),
                listOf("/scheduler/json-dialog-messages/interval", -60),
                listOf("/scheduler/incoming-messages/interval", 0),
                listOf("/scheduler/incoming-messages/interval", -60),
                listOf("/scheduler/incoming-edi1-messages/interval", 0),
                listOf("/scheduler/incoming-edi1-messages/interval", -60)
            )

            testCases.forEach { (intervalEndpoint, intervalSeconds) ->
                val response = client.post("$intervalEndpoint/$intervalSeconds")

                response.status shouldBe HttpStatusCode.BadRequest
                response.bodyAsText() shouldBe "Invalid interval. Please provide a positive number of seconds."
            }
        }
    }
})

private fun routesTestApplication(
    enableSchedulers: Boolean = true,
    inboundClient: HttpClient? = null,
    testBlock: suspend ApplicationTestBuilder.(client: HttpClient) -> Unit
) = testApplication {
    val client = createClient {
        install(ContentNegotiation) {
            json()
        }
    }
    val edi1MessageGenerator = Edi1MessageGenerator(inboundClient ?: client)
    val schedulerService = testSchedulerService(enableSchedulers, edi1MessageGenerator)
    application {
        configureContentNegotiation()
        configureRoutes(
            registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT),
            xmlDialogMessageGenerator = XmlDialogMessageGenerator(FakeDialogMessagePublisher()),
            jsonDialogMessageGenerator = JsonDialogMessageGenerator(FakeDialogMessagePublisher()),
            incomingMessageGenerator = IncomingMessageGenerator(
                ediAdapterClient = FakeEdiAdapterClient(),
                template = "<MsgHead></MsgHead>",
                names = listOf("Test Person"),
                messages = listOf("Test message")
            ),
            edi1MessageGenerator = edi1MessageGenerator,
            schedulerService = schedulerService
        )
    }

    testBlock(client)
}

private fun testSchedulerService(enableSchedulers: Boolean, edi1MessageGenerator: Edi1MessageGenerator): SchedulerService {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val config = Config(
        server = Server(Port(8080), 1.minutes),
        kafka = Kafka(
            groupId = "test-group",
            bootstrapServers = "localhost:9092",
            securityProtocol = Kafka.SecurityProtocol("SSL"),
            keystoreType = Kafka.KeystoreType("JKS"),
            keystoreLocation = Kafka.KeystoreLocation("/tmp/keystore.jks"),
            keystorePassword = Masked("secret"),
            truststoreType = Kafka.TruststoreType("JKS"),
            truststoreLocation = Kafka.TruststoreLocation("/tmp/truststore.jks"),
            truststorePassword = Masked("secret"),
            topics = Topics(
                dialogMessageXml = TopicConfig(
                    topic = "dialog-topic-xml",
                    enabled = enableSchedulers,
                    interval = 3.minutes
                ),
                dialogMessageJson = TopicConfig(
                    topic = "dialog-topic-json",
                    enabled = enableSchedulers,
                    interval = 3.minutes
                )
            )
        ),
        ediAdapter = EdiAdapter(Scope("api://test/.default")),
        incomingMessages = IncomingMessages(
            enabled = enableSchedulers,
            interval = 4.minutes
        ),
        edi1IncomingMessages = config().edi1IncomingMessages.copy(enabled = false)
    )

    return SchedulerService(
        scope = scope,
        config = config,
        xmlDialogMessageGenerator = XmlDialogMessageGenerator(FakeDialogMessagePublisher()),
        jsonDialogMessageGenerator = JsonDialogMessageGenerator(FakeDialogMessagePublisher()),
        incomingMessageGenerator = IncomingMessageGenerator(
            ediAdapterClient = FakeEdiAdapterClient(),
            template = "<MsgHead></MsgHead>",
            names = listOf("Test Person"),
            messages = listOf("Test message")
        ),
        edi1MessageGenerator = edi1MessageGenerator
    )
}
