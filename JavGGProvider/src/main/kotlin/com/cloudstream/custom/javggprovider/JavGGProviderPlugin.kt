package com.cloudstream.custom.javggprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class JavGGProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(JavGGProvider())
    }
}
