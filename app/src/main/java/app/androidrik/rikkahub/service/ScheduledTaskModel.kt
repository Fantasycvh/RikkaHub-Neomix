package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import kotlin.uuid.Uuid

/** Cleared, malformed, or deleted task bindings follow the assistant again. */
internal fun Settings.resolveScheduledTaskModelId(taskModelId: String?, assistantModelId: Uuid?): Uuid? =
    taskModelId?.let { runCatching { Uuid.parse(it) }.getOrNull() }
        ?.takeIf { findModelById(it) != null }
        ?: assistantModelId
