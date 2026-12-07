package com.xtremwheel.euc.di

import com.xtremwheel.euc.AppConfig
import org.koin.android.ext.koin.androidApplication
import org.koin.dsl.module

val settingModule = module {
    single { AppConfig(androidApplication()) }
}