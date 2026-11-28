package com.jhaiian.clint.update

import android.app.Activity
import android.widget.Toast
import com.jhaiian.clint.R

object UpdateChecker {
    @Suppress("UNUSED_PARAMETER")
    fun check(activity: Activity, isBeta: Boolean, silent: Boolean) {
        if (!silent) {
            Toast.makeText(activity, R.string.browserg_manual_updates, Toast.LENGTH_LONG).show()
        }
    }
}
