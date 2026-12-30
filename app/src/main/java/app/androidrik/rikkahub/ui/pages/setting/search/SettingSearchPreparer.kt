package app.androidrik.rikkahub.ui.pages.setting.search

/**
 * SPEC IA-RoundA §6.8：预解析缓存（纯 JVM 可测）。
 *
 * 缓存键 = `(cacheKey[语言包 id+version / 资源配置], entries)`；命中缓存时不再调用 `titleOf`/`descriptionOf`，
 * 击键只跑 `SettingSearchMatcher.searchPrepared`。用解析函数计数器做确定性单测，不写墙钟断言。
 */
class SettingSearchPreparer {
    private var cachedCacheKey: String? = null
    private var cachedEntries: List<SettingSearchEntry>? = null
    private var cachedPrepared: List<PreparedSettingSearchEntry> = emptyList()

    fun prepare(
        cacheKey: String,
        entries: List<SettingSearchEntry>,
        titleOf: (Int) -> String,
        descriptionOf: (Int) -> String?,
    ): List<PreparedSettingSearchEntry> {
        val prevKey = cachedCacheKey
        val prevEntries = cachedEntries
        if (prevKey == cacheKey && prevEntries != null && (prevEntries === entries || prevEntries == entries)) {
            return cachedPrepared
        }
        val prepared = SettingSearchMatcher.prepare(
            entries = entries,
            titleOf = titleOf,
            descriptionOf = descriptionOf,
        )
        cachedCacheKey = cacheKey
        cachedEntries = entries
        cachedPrepared = prepared
        return prepared
    }

    fun searchPrepared(
        query: String,
        cacheKey: String,
        entries: List<SettingSearchEntry>,
        titleOf: (Int) -> String,
        descriptionOf: (Int) -> String?,
        limit: Int = SettingSearchMatcher.DEFAULT_LIMIT,
    ): List<SettingSearchHit> = SettingSearchMatcher.searchPrepared(
        query = query,
        prepared = prepare(cacheKey, entries, titleOf, descriptionOf),
        limit = limit,
    )
}
