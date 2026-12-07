package com.xtremwheel.euc.di

import com.xtremwheel.euc.utils.NotificationUtil
import org.koin.android.ext.koin.androidApplication
import org.koin.dsl.module

val notificationsModule = module {
    single { NotificationUtil(androidApplication()) }
}