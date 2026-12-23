package com.manikant.valo.domain.ingest.llm

import com.manikant.valo.core.model.SourceType

/**
 * The user turn of the S1 extraction prompt (`evals/spikes/extraction.py`): any same-sender
 * examples with their answers, then the message. Shared by the on-device extractor and the
 * evals' desktop one (`tools-cli`), so both ask the model the same thing.
 */
object ExtractionTurn {

    fun of(request: ExtractionRequest): String = buildString {
        val message = request.message
        val channel = if (message.sourceType == SourceType.NOTIFICATION) "notification" else "sms"
        if (request.examples.isNotEmpty()) {
            append("Earlier messages from this sender, with their correct answers:\n\n")
            request.examples.forEach { example ->
                append("Message:\n").append(example.text).append('\n')
                append("Answer: ").append(ExtractionJson.print(example.answer)).append("\n\n")
            }
            append("Now the new message.\n")
        }
        append("Sender: ").append(message.sender).append('\n')
        append("Channel: ").append(channel).append('\n')
        append("Message:\n").append(message.body)
    }
}
