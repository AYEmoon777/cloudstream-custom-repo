package com.cloudstream.custom.jqqzxprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class JqqzxProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(JqqzxProvider())
    }
}
