package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.data.model.AssistantMemory

internal val AssistantMemory.relationTitle: String
    get() = description.ifBlank { content }.trim().ifBlank { id }
