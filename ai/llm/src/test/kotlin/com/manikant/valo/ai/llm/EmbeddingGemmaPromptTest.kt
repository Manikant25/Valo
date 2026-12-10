package com.manikant.valo.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Test

class EmbeddingGemmaPromptTest {

    @Test
    fun `each task gets its model-card prefix`() {
        assertEquals("task: search result | query: rent", EmbeddingGemmaPrompt.format("rent", EmbeddingTask.Query))
        assertEquals("title: none | text: rent", EmbeddingGemmaPrompt.format("rent", EmbeddingTask.Document))
        assertEquals("task: clustering | query: rent", EmbeddingGemmaPrompt.format("rent", EmbeddingTask.Clustering))
        assertEquals(
            "task: sentence similarity | query: rent",
            EmbeddingGemmaPrompt.format("rent", EmbeddingTask.Similarity),
        )
    }
}
