package com.cloudstream.custom.yunyappprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class YunyAppProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(YunyAppProvider())
    }
}
