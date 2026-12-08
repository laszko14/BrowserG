package com.jhaiian.clint.blocker.engine

import androidx.annotation.StringRes

data class WebsiteBlockerCompileProgress(
    val currentLabel: String,
    val itemsProcessed: Int,
    val totalItems: Int
)

data class WebsiteBlockerCompileResult(
    val success: Boolean,
    val domainCount: Long,
    val sizeBytes: Long,
    @StringRes val errorRes: Int? = null
)
