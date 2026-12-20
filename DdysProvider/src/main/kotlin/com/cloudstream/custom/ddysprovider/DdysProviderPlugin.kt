package com.cloudstream.custom.ddysprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class DdysProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(DdysProvider())
    }
}
