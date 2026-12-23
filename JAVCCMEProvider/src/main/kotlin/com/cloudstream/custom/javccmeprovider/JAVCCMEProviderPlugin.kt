package com.cloudstream.custom.javccmeprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class JAVCCMEProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(JAVCCMEProvider())
    }
}
