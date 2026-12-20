package com.cloudstream.custom.netflixgcprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class NetflixgcProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(NetflixgcProvider())
    }
}
