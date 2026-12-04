package no.nav.helsemelding.messagegenerator.generator

import io.kotest.core.spec.style.StringSpec
import no.nav.helsemelding.messagegenerator.publisher.FakeDialogMessagePublisher
import no.nav.helsemelding.messagegenerator.publisher.MessagePublisher
import kotlin.random.Random

private class FixedRandom(private val bits: Int) : Random() {
    override fun nextBits(bitCount: Int) = bits
}

class JsonDialogMessageGeneratorSpec : StringSpec(
    {
    }
)

private fun generator(random: Random, publisher: MessagePublisher = FakeDialogMessagePublisher()) =
    JsonDialogMessageGenerator(
        messagePublisher = publisher,
        messages = listOf("Test message"),
        patientIdents = listOf("01449105539"),
        providerIds = listOf("d5741bae-3fc2-420d-ac82-055ffd7c4cb4"),
        random = random
    )
