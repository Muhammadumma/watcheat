package com.whatnext.android

import android.app.Application
import com.whatnext.android.data.WhatNextRepository

class WhatNextApp : Application() {
    lateinit var repository: WhatNextRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = WhatNextRepository(this)
    }
}
