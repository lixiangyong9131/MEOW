package com.shieldstream.tv.network.di

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import com.shieldstream.tv.network.CloudflareFallbackDns
import com.shieldstream.tv.network.NetworkClients
import com.shieldstream.tv.network.api.AllDebridApi
import com.shieldstream.tv.network.api.DoubanApi
import com.shieldstream.tv.network.api.RealDebridApi
import com.shieldstream.tv.network.api.TorrentioApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = NetworkClients.createJson()

    @Provides
    @Singleton
    fun provideOkHttpClient(@ApplicationContext context: Context): OkHttpClient {
        CloudflareFallbackDns.warnLogger = { msg -> Log.w("CfDns", msg) }
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        return NetworkClients.createOkHttpClient(
            httpLogger = if (debuggable) { msg -> Log.d("Http", msg) } else null,
        )
    }

    @Provides
    @Singleton
    fun provideAllDebridApi(client: OkHttpClient, json: Json): AllDebridApi =
        NetworkClients.createAllDebridApi(client, json)

    @Provides
    @Singleton
    fun provideRealDebridApi(client: OkHttpClient, json: Json): RealDebridApi =
        NetworkClients.createRealDebridApi(client, json)

    @Provides
    @Singleton
    fun provideTorrentioApi(client: OkHttpClient, json: Json): TorrentioApi =
        NetworkClients.createTorrentioApi(client, json)

    @Provides
    @Singleton
    fun provideDoubanApi(client: OkHttpClient, json: Json): DoubanApi =
        NetworkClients.createDoubanApi(client, json)
}
