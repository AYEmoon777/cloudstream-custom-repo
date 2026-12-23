package com.cloudstream.custom.javsagaprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class JavsagaProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(JavsagaProvider())
    }
}
