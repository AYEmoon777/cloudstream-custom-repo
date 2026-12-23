package com.cloudstream.custom.snosprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class SNOSProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(SNOSProvider())
    }
}
