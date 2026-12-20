package com.cloudstream.custom.italkbbtvprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class ItalkbbtvProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(ItalkbbtvProvider())
    }
}
