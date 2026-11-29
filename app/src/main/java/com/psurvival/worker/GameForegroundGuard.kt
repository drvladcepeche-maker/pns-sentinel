package com.psurvival.worker

/**
 * Exact package gate for every game interaction. A legacy/default package must not
 * remain implicitly trusted when the user has selected a different game package.
 */
internal object GameForegroundGuard {
    fun isSelectedGame(activePackage: String, selectedPackage: String): Boolean =
        activePackage.isNotBlank() &&
            selectedPackage.isNotBlank() &&
            activePackage == selectedPackage
}
