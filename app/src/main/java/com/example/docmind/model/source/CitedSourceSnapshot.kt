package com.example.docmind.model.source

data class CitedSourceSnapshot(
    val sourceId: String,
    val documentId: Long,
    val chunkIndex: Int,
    val indexRevision: Long,
    val label: String,
    val evidenceText: String,
    val sourceFingerprint: String?,
    val sourceVersion: String?,
    val locatorPayload: String?
) {
    fun validate() {
        require(sourceId == "d$documentId:c$chunkIndex")
        require(evidenceText.isNotBlank() && evidenceText.length <= 1200)
        require(label.isNotBlank())
        require((sourceFingerprint == null) == (sourceVersion == null))
        locatorPayload?.let { SourceLocator.decode(it) }
    }
}
