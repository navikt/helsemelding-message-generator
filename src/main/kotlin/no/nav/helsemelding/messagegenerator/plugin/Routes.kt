package no.nav.helsemelding.messagegenerator.plugin

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.micrometer.prometheus.PrometheusMeterRegistry
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import no.nav.helsemelding.messagegenerator.generator.Edi1MessageGenerator
import no.nav.helsemelding.messagegenerator.generator.IncomingMessageGenerator
import no.nav.helsemelding.messagegenerator.generator.JsonDialogMessageGenerator
import no.nav.helsemelding.messagegenerator.generator.XmlDialogMessageGenerator
import no.nav.helsemelding.messagegenerator.model.OutgoingDialogMessagesRequest
import no.nav.helsemelding.messagegenerator.scheduler.SchedulerService
import kotlin.time.Duration.Companion.seconds

private val log = KotlinLogging.logger {}

fun Application.configureRoutes(
    registry: PrometheusMeterRegistry,
    xmlDialogMessageGenerator: XmlDialogMessageGenerator,
    jsonDialogMessageGenerator: JsonDialogMessageGenerator,
    incomingMessageGenerator: IncomingMessageGenerator,
    edi1MessageGenerator: Edi1MessageGenerator,
    schedulerService: SchedulerService
) {
    routing {
        internalRoutes(registry)
        externalRoutes(
            xmlDialogMessageGenerator,
            jsonDialogMessageGenerator,
            incomingMessageGenerator,
            edi1MessageGenerator,
            schedulerService
        )
    }
}

fun Route.internalRoutes(registry: PrometheusMeterRegistry) {
    get("/prometheus") {
        call.respond(registry.scrape())
    }
    route("/internal") {
        get("/health/liveness") {
            call.respondText("I'm alive! :)")
        }
        get("/health/readiness") {
            call.respondText("I'm ready! :)")
        }
    }
}

fun Route.externalRoutes(
    xmlDialogMessageGenerator: XmlDialogMessageGenerator,
    jsonDialogMessageGenerator: JsonDialogMessageGenerator,
    incomingMessageGenerator: IncomingMessageGenerator,
    edi1MessageGenerator: Edi1MessageGenerator,
    schedulerService: SchedulerService
) {
    route("/generate") {
        get("/xml-dialog-messages") {
            var count = call.request.queryParameters["count"]?.toIntOrNull() ?: 1
            if (count > 100) count = 100

            var published = 0
            coroutineScope {
                repeat(count) {
                    xmlDialogMessageGenerator.generateMessages(this)
                    published++
                    if (it < count - 1) delay(1000)
                }
            }

            call.respondText("Published $published xml dialog messages.")
        }

        get("/json-dialog-messages") {
            var count = call.request.queryParameters["count"]?.toIntOrNull() ?: 1
            if (count > 100) count = 100

            var published = 0
            coroutineScope {
                repeat(count) {
                    jsonDialogMessageGenerator.generateMessages(this)
                    published++
                    if (it < count - 1) delay(1000)
                }
            }

            call.respondText("Published $published json dialog messages.")
        }

        post("/json-dialog-messages") {
            val request = call.receive<OutgoingDialogMessagesRequest>()
            if (request.type !in JsonDialogMessageGenerator.supportedTypes) {
                call.respondText(
                    "Invalid type. Specify exactly one of: ${JsonDialogMessageGenerator.supportedTypeNames}.",
                    status = HttpStatusCode.BadRequest
                )
                return@post
            }

            jsonDialogMessageGenerator.publishNext(
                type = request.type,
                patientIdent = request.patientIdent,
                providerId = request.providerId,
                message = request.message
            )
            call.respondText("Published 1 JSON dialog message.")
        }

        get("/incoming-messages") {
            var count = call.request.queryParameters["count"]?.toIntOrNull() ?: 1
            if (count > 100) count = 100

            var published = 0
            repeat(count) {
                incomingMessageGenerator.generateIncomingMessage()
                published++
                if (it < count - 1) delay(1000)
            }

            call.respondText("Published $published incoming messages.")
        }

        get("/incoming-edi1-messages") {
            var count = call.request.queryParameters["count"]?.toIntOrNull() ?: 1
            if (count > 100) count = 100

            var published = 0
            repeat(count) {
                val status = edi1MessageGenerator.generateMessageWithAttachment()
                if (status != HttpStatusCode.Accepted) {
                    call.respond(status)
                    return@get
                }
                published++
                if (it < count - 1) delay(1000)
            }

            call.respondText("Published $published incoming EDI 1.0 messages.")
        }
    }

    route("/scheduler") {
        get("/status") {
            try {
                val xmlDialogStatus = schedulerService.xmlDialogMessages.status()
                val jsonDialogStatus = schedulerService.jsonDialogMessages.status()
                val incomingStatus = schedulerService.incomingMessages.status()
                val edi1IncomingStatus = schedulerService.edi1Messages.status()
                call.respond(
                    mapOf(
                        "xmlDialogMessages" to xmlDialogStatus,
                        "jsonDialogMessages" to jsonDialogStatus,
                        "incomingMessages" to incomingStatus,
                        "edi1IncomingMessages" to edi1IncomingStatus
                    )
                )
            } catch (e: Exception) {
                log.error(e) { "Failed to get scheduler status" }
                throw e
            }
        }

        route("/xml-dialog-messages") {
            post("/start") {
                schedulerService.xmlDialogMessages.start()
                call.respondText("XML dialog messages scheduler started.")
            }

            post("/stop") {
                schedulerService.xmlDialogMessages.stop()
                call.respondText("XML dialog messages scheduler stopped.")
            }

            post("/interval/{intervalSeconds}") {
                val intervalSeconds = call.parameters["intervalSeconds"]?.toLongOrNull()
                if (intervalSeconds == null || intervalSeconds <= 0) {
                    call.respondText("Invalid interval. Please provide a positive number of seconds.", status = HttpStatusCode.BadRequest)
                    return@post
                }

                schedulerService.xmlDialogMessages.updateInterval(intervalSeconds.seconds)

                call.respondText("XML dialog messages scheduler interval updated to $intervalSeconds seconds.")
            }
        }

        route("/json-dialog-messages") {
            post("/start") {
                schedulerService.jsonDialogMessages.start()
                call.respondText("Json dialog messages scheduler started.")
            }

            post("/stop") {
                schedulerService.jsonDialogMessages.stop()
                call.respondText("Json dialog messages scheduler stopped.")
            }

            post("/interval/{intervalSeconds}") {
                val intervalSeconds = call.parameters["intervalSeconds"]?.toLongOrNull()
                if (intervalSeconds == null || intervalSeconds <= 0) {
                    call.respondText("Invalid interval. Please provide a positive number of seconds.", status = HttpStatusCode.BadRequest)
                    return@post
                }

                schedulerService.jsonDialogMessages.updateInterval(intervalSeconds.seconds)

                call.respondText("Json dialog messages scheduler interval updated to $intervalSeconds seconds.")
            }
        }

        route("/incoming-messages") {
            post("/start") {
                schedulerService.incomingMessages.start()
                call.respondText("Incoming messages scheduler started.")
            }

            post("/stop") {
                schedulerService.incomingMessages.stop()
                call.respondText("Incoming messages scheduler stopped.")
            }

            post("/interval/{intervalSeconds}") {
                val intervalSeconds = call.parameters["intervalSeconds"]?.toLongOrNull()
                if (intervalSeconds == null || intervalSeconds <= 0) {
                    call.respondText("Invalid interval. Please provide a positive number of seconds.", status = HttpStatusCode.BadRequest)
                    return@post
                }

                schedulerService.incomingMessages.updateInterval(intervalSeconds.seconds)

                call.respondText("Incoming messages scheduler interval updated to $intervalSeconds seconds.")
            }
        }

        route("/incoming-edi1-messages") {
            post("/start") {
                schedulerService.edi1Messages.start()
                call.respondText("Incoming EDI 1.0 messages scheduler started.")
            }

            post("/stop") {
                schedulerService.edi1Messages.stop()
                call.respondText("Incoming EDI 1.0 messages scheduler stopped.")
            }

            post("/interval/{intervalSeconds}") {
                val intervalSeconds = call.parameters["intervalSeconds"]?.toLongOrNull()
                if (intervalSeconds == null || intervalSeconds <= 0) {
                    call.respondText("Invalid interval. Please provide a positive number of seconds.", status = HttpStatusCode.BadRequest)
                    return@post
                }

                schedulerService.edi1Messages.updateInterval(intervalSeconds.seconds)

                call.respondText("Incoming EDI 1.0 messages scheduler interval updated to $intervalSeconds seconds.")
            }
        }
    }
}
