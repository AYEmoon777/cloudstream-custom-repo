package com.cloudstream.custom.tvprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class TvProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(TvProvider())
    }
}
