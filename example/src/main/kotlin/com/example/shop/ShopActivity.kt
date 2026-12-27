package com.example.shop

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import io.github.usedataplot.ConsentStatus
import io.github.usedataplot.DataPlot

class ShopActivity : Activity() {
    private var question: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.shop)
        onClick(R.id.buy) {
            DataPlot.track(name = "Checkout completed", properties = mapOf("total" to 49))
        }
        onClick(R.id.sign_in) { DataPlot.identify("user_123", mapOf("plan" to "pro")) }
        onClick(R.id.sign_out) { DataPlot.reset() }

        if (savedInstanceState == null) DataPlot.screen("Shop")
    }

    override fun onStart() {
        super.onStart()
        // Only called where the project's policy says people must be asked.
        DataPlot.configure { onConsentNeeded = ::askForConsent }
    }

    override fun onStop() {
        super.onStop()
        DataPlot.configure { onConsentNeeded = null }
        question?.dismiss()
    }

    private fun askForConsent() {
        if (isDestroyed || DataPlot.consent != ConsentStatus.NEEDED) return
        question =
            AlertDialog.Builder(this)
                .setMessage("May we count what you do here, to make the shop better?")
                .setPositiveButton("Yes") { _, _ -> DataPlot.grantConsent() }
                .setNegativeButton("No") { _, _ -> DataPlot.denyConsent() }
                .show()
    }

    private fun onClick(id: Int, action: () -> Unit) {
        findViewById<View>(id).setOnClickListener { action() }
    }
}
