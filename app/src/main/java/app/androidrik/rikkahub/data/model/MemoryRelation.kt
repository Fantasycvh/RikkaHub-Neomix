package app.androidrik.rikkahub.data.model

enum class MemoryRelationType(val symmetric: Boolean = false) {
    RELATED(true),
    BELONGS_TO,
    DEPENDS_ON,
    FOLLOW_UP,
    REPLACES,
    CONTRADICTS(true),
}

/** Endpoints are public memory IDs, never model-supplied instructions or grants. */
data class MemoryRelation(val fromId: String, val toId: String, val type: MemoryRelationType) {
    fun canonical(): MemoryRelation =
        if (type.symmetric && fromId > toId) copy(fromId = toId, toId = fromId) else this
}
