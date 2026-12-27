package com.example.shop

import android.app.Application
import io.github.usedataplot.DataPlot

class ShopApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DataPlot.initialize(this, BuildConfig.API_KEY, BuildConfig.HOST) { debug = true }
    }
}
