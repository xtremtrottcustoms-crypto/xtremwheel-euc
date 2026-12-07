package com.xtremwheel.euc.di

import com.xtremwheel.euc.utils.VolumeKeyController
import org.koin.android.ext.koin.androidApplication
import org.koin.dsl.module

val volumeKeyModule = module {
    single { VolumeKeyController(androidApplication()) }
}