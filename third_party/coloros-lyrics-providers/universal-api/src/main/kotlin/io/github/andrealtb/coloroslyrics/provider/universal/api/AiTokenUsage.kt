package io.github.andrealtb.coloroslyrics.provider.universal.api

import org.json.JSONObject

internal data class AiTokenUsage(val input: Long, val output: Long, val total: Long) {
    operator fun plus(other: AiTokenUsage) = AiTokenUsage(
        add(input, other.input), add(output, other.output), add(total, other.total),
    )

    fun encode(): String = JSONObject().put("prompt_tokens", input)
        .put("completion_tokens", output).put("total_tokens", total).toString()

    companion object {
        val ZERO = AiTokenUsage(0, 0, 0)

        fun read(json: JSONObject?): AiTokenUsage? {
            json ?: return null
            val input = json.optLong("prompt_tokens", -1)
            val output = json.optLong("completion_tokens", -1)
            val total = json.optLong("total_tokens", -1)
            if (input < 0 && output < 0 && total < 0) return null
            return AiTokenUsage(input.coerceAtLeast(0), output.coerceAtLeast(0),
                total.takeIf { it >= 0 } ?: add(input.coerceAtLeast(0), output.coerceAtLeast(0)))
        }

        private fun add(left: Long, right: Long): Long = left + right.coerceAtMost(Long.MAX_VALUE - left)
    }
}
