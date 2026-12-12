package com.ai.assistance.operit.api.chat.protocol.openai.responses

import com.ai.assistance.operit.core.chat.protocol.XmlEscaper
import org.json.JSONArray
import org.json.JSONObject

internal object ResponsesSearchSources {
    private val responsesWebSearchReservedSourceKeys = setOf("type", "title", "url", "uri")

    private val responsesSearchXmlAttributeName = Regex("[A-Za-z_:][A-Za-z0-9_.:-]*")

    fun collectResponsesWebSearchSources(
        response: JSONObject?
    ): List<ResponsesWebSearchSource> {
        val output = response?.optJSONArray("output") ?: return emptyList()
        val sources = mutableListOf<ResponsesWebSearchSource>()
        for (outputIndex in 0 until output.length()) {
            val outputItem = output.optJSONObject(outputIndex) ?: continue

            if (outputItem.optString("type", "") == "web_search_call") {
                sources += collectResponsesWebSearchSourceArray(
                    outputItem.optJSONObject("action")?.optJSONArray("sources")
                )
                continue
            }

            if (outputItem.optString("type", "") != "message") {
                continue
            }

            val content = outputItem.optJSONArray("content") ?: continue
            for (contentIndex in 0 until content.length()) {
                val contentPart = content.optJSONObject(contentIndex) ?: continue
                val annotations = contentPart.optJSONArray("annotations") ?: continue
                for (annotationIndex in 0 until annotations.length()) {
                    val annotation = annotations.optJSONObject(annotationIndex) ?: continue
                    responseWebSearchAnnotationSource(annotation)?.let { sources += it }
                }
            }
        }
        return sources
    }

    fun collectResponsesWebSearchSourceArray(
        sources: JSONArray?
    ): List<ResponsesWebSearchSource> {
        if (sources == null) {
            return emptyList()
        }
        val result = mutableListOf<ResponsesWebSearchSource>()
        for (index in 0 until sources.length()) {
            val source = sources.optJSONObject(index) ?: continue
            responseWebSearchSourceFromJson(source)?.let { result += it }
        }
        return result
    }

    fun collectResponsesWebSearchActionSources(
        action: JSONObject?,
        actionType: String
    ): List<ResponsesWebSearchSource> {
        if (action == null) {
            return emptyList()
        }
        val url = action.optString("url", "").trim()
        if (url.isEmpty()) {
            return emptyList()
        }

        val metadata = linkedMapOf<String, String>()
        listOf("site_name", "siteName", "source", "name", "pattern").forEach { key ->
            val value = action.optString(key, "").trim()
            if (value.isNotEmpty()) {
                metadata[key] = value
            }
        }

        return listOf(
            ResponsesWebSearchSource(
                type = actionType,
                title = action.optString("title", "").trim(),
                url = url,
                metadata = metadata
            )
        )
    }

    fun mergeResponsesWebSearchSources(
        primary: List<ResponsesWebSearchSource>,
        additional: List<ResponsesWebSearchSource>
    ): List<ResponsesWebSearchSource> {
        val merged = linkedMapOf<String, ResponsesWebSearchSource>()
        (primary + additional).forEach { source ->
            val existing = merged[source.url]
            if (existing == null) {
                merged[source.url] = source
            } else {
                merged[source.url] = existing.copy(
                    type = existing.type.ifEmpty { source.type },
                    title = existing.title.ifEmpty { source.title },
                    metadata = mergeResponsesWebSearchMetadata(existing, source)
                )
            }
        }
        return merged.values.toList()
    }

    fun appendResponsesWebSearchSourceAttributes(
        output: StringBuilder,
        source: ResponsesWebSearchSource
    ) {
        appendResponsesSearchXmlAttribute(output, "type", source.type)
        appendResponsesSearchXmlAttribute(output, "title", source.title)
        appendResponsesSearchXmlAttribute(output, "url", source.url)
        source.metadata.forEach { (name, value) ->
            appendResponsesSearchXmlAttribute(output, name, value)
        }
    }

    fun collectResponsesWebSearchQueries(
        action: JSONObject?,
        actionType: String
    ): List<String> {
        if (action == null || actionType != "search") {
            return emptyList()
        }

        val queries = linkedSetOf<String>()
        fun addQuery(value: String) {
            val query = value.trim()
            if (query.isNotEmpty() && !query.startsWith("ws_call_id=", ignoreCase = true)) {
                queries.add(query)
            }
        }

        addQuery(action.optString("query", ""))
        val queryArray = action.optJSONArray("queries")
        if (queryArray != null) {
            for (index in 0 until queryArray.length()) {
                addQuery(queryArray.optString(index, ""))
            }
        }

        return queries.toList()
    }

    private fun responseWebSearchAnnotationSource(annotation: JSONObject): ResponsesWebSearchSource? {
        val type = annotation.optString("type", "").trim()
        if (type != "url_citation") {
            return null
        }
        return responseWebSearchSourceFromJson(annotation)
    }

    private fun responseWebSearchSourceFromJson(source: JSONObject): ResponsesWebSearchSource? {
        val urlField = source.optString("url", "").trim()
        val uriField = source.optString("uri", "").trim()
        val url = if (urlField.isNotEmpty()) urlField else uriField
        if (url.isEmpty()) {
            return null
        }

        return ResponsesWebSearchSource(
            type = source.optString("type", "").trim(),
            title = source.optString("title", "").trim(),
            url = url,
            metadata = extractResponsesWebSearchMetadata(source)
        )
    }

    private fun extractResponsesWebSearchMetadata(source: JSONObject): Map<String, String> {
        val metadata = linkedMapOf<String, String>()
        val keys = source.keys()
        while (keys.hasNext()) {
            val rawKey = keys.next()
            val key = rawKey.trim()
            if (
                key.isEmpty() ||
                    responsesWebSearchReservedSourceKeys.contains(key.lowercase()) ||
                    !responsesSearchXmlAttributeName.matches(key)
            ) {
                continue
            }

            val value =
                when (val rawValue = source.opt(rawKey)) {
                    is String -> rawValue.trim()
                    is Number -> rawValue.toString()
                    is Boolean -> rawValue.toString()
                    else -> ""
                }
            if (value.isNotEmpty()) {
                metadata[key] = value
            }
        }
        return metadata
    }

    private fun mergeResponsesWebSearchMetadata(
        existing: ResponsesWebSearchSource,
        source: ResponsesWebSearchSource
    ): Map<String, String> {
        if (existing.metadata.isEmpty() && source.metadata.isEmpty()) {
            return emptyMap()
        }
        val metadata = linkedMapOf<String, String>()
        source.metadata.forEach { (key, value) ->
            if (value.isNotEmpty()) {
                metadata[key] = value
            }
        }
        existing.metadata.forEach { (key, value) ->
            if (value.isNotEmpty()) {
                metadata[key] = value
            }
        }
        return metadata
    }

    private fun appendResponsesSearchXmlAttribute(
        output: StringBuilder,
        name: String,
        value: String
    ) {
        if (value.isEmpty() || !responsesSearchXmlAttributeName.matches(name)) {
            return
        }
        output.append(" ")
        output.append(name)
        output.append("=\"")
        output.append(XmlEscaper.escapeAttribute(value))
        output.append("\"")
    }

    fun responsesWebSearchDisplayKey(item: JSONObject, outputIndex: Int): String {
        val itemId = item.optString("id", "").trim()
        if (itemId.isNotEmpty()) {
            return itemId
        }
        if (outputIndex >= 0) {
            return "output_$outputIndex"
        }
        return "item_${item.toString().hashCode()}"
    }
}
