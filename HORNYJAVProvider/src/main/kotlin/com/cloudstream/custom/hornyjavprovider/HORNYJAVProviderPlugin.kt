package com.cloudstream.custom.hornyjavprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class HORNYJAVProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(HORNYJAVProvider())
    }
}
