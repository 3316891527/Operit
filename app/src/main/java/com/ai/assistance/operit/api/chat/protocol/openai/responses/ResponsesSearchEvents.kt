package com.ai.assistance.operit.api.chat.protocol.openai.responses

import android.content.Context
import com.ai.assistance.operit.api.chat.protocol.openai.chat.closeReasoningModeIfOpen
import com.ai.assistance.operit.api.chat.protocol.openai.responses.ResponsesSearchSources.collectResponsesWebSearchQueries
import com.ai.assistance.operit.api.chat.protocol.openai.responses.ResponsesSearchSources.collectResponsesWebSearchSources
import com.ai.assistance.operit.api.chat.protocol.openai.responses.ResponsesSearchSources.responsesWebSearchDisplayKey
import com.ai.assistance.operit.api.chat.protocol.openai.stream.OpenAIStreamProcessor
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamEmitter
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamingState
import org.json.JSONArray
import org.json.JSONObject

internal suspend fun OpenAIStreamProcessor.emitResponsesWebSearchDisplay(
    context: Context,
    item: JSONObject,
    outputIndex: Int,
    state: StreamingState,
    emitter: StreamEmitter,
    responseObj: JSONObject? = null
) {
    if (item.optString("type", "") != "web_search_call") {
        return
    }
    val displayXml = formatResponsesWebSearchDisplayXml(context, item, responseObj)?.trim()
    if (displayXml.isNullOrEmpty()) {
        return
    }
    val displayKey = responsesWebSearchDisplayKey(item, outputIndex)
    if (!state.emittedResponsesWebSearchKeys.add(displayKey)) {
        return
    }
    closeReasoningModeIfOpen(state, emitter)
    emitter.emitTag("\n")
    emitter.emitTag(displayXml)
    emitter.emitTag("\n\n")
}

internal suspend fun OpenAIStreamProcessor.emitResponsesOutputItemMetadata(
    item: JSONObject,
    outputIndex: Int,
    state: StreamingState,
    emitter: StreamEmitter
) {
    val metadataTag = OpenAIResponsesPayloadAdapter.createOutputItemMetadataTag(item) ?: return
    val metadataKey = responsesWebSearchDisplayKey(item, outputIndex)
    if (!state.emittedResponsesOutputItemMetadataKeys.add(metadataKey)) {
        return
    }
    closeReasoningModeIfOpen(state, emitter)
    emitter.emitMetadataTag(metadataTag)
}

internal suspend fun OpenAIStreamProcessor.emitResponsesOutputItemMetadataFromResponse(
    responseObj: JSONObject?,
    state: StreamingState,
    emitter: StreamEmitter
) {
    val searchItems = collectResponsesWebSearchItems(responseObj, state)
    searchItems.forEach { (outputIndex, item) ->
        emitResponsesOutputItemMetadata(item, outputIndex, state, emitter)
    }
}

internal suspend fun OpenAIStreamProcessor.emitResponsesWebSearchDisplayFromResponse(
    context: Context,
    responseObj: JSONObject?,
    state: StreamingState,
    emitter: StreamEmitter
) {
    val searchItems = collectResponsesWebSearchItems(responseObj, state)
    val displayItem =
        buildResponsesWebSearchDisplayItem(responseObj, searchItems)
            ?: if (collectResponsesWebSearchSources(responseObj).isNotEmpty()) {
                JSONObject()
                    .put("type", "web_search_call")
                    .put("id", responsesWebSearchSyntheticDisplayKey(responseObj))
            } else {
                null
            }

    if (displayItem != null) {
        emitResponsesWebSearchDisplay(context, displayItem, -1, state, emitter, responseObj)
    }
}

internal fun OpenAIStreamProcessor.buildResponsesWebSearchDisplayItem(
    responseObj: JSONObject?,
    searchItems: List<Pair<Int, JSONObject>>
): JSONObject? {
    if (searchItems.isEmpty()) {
        return null
    }
    if (searchItems.size == 1) {
        return searchItems.first().second
    }

    val action = JSONObject().put("type", "search")
    val queries = JSONArray()
    val sources = JSONArray()
    val querySet = linkedSetOf<String>()
    val statusSet = linkedSetOf<String>()
    val itemIds = mutableListOf<String>()

    searchItems.forEach { (_, item) ->
        val itemId = item.optString("id", "").trim()
        if (itemId.isNotEmpty()) {
            itemIds += itemId
        }
        val status = item.optString("status", "").trim()
        if (status.isNotEmpty()) {
            statusSet += status
        }

        val itemAction = item.optJSONObject("action")
        val itemActionType = itemAction?.optString("type", "")?.trim().orEmpty()
        collectResponsesWebSearchQueries(itemAction, itemActionType).forEach { query ->
            if (querySet.add(query)) {
                queries.put(query)
            }
        }
        appendResponsesWebSearchActionSourceJson(sources, itemAction, itemActionType)
        appendResponsesWebSearchSourceJsonArray(sources, itemAction?.optJSONArray("sources"))
    }

    if (queries.length() > 0) {
        action.put("queries", queries)
    }
    if (sources.length() > 0) {
        action.put("sources", sources)
    }

    return JSONObject()
        .put("type", "web_search_call")
        .put("id", responsesWebSearchAggregateDisplayKey(responseObj, itemIds, searchItems.size))
        .put("status", statusSet.joinToString(","))
        .put("action", action)
}

internal fun OpenAIStreamProcessor.collectResponsesWebSearchItems(
    responseObj: JSONObject?,
    state: StreamingState
): List<Pair<Int, JSONObject>> {
    val items = mutableListOf<Pair<Int, JSONObject>>()
    val seenKeys = mutableSetOf<String>()

    fun addItem(outputIndex: Int, item: JSONObject) {
        if (item.optString("type", "") != "web_search_call") {
            return
        }
        val displayKey = responsesWebSearchDisplayKey(item, outputIndex)
        if (seenKeys.add(displayKey)) {
            items += outputIndex to item
        }
    }

    val output = responseObj?.optJSONArray("output")
    if (output != null) {
        for (index in 0 until output.length()) {
            val item = output.optJSONObject(index) ?: continue
            addItem(index, item)
        }
    }

    state.responsesWebSearchItems.forEach { (outputIndex, item) ->
        addItem(outputIndex, item)
    }

    return items
}

internal fun OpenAIStreamProcessor.appendResponsesWebSearchActionSourceJson(
    sources: JSONArray,
    action: JSONObject?,
    actionType: String
) {
    if (action == null) {
        return
    }
    val url = action.optString("url", "").trim()
    if (url.isEmpty()) {
        return
    }

    val source = JSONObject()
        .put("type", actionType)
        .put("url", url)
    listOf("title", "site_name", "siteName", "source", "name", "pattern").forEach { key ->
        val value = action.optString(key, "").trim()
        if (value.isNotEmpty()) {
            source.put(key, value)
        }
    }
    sources.put(source)
}

internal fun OpenAIStreamProcessor.appendResponsesWebSearchSourceJsonArray(
    output: JSONArray,
    sources: JSONArray?
) {
    if (sources == null) {
        return
    }
    for (index in 0 until sources.length()) {
        val source = sources.optJSONObject(index) ?: continue
        output.put(JSONObject(source.toString()))
    }
}

internal fun OpenAIStreamProcessor.responsesWebSearchSyntheticDisplayKey(responseObj: JSONObject?): String {
    val responseId = responseObj?.optString("id", "")?.trim().orEmpty()
    if (responseId.isNotEmpty()) {
        return "response_${responseId}_web_search_sources"
    }
    return "response_web_search_sources_${responseObj?.toString()?.hashCode() ?: 0}"
}

internal fun OpenAIStreamProcessor.responsesWebSearchAggregateDisplayKey(
    responseObj: JSONObject?,
    itemIds: List<String>,
    itemCount: Int
): String {
    val responseId = responseObj?.optString("id", "")?.trim().orEmpty()
    if (itemIds.isNotEmpty()) {
        return "web_search_${itemIds.joinToString("_")}"
    }
    if (responseId.isNotEmpty()) {
        return "response_${responseId}_web_search"
    }
    return "web_search_items_$itemCount"
}
