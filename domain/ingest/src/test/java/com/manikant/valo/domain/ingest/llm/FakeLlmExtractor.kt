package com.manikant.valo.domain.ingest.llm

/** A scripted [LlmExtractor] for tests: answers from [answer] and records every request. */
class FakeLlmExtractor(private val answer: (ExtractionRequest) -> LlmExtraction?) : LlmExtractor {
    val requests = mutableListOf<ExtractionRequest>()

    override suspend fun extract(request: ExtractionRequest): LlmExtraction? {
        requests += request
        return answer(request)
    }
}
