package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PnsWorkerTokenValidatorTest {
    @Test fun acceptsCurrentHexTokenForAuthentication() {
        assertTrue(PnsWorkerTokenValidator.isValidForAuthentication("pnsw_${"a".repeat(64)}"))
    }

    @Test fun acceptsLegacyBase64UrlTokenForAuthentication() {
        val legacyToken = "pnsw_${"Abc_123-".repeat(5)}Abc"
        assertEquals(48, legacyToken.length)
        assertTrue(PnsWorkerTokenValidator.isValidForAuthentication(legacyToken))
    }

    @Test fun requiresCurrentHexFormatForNewEnrollmentResponses() {
        assertTrue(PnsWorkerTokenValidator.isNewEnrollmentToken("pnsw_${"0f".repeat(32)}"))
        assertFalse(PnsWorkerTokenValidator.isNewEnrollmentToken("pnsw_${"Abc_123-".repeat(5)}Abc"))
    }

    @Test fun rejectsMalformedAuthenticationTokens() {
        assertFalse(PnsWorkerTokenValidator.isValidForAuthentication(""))
        assertFalse(PnsWorkerTokenValidator.isValidForAuthentication("psw_${"a".repeat(64)}"))
        assertFalse(PnsWorkerTokenValidator.isValidForAuthentication("pnsw_${"a".repeat(39)}"))
        assertFalse(PnsWorkerTokenValidator.isValidForAuthentication("pnsw_${"a".repeat(101)}"))
        assertFalse(PnsWorkerTokenValidator.isValidForAuthentication("pnsw_${"a".repeat(42)}!"))
    }
}
