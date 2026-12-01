package com.uniautopilot

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class SharedContent(val text: String?, val image: Uri?, val id: Long = System.nanoTime())

/** Holds content shared into the app via Android Share until the Add/Import screen consumes it. */
@Singleton
class ShareBus @Inject constructor() {
    val content = MutableStateFlow<SharedContent?>(null)
}
