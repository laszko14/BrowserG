package com.jhaiian.clint.browser.webview

import org.json.JSONObject

/** Kod HTTP dokumentu głównego, czy serwer zamiast strony pokazał wyzwanie dla przeglądarki, i nagłówek `Retry-After`. */
data class PageResponse(val code: Int, val challenge: Boolean, val retryAfter: String) {
    companion object {
        fun parse(o: JSONObject?): PageResponse? =
            o?.let { PageResponse(it.optInt("st"), it.optInt("cf") == 1, it.optString("ra")) }
    }
}
