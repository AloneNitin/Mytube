package com.alonenitin.mytube

/**
 * Immutable metadata for the optional Klyro on-device semantic-search model.
 *
 * This is a pinned evaluation candidate only. It must not be downloaded or loaded
 * until tokenizer compatibility, graph inputs/outputs, provenance, licence and
 * real-device performance have been independently validated.
 */
internal object KlyroAiModelCatalog {
    const val MODEL_ID = "multilingual-e5-small-arm64-qint8"
    const val REVISION = "acc85de235fa4f10a4024bb0fdf9c66448a6149a"
    const val MODEL_SHA256 = "dd476dd0c2514e9b9be83aeb3853fac0763e0bdf4a71645407587d77c48a2d88"
    const val MODEL_SIZE_BYTES = 118L * 1024L * 1024L
    const val MAX_MODEL_SIZE_BYTES = 120L * 1024L * 1024L
    const val MODEL_URL =
        "https://huggingface.co/deepfile/multilingual-e5-small-onnx-qint8/resolve/$REVISION/onnx/model_qint8_arm64.onnx"

    fun isPinnedCandidateValid(): Boolean =
        REVISION.matches(Regex("[0-9a-f]{40}")) &&
            MODEL_SHA256.matches(Regex("[0-9a-f]{64}")) &&
            MODEL_SIZE_BYTES in 1L..MAX_MODEL_SIZE_BYTES &&
            MODEL_URL.startsWith("https://huggingface.co/") &&
            MODEL_URL.contains("/resolve/$REVISION/")
}
