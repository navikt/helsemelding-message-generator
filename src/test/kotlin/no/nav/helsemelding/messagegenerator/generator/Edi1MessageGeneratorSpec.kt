package no.nav.helsemelding.messagegenerator.generator

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import no.nav.helsemelding.messagegenerator.config
import kotlin.uuid.Uuid

class Edi1MessageGeneratorSpec : StringSpec({
    val inboundUrl = config().edi1IncomingMessages.url

    "posts raw MsgHead XML with unique dialog references and alternating attachments" {
        val engine = MockEngine { request ->
            request.method shouldBe HttpMethod.Post
            request.url.toString() shouldBe inboundUrl
            request.url.encodedPath shouldBe "/api/v1/messages"
            request.body.contentType shouldBe ContentType.Application.Xml
            respond("", HttpStatusCode.Accepted)
        }
        HttpClient(engine).use { client ->
            val generator = Edi1MessageGenerator(client)
            repeat(3) { generator.generateMessage() }
        }

        val xmlMessages = engine.requestHistory.map { request ->
            val body = request.body
            check(body is TextContent)
            body.text
        }
        xmlMessages.size shouldBe 3
        val msgIds = xmlMessages.map { xml ->
            xml shouldContain "<MsgHead "
            val msgId = xml.substringAfter("<MsgId>").substringBefore("</MsgId>")
            Uuid.parse(msgId)
            xml shouldContain "Testreferanse: $msgId.</TekstNotatInnhold>"
            msgId
        }
        msgIds.toSet().size shouldBe 3
        xmlMessages[0] shouldContain "<MimeType>application/pdf</MimeType>"
        xmlMessages[1] shouldNotContain "<Base64Container"
        xmlMessages[2] shouldContain "<Base64Container"
    }
})
