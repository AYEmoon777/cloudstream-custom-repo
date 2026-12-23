package com.cloudstream.custom.sextbnetprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class SEXTBNETProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(SEXTBNETProvider())
    }
}
