package com.cloudstream.custom.kankanyaprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class KankanyaProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(KankanyaProvider())
    }
}
