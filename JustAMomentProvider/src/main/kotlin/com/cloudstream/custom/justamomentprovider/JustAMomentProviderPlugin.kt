package com.cloudstream.custom.justamomentprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class JustAMomentProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(JustAMomentProvider())
    }
}
