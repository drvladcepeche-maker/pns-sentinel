package com.psurvival.worker

/** Validates the two PNS Sentinel Worker credential formats during the token migration. */
object PnsWorkerTokenValidator {
    private val authenticationPattern = Regex("^pnsw_(?:[0-9a-f]{64}|[A-Za-z0-9_-]{40,100})$")
    private val enrollmentPattern = Regex("^pnsw_[0-9a-f]{64}$")

    fun isValidForAuthentication(token: String): Boolean = authenticationPattern.matches(token)

    /** New enrollment responses must use the current 32-byte lowercase-hex format. */
    fun isNewEnrollmentToken(token: String): Boolean = enrollmentPattern.matches(token)
}
