package com.riseup.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

class AppConfigTest {
    @Test
    fun constants_matchSpecification() {
        assertEquals("Riseup", AppConfig.APP_NAME)
        assertEquals(3, AppConfig.MAX_MISSIONS)
        assertEquals(20, AppConfig.PREP_MAX_MINUTES)
        assertEquals(10, AppConfig.PREP_DEFAULT_MINUTES)
        assertEquals(60, AppConfig.MONITOR_DEFAULT_MINUTES)
    }
}
