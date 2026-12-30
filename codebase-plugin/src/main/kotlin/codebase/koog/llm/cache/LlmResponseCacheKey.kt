package codebase.koog.llm.cache

import java.security.MessageDigest

/**
 * Opaque canonical cache key.
 *
 * [value] is always a 64-character lowercase SHA-256 hex digest. The raw prompt
 * is never part of the key material exposed by [value].
 */
@JvmInline
public value class LlmResponseCacheKey(
    public val value: String,
)

/**
 * Builds deterministic SHA-256 keys for the LLM response cache.
 *
 * Canonical input fields (length-prefixed to avoid collisions):
 * - [KEY_VERSION] (key format invalidation);
 * - model/provider identity (`modelKey` or `providerId:model`);
 * - optional parameters sorted by key;
 * - the prompt itself (hashed only, never returned).
 */
public object LlmCacheKeyFactory {
    public const val KEY_VERSION: String = "v1"

    public fun key(
        modelKey: String,
        prompt: String,
        parameters: Map<String, String> = emptyMap(),
    ): LlmResponseCacheKey {
        val canonical = canonicalInput(modelKey, prompt, parameters)
        return LlmResponseCacheKey(sha256Hex(canonical))
    }

    public fun key(
        providerId: String,
        model: String,
        prompt: String,
        parameters: Map<String, String> = emptyMap(),
    ): LlmResponseCacheKey = key(modelKey = "$providerId:$model", prompt = prompt, parameters = parameters)

    public fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(bytes.size * 2) {
            for (byte in bytes) {
                val value = byte.toInt() and 0xff
                append(value.toString(16).padStart(2, '0'))
            }
        }
    }

    private fun canonicalInput(
        modelKey: String,
        prompt: String,
        parameters: Map<String, String>,
    ): String =
        buildString {
            append("keyVersion=").append(KEY_VERSION).append('\n')
            append("modelKey=")
                .append(modelKey.length)
                .append(':')
                .append(modelKey)
                .append('\n')
            append("parameters=").append(parameters.size).append('\n')
            for ((name, value) in parameters.toSortedMap()) {
                append("param=")
                    .append(name.length)
                    .append(':')
                    .append(name)
                    .append('=')
                    .append(value.length)
                    .append(':')
                    .append(value)
                    .append('\n')
            }
            append("prompt=").append(prompt.length).append(':').append(prompt)
        }
}
