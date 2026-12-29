package com.reelpulse.app

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface ReelPulseRoute : NavKey {
    @Serializable
    data object Home : ReelPulseRoute

    @Serializable
    data class History(val year: Int, val month: Int) : ReelPulseRoute

    @Serializable
    data object Settings : ReelPulseRoute
}
