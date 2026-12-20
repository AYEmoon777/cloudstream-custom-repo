package com.cloudstream.custom.closethisdialogprovider

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class CloseThisDialogProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(CloseThisDialogProvider())
    }
}
