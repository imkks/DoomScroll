package com.evertrail.doomscroll.meme

import org.json.JSONObject

data class RoastMeme(
    val id: String,
    val caption: String,
    val url: String? = null,
    val source: String? = null,
    val width: Int = 0,
    val height: Int = 0
) {
    fun formatCaption(count: Int): String = caption.replace("{count}", count.toString())
}

data class RoastMemeCatalog(
    val version: Int,
    val pools: Map<MemeLanguage, List<RoastMeme>>
) {
    fun poolFor(language: MemeLanguage): Pair<MemeLanguage, List<RoastMeme>> {
        val exact = pools[language]
        if (!exact.isNullOrEmpty()) return language to exact
        val english = pools[MemeLanguage.ENGLISH]
        if (!english.isNullOrEmpty()) return MemeLanguage.ENGLISH to english
        val firstNonEmpty = pools.entries.firstOrNull { it.value.isNotEmpty() }
        if (firstNonEmpty != null) return firstNonEmpty.key to firstNonEmpty.value
        return MemeLanguage.ENGLISH to FALLBACK_POOL
    }

    val totalMemeCount: Int
        get() = pools.values.sumOf { it.size }

    companion object {
        private val FALLBACK_POOL = listOf(
            RoastMeme(
                id = "fallback_1",
                caption = "{count} reels already? Time to put the phone down."
            )
        )

        val FALLBACK = RoastMemeCatalog(
            version = 1,
            pools = mapOf(MemeLanguage.ENGLISH to FALLBACK_POOL)
        )
    }
}

data class RoastMemePick(
    val language: MemeLanguage,
    val meme: RoastMeme,
    val formattedCaption: String,
    val cycleIndex: Long,
    val indexInCycle: Int
)

/**
 * Parses roast meme catalog JSON matching BrainPal's roast_gifs.json schema:
 * { "version": 2, "pools": { "<lang_code>": [{ "id", "caption", "url", "source", "w", "h" }] } }
 */
object RoastMemeCatalogParser {

    fun parse(rawJson: String): RoastMemeCatalog? = runCatching {
        val root = JSONObject(rawJson)
        val version = root.optInt("version", 0)
        if (version < 1) return null

        val poolsObj = root.optJSONObject("pools") ?: return null
        val pools = LinkedHashMap<MemeLanguage, List<RoastMeme>>()

        val keys = poolsObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val lang = MemeLanguage.fromCode(key) ?: continue
            val arr = poolsObj.optJSONArray(key) ?: continue
            val items = ArrayList<RoastMeme>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val caption = obj.optString("caption", "").trim()
                if (id.isEmpty() || caption.isEmpty()) continue

                val url = obj.optString("url", "").trim()
                    .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                // Allow only HTTPS remote media URLs or bundled asset:// clips
                val isAllowedUrl = url == null ||
                    url.startsWith("https://", ignoreCase = true) ||
                    url.startsWith("asset://", ignoreCase = true)
                if (!isAllowedUrl) continue

                val source = obj.optString("source", "").trim()
                    .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                items.add(
                    RoastMeme(
                        id = id,
                        caption = caption,
                        url = url,
                        source = source,
                        width = obj.optInt("w", 0).coerceAtLeast(0),
                        height = obj.optInt("h", 0).coerceAtLeast(0)
                    )
                )
            }
            if (items.isNotEmpty()) {
                pools[lang] = items
            }
        }

        if (pools.isEmpty()) return null
        RoastMemeCatalog(version = version, pools = pools)
    }.getOrNull()
}
