package com.cloudstream.custom.pikpakdriveprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class PikPakDriveProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(PikPakDriveProvider())
    }
}
