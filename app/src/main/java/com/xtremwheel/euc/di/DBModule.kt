package com.xtremwheel.euc.di

import com.xtremwheel.euc.data.TripDatabase
import org.koin.android.ext.koin.androidApplication
import org.koin.dsl.module

val dbModule = module {
    single { TripDatabase.getDataBase(androidApplication()).tripDao() }
}