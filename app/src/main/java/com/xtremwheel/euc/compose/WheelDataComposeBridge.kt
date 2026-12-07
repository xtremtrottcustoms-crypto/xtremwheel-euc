package com.xtremwheel.euc.compose

import androidx.compose.runtime.*
import com.xtremwheel.euc.WheelData

@Stable
object WheelDataComposeBridge {
    val data: WheelData
        get() = WheelData.getInstance()
}