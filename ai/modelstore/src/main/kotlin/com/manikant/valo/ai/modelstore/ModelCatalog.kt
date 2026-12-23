package com.manikant.valo.ai.modelstore

import com.manikant.valo.ai.llm.ModelIntegrity

/** What a catalogue model is for. */
enum class ModelPurpose {
    /** Chat and message extraction: the full Valo's brain. */
    ChatAndExtraction,

    /** Reads messages only, for phones too small for the full model (none in the catalogue yet). */
    ExtractionOnly,
}

/**
 * The licence a model file is distributed under, shown before the download (T-05).
 *
 * @property spdxId the SPDX identifier, e.g. `Apache-2.0`.
 * @property notice the text shown to the user: who made it, the licence and where the file comes from.
 */
data class ModelLicence(val name: String, val spdxId: String, val url: String, val notice: String)

/**
 * How much memory a phone needs for a model, in nominal gigabytes (what the phone is sold with;
 * see [DeviceGate]). Below [minGb] the model isn't offered and the app stays in lite mode; from
 * [minGb] up to [recommendedGb] it is offered with a warning that it may be slow.
 */
data class MemoryTiers(val minGb: Int, val recommendedGb: Int) {
    init {
        require(minGb in 1..recommendedGb) { "minGb must be positive and at most recommendedGb" }
    }
}

/**
 * One model the app can download, fixed per app version (no remote catalogue, #47). The file is
 * fetched from [url], pinned to a Hugging Face commit, and must match [integrity] (the LFS
 * SHA-256 and size) before it is moved into place. That pinned hash is the trust anchor.
 *
 * @property repo the Hugging Face repository, `owner/name`.
 * @property commit the full commit id the URL is pinned to.
 */
data class CatalogModel(
    val id: String,
    val displayName: String,
    val fileName: String,
    val repo: String,
    val commit: String,
    val integrity: ModelIntegrity,
    val licence: ModelLicence,
    val memory: MemoryTiers,
    val purpose: ModelPurpose,
) {
    init {
        require(COMMIT.matches(commit)) { "commit must be a full 40-digit commit id" }
        require(FILE_NAME.matches(fileName)) { "fileName must be a plain file name" }
    }

    /** `https://huggingface.co/<repo>/resolve/<commit>/<file>`: always [ModelHosts.DOWNLOAD_HOST]. */
    val url: String get() = "https://${ModelHosts.DOWNLOAD_HOST}/$repo/resolve/$commit/$fileName"

    private companion object {
        val COMMIT = Regex("[0-9a-f]{40}")
        val FILE_NAME = Regex("[A-Za-z0-9._-]+")
    }
}

/** The models this app version can download. */
object ModelCatalog {

    private const val APACHE_2_URL = "https://www.apache.org/licenses/LICENSE-2.0"

    /**
     * Gemma 4 E2B for LiteRT-LM (`litert-community/gemma-4-E2B-it-litert-lm`, model card licence
     * `apache-2.0`; base model `google/gemma-4-E2B-it`, Apache-2.0). The file the S1 bench and the
     * S5 runs used on the Fold4 (#62, #81, #41): one file for GPU and CPU. The repo replaced it on
     * 2026-12-14 with a smaller build that this runtime hasn't been tested with, so the URL is
     * pinned to 0cf3bf1b, the last commit that has this one.
     *
     * RAM: about 2.9 GB in use on GPU and 2.2 GB on CPU (Fold4). Recommended from 8 GB, as Google
     * AI Edge Gallery does; offered with a warning on 6 GB phones.
     */
    val GEMMA_4_E2B = CatalogModel(
        id = "gemma-4-e2b-it",
        displayName = "Gemma 4 E2B",
        fileName = "gemma-4-E2B-it.litertlm",
        repo = "litert-community/gemma-4-E2B-it-litert-lm",
        commit = "0cf3bf1bda4b23e529296ca85ea8ba97807e027c",
        integrity = ModelIntegrity(
            sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
            sizeBytes = 2_588_147_712,
        ),
        licence = ModelLicence(
            name = "Apache License 2.0",
            spdxId = "Apache-2.0",
            url = APACHE_2_URL,
            notice = "Gemma 4 E2B is made by Google and licensed under the Apache License, Version 2.0 " +
                "($APACHE_2_URL). It is provided \"as is\", without warranties or conditions of any kind. " +
                "Valo downloads the unmodified file from Hugging Face " +
                "(litert-community/gemma-4-E2B-it-litert-lm) and checks it before use.",
        ),
        memory = MemoryTiers(minGb = 6, recommendedGb = 8),
        purpose = ModelPurpose.ChatAndExtraction,
    )

    // TODO(#46): an extraction-only fallback for 4 GB phones. Apache-2.0 Qwen3.5-0.8B was the
    //  candidate, but no Qwen file has been run through the app's prompts and #160 settled on lite
    //  mode for weak phones; add it here (with its pinned commit, size and SHA-256) once one is.
    val entries: List<CatalogModel> = listOf(GEMMA_4_E2B)

    /** The model Valo's brain downloads. */
    val brain: CatalogModel = GEMMA_4_E2B

    fun byId(id: String?): CatalogModel? = entries.firstOrNull { it.id == id }
}
