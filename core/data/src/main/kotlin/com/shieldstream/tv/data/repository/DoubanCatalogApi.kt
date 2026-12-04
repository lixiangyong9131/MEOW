package com.shieldstream.tv.data.repository

import android.content.Context
import android.util.Log
import com.shieldstream.tv.data.AppLog
import com.shieldstream.tv.data.CoverStore
import com.shieldstream.tv.data.repository.streams.CmsStreams
import com.shieldstream.tv.network.api.DoubanApi
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private class SharedPrefsCoverStore(context: Context) : CoverStore {
    private val prefs = context.getSharedPreferences("douban_covers", Context.MODE_PRIVATE)
    override fun get(id: Int): String? = prefs.getString(id.toString(), null)
    override fun put(id: Int, url: String) {
        prefs.edit().putString(id.toString(), url).apply()
    }
}

/**
 * Android Hilt-injected wrapper over [DoubanCatalogCore] preserving the existing DI binding
 * and test constructor signature.
 */
@Singleton
class DoubanCatalogApi @Inject constructor(
    api: DoubanApi,
    cms: CmsStreams,
    @ApplicationContext appContext: Context,
) : DoubanCatalogCore(api, cms, SharedPrefsCoverStore(appContext)) {
    init {
        AppLog.onInfo = { tag, msg -> Log.i(tag, msg) }
        AppLog.onWarn = { tag, msg -> Log.w(tag, msg) }
    }
}
