package com.cdik.apksweep

import android.app.Activity
import android.os.Bundle
import android.widget.Toast

class ToastActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val msg = intent.getStringExtra("msg")
        if (!msg.isNullOrBlank()) {
            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
        }
        finish()
    }
}
