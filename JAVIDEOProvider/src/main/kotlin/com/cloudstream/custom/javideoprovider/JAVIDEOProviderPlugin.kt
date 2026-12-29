package com.cloudstream.custom.javideoprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class JAVIDEOProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(JAVIDEOProvider())
    }
}
