package com.cloudstream.custom.kanavprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class KanavProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(KanavProvider())
    }
}
