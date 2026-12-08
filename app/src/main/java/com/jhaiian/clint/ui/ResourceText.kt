package com.jhaiian.clint.ui

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

sealed interface ResourceText {
    fun resolve(resources: Resources): String

    class StringText(@StringRes private val id: Int, private vararg val args: Any) : ResourceText {
        override fun resolve(resources: Resources): String = resources.getString(
            id, *args.map { if (it is ResourceText) it.resolve(resources) else it }.toTypedArray()
        )
    }

    class QuantityText(@PluralsRes private val id: Int, private val quantity: Int, private vararg val args: Any) : ResourceText {
        override fun resolve(resources: Resources): String = resources.getQuantityString(id, quantity, *args)
    }
}
